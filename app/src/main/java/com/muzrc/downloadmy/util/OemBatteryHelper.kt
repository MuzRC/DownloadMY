package com.muzrc.downloadmy.util

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.util.Locale

data class OemGuidance(
    val brandLabel: String,
    val titleMs: String,
    val tipsMs: String,
    val hasDirectAutostartShortcut: Boolean
)

object OemBatteryHelper {

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    @SuppressLint("BatteryLife")
    fun createRequestIgnoreBatteryIntent(context: Context): Intent {
        return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createAppDetailsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun getOemGuidance(context: Context): OemGuidance {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.US)
        val brand = Build.BRAND.orEmpty().lowercase(Locale.US)
        val combined = "$manufacturer $brand"

        val hasShortcut = findSupportedAutostartIntent(context) != null

        return when {
            combined.contains("realme") || combined.contains("oppo") || combined.contains("oneplus") -> {
                OemGuidance(
                    brandLabel = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
                    titleMs = "Panduan Anti-Kill Realme UI / ColorOS",
                    tipsMs = "1. Aktifkan 'Jangan Sekat Bateri' & 'Benarkan Aktiviti Latar Belakang'.\n" +
                        "2. Aktifkan 'Auto-Launch / Mula Automatik' jika tersedia.\n" +
                        "3. Kunci (Lock) DownloadMY pada skrin Recent Apps sebelum tutup skrin.",
                    hasDirectAutostartShortcut = hasShortcut
                )
            }
            combined.contains("xiaomi") || combined.contains("redmi") || combined.contains("poco") -> {
                OemGuidance(
                    brandLabel = "Xiaomi / HyperOS",
                    titleMs = "Panduan Anti-Kill HyperOS / MIUI",
                    tipsMs = "1. Tetapkan Penjimat Bateri kepada 'Tiada Sekatan (No Restrictions)'.\n" +
                        "2. Hidupkan 'Autostart' dalam info aplikasi.\n" +
                        "3. Kunci (Lock) DownloadMY di skrin Recent Apps.",
                    hasDirectAutostartShortcut = hasShortcut
                )
            }
            combined.contains("vivo") || combined.contains("iqoo") -> {
                OemGuidance(
                    brandLabel = "Vivo / FuntouchOS",
                    titleMs = "Panduan Anti-Kill Vivo",
                    tipsMs = "1. Tetapkan penggunaan bateri kepada 'Penggunaan Latar Belakang Tinggi / Tidak Terhad'.\n" +
                        "2. Benarkan 'Autostart' dalam Pengurus Aplikasi.\n" +
                        "3. Kunci aplikasi di skrin Recent Apps.",
                    hasDirectAutostartShortcut = hasShortcut
                )
            }
            combined.contains("samsung") -> {
                OemGuidance(
                    brandLabel = "Samsung / One UI",
                    titleMs = "Panduan Anti-Kill Samsung One UI",
                    tipsMs = "1. Tetapkan Bateri aplikasi kepada 'Tidak Terhad (Unrestricted)'.\n" +
                        "2. Pastikan DownloadMY tidak berada dalam senarai 'Sleeping / Deep Sleeping Apps'.",
                    hasDirectAutostartShortcut = hasShortcut
                )
            }
            combined.contains("huawei") || combined.contains("honor") -> {
                OemGuidance(
                    brandLabel = "Huawei / Honor",
                    titleMs = "Panduan Anti-Kill EMUI / MagicOS",
                    tipsMs = "1. Pergi ke App Launch -> matikan 'Manage automatically'.\n" +
                        "2. Hidupkan Auto-launch, Secondary launch, dan Run in background.",
                    hasDirectAutostartShortcut = hasShortcut
                )
            }
            else -> {
                OemGuidance(
                    brandLabel = Build.MANUFACTURER.ifBlank { "Android" },
                    titleMs = "Panduan Anti-Kill Android",
                    tipsMs = "1. Benarkan 'Jangan Sekat Bateri (Unrestricted)' supaya sistem tidak mematikan muat turun ISO.\n" +
                        "2. Biarkan notifikasi DownloadMY aktif semasa skrin dimatikan.",
                    hasDirectAutostartShortcut = hasShortcut
                )
            }
        }
    }

    fun openOemAutostartOrBatterySettings(context: Context): Boolean {
        val targetIntent = findSupportedAutostartIntent(context) ?: createAppDetailsIntent(context)
        return runCatching {
            targetIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(targetIntent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(createAppDetailsIntent(context))
                true
            }.getOrDefault(false)
        }
    }

    fun openIgnoreBatteryOptimization(context: Context): Boolean {
        return runCatching {
            context.startActivity(createRequestIgnoreBatteryIntent(context))
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            }.getOrDefault(false)
        }
    }

    private fun findSupportedAutostartIntent(context: Context): Intent? {
        val candidates = listOf(
            // Realme / Oppo / ColorOS
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"),
            ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            // Xiaomi / HyperOS / MIUI
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
            // Vivo / iQOO
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            // Huawei / Honor
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
            // Samsung
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
            // Asus
            ComponentName("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity")
        )

        val pm = context.packageManager
        for (component in candidates) {
            val intent = Intent().setComponent(component)
            if (isIntentResolvable(pm, intent)) {
                return intent
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun isIntentResolvable(pm: PackageManager, intent: Intent): Boolean {
        return runCatching {
            val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            list.isNotEmpty()
        }.getOrDefault(false)
    }
}
