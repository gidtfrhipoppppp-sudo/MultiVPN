package com.multivpn.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.plugin.PluginManager
import com.multivpn.app.vpn.MultiVpnService
import timber.log.Timber

/**
 * Broadcast receiver for system events (e.g., device boot).
 *
 * On boot, if auto-start is enabled and a proxy core is already installed,
 * the VPN service is relaunched. This can only work when the user has
 * previously granted the VPN permission: `VpnService.prepare()` must return
 * null, otherwise we cannot ask for consent from a background receiver.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                Timber.d("Device boot detected")
                context?.let { onDeviceBootCompleted(it) }
            }
        }
    }

    private fun onDeviceBootCompleted(context: Context) {
        val prefs = PreferenceHelper(context)
        if (!prefs.autoStart || !prefs.oobeCompleted) {
            Timber.d("Auto-start disabled or OOBE not completed, skipping")
            return
        }

        if (VpnService.prepare(context) != null) {
            Timber.d("VPN permission not granted yet, cannot auto-start")
            return
        }

        val manager = PluginManager(context.filesDir)
        val preferred = listOf("sing-box", "xray", "clash")
        val active = prefs.activeCoreId
        val coreId = (if (active.isNotBlank() && manager.isInstalled(active)) active else null)
            ?: preferred.firstOrNull { manager.isInstalled(it) }
            ?: run {
                Timber.d("No installed proxy core, cannot auto-start")
                return
            }
        val binaryPath = manager.binaryPath(coreId) ?: return

        Timber.d("Auto-starting $coreId after boot")
        val serviceIntent = Intent(context, MultiVpnService::class.java).apply {
            action = MultiVpnService.ACTION_CONNECT
            putExtra(MultiVpnService.EXTRA_BINARY_PATH, binaryPath)
            putExtra(MultiVpnService.EXTRA_CORE_ID, coreId)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to auto-start VPN service after boot")
        }
    }
}
