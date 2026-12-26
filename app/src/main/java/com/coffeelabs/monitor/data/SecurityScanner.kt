package com.coffeelabs.monitor.data

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.Fmt
import com.coffeelabs.monitor.util.HOUR
import java.io.File
import java.util.Calendar

enum class Severity(val label: String, val weight: Int) {
    HIGH("Alta", 20),
    MEDIUM("Média", 8),
    LOW("Baixa", 2),
    INFO("Info", 0),
}

enum class FixAction(val label: String) {
    APP_DETAILS("Ver app"),
    UNINSTALL("Desinstalar"),
    ACCESSIBILITY("Abrir Acessibilidade"),
    NOTIFICATION_LISTENERS("Acesso a notificações"),
    SECURITY("Abrir Segurança"),
    DEVELOPER("Opções do desenvolvedor"),
    OVERLAY("Sobreposição"),
    SYSTEM_UPDATE("Atualização do sistema"),
    VPN("Configurar VPN"),
    USAGE_ACCESS("Conceder acesso"),
    CERTS("Ver certificados"),
    INSTALL_SOURCES("Revisar quem instala apps"),
    INTERNET_PANEL("Desligar internet"),
    WIFI_PANEL("Wi-Fi"),
    NFC_PANEL("NFC"),
    AIRPLANE("Modo avião"),
    WRITE_SETTINGS("Autorizar ajustes"),
    DND_ACCESS("Autorizar Não perturbe"),
    INSTALL_FROM_HELIO("Liberar instalação pelo Hélio"),
    BLUETOOTH_SETTINGS("Bluetooth"),
    BT_ENABLE("Ligar Bluetooth"),
    BT_DISABLE("Desligar Bluetooth"),
    BATTERY_FREE("Liberar bateria"),
    DEVICE_NAME("Trocar nome do aparelho"),
    /** 1.65.0: rede móvel, onde fica "Permitir 2G" (desligar o 2G é a defesa contra torre falsa). */
    MOBILE_NETWORK("Desligar 2G"),
    NONE(""),
}

data class Finding(
    val id: String,
    val severity: Severity,
    val title: String,
    val detail: String,
    val packageName: String? = null,
    val action: FixAction = FixAction.NONE,
)

data class SecurityReport(
    val timestamp: Long,
    val score: Int,
    val findings: List<Finding>,
    val counts: Map<Severity, Int>,
    /** Proteções básicas do aparelho (bloqueio, patch, depuração...). */
    val checks: List<Check> = emptyList(),
    val userCerts: List<UserCert> = emptyList(),
)

/** Estado comparado entre execuções para detectar mudanças. */
data class SecurityState(
    val accessibility: Set<String>,
    val admins: Set<String>,
    val listeners: Set<String>,
    val packages: Set<String>,
    /** Apps que podem desenhar por cima de outros. */
    val overlays: Set<String> = emptySet(),
    /** Apps que podem instalar outros apps. */
    val installers: Set<String> = emptySet(),
    /** Certificados instalados por usuário (alias). */
    val certs: Set<String> = emptySet(),
    /** Permissões espiãs concedidas, no formato "pacote|permissão". */
    val spyGrants: Set<String> = emptySet(),
    val adb: Boolean = false,
)

/**
 * Análise heurística. Nenhuma regra prova que um app é malicioso; elas apontam
 * acessos poderosos que merecem você confirmar que reconhece.
 */
class SecurityScanner(private val context: Context) {

    fun accessibilityPackages(): Set<String> = try {
        val am = context.getSystemService(AccessibilityManager::class.java)
        am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.mapNotNull { it.resolveInfo?.serviceInfo?.packageName }
            ?.toSet() ?: emptySet()
    } catch (e: Exception) {
        emptySet()
    }

    fun adminPackages(): Set<String> = try {
        context.getSystemService(DevicePolicyManager::class.java)
            ?.activeAdmins?.map { it.packageName }?.toSet() ?: emptySet()
    } catch (e: Exception) {
        emptySet()
    }

    fun listenerPackages(): Set<String> = try {
        NotificationManagerCompat.getEnabledListenerPackages(context) - context.packageName
    } catch (e: Exception) {
        emptySet()
    }

