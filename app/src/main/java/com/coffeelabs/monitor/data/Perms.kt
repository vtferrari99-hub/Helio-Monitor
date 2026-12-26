package com.coffeelabs.monitor.data

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import androidx.core.app.NotificationManagerCompat

/** Verificações das permissões especiais que o monitor usa. */
object Perms {

    fun hasUsageAccess(ctx: Context): Boolean {
        val aom = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = aom.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            ctx.packageName
        )
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            ctx.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    fun hasNotifications(ctx: Context): Boolean {
        val enabled = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        return if (Build.VERSION.SDK_INT >= 33) {
            enabled && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            enabled
        }
    }

    fun ignoringBatteryOptimizations(ctx: Context): Boolean =
        ctx.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(ctx.packageName) == true

    /**
     * Se outro app pode desenhar sobre os demais. Nem todo aparelho deixa um app
     * consultar isso de outro; nesse caso retorna null.
     */
    fun overlayAllowed(ctx: Context, uid: Int, pkg: String): Boolean? = try {
        val aom = ctx.getSystemService(AppOpsManager::class.java)
        aom?.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, uid, pkg)
            ?.let { it == AppOpsManager.MODE_ALLOWED }
    } catch (e: Exception) {
        null
    }

    /**
     * Se outro app tem permissão para instalar apps ("Instalar apps desconhecidos").
     * Retorna null quando o aparelho não deixa consultar.
     */
    fun installAllowed(ctx: Context, uid: Int, pkg: String): Boolean? = try {
        val aom = ctx.getSystemService(AppOpsManager::class.java)
        aom?.unsafeCheckOpNoThrow("android:request_install_packages", uid, pkg)
            ?.let { it == AppOpsManager.MODE_ALLOWED }
    } catch (e: Exception) {
        null
    }
}
