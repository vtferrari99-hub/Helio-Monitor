package com.coffeelabs.monitor.data

import android.Manifest
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import com.coffeelabs.monitor.util.DAY

data class AppEntry(
    val packageName: String,
    val label: String,
    val uid: Int,
    val isSystem: Boolean,
    val enabled: Boolean,
    val versionName: String?,
    val installer: String?,
    val sideloaded: Boolean,
    val firstInstall: Long,
    val lastUpdate: Long,
    val targetSdk: Int,
    val granted: Set<String>,
    val sensitiveGranted: List<String>,
    val requestsOverlay: Boolean,
    val requestsInstallPackages: Boolean,
    val hasLauncher: Boolean,
    val sizeBytes: Long?,
    val cacheBytes: Long?,
    val foregroundMs24h: Long,
    val foregroundMs7d: Long,
    val lastUsed: Long?,
    val dataBytes7d: Long?,
    /** Pontuação simples de risco (0 = sem sinais). */
    val risk: Int,
)

object PermCatalog {
    val SENSITIVE: Map<String, String> = linkedMapOf(
        Manifest.permission.CAMERA to "Câmera",
        Manifest.permission.RECORD_AUDIO to "Microfone",
        Manifest.permission.ACCESS_FINE_LOCATION to "Localização precisa",
        Manifest.permission.ACCESS_COARSE_LOCATION to "Localização aproximada",
        Manifest.permission.ACCESS_BACKGROUND_LOCATION to "Localização em 2º plano",
        Manifest.permission.READ_SMS to "Ler SMS",
        Manifest.permission.RECEIVE_SMS to "Receber SMS",
        Manifest.permission.SEND_SMS to "Enviar SMS",
        Manifest.permission.READ_CALL_LOG to "Registro de chamadas",
        Manifest.permission.READ_CONTACTS to "Contatos",
        Manifest.permission.READ_PHONE_STATE to "Estado do telefone",
        Manifest.permission.CALL_PHONE to "Fazer chamadas",
        Manifest.permission.READ_CALENDAR to "Agenda",
        Manifest.permission.BODY_SENSORS to "Sensores corporais",
        Manifest.permission.READ_EXTERNAL_STORAGE to "Arquivos",
        "android.permission.READ_MEDIA_IMAGES" to "Fotos",
        "android.permission.READ_MEDIA_VIDEO" to "Vídeos",
        "android.permission.READ_MEDIA_AUDIO" to "Áudios",
    )

    /** Permissões que, juntas, formam o perfil típico de stalkerware. */
    val SPY_CORE: Set<String> = setOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        Manifest.permission.READ_SMS,
        Manifest.permission.RECEIVE_SMS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS,
    )
}

object Stores {
    val TRUSTED: Set<String> = setOf(
        "com.android.vending",
        "com.google.android.feedback",
        "com.sec.android.app.samsungapps",
        "com.huawei.appmarket",
        "com.xiaomi.market",
        "com.xiaomi.mipicks",
        "com.amazon.venezia",
        "com.oppo.market",
        "com.heytap.market",
        "com.vivo.appstore",
        "com.motorola.ccc.ota",
        "org.fdroid.fdroid",
    )

