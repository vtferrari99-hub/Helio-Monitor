package com.coffeelabs.monitor.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/**
 * Raio-X de um arquivo APK ANTES de instalar: quem é, quais acessos pede,
 * se é atualização de um app que você já tem e se a assinatura bate
 * (assinatura diferente = possível versão falsa).
 * 1.28.0: e por dentro ([DexXray]): o que o código compilado faz de verdade.
 */
object ApkScanner {

    enum class Verdict { SAFE, CAUTION, DANGER }

    data class Report(
        val file: File,
        val label: String,
        val pkg: String,
        val version: String,
        val versionCode: Long,
        val size: Long,
        val sha256: String,
        val installedVersion: String?,
        /** null = app novo; true = mesma assinatura do instalado; false = assinatura diferente. */
        val sameSigner: Boolean?,
        val isHelio: Boolean,
        val targetSdk: Int,
        val risks: List<String>,
        val verdict: Verdict,
        /** Raio-X por dentro (1.28.0): o que o código faz. null = não olhou (o próprio Hélio) ou não deu para ler. */
        val xray: DexXray.Result? = null,
    )

    /** Copia o APK para a pasta privada do Hélio (os botões instalam desta cópia). */
    fun copy(ctx: Context, uri: Uri): Result<File> = runCatching {
        val dir = File(ctx.cacheDir, "apk-check").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // só guarda o último
        val out = File(dir, "analisado.apk")
        val input = ctx.contentResolver.openInputStream(uri)
            ?: ctx.contentResolver.openFileDescriptor(uri, "r")?.let { java.io.FileInputStream(it.fileDescriptor) }
            ?: error("o app que enviou não deixou ler o arquivo")
        input.use { i -> out.outputStream().use { i.copyTo(it) } }
        if (out.length() == 0L) error("o arquivo chegou vazio")
        out
    }

    /** Por que não deu para ler como APK? (para o Hélio explicar) */
    fun whyNotApk(f: File): String = runCatching {
        val head = f.inputStream().use { s -> ByteArray(2).also { s.read(it) } }
        if (head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) return "o arquivo não é um APK (pode ser um download incompleto ou outro tipo de arquivo)"
        val names = java.util.zip.ZipFile(f).use { z -> z.entries().asSequence().map { it.name }.toList() }
        when {
            "AndroidManifest.xml" !in names && names.any { it.endsWith(".apk") } -> "é um pacote com vários APKs dentro (.apks/.xapk); o instalador do Android não abre esse formato direto"
            "AndroidManifest.xml" !in names -> "o arquivo é um .zip, não um APK"
            else -> "o Android não conseguiu ler o APK (pode estar corrompido ou ser para outro tipo de aparelho)"
        }
    }.getOrDefault("o arquivo parece corrompido (${f.length() / 1024} KB)")

    /** Lê as informações do APK; tenta com menos detalhes se o Android recusar. */
    @Suppress("DEPRECATION")
    private fun archive(pm: PackageManager, path: String): PackageInfo? {
        val full = PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES or
            PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS
        for (flags in listOf(full, PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS, PackageManager.GET_PERMISSIONS, 0)) {
            val pi = runCatching {
                if (android.os.Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
                else pm.getPackageArchiveInfo(path, flags)
            }.getOrNull()
            if (pi != null) return pi
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun archiveSigner(pm: PackageManager, path: String): PackageInfo? = runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        else pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES)
    }.getOrNull()

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun certOf(pi: PackageInfo?): String? {
        val info = pi?.signingInfo ?: return null
        val sig = (if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory)?.firstOrNull() ?: return null
        return MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    fun analyze(ctx: Context, f: File): Report? {
        val pm = ctx.packageManager
        val pi = archive(pm, f.path) ?: return null
        val ai = pi.applicationInfo ?: return null
        ai.sourceDir = f.path
        ai.publicSourceDir = f.path
        val label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(pi.packageName)
        val installed = runCatching { pm.getPackageInfo(pi.packageName, PackageManager.GET_SIGNING_CERTIFICATES) }.getOrNull()
        val newCert = certOf(pi) ?: certOf(archiveSigner(pm, f.path))
        val signerUnknown = newCert == null
        val oldCert = certOf(installed)
        // sem conseguir ler a assinatura do arquivo: não dá para afirmar que é falsa
        val same = if (installed == null || newCert == null) null else newCert == oldCert

        val req = pi.requestedPermissions?.toSet().orEmpty()
        val services = pi.services.orEmpty()
        val receivers = pi.receivers.orEmpty()
        val accessibility = services.any { it.permission == Manifest.permission.BIND_ACCESSIBILITY_SERVICE }
        val listener = services.any { it.permission == Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE }
        val vpn = services.any { it.permission == Manifest.permission.BIND_VPN_SERVICE }
        val admin = receivers.any { it.permission == Manifest.permission.BIND_DEVICE_ADMIN }
        val sms = req.any { it in setOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS) }
        val overlay = Manifest.permission.SYSTEM_ALERT_WINDOW in req
        val installer = Manifest.permission.REQUEST_INSTALL_PACKAGES in req
        val isHelio = pi.packageName == ctx.packageName

        val risks = buildList {
            if (same == false) add("🚨 Assinatura DIFERENTE do ${label} que você já tem: pode ser uma versão falsa")
            if (accessibility) add("Quer ser acessibilidade (pode ver e tocar na tela)")
            if (admin) add("Quer ser administrador do aparelho")
            if (listener) add("Quer ler suas notificações")
            if (sms) add("Lê ou manda SMS (códigos de banco chegam por SMS)")
            if (overlay) add("Pode desenhar por cima de outros apps")
            if (installer) add("Pode instalar outros apps")
            if (vpn) add("Pode criar VPN (passar sua internet por ele)")
            if (Manifest.permission.READ_CALL_LOG in req) add("Lê o histórico de ligações")
            if (Manifest.permission.READ_CONTACTS in req) add("Lê seus contatos")
            if (Manifest.permission.RECORD_AUDIO in req) add("Usa o microfone")
            if (Manifest.permission.CAMERA in req) add("Usa a câmera")
            if (Manifest.permission.ACCESS_BACKGROUND_LOCATION in req) add("Localização em segundo plano")
            if (ai.targetSdkVersion < 29) add("Feito para Android antigo (${ai.targetSdkVersion}): menos proteções")
            if (signerUnknown) add("Não consegui ler a assinatura do arquivo")
        }
        // combinação típica de golpe: acessibilidade + SMS ou sobreposição (app "de banco" falso)
        val combo = accessibility && (sms || overlay || admin)
        // por dentro: só lê o código (nada roda). O próprio Hélio não precisa (a assinatura já confere).
        val x = if (isHelio) null else runCatching { DexXray.scan(f, pi.packageName) }.getOrNull()
        val verdict = when {
            same == false || (combo && !isHelio) || x?.alarm == true -> Verdict.DANGER
            isHelio && same == true -> Verdict.SAFE
            accessibility || admin || listener || sms || installer || vpn || (x?.high ?: 0) > 0 -> Verdict.CAUTION
            else -> Verdict.SAFE
        }
        return Report(
            f, label, pi.packageName, pi.versionName ?: "?", pi.longVersionCode, f.length(), sha256(f),
            installed?.versionName, same, isHelio, ai.targetSdkVersion, risks, verdict, x,
        )
    }
}
