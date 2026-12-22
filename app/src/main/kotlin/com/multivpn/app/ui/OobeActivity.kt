@file:OptIn(ExperimentalMaterial3Api::class)

package com.multivpn.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.multivpn.app.R
import com.multivpn.app.data.ExperienceLevel
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.plugin.PluginCore
import com.multivpn.app.ui.theme.MultiVpnTheme
import com.multivpn.app.ui.theme.rememberThemeMode

/**
 * First-run out-of-box experience: the user picks an experience level, after
 * which the core overview screen is shown.
 */
class OobeActivity : AppCompatActivity() {

    private val prefs by lazy { PreferenceHelper(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val themeMode = rememberThemeMode(prefs)
            MultiVpnTheme(themeMode) {
                OobeScreen()
            }
        }
    }

    @Composable
    private fun OobeScreen() {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            ) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_shield),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    text = stringResource(R.string.oobe_welcome_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.oobe_welcome_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(24.dp))

                ExperienceLevel.values().forEach { level ->
                    val container = when (level) {
                        ExperienceLevel.BASIC -> MaterialTheme.colorScheme.primaryContainer
                        ExperienceLevel.INTERMEDIATE -> MaterialTheme.colorScheme.secondaryContainer
                        ExperienceLevel.PROFESSIONAL -> MaterialTheme.colorScheme.tertiaryContainer
                    }
                    val onContainer = when (level) {
                        ExperienceLevel.BASIC -> MaterialTheme.colorScheme.onPrimaryContainer
                        ExperienceLevel.INTERMEDIATE -> MaterialTheme.colorScheme.onSecondaryContainer
                        ExperienceLevel.PROFESSIONAL -> MaterialTheme.colorScheme.onTertiaryContainer
                    }
                    val title = when (level) {
                        ExperienceLevel.BASIC -> stringResource(R.string.level_basic_title)
                        ExperienceLevel.INTERMEDIATE -> stringResource(R.string.level_intermediate_title)
                        ExperienceLevel.PROFESSIONAL -> stringResource(R.string.level_professional_title)
                    }
                    val description = when (level) {
                        ExperienceLevel.BASIC -> stringResource(R.string.level_basic_desc)
                        ExperienceLevel.INTERMEDIATE -> stringResource(R.string.level_intermediate_desc)
                        ExperienceLevel.PROFESSIONAL -> stringResource(R.string.level_professional_desc)
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { chooseLevel(level) },
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = container)
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = onContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.ArrowForward,
                                    contentDescription = null,
                                    tint = onContainer
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = onContainer.copy(alpha = 0.82f)
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.oobe_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    private fun chooseLevel(level: ExperienceLevel) {
        prefs.experienceLevel = level
        prefs.oobeCompleted = true
        startActivity(Intent(this, PluginInfoActivity::class.java))
        finish()
    }

    companion object {
        /** The catalogue shown during the OOBE plugin step. */
        val OOBE_CORES: List<PluginCore> = listOf(
            PluginCore(
                id = "sing-box",
                displayName = "Sing-box core",
                description = "Universal proxy platform by SagerNet. Supports VMess, VLESS, Trojan, Shadowsocks, Hysteria and more. Recommended for most setups.",
                downloadUrl = "",
                fileName = "sing-box.tar.gz",
                archiveFormat = com.multivpn.app.plugin.ArchiveFormat.TAR_GZ,
                binaryName = "sing-box",
                version = "1.13.18",
                architecture = "android-arm64"
            ),
            PluginCore(
                id = "xray",
                displayName = "Xray core",
                description = "XTLS/Xray-core. Best-in-class for VLESS/XTLS and Reality. Use when your server uses XTLS-Reality or VLESS.",
                downloadUrl = "",
                fileName = "xray.zip",
                archiveFormat = com.multivpn.app.plugin.ArchiveFormat.ZIP,
                binaryName = "xray",
                version = "26.3.27",
                architecture = "android-arm64-v8a"
            ),
            PluginCore(
                id = "clash",
                displayName = "Clash (mihomo) core",
                description = "MetaCubeX/mihomo (Clash Meta). Rich rule-based routing and subscription support. Best for multi-server configs.",
                downloadUrl = "",
                fileName = "mihomo.gz",
                archiveFormat = com.multivpn.app.plugin.ArchiveFormat.GZ,
                binaryName = "mihomo",
                version = "1.19.29",
                architecture = "android-arm64-v8"
            ),
            PluginCore(
                id = "dnscrypt",
                displayName = "DNSCrypt proxy",
                description = "DNSCrypt/dnscrypt-proxy. Encrypted DNS (DNSCrypt, DoH, DoT) and ad-blocking via filter lists.",
                downloadUrl = "",
                fileName = "dnscrypt-proxy.zip",
                archiveFormat = com.multivpn.app.plugin.ArchiveFormat.ZIP,
                binaryName = "dnscrypt-proxy",
                version = "2.1.18",
                architecture = "android-arm64"
            ),
            PluginCore(
                id = "byedpi",
                displayName = "ByeDPI",
                description = "hufrea/byedpi. Local DPI bypass proxy. Splits and manipulates packets to evade deep packet inspection.",
                downloadUrl = "",
                fileName = "byedpi.tar.gz",
                archiveFormat = com.multivpn.app.plugin.ArchiveFormat.TAR_GZ,
                binaryName = "ciadpi",
                version = "0.17.3",
                architecture = "aarch64"
            ),
            PluginCore(
                id = "i2pd",
                displayName = "I2P (i2pd)",
                description = "PurpleI2P/i2pd. End-to-end encrypted anonymous network. Access .i2p sites and services.",
                downloadUrl = "",
                fileName = "i2pd-android.zip",
                archiveFormat = com.multivpn.app.plugin.ArchiveFormat.ZIP,
                binaryName = "i2pd",
                version = "2.61.0",
                architecture = "android-arm64"
            ),
            PluginCore(
                id = "warp",
                displayName = "Cloudflare WARP (wgcf)",
                description = "ViRb3/wgcf CLI for Cloudflare WARP. Generates WireGuard config from your WARP account.",
                downloadUrl = "",
                fileName = "wgcf",
                archiveFormat = com.multivpn.app.plugin.ArchiveFormat.GZ,
                binaryName = "wgcf",
                version = "2.2.32",
                architecture = "linux-arm64"
            )
        )
    }
}