    fun name(installer: String?): String = when (installer) {
        null -> "Desconhecida"
        "com.android.vending", "com.google.android.feedback" -> "Google Play"
        "com.sec.android.app.samsungapps" -> "Galaxy Store"
        "com.huawei.appmarket" -> "AppGallery"
        "com.xiaomi.market", "com.xiaomi.mipicks" -> "GetApps (Xiaomi)"
        "com.amazon.venezia" -> "Amazon Appstore"
        "org.fdroid.fdroid" -> "F-Droid"
        "com.google.android.packageinstaller", "com.android.packageinstaller",
        "com.miui.packageinstaller", "com.samsung.android.packageinstaller" -> "Instalação manual (APK)"
        "com.android.shell" -> "ADB (computador)"
        // APK baixado de um site ou recebido numa conversa: o "instalador" é o app de onde ele veio
        "com.android.chrome" -> "Chrome (baixado de um site)"
        "com.sec.android.app.sbrowser" -> "Samsung Internet (baixado de um site)"
        "org.mozilla.firefox" -> "Firefox (baixado de um site)"
        "com.opera.browser", "com.opera.mini.native" -> "Opera (baixado de um site)"
        "com.brave.browser" -> "Brave (baixado de um site)"
        "com.microsoft.emmx" -> "Edge (baixado de um site)"
        "com.sec.android.app.myfiles" -> "Meus Arquivos (APK)"
        "com.google.android.apps.nbu.files" -> "Files do Google (APK)"
        "com.whatsapp", "com.whatsapp.w4b" -> "WhatsApp (APK recebido)"
        "org.telegram.messenger" -> "Telegram (APK recebido)"
        "com.google.android.gm" -> "Gmail (APK recebido)"
        "com.coffeelabs.helio" -> "Hélio"
        "com.coffeelabs.monitor" -> "Zeus"
        else -> installer
    }
}

/** Soma de bytes (Wi-Fi + móvel) por UID no intervalo. Requer acesso ao uso. */
@Suppress("DEPRECATION")
fun dataByUid(context: Context, start: Long, end: Long): Map<Int, Long> {
    val nsm = context.getSystemService(NetworkStatsManager::class.java) ?: return emptyMap()
    val out = HashMap<Int, Long>()
    for (type in intArrayOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
        try {
            val stats = nsm.querySummary(type, null, start, end)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                out[bucket.uid] = (out[bucket.uid] ?: 0L) + bucket.rxBytes + bucket.txBytes
            }
            stats.close()
        } catch (e: Exception) {
            // Sem permissão ou rede indisponível: ignora esse tipo.
        }
    }
    return out
}

class AppInventory(private val context: Context) {
    private val pm: PackageManager = context.packageManager

