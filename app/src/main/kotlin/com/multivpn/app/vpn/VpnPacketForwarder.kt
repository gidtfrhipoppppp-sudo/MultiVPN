package com.multivpn.app.vpn

import android.os.ParcelFileDescriptor
import timber.log.Timber
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * User-space packet forwarder between the Android TUN interface and the
 * local SOCKS5 inbound of the running core (default 127.0.0.1:10808).
 *
 * Without this pump the TUN interface established by [MultiVpnService] is a
 * black hole: the OS delivers packets into it and nothing ever answers.
 *
 * Scope: IPv4 TCP and UDP only. IPv6 packets are dropped (and logged once);
 * the service still installs an IPv6 default route, so v6 traffic fails fast
 * instead of leaking. TCP handling is a deliberately small seq/ack tracker
 * sufficient for ordinary request/response flows through the SOCKS chain.
 */
class VpnPacketForwarder(
    vpnInterface: ParcelFileDescriptor,
    private val protectSocket: (Socket) -> Boolean,
    private val protectDatagram: (DatagramSocket) -> Boolean,
    private val proxyHost: String = CoreConfig.LOCAL_HOST,
    private val proxyPort: Int = CoreConfig.LOCAL_PORT
) {
    @Volatile
    private var running = false

    private val tunIn = FileInputStream(vpnInterface.fileDescriptor)
    private val tunOut: OutputStream = FileOutputStream(vpnInterface.fileDescriptor)
    private val writeLock = Any()
    private val ipId = AtomicInteger(1)
    private val tcpSessions = ConcurrentHashMap<String, TcpSession>()
    private val udpSessions = ConcurrentHashMap<String, UdpSession>()
    private val loggedV6 = AtomicBoolean(false)
    private var pumpThread: Thread? = null

    fun start() {
        if (running) return
        running = true
        pumpThread = thread(name = "tun-pump", isDaemon = true) { pumpLoop() }
    }

    fun stop() {
        running = false
        tcpSessions.values.forEach { it.close() }
        udpSessions.values.forEach { it.close() }
        tcpSessions.clear()
        udpSessions.clear()
        // The pump thread stays blocked in read() until the owning service
        // closes the TUN ParcelFileDescriptor, which ends the loop.
        pumpThread?.interrupt()
    }

    private fun pumpLoop() {
        val buffer = ByteArray(MAX_PACKET)
        while (running) {
            val n = try {
                tunIn.read(buffer)
            } catch (e: Exception) {
                Timber.d(e, "TUN read failed, pump exiting")
                break
            }
            if (n <= 0) continue
            // Copy: sessions process packets asynchronously.
            val packet = buffer.copyOf(n)
            try {
                processPacket(packet)
            } catch (e: Exception) {
                Timber.w(e, "Failed to process TUN packet")
            }
        }
    }

    private fun processPacket(packet: ByteArray) {
        if (packet.size < IP_HEADER_MIN) return
        val version = packet[0].u ushr 4
        if (version != 4) {
            if (loggedV6.compareAndSet(false, true)) {
                Timber.w("Dropping IPv6 packet: forwarder is IPv4-only")
            }
            return
        }
        val ihl = (packet[0].u and 0x0F) * 4
        if (ihl < IP_HEADER_MIN || packet.size < ihl) return
        val totalLen = u16(packet, 2)
        val len = minOf(totalLen, packet.size)
        val protocol = packet[9].u
        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)

        when (protocol) {
            IPPROTO_TCP -> processTcp(packet, ihl, len, srcIp, dstIp)
            IPPROTO_UDP -> processUdp(packet, ihl, len, srcIp, dstIp)
            else -> Timber.d("Dropping IP protocol $protocol")
        }
    }

    // ------------------------------------------------------------------ TCP

    private fun processTcp(
        packet: ByteArray, ihl: Int, len: Int, srcIp: ByteArray, dstIp: ByteArray
    ) {
        if (len < ihl + TCP_HEADER_MIN) return
        val srcPort = u16(packet, ihl)
        val dstPort = u16(packet, ihl + 2)
        val seq = u32(packet, ihl + 4)
        val flags = packet[ihl + 13].u
        val dataOffset = (packet[ihl + 12].u ushr 4) * 4
        if (dataOffset < TCP_HEADER_MIN || len < ihl + dataOffset) return
        val payload = packet.copyOfRange(ihl + dataOffset, len)

        val key = tcpKey(srcIp, srcPort, dstIp, dstPort)
        val session = tcpSessions.computeIfAbsent(key) {
            TcpSession(key, srcIp, srcPort, dstIp, dstPort)
        }
        session.enqueue(flags, seq, payload)
    }

    private inner class TcpSession(
        private val key: String,
        private val clientIp: ByteArray,
        private val clientPort: Int,
        private val remoteIp: ByteArray,
        private val remotePort: Int
    ) {
        private val executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "tun-tcp").apply { isDaemon = true }
        }
        private val closed = AtomicBoolean(false)
        private val finSent = AtomicBoolean(false)
        private val seqLock = Any()
        private val writeLockSession = Any()

        @Volatile
        private var peerNextSeq: Long = 0L // next seq expected from the OS peer

        @Volatile
        private var ourNextSeq: Long = OUR_ISN + 1 // next seq we will send

        private var socket: Socket? = null
        private var out: OutputStream? = null

        fun enqueue(flags: Int, seq: Long, payload: ByteArray) {
            if (closed.get()) return
            try {
                executor.execute { handle(flags, seq, payload) }
            } catch (e: Exception) {
                Timber.d(e, "TCP session executor rejected packet")
            }
        }

        private fun handle(flags: Int, seq: Long, payload: ByteArray) {
            if (closed.get()) return
            val syn = flags and FLAG_SYN != 0
            val ack = flags and FLAG_ACK != 0
            val fin = flags and FLAG_FIN != 0
            val rst = flags and FLAG_RST != 0

            if (rst) {
                close()
                return
            }

            if (syn && !ack) {
                peerNextSeq = seq + 1
                try {
                    connectViaSocks()
                } catch (e: Exception) {
                    Timber.w(e, "SOCKS connect failed for $key")
                    sendSegment(FLAG_RST or FLAG_ACK, OUR_ISN, peerNextSeq, EMPTY)
                    close()
                    return
                }
                synchronized(seqLock) { ourNextSeq = OUR_ISN + 1 }
                sendSegment(FLAG_SYN or FLAG_ACK, OUR_ISN, peerNextSeq, EMPTY)
                startReader()
                return
            }

            val sock = socket
            val stream = out
            if (sock == null || stream == null) {
                // SYN not processed yet (or connect failed): drop the packet.
                return
            }

            if (payload.isNotEmpty()) {
                try {
                    synchronized(writeLockSession) {
                        stream.write(payload)
                        stream.flush()
                    }
                } catch (e: Exception) {
                    Timber.d(e, "TCP forward to proxy failed for $key")
                    close()
                    return
                }
                synchronized(seqLock) { peerNextSeq = seq + payload.size }
                sendAck()
            }

            if (fin) {
                try {
                    sock.shutdownOutput()
                } catch (e: Exception) {
                    Timber.d(e, "shutdownOutput failed for $key")
                }
                sendAck()
                sendFin()
            }
        }

        private fun connectViaSocks() {
            val s = Socket()
            s.tcpNoDelay = true
            protectSocket(s)
            s.connect(InetSocketAddress(proxyHost, proxyPort), CONNECT_TIMEOUT_MS)
            socksConnect(s, remoteIp, remotePort)
            socket = s
            out = s.getOutputStream()
        }

        private fun startReader() {
            val input = socket?.getInputStream() ?: return
            thread(name = "tun-tcp-reader", isDaemon = true) {
                val buf = ByteArray(BUFFER_SIZE)
                try {
                    while (!closed.get()) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n == 0) continue
                        val data = buf.copyOf(n)
                        val seg = synchronized(seqLock) {
                            val cur = ourNextSeq
                            ourNextSeq += data.size
                            cur to peerNextSeq
                        }
                        sendSegment(FLAG_PSH or FLAG_ACK, seg.first, seg.second, data)
                    }
                } catch (e: Exception) {
                    if (!closed.get()) Timber.d(e, "TCP reader failed for $key")
                }
                sendFin()
            }
        }

        private fun sendAck() {
            val seg = synchronized(seqLock) { ourNextSeq to peerNextSeq }
            sendSegment(FLAG_ACK, seg.first, seg.second, EMPTY)
        }

        private fun sendFin() {
            if (!finSent.compareAndSet(false, true)) return
            val seg = synchronized(seqLock) {
                val cur = ourNextSeq
                ourNextSeq += 1 // FIN consumes one sequence number
                cur to peerNextSeq
            }
            sendSegment(FLAG_FIN or FLAG_ACK, seg.first, seg.second, EMPTY)
        }

        private fun sendSegment(flags: Int, seq: Long, ack: Long, payload: ByteArray) {
            if (closed.get() && flags and FLAG_RST == 0) return
            val tcp = buildTcpPacket(
                srcIp = remoteIp, srcPort = remotePort,
                dstIp = clientIp, dstPort = clientPort,
                flags = flags, seq = seq, ack = ack, payload = payload
            )
            val ip = buildIpPacket(remoteIp, clientIp, IPPROTO_TCP, tcp)
            writeTunnel(ip)
        }

        fun close() {
            if (!closed.compareAndSet(false, true)) return
            tcpSessions.remove(key)
            try {
                socket?.close()
            } catch (e: Exception) {
                Timber.d(e, "TCP socket close failed")
            }
            executor.shutdownNow()
        }
    }

    // ------------------------------------------------------------------ UDP

    private fun processUdp(
        packet: ByteArray, ihl: Int, len: Int, srcIp: ByteArray, dstIp: ByteArray
    ) {
        if (len < ihl + UDP_HEADER_MIN) return
        val srcPort = u16(packet, ihl)
        val dstPort = u16(packet, ihl + 2)
        val payload = packet.copyOfRange(ihl + UDP_HEADER_MIN, len)
        val key = udpKey(srcIp, srcPort, dstIp, dstPort)
        val session = udpSessions.computeIfAbsent(key) {
            UdpSession(key, srcIp, srcPort, dstIp, dstPort)
        }
        session.sendFromClient(payload)
    }

    private inner class UdpSession(
        private val key: String,
        private val clientIp: ByteArray,
        private val clientPort: Int,
        private val remoteIp: ByteArray,
        private val remotePort: Int
    ) {
        private val closed = AtomicBoolean(false)
        private val initLock = Any()

        @Volatile
        private var initialized = false

        private var udpSocket: DatagramSocket? = null
        private var controlSocket: Socket? = null
        private var relay: InetSocketAddress? = null

        fun sendFromClient(payload: ByteArray) {
            if (closed.get()) return
            try {
                ensureInitialized()
                val relayAddr = relay ?: return
                val header = ByteArray(4 + 4 + 2)
                header[3] = 0x01 // ATYP = IPv4
                remoteIp.copyInto(header, 4)
                header[8] = (remotePort ushr 8).toByte()
                header[9] = remotePort.toByte()
                val datagram = header + payload
                val packet = DatagramPacket(
                    datagram, datagram.size, relayAddr.address, relayAddr.port
                )
                udpSocket?.send(packet)
            } catch (e: Exception) {
                if (!closed.get()) Timber.w(e, "UDP forward failed for $key")
                close()
            }
        }

        private fun ensureInitialized() {
            if (initialized) return
            synchronized(initLock) {
                if (initialized) return
                val ds = DatagramSocket()
                protectDatagram(ds)
                val control = Socket()
                control.tcpNoDelay = true
                protectSocket(control)
                control.connect(InetSocketAddress(proxyHost, proxyPort), CONNECT_TIMEOUT_MS)
                val (addr, port) = socksUdpAssociate(control)
                val bindAddr = if (addr.isAnyLocalAddress) {
                    InetAddress.getByName(proxyHost)
                } else {
                    addr
                }
                udpSocket = ds
                controlSocket = control
                relay = InetSocketAddress(bindAddr, port)
                initialized = true
                startReader()
            }
        }

        private fun startReader() {
            val sock = udpSocket ?: return
            thread(name = "tun-udp-reader", isDaemon = true) {
                val buf = ByteArray(MAX_PACKET)
                while (!closed.get()) {
                    val datagram = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(datagram)
                    } catch (e: Exception) {
                        if (!closed.get()) Timber.d(e, "UDP receive failed for $key")
                        break
                    }
                    val parsed = parseSocksUdp(buf, datagram.length) ?: continue
                    val ip = buildIpPacket(
                        parsed.address, clientIp, IPPROTO_UDP,
                        buildUdpPacket(
                            parsed.address, parsed.port,
                            clientIp, clientPort, parsed.payload
                        )
                    )
                    writeTunnel(ip)
                }
            }
        }

        fun close() {
            if (!closed.compareAndSet(false, true)) return
            udpSessions.remove(key)
            try {
                udpSocket?.close()
            } catch (e: Exception) {
                Timber.d(e, "UDP socket close failed")
            }
            try {
                controlSocket?.close()
            } catch (e: Exception) {
                Timber.d(e, "UDP control socket close failed")
            }
        }
    }

    private data class SocksUdpPacket(
        val address: ByteArray, val port: Int, val payload: ByteArray
    )

    private fun parseSocksUdp(data: ByteArray, length: Int): SocksUdpPacket? {
        // Layout: RSV(2) FRAG(1) ATYP(1) ADDR PORT(2) DATA
        if (length < 10) return null
        if (data[2] != 0.toByte()) return null // fragmented: unsupported
        val atyp = data[3].u
        val address: ByteArray
        val headerLen: Int
        when (atyp) {
            1 -> {
                headerLen = 4 + 4 + 2
                if (length < headerLen) return null
                address = data.copyOfRange(4, 8)
            }
            3 -> {
                val nameLen = data[4].u
                headerLen = 4 + 1 + nameLen + 2
                if (length < headerLen) return null
                val name = String(data, 5, nameLen, Charsets.US_ASCII)
                address = try {
                    InetAddress.getByName(name).address
                } catch (e: Exception) {
                    return null
                }
                if (address.size != 4) return null // IPv4-only pump
            }
            4 -> return null // IPv6 relay replies are out of scope (IPv4-only pump)
            else -> return null
        }
        val portOff = headerLen - 2
        val port = u16(data, portOff)
        val payload = data.copyOfRange(headerLen, length)
        return SocksUdpPacket(address, port, payload)
    }

    // ------------------------------------------------------------ SOCKS5 wire

    private fun socksConnect(socket: Socket, dstIp: ByteArray, dstPort: Int) {
        val out = socket.getOutputStream()
        val input = socket.getInputStream()
        out.write(byteArrayOf(0x05, 0x01, 0x00))
        out.flush()
        val greeting = ByteArray(2)
        readFully(input, greeting)
        if (greeting[0] != 0x05.toByte() || greeting[1] != 0x00.toByte()) {
            throw IOException("SOCKS5 proxy refused no-auth greeting")
        }
        val request = ByteArray(4 + 4 + 2)
        request[0] = 0x05
        request[1] = 0x01 // CONNECT
        request[2] = 0x00
        request[3] = 0x01 // ATYP IPv4
        dstIp.copyInto(request, 4)
        request[8] = (dstPort ushr 8).toByte()
        request[9] = dstPort.toByte()
        out.write(request)
        out.flush()
        readSocksReply(input)
    }

    private fun socksUdpAssociate(socket: Socket): Pair<InetAddress, Int> {
        val out = socket.getOutputStream()
        val input = socket.getInputStream()
        out.write(byteArrayOf(0x05, 0x01, 0x00))
        out.flush()
        val greeting = ByteArray(2)
        readFully(input, greeting)
        if (greeting[0] != 0x05.toByte() || greeting[1] != 0x00.toByte()) {
            throw IOException("SOCKS5 proxy refused no-auth greeting")
        }
        out.write(
            byteArrayOf(
                0x05, 0x03, 0x00, 0x01, 0, 0, 0, 0, 0, 0 // UDP ASSOCIATE 0.0.0.0:0
            )
        )
        out.flush()
        return readSocksReply(input)
    }

    /** Reads a SOCKS5 reply and returns the bound address/port. */
    private fun readSocksReply(input: InputStream): Pair<InetAddress, Int> {
        val head = ByteArray(4)
        readFully(input, head)
        if (head[0] != 0x05.toByte()) throw IOException("Bad SOCKS5 reply version")
        if (head[1] != 0.toByte()) {
            throw IOException("SOCKS5 request failed with reply ${head[1].u}")
        }
        val atyp = head[3].u
        val address: InetAddress
        when (atyp) {
            1 -> {
                val addr = ByteArray(4)
                readFully(input, addr)
                address = InetAddress.getByAddress(addr)
            }
            3 -> {
                val lenByte = ByteArray(1)
                readFully(input, lenByte)
                val nameBytes = ByteArray(lenByte[0].u)
                readFully(input, nameBytes)
                address = InetAddress.getByName(String(nameBytes, Charsets.US_ASCII))
            }
            4 -> {
                val addr = ByteArray(16)
                readFully(input, addr)
                address = InetAddress.getByAddress(addr)
            }
            else -> throw IOException("Unknown SOCKS5 ATYP $atyp")
        }
        val portBytes = ByteArray(2)
        readFully(input, portBytes)
        return address to u16(portBytes, 0)
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var read = 0
        while (read < target.size) {
            val n = input.read(target, read, target.size - read)
            if (n < 0) throw IOException("Unexpected EOF from SOCKS5 proxy")
            read += n
        }
    }

    // -------------------------------------------------------- TUN packet I/O

    private fun writeTunnel(packet: ByteArray) {
        synchronized(writeLock) {
            try {
                tunOut.write(packet)
                tunOut.flush()
            } catch (e: Exception) {
                Timber.d(e, "TUN write failed")
            }
        }
    }

    private fun buildIpPacket(
        srcIp: ByteArray, dstIp: ByteArray, protocol: Int, payload: ByteArray
    ): ByteArray {
        val packet = ByteArray(IP_HEADER_MIN + payload.size)
        packet[0] = 0x45
        put16(packet, 2, packet.size)
        put16(packet, 4, ipId.getAndIncrement() and 0xFFFF)
        packet[6] = 0x40 // DF
        packet[8] = 64 // TTL
        packet[9] = protocol.toByte()
        srcIp.copyInto(packet, 12)
        dstIp.copyInto(packet, 16)
        payload.copyInto(packet, IP_HEADER_MIN)
        put16(packet, 10, inetChecksum(packet, 0, IP_HEADER_MIN))
        return packet
    }

    private fun buildTcpPacket(
        srcIp: ByteArray, srcPort: Int, dstIp: ByteArray, dstPort: Int,
        flags: Int, seq: Long, ack: Long, payload: ByteArray
    ): ByteArray {
        val segment = ByteArray(TCP_HEADER_MIN + payload.size)
        put16(segment, 0, srcPort)
        put16(segment, 2, dstPort)
        put32(segment, 4, seq)
        put32(segment, 8, ack)
        segment[12] = 0x50 // data offset 5 * 32-bit words
        segment[13] = flags.toByte()
        put16(segment, 14, 65535) // window
        payload.copyInto(segment, TCP_HEADER_MIN)
        // Checksum over pseudo-header + segment.
        val pseudo = ByteArray(12 + segment.size)
        srcIp.copyInto(pseudo, 0)
        dstIp.copyInto(pseudo, 8 - 4)
        pseudo[9] = IPPROTO_TCP.toByte()
        put16(pseudo, 10, segment.size)
        segment.copyInto(pseudo, 12)
        put16(segment, 16, inetChecksum(pseudo, 0, pseudo.size))
        return segment
    }

    private fun buildUdpPacket(
        srcIp: ByteArray, srcPort: Int, dstIp: ByteArray, dstPort: Int, payload: ByteArray
    ): ByteArray {
        val segment = ByteArray(UDP_HEADER_MIN + payload.size)
        put16(segment, 0, srcPort)
        put16(segment, 2, dstPort)
        put16(segment, 4, segment.size)
        // Checksum left at 0, which is valid for IPv4.
        payload.copyInto(segment, UDP_HEADER_MIN)
        return segment
    }

    private fun inetChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += (data[i].u shl 8) or data[i + 1].u
            i += 2
        }
        if (i < end) sum += data[i].u shl 8
        while (sum ushr 16 != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.toInt().inv() and 0xFFFF
    }

    // ---------------------------------------------------------------- helpers

    private val Byte.u: Int get() = this.toInt() and 0xFF

    private fun u16(arr: ByteArray, off: Int): Int =
        (arr[off].u shl 8) or arr[off + 1].u

    private fun u32(arr: ByteArray, off: Int): Long =
        (arr[off].u.toLong() shl 24) or
            (arr[off + 1].u.toLong() shl 16) or
            (arr[off + 2].u.toLong() shl 8) or
            arr[off + 3].u.toLong()

    private fun put16(arr: ByteArray, off: Int, value: Int) {
        arr[off] = (value ushr 8).toByte()
        arr[off + 1] = value.toByte()
    }

    private fun put32(arr: ByteArray, off: Int, value: Long) {
        arr[off] = (value ushr 24).toByte()
        arr[off + 1] = (value ushr 16).toByte()
        arr[off + 2] = (value ushr 8).toByte()
        arr[off + 3] = value.toByte()
    }

    private fun tcpKey(srcIp: ByteArray, srcPort: Int, dstIp: ByteArray, dstPort: Int): String =
        "${formatIp(srcIp)}:$srcPort-${formatIp(dstIp)}:$dstPort"

    private fun udpKey(srcIp: ByteArray, srcPort: Int, dstIp: ByteArray, dstPort: Int): String =
        tcpKey(srcIp, srcPort, dstIp, dstPort)

    private fun formatIp(ip: ByteArray): String =
        ip.joinToString(".") { (it.toInt() and 0xFF).toString() }

    companion object {
        private const val IPPROTO_TCP = 6
        private const val IPPROTO_UDP = 17
        private const val IP_HEADER_MIN = 20
        private const val TCP_HEADER_MIN = 20
        private const val UDP_HEADER_MIN = 8
        private const val MAX_PACKET = 65535
        private const val BUFFER_SIZE = 16384
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val OUR_ISN = 1000L

        private const val FLAG_FIN = 0x01
        private const val FLAG_SYN = 0x02
        private const val FLAG_RST = 0x04
        private const val FLAG_PSH = 0x08
        private const val FLAG_ACK = 0x10

        private val EMPTY = ByteArray(0)
    }
}