    fun currentState(): SecurityState {
        val self = context.packageName
        val pkgs = AppInventory(context).installedPackages(PackageManager.GET_PERMISSIONS)
        val overlays = HashSet<String>()
        val installers = HashSet<String>()
        val spy = HashSet<String>()
        for (pi in pkgs) {
            val ai = pi.applicationInfo ?: continue
            if (pi.packageName == self) continue
            if ((ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) continue
            val req = pi.requestedPermissions ?: continue
            val flags = pi.requestedPermissionsFlags ?: IntArray(0)
            for (i in req.indices) {
                val granted = i < flags.size && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
                if (granted && req[i] in PermCatalog.SPY_CORE) spy += "${pi.packageName}|${req[i]}"
            }
            if (Manifest.permission.SYSTEM_ALERT_WINDOW in req && Perms.overlayAllowed(context, ai.uid, pi.packageName) == true) {
                overlays += pi.packageName
            }
            if (Manifest.permission.REQUEST_INSTALL_PACKAGES in req && Perms.installAllowed(context, ai.uid, pi.packageName) == true) {
                installers += pi.packageName
            }
        }
        return SecurityState(
            accessibility = accessibilityPackages(),
            admins = adminPackages(),
            listeners = listenerPackages(),
            packages = pkgs.map { it.packageName }.toSet(),
            overlays = overlays,
            installers = installers,
            certs = Certs.userInstalled().map { it.alias }.toSet(),
            spyGrants = spy,
            adb = Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1,
        )
    }

    fun scan(apps: List<AppEntry>): SecurityReport {
        val now = System.currentTimeMillis()
        val f = mutableListOf<Finding>()
        val byPkg = apps.associateBy { it.packageName }
        val self = context.packageName
        val hasUsage = Perms.hasUsageAccess(context)
        fun label(pkg: String) = byPkg[pkg]?.label ?: pkg

        if (!hasUsage) {
            f += Finding(
                "usage", Severity.INFO, "Análise parcial",
                "Conceda \"Acesso ao uso\" para incluir consumo de dados por app e tráfego de madrugada.",
                action = FixAction.USAGE_ACCESS
            )
        }

        // ---------- Sistema ----------
        val km = context.getSystemService(KeyguardManager::class.java)
        if (km != null && !km.isDeviceSecure) {
            f += Finding(
                "lock", Severity.HIGH, "Sem bloqueio de tela",
                "Quem pegar o aparelho acessa tudo. Configure PIN, senha ou biometria.",
                action = FixAction.SECURITY
            )
        }
        val cr = context.contentResolver
        val devOn = Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        val adbOn = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1
        if (adbOn) {
            f += Finding(
                "adb", Severity.MEDIUM, "Depuração USB ativada",
                "Permite controlar o aparelho a partir de um computador. Desligue quando não estiver desenvolvendo.",
                action = FixAction.DEVELOPER
            )
        } else if (devOn) {
            f += Finding(
                "dev", Severity.LOW, "Opções do desenvolvedor ativas",
                "Não é um risco por si só, mas facilita mudanças perigosas. Desative se não usa.",
                action = FixAction.DEVELOPER
            )
        }
        SystemReader.patchAgeDays()?.let { age ->
            val sev = when {
                age > 180 -> Severity.HIGH
                age > 90 -> Severity.MEDIUM
                else -> null
            }
            if (sev != null) {
                f += Finding(
                    "patch", sev, "Patch de segurança antigo",
                    "Último patch: ${Build.VERSION.SECURITY_PATCH} (há $age dias). Procure atualizações do sistema.",
                    action = FixAction.SYSTEM_UPDATE
                )
            }
        }
        val root = rootIndicators(apps)
        if (root.isNotEmpty()) {
            f += Finding(
                "root", Severity.HIGH, "Sinais de root",
                "Encontrado: ${root.joinToString()}. Root desliga proteções do Android; se não foi você, investigue."
            )
        }
        // ---------- Certificados e instaladores ----------
        val certs = Certs.userInstalled()
        for (c in certs) {
            f += Finding(
                "cert:${c.alias}", Severity.HIGH, "Certificado instalado: ${c.name}",
                "Emitido por ${c.issuer}, vale até ${Fmt.date(c.expires)}. Com um certificado assim, quem o controla pode ver o que você acessa em sites e apps. " +
                    "Se não foi você (por exemplo, VPN ou Wi-Fi do trabalho), remova.",
                action = FixAction.CERTS
            )
        }
        for (app in DeviceChecks.installers(context, apps)) {
            f += Finding(
                "inst:${app.packageName}", if (app.sideloaded) Severity.MEDIUM else Severity.LOW,
                "Pode instalar outros apps: ${app.label}",
                "Tem a permissão \"Instalar apps desconhecidos\". Navegadores e lojas usam isso; se não precisa, desligue.",
                app.packageName, FixAction.INSTALL_SOURCES
            )
        }

        if (vpnActive()) {
            f += Finding(
                "vpn", Severity.INFO, "VPN ativa",
                "Todo o tráfego passa pela VPN de outro app (não é o firewall do Hélio). Confirme que é um serviço que você instalou.",
                action = FixAction.VPN
            )
        }

        // ---------- Acessos privilegiados ----------
        for (pkg in accessibilityPackages()) {
            if (pkg == self) continue
            val app = byPkg[pkg]
            val sev = when {
                app?.isSystem == true -> Severity.INFO
                app?.sideloaded == true -> Severity.HIGH
                else -> Severity.MEDIUM
            }
            f += Finding(
                "acc:$pkg", sev, "Acessibilidade: ${label(pkg)}",
                "Pode ler tudo o que aparece na tela e tocar por você. É o recurso mais abusado por spyware e golpes bancários. Mantenha só se reconhece.",
                pkg, FixAction.ACCESSIBILITY
            )
        }
        for (pkg in adminPackages()) {
            if (pkg == self) continue // o próprio Hélio (só a função de bloquear a tela)
            val app = byPkg[pkg]
            if (app?.isSystem == true) continue
            f += Finding(
                "adm:$pkg", if (app?.sideloaded == true) Severity.HIGH else Severity.MEDIUM,
                "Administrador do dispositivo: ${label(pkg)}",
                "Pode bloquear a tela, apagar dados e dificultar a própria desinstalação.",
                pkg, FixAction.SECURITY
            )
        }
        for (pkg in listenerPackages()) {
            val app = byPkg[pkg]
            if (app?.isSystem == true) continue
            f += Finding(
                "lis:$pkg", if (app?.sideloaded == true) Severity.HIGH else Severity.LOW,
                "Lê suas notificações: ${label(pkg)}",
                "Vê o conteúdo de mensagens e códigos de verificação que chegam por notificação.",
                pkg, FixAction.NOTIFICATION_LISTENERS
            )
        }

        // ---------- Por app ----------
        val defaultSms = try {
            Telephony.Sms.getDefaultSmsPackage(context)
        } catch (e: Exception) {
            null
        }
        for (app in apps) {
            if (app.isSystem || app.packageName == self) continue
            val pkg = app.packageName
            val spy = app.granted.filter { it in PermCatalog.SPY_CORE }
            val spyNames = spy.mapNotNull { PermCatalog.SENSITIVE[it] }

            if (app.requestsOverlay && Perms.overlayAllowed(context, app.uid, pkg) == true) {
                f += Finding(
                    "ovl:$pkg", if (app.sideloaded) Severity.HIGH else Severity.LOW,
                    "Sobrepõe outros apps: ${app.label}",
                    "Pode desenhar janelas por cima de outros apps — técnica usada em telas falsas de login e banco.",
                    pkg, FixAction.OVERLAY
                )
            }

            when {
                !app.hasLauncher && spy.isNotEmpty() -> f += Finding(
                    "hid:$pkg", if (app.sideloaded) Severity.HIGH else Severity.MEDIUM,
                    "App sem ícone com acesso sensível: ${app.label}",
                    "Não aparece na gaveta de apps, mas tem: ${spyNames.joinToString()}. Padrão comum de stalkerware.",
                    pkg, FixAction.APP_DETAILS
                )
                app.sideloaded && spy.size >= 2 -> f += Finding(
                    "sus:$pkg", Severity.HIGH,
                    "Fora da loja com acesso sensível: ${app.label}",
                    "Origem: ${Stores.name(app.installer)}. Tem: ${spyNames.joinToString()}. Se não foi você que instalou, remova.",
                    pkg, FixAction.UNINSTALL
                )
                app.sideloaded -> f += Finding(
                    "side:$pkg", Severity.LOW,
                    "Instalado fora da loja: ${app.label}",
                    "Origem: ${Stores.name(app.installer)}. Tudo certo se foi você que instalou.",
                    pkg, FixAction.APP_DETAILS
                )
            }

            val readsSms = Manifest.permission.READ_SMS in app.granted ||
                Manifest.permission.RECEIVE_SMS in app.granted
            if (readsSms && pkg != defaultSms) {
                f += Finding(
                    "sms:$pkg", Severity.MEDIUM, "Lê seus SMS: ${app.label}",
                    "Pode ver códigos de verificação de banco e 2FA.",
                    pkg, FixAction.APP_DETAILS
                )
            }
            if (Manifest.permission.ACCESS_BACKGROUND_LOCATION in app.granted) {
                f += Finding(
                    "bgl:$pkg", Severity.LOW, "Localização em 2º plano: ${app.label}",
                    "Sabe onde você está mesmo com o app fechado.",
                    pkg, FixAction.APP_DETAILS
                )
            }
            if (now - app.firstInstall < 7 * DAY) {
                f += Finding(
                    "new:$pkg", Severity.INFO, "Instalado recentemente: ${app.label}",
                    "Instalado em ${Fmt.date(app.firstInstall)} via ${Stores.name(app.installer)}.",
                    pkg, FixAction.APP_DETAILS
                )
            }
        }

        // ---------- Tráfego de madrugada ----------
        if (hasUsage) {
            val (start, end) = nightWindow()
            if (end > start) {
                val night = dataByUid(context, start, end)
                val userApps = apps.filter { !it.isSystem && it.packageName != self }.groupBy { it.uid }
                for ((uid, bytes) in night) {
                    if (bytes < 50L * 1024 * 1024) continue
                    val app = userApps[uid]?.firstOrNull() ?: continue
                    f += Finding(
                        "night:${app.packageName}",
                        if (app.sideloaded || !app.hasLauncher) Severity.MEDIUM else Severity.LOW,
                        "Dados de madrugada: ${app.label}",
                        "${Fmt.bytes(bytes)} entre 0h e 6h. Backups explicam isso; se o app não faz backup, investigue.",
                        app.packageName, FixAction.APP_DETAILS
                    )
                }
            }
        }

        // Apps que você disse que conhece: o que já era sabido vira informação.
        val shown = TrustStore.applyTo(context, f)
        val counts = Severity.entries.associateWith { s -> shown.count { it.severity == s } }
        val penalty = minOf((counts[Severity.HIGH] ?: 0) * Severity.HIGH.weight, 60) +
            minOf((counts[Severity.MEDIUM] ?: 0) * Severity.MEDIUM.weight, 32) +
            minOf((counts[Severity.LOW] ?: 0) * Severity.LOW.weight, 12)
        val sorted = shown.sortedWith(compareBy<Finding> { it.severity.ordinal }.thenBy { it.title })
        return SecurityReport(now, (100 - penalty).coerceIn(0, 100), sorted, counts, DeviceChecks.run(context, apps, certs), certs)
    }

    /** VPN de outro app de pé (1.67.0: a do firewall do Hélio não conta; ela é local e só barra apps). */
    private fun vpnActive(): Boolean = try {
        com.coffeelabs.monitor.guard.ConnWatch.foreignVpn(context)
    } catch (e: Exception) {
        false
    }

    private fun rootIndicators(apps: List<AppEntry>): List<String> {
        val found = mutableListOf<String>()
        listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
            "/data/local/xbin/su", "/data/local/bin/su", "/data/local/su",
            "/system/sd/xbin/su", "/system/bin/failsafe/su", "/system/app/Superuser.apk",
        ).filter { File(it).exists() }.forEach { found.add(it) }
        if (Build.TAGS?.contains("test-keys") == true) found.add("build test-keys")
        val rootApps = setOf(
            "com.topjohnwu.magisk", "eu.chainfire.supersu", "com.koushikdutta.superuser",
            "com.noshufou.android.su", "me.weishu.kernelsu", "io.github.huskydg.magisk",
            "com.kingroot.kinguser",
        )
        apps.filter { it.packageName in rootApps }.forEach { found.add(it.label) }
        return found
    }

    /** Janela 0h–6h da madrugada mais recente. */
    private fun nightWindow(): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        return start to minOf(System.currentTimeMillis(), start + 6 * HOUR)
    }
}
