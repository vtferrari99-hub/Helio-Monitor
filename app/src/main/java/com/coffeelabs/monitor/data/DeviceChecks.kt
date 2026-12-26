package com.coffeelabs.monitor.data

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import java.security.KeyStore
import java.security.cert.X509Certificate

/** Um item da lista "Proteções do celular": está ok ou precisa de atenção. */
data class Check(
    val id: String,
    val title: String,
    val ok: Boolean,
    val detail: String,
    val action: FixAction = FixAction.NONE,
    val packageName: String? = null,
)

/** Certificado de segurança que foi instalado por você ou por um app (não veio de fábrica). */
data class UserCert(val alias: String, val name: String, val issuer: String, val expires: Long)

object Certs {
    /**
     * Lê os certificados que o usuário instalou. Eles ficam na loja "AndroidCAStore"
     * com nomes que começam por "user:". Os de fábrica começam por "system:".
     */
    fun userInstalled(): List<UserCert> = try {
        val ks = KeyStore.getInstance("AndroidCAStore")
        ks.load(null, null)
        ks.aliases().toList()
            .filter { it.startsWith("user:") }
            .mapNotNull { alias ->
                val c = ks.getCertificate(alias) as? X509Certificate ?: return@mapNotNull null
                UserCert(alias, nameOf(c.subjectX500Principal.name), nameOf(c.issuerX500Principal.name), c.notAfter.time)
            }
    } catch (e: Exception) {
        emptyList()
    }

    /** Pega só o "CN=" (nome comum) do texto do certificado; se não houver, o texto todo. */
    private fun nameOf(dn: String): String =
        dn.split(",").map { it.trim() }.firstOrNull { it.startsWith("CN=") }?.removePrefix("CN=") ?: dn
}

/**
 * Lista de proteções básicas do aparelho. Cada item diz se está ok e o que fazer
 * se não estiver. Serve para a nota de segurança ficar fácil de entender.
 */
object DeviceChecks {

    /** Apps (fora do sistema) que têm permissão para instalar outros apps. */
    fun installers(context: Context, apps: List<AppEntry>): List<AppEntry> =
        apps.filter {
            !it.isSystem && it.packageName != context.packageName && it.requestsInstallPackages &&
                Perms.installAllowed(context, it.uid, it.packageName) == true
        }

    fun run(context: Context, apps: List<AppEntry>, certs: List<UserCert>): List<Check> {
        val out = mutableListOf<Check>()
        val cr = context.contentResolver

        val secure = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        out += Check(
            "lock", "Bloqueio de tela", secure,
            if (secure) "PIN, senha ou biometria ativos." else "Sem bloqueio: quem pegar o celular acessa tudo.",
            FixAction.SECURITY,
        )

        val age = SystemReader.patchAgeDays()
        val patchOk = age == null || age <= 90
        out += Check(
            "patch", "Atualização de segurança", patchOk,
            when {
                age == null -> "Não deu para ler a data do patch."
                patchOk -> "Patch de ${Build.VERSION.SECURITY_PATCH} (há $age dias)."
                else -> "Patch de ${Build.VERSION.SECURITY_PATCH}, há $age dias. Procure atualização."
            },
            FixAction.SYSTEM_UPDATE,
        )

        val adbOn = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1
        out += Check(
            "adb", "Depuração USB", !adbOn,
            if (adbOn) "Ligada: um computador pode controlar o celular." else "Desligada.",
            FixAction.DEVELOPER,
        )

        val devOn = Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        out += Check(
            "dev", "Opções do desenvolvedor", !devOn,
            if (devOn) "Ativas. Desligue se não estiver programando." else "Desativadas.",
            FixAction.DEVELOPER,
        )

        val inst = installers(context, apps)
        out += Check(
            "unknown", "Instalar apps desconhecidos", inst.isEmpty(),
            if (inst.isEmpty()) "Nenhum app pode instalar outros apps."
            else "${inst.size} app(s) podem instalar outros apps: ${inst.take(3).joinToString { it.label }}${if (inst.size > 3) "…" else ""}.",
            FixAction.INSTALL_SOURCES,
            inst.singleOrNull()?.packageName,
        )

        out += Check(
            "certs", "Certificados instalados", certs.isEmpty(),
            if (certs.isEmpty()) "Só os de fábrica. Ninguém intercepta sua conexão por aqui."
            else "${certs.size} instalado(s) por usuário: ${certs.take(2).joinToString { it.name }}.",
            FixAction.CERTS,
        )
        return out
    }
}
