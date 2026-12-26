package com.coffeelabs.monitor.github

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Memória da view do GitHub no celular (arquivo criptografado) e a cópia que você escolhe guardar
 * fora dele (ex.: uma pasta do Drive, pelo seletor de arquivos do Android).
 * O Hélio não fala com o Google: ele só grava o arquivo; quem sincroniza é o app do Drive.
 * A cópia é texto legível (só números, dias e nomes de repositório e arquivo), para dar para recuperar em outro aparelho.
 */
object GhHistoryStore {
    private const val ALIAS = "helio_ghhist"
    private const val MAX_COPY = 2_000_000
    private fun file(ctx: Context) = File(File(ctx.filesDir, "helio").apply { mkdirs() }, "github-historico.bin")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("gh_history", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    @Synchronized fun load(ctx: Context): GhHistory {
        val f = file(ctx)
        if (!f.exists()) return GhHistory()
        return runCatching {
            val all = f.readBytes()
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
            GhHistory.fromJson(String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8))
        }.getOrElse {
            runCatching { f.copyTo(File(f.parentFile, "github-historico.ruim"), overwrite = true) }
            GhHistory()
        }
    }

    @Synchronized private fun save(ctx: Context, h: GhHistory): Boolean = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val data = c.iv + c.doFinal(h.toJson().toByteArray(Charsets.UTF_8))
        val f = file(ctx)
        val tmp = File(f.parentFile, "github-historico.tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(f)) { f.writeBytes(data); tmp.delete() }
        true
    }.getOrDefault(false)

    // ---------- cópia fora do celular ----------
    private fun copyUri(ctx: Context): Uri? = prefs(ctx).getString("copy", null)?.let { runCatching { Uri.parse(it) }.getOrNull() }
    fun copyOn(ctx: Context) = copyUri(ctx) != null
    private fun note(ctx: Context, text: String) = prefs(ctx).edit().putString("note", text).apply()
    fun copyNote(ctx: Context): String? = prefs(ctx).getString("note", null)

    private fun stamp() = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date())

    /** Grava a cópia no arquivo que você escolheu. Falhou (pasta apagada, sem permissão)? Fica anotado para a tela mostrar. */
    private fun writeCopy(ctx: Context, h: GhHistory): Boolean {
        val uri = copyUri(ctx) ?: return false
        return runCatching {
            (ctx.contentResolver.openOutputStream(uri, "wt") ?: error("não abriu")).use { it.write(h.toJson().toByteArray(Charsets.UTF_8)) }
            note(ctx, "Cópia atualizada em ${stamp()}.")
            true
        }.getOrElse {
            note(ctx, "Não consegui gravar a cópia em ${stamp()} (o arquivo foi apagado ou movido?). Escolha o lugar de novo.")
            false
        }
    }

    /** Você escolheu onde guardar a cópia: o Hélio pede ao Android para continuar podendo gravar só nesse arquivo. */
    @Synchronized fun setCopy(ctx: Context, uri: Uri): Boolean {
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        prefs(ctx).edit().putString("copy", uri.toString()).apply()
        return writeCopy(ctx, load(ctx))
    }

    @Synchronized fun stopCopy(ctx: Context) {
        copyUri(ctx)?.let { u -> runCatching { ctx.contentResolver.releasePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
        prefs(ctx).edit().remove("copy").putString("note", "Cópia desligada. O arquivo que já estava lá continua onde você guardou.").apply()
    }

    /**
     * Junta uma cópia antiga (ex.: do Drive, em outro celular) ao histórico daqui. O arquivo é só lido como dados:
     * no máximo 2 MB, precisa ser um histórico do Hélio e tudo é cortado nos limites. Devolve o erro, ou null se deu certo.
     */
    @Synchronized fun restore(ctx: Context, uri: Uri): String? = runCatching {
        val bytes = (ctx.contentResolver.openInputStream(uri) ?: error("não abriu")).use { s ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16_384)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_COPY) error("arquivo grande demais para ser um histórico do Hélio")
            }
            out.toByteArray()
        }
        val merged = load(ctx).mergeWith(GhHistory.fromJson(String(bytes, Charsets.UTF_8)))
        if (!save(ctx, merged)) error("não consegui guardar no celular")
        writeCopy(ctx, merged)
        null
    }.getOrElse { it.message ?: "arquivo inválido" }

    /**
     * Leitura nova do GitHub: soma ao histórico, grava no celular e atualiza a cópia.
     * Devolve a leitura com os arquivos da release e o resumo do que está guardado.
     */
    @Synchronized fun update(ctx: Context, d: GhPanelData, assets: List<GhAssetCount>): GhPanelData {
        val now = System.currentTimeMillis()
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        var h = load(ctx).mergeReading(
            d.fullName,
            d.days.map { Triple(it.day, it.views, it.people) },
            d.cloneCounts.ifEmpty { d.cloneDays.map { it.day to it.clones } },
            d.cloneDays.associate { it.day to it.builds },
            now,
        )
        val (next, deltas) = h.mergeFiles(d.fullName, assets, today, now)
        h = next
        save(ctx, h)
        writeCopy(ctx, h)
        return d.copy(files = h.rows(d.fullName, deltas, today), keep = keep(ctx, h, d.fullName))
    }

    /** Sem internet: mostra o que já estava guardado. */
    fun decorate(ctx: Context, d: GhPanelData): GhPanelData {
        val h = load(ctx)
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        return d.copy(files = h.rows(d.fullName, emptyList(), today), keep = keep(ctx, h, d.fullName))
    }

    private fun keep(ctx: Context, h: GhHistory, name: String): GhKeep {
        val r = h.repo(name)
        return GhKeep(r.firstDay, r.days.size, r.totalClones, r.totalViews, copyOn(ctx), copyNote(ctx))
    }
}