    @Suppress("DEPRECATION")
    fun installedPackages(flags: Int): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getInstalledPackages(flags)
        }

    @Suppress("DEPRECATION")
    fun installer(pkg: String): String? = try {
        if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            pm.getInstallerPackageName(pkg)
        }
    } catch (e: Exception) {
        null
    }

    @Suppress("DEPRECATION")
    private fun launcherPackages(): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            pm.queryIntentActivities(intent, 0)
        }
        return list.mapNotNull { it.activityInfo?.packageName }.toSet()
    }

    private fun usage(start: Long, end: Long): Map<String, UsageStats> = try {
        context.getSystemService(UsageStatsManager::class.java)
            ?.queryAndAggregateUsageStats(start, end) ?: emptyMap()
    } catch (e: Exception) {
        emptyMap()
    }

    private fun granted(pi: PackageInfo): Set<String> {
        val req = pi.requestedPermissions ?: return emptySet()
        val flags = pi.requestedPermissionsFlags ?: return emptySet()
        val out = HashSet<String>()
        for (i in req.indices) {
            if (i < flags.size && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) {
                out.add(req[i])
            }
        }
        return out
    }

    /** Carrega todos os apps com métricas. Operação pesada: chame fora da main thread. */
    fun load(): List<AppEntry> {
        val now = System.currentTimeMillis()
        val hasUsage = Perms.hasUsageAccess(context)
        val launchers = launcherPackages()
        val usage24 = if (hasUsage) usage(now - DAY, now) else emptyMap()
        val usage7 = if (hasUsage) usage(now - 7 * DAY, now) else emptyMap()
        val usage30 = if (hasUsage) usage(now - 30 * DAY, now) else emptyMap()
        val data7 = if (hasUsage) dataByUid(context, now - 7 * DAY, now) else emptyMap()
        val ssm = context.getSystemService(StorageStatsManager::class.java)
        val user = Process.myUserHandle()

        val result = ArrayList<AppEntry>()
        for (pi in installedPackages(PackageManager.GET_PERMISSIONS)) {
            val ai: ApplicationInfo = pi.applicationInfo ?: continue
            val pkg = pi.packageName
            val isSystem = (ai.flags and
                (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val grantedSet = granted(pi)
            val requested = pi.requestedPermissions?.toSet() ?: emptySet()
            val inst = installer(pkg)
            val sideloaded = !isSystem && pkg != context.packageName &&
                (inst == null || inst !in Stores.TRUSTED) && !AppPorts.isWebApk(pkg, inst)

            var size: Long? = null
            var cache: Long? = null
            if (hasUsage && ssm != null) {
                try {
                    val st = ssm.queryStatsForPackage(ai.storageUuid, pkg, user)
                    size = st.appBytes + st.dataBytes
                    cache = st.cacheBytes
                } catch (e: Exception) {
                    // Alguns pacotes não expõem estatísticas.
                }
            }

            val hasLauncher = pkg in launchers
            val overlay = Manifest.permission.SYSTEM_ALERT_WINDOW in requested
            val installPkgs = Manifest.permission.REQUEST_INSTALL_PACKAGES in requested
            val spy = grantedSet.count { it in PermCatalog.SPY_CORE }
            val risk = if (isSystem) 0 else
                (if (sideloaded) 3 else 0) +
                    (if (!hasLauncher) 2 else 0) +
                    spy +
                    (if (overlay) 1 else 0) +
                    (if (installPkgs) 1 else 0)

            result.add(
                AppEntry(
                    packageName = pkg,
                    label = ai.loadLabel(pm).toString(),
                    uid = ai.uid,
                    isSystem = isSystem,
                    enabled = ai.enabled,
                    versionName = pi.versionName,
                    installer = inst,
                    sideloaded = sideloaded,
                    firstInstall = pi.firstInstallTime,
                    lastUpdate = pi.lastUpdateTime,
                    targetSdk = ai.targetSdkVersion,
                    granted = grantedSet,
                    sensitiveGranted = PermCatalog.SENSITIVE.filterKeys { it in grantedSet }.values.toList(),
                    requestsOverlay = overlay,
                    requestsInstallPackages = installPkgs,
                    hasLauncher = hasLauncher,
                    sizeBytes = size,
                    cacheBytes = cache,
                    foregroundMs24h = usage24[pkg]?.totalTimeInForeground ?: 0L,
                    foregroundMs7d = usage7[pkg]?.totalTimeInForeground ?: 0L,
                    lastUsed = usage30[pkg]?.lastTimeUsed?.takeIf { it > 0 },
                    dataBytes7d = if (hasUsage) (data7[ai.uid] ?: 0L) else null,
                    risk = risk,
                )
            )
        }
        return result
    }
}

/** Uma permissão de um app e se ela está ligada agora. */
data class PermState(val name: String, val label: String, val granted: Boolean)

/**
 * Leituras rápidas de UM app, feitas na hora (por exemplo, quando você volta
 * das Configurações do Android para ver se algo mudou).
 */
object AppLive {
    private val NOTIF = "android.permission.POST_NOTIFICATIONS" to "Notificações"

    /** Permissões sensíveis que o app pede, com o estado atual de cada uma. */
    @Suppress("DEPRECATION")
    fun permissions(context: Context, pkg: String): List<PermState> {
        val pm = context.packageManager
        val pi = try {
            pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        } catch (e: Exception) {
            return emptyList()
        }
        val requested = pi.requestedPermissions?.toSet() ?: return emptyList()
        val catalog = PermCatalog.SENSITIVE + NOTIF
        return catalog
            .filterKeys { it in requested }
            .map { (name, label) -> PermState(name, label, pm.checkPermission(name, pkg) == PackageManager.PERMISSION_GRANTED) }
            .distinctBy { it.label }
    }

    /** Cache atual do app (precisa do acesso de uso). Null se não der para ler. */
    fun cacheBytes(context: Context, pkg: String): Long? = try {
        val ssm = context.getSystemService(StorageStatsManager::class.java)
        val ai = context.packageManager.getApplicationInfo(pkg, 0)
        ssm?.queryStatsForPackage(ai.storageUuid, pkg, Process.myUserHandle())?.cacheBytes
    } catch (e: Exception) {
        null
    }
}
