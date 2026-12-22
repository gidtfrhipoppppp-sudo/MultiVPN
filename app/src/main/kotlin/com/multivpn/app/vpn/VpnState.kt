package com.multivpn.app.vpn

import android.content.Context
import android.content.Intent

/**
 * Process-wide VPN state plus a broadcast the UI can observe.
 *
 * The service writes the state before/after connecting and on teardown; the
 * activity registers for {@link #ACTION} while it is alive and also reads the
 * current value when it starts, so a rotation or a return from the background
 * shows the real state instead of a stale "Connecting…".
 */
object VpnState {

    const val ACTION = "com.multivpn.app.VPN_STATE"
    const val EXTRA_STATE = "state"
    const val EXTRA_DETAIL = "detail"

    const val CONNECTING = "connecting"
    const val CONNECTED = "connected"
    const val DISCONNECTED = "disconnected"
    const val ERROR = "error"

    @Volatile
    var state: String = DISCONNECTED
        private set

    @Volatile
    var detail: String = ""
        private set

    fun update(context: Context, newState: String, newDetail: String = "") {
        state = newState
        detail = newDetail
        context.sendBroadcast(
            Intent(ACTION)
                .setPackage(context.packageName)
                .putExtra(EXTRA_STATE, newState)
                .putExtra(EXTRA_DETAIL, newDetail)
        )
    }
}
