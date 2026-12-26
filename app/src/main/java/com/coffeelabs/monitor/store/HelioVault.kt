package com.coffeelabs.monitor.store

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Gavetas do Hélio: o cofre de arquivos (documentos, fotos e vídeos) dentro do Storage.
 *  - Cada arquivo fica cifrado ([VaultCrypto]) na pasta privada do app, com nome aleatório. O nome verdadeiro,
 *    a gaveta e a miniatura só existem no índice, que também é cifrado.
 *  - A chave mestra é sorteada no aparelho e fica guardada embrulhada por uma chave do chip de segurança.
 *  - Nada daqui vai para o GitHub. Não há rede neste arquivo: o backup no Drive (se você ligar) é o [VaultBackup],
 *    que sobe os arquivos exatamente como estão aqui (cifrados) e a chave mestra fechada com a senha do backup.
 *  - Vídeo e foto são lidos direto do arquivo cifrado: nunca existe uma cópia aberta no disco.
 * Limite conhecido: desinstalar o Hélio, limpar os dados dele ou restaurar o aparelho apaga o cofre.
 */
object HelioVault {
    private const val ALIAS = "helio_cofre"
    private const val THUMB_PX = 320
    /** Fotos maiores que isso não são abertas inteiras na memória (ficam sem miniatura e sem visualização). */
    private const val MAX_PHOTO = 80L * 1024 * 1024

    private fun dir(ctx: Context) = File(File(ctx.filesDir, "helio"), "cofre").apply { mkdirs() }
    private fun blobs(ctx: Context) = File(dir(ctx), "blobs").apply { mkdirs() }
    private fun thumbs(ctx: Context) = File(dir(ctx), "thumbs").apply { mkdirs() }
    private fun blob(ctx: Context, name: String): File { require(VaultIndex.validBlob(name)) { "nome inválido" }; return File(blobs(ctx), name) }
    private fun thumb(ctx: Context, name: String): File { require(VaultIndex.validBlob(name)) { "nome inválido" }; return File(thumbs(ctx), name) }

    @Volatile private var master: SecretKey? = null
    private var cache: VaultIndex? = null

    /** Tira a chave e o índice da memória (ao fechar as gavetas, sair do app ou travar). */
    @Synchronized fun lock() { master = null; cache = null }

    private fun chipKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    /** A chave mestra gravada (null = ainda não existe). Não guarda na memória. */
    private fun storedKey(ctx: Context): ByteArray? {
        val f = File(dir(ctx), "chave.bin")
        if (!f.exists()) return null
        val all = f.readBytes()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, chipKey(), GCMParameterSpec(128, all, 0, 12))
        return c.doFinal(all, 12, all.size - 12)
    }

    private fun writeKey(ctx: Context, raw: ByteArray) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, chipKey())
        val tmp = File(dir(ctx), "chave.tmp")
        tmp.writeBytes(c.iv + c.doFinal(raw))
        if (!tmp.renameTo(File(dir(ctx), "chave.bin"))) throw java.io.IOException("não consegui gravar a chave do cofre")
    }

    /** A chave mestra do cofre. Na primeira vez é sorteada e gravada embrulhada pela chave do chip. */
    @Synchronized internal fun key(ctx: Context): SecretKey {
        master?.let { return it }
        // 1.14.0: Hélio que não está inteiro (outra assinatura, depurador, gancho) não abre as Gavetas
        com.coffeelabs.monitor.guard.WalletShield.integrityProblem(ctx)?.let { throw SecurityException(it) }
        val raw = storedKey(ctx) ?: run {
            // sem chave gravada: só cria uma nova se o cofre estiver vazio (senão os arquivos antigos ficariam sem chave para sempre)
            if (blobs(ctx).listFiles().orEmpty().isNotEmpty()) throw VaultCrypto.Corrupt("a chave do cofre sumiu; os arquivos guardados não podem ser abertos")
            VaultCrypto.newKey().also { writeKey(ctx, it) }
        }
        return SecretKeySpec(raw, "AES").also { master = it }
    }

    /**
     * O índice (gavetas e arquivos). Se o arquivo do índice existir e não abrir, isto falha de propósito:
     * recomeçar vazio gravaria por cima e os nomes dos arquivos guardados se perderiam.
     */
    @Synchronized fun index(ctx: Context): VaultIndex {
        cache?.let { return it }
        val f = File(dir(ctx), "indice.bin")
        val v = if (!f.exists()) VaultIndex() else VaultIndex.fromJson(String(VaultCrypto.openSmall(f.readBytes(), key(ctx), "indice"), Charsets.UTF_8))
        return v.also { cache = it }
    }

    @Synchronized private fun save(ctx: Context, v: VaultIndex) {
        val f = File(dir(ctx), "indice.bin")
        val tmp = File(dir(ctx), "indice.tmp")
        tmp.writeBytes(VaultCrypto.sealSmall(v.toJson().toByteArray(Charsets.UTF_8), key(ctx), "indice"))
        // guarda a versão anterior antes de trocar: se a troca falhar no meio, ainda há um índice inteiro
        if (f.exists()) runCatching { f.copyTo(File(dir(ctx), "indice.ant"), overwrite = true) }
        if (!tmp.renameTo(f)) { f.writeBytes(tmp.readBytes()); tmp.delete() }
        cache = v
    }

    /** Muda o índice e grava. null na mudança = não mudou nada. */
    @Synchronized fun edit(ctx: Context, change: (VaultIndex) -> VaultIndex?): Boolean {
        val old = index(ctx)
        val next = change(old) ?: return false
        if (next != old) save(ctx, next)
        return true
    }

    // ---------- para o backup no Drive (VaultBackup) ----------

    /** Foto do cofre para o backup: o índice como está no disco (cifrado), lido e a chave mestra. null = cofre vazio. */
    class Snapshot(val indexBytes: ByteArray, val index: VaultIndex, val master: ByteArray)

    /** Lê sem deixar a chave na memória (o backup roda em segundo plano, com as gavetas fechadas). */
    @Synchronized fun snapshot(ctx: Context): Snapshot? {
        val f = File(dir(ctx), "indice.bin")
        if (!f.exists()) return null
        val raw = storedKey(ctx) ?: return null
        val bytes = f.readBytes()
        val v = VaultIndex.fromJson(String(VaultCrypto.openSmall(bytes, SecretKeySpec(raw, "AES"), "indice"), Charsets.UTF_8))
        return Snapshot(bytes, v, raw)
    }

    /** O arquivo cifrado de um item (como está no disco). */
    fun blobFile(ctx: Context, name: String): File = blob(ctx, name)
    fun thumbFile(ctx: Context, name: String): File = thumb(ctx, name)

    /** Nenhum arquivo guardado (dá para trazer um backup sem misturar chaves). */
    @Synchronized fun isEmpty(ctx: Context): Boolean = blobs(ctx).listFiles().orEmpty().none { VaultIndex.validBlob(it.name) }

    /** A chave do backup é a mesma deste cofre? (restauração que parou no meio: dá para completar) */
    @Synchronized fun sameKey(ctx: Context, raw: ByteArray): Boolean = runCatching { storedKey(ctx)?.contentEquals(raw) == true }.getOrDefault(false)

    /** Quantos arquivos do índice não estão no disco (restauração pela metade). */
    fun missing(ctx: Context, v: VaultIndex): Int = v.items.count { !blob(ctx, it.blob).exists() }

    /**
     * Instala a chave e o índice de um backup num cofre vazio. Os arquivos chegam depois, um a um.
     * Recusa se já houver arquivos aqui (não mistura dois cofres).
     */
    @Synchronized fun install(ctx: Context, raw: ByteArray, indexBytes: ByteArray) {
        if (!isEmpty(ctx)) error("as gavetas deste celular já têm arquivos; só trago o backup para gavetas vazias")
        // confere antes de gravar: o índice tem que abrir com essa chave
        VaultIndex.fromJson(String(VaultCrypto.openSmall(indexBytes, SecretKeySpec(raw, "AES"), "indice"), Charsets.UTF_8))
        blobs(ctx).listFiles().orEmpty().forEach { it.delete() } // sobras .tmp
        thumbs(ctx).listFiles().orEmpty().forEach { it.delete() }
        writeKey(ctx, raw)
        File(dir(ctx), "indice.ant").delete()
        val tmp = File(dir(ctx), "indice.tmp")
        tmp.writeBytes(indexBytes)
        if (!tmp.renameTo(File(dir(ctx), "indice.bin"))) throw java.io.IOException("não consegui gravar o índice")
        master = null
        cache = null
    }

    fun freeBytes(ctx: Context): Long = runCatching { dir(ctx).usableSpace }.getOrDefault(0L)

    private data class Meta(val name: String, val size: Long, val mime: String)

    private fun meta(ctx: Context, uri: Uri): Meta {
        var name = uri.lastPathSegment.orEmpty()
        var size = -1L
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 && !c.isNull(it) }?.let { name = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
                }
            }
        }
        if (size < 0) {
            // a origem não informou o tamanho: conta lendo uma vez
            size = ctx.contentResolver.openInputStream(uri)?.use { input -> val b = ByteArray(256 * 1024); var t = 0L; while (true) { val n = input.read(b); if (n < 0) break; t += n }; t }
                ?: throw java.io.IOException("não consegui ler o arquivo")
        }
        return Meta(name, size, ctx.contentResolver.getType(uri).orEmpty())
    }

    /**
     * Guarda um arquivo: cifra, confere a cópia (lê de volta e compara o SHA-256 com o original) e só então põe no índice.
     * O original NÃO é apagado. [drawer] nulo = a gaveta do tipo do arquivo. O erro vem com um motivo que dá para mostrar.
     */
    fun keep(ctx: Context, uri: Uri, drawer: Long?, onBytes: (Long, Long) -> Unit = { _, _ -> }): Result<VaultItem> = runCatching {
        val m = meta(ctx, uri)
        store(ctx, m, drawer, onBytes) { ctx.contentResolver.openInputStream(uri) ?: error("o app de origem não deixou ler o arquivo") }
    }

    /**
     * Guarda bytes que nasceram dentro do Hélio (foto dos óculos): nunca passam por arquivo aberto, Galeria ou Meus Arquivos.
     * Mesma conferência do [keep]: só entra no índice se a cópia cifrada bater com o original.
     */
    fun keepBytes(ctx: Context, bytes: ByteArray, name: String, mime: String, drawer: Long? = null): Result<VaultItem> = runCatching {
        store(ctx, Meta(name, bytes.size.toLong(), mime), drawer, { _, _ -> }) { java.io.ByteArrayInputStream(bytes) }
    }

    /**
     * 1.68.0: guarda uma senha na gaveta Senhas. Vira um arquivo cifrado como os outros (e entra no backup cifrado do
     * Drive, se ligado); o nome que você deu fica só no índice cifrado. A senha nunca vai para a conversa.
     */
    fun keepSecret(ctx: Context, name: String, secret: String): Result<VaultItem> {
        if (!PasswordLogic.valid(secret)) return Result.failure(IllegalArgumentException("senha vazia, com quebra de linha ou longa demais"))
        val n = VaultIndex.cleanName(name, VaultIndex.MAX_NAME)
        if (n.isEmpty()) return Result.failure(IllegalArgumentException("dê um nome para a senha"))
        return keepBytes(ctx, PasswordLogic.encode(secret), n, PasswordLogic.MIME, VaultIndex.SENHAS)
    }

    /** A senha guardada, lida só na hora (a tela pede a digital antes). null = não é senha ou não abriu. */
    fun secretOf(ctx: Context, item: VaultItem): String? = runCatching {
        if (!PasswordLogic.isSecret(item) || item.size > 4096) null else PasswordLogic.decode(plain(ctx, item.blob, key(ctx)))
    }.getOrNull()

    private fun store(ctx: Context, m: Meta, drawer: Long?, onBytes: (Long, Long) -> Unit, open: () -> java.io.InputStream): VaultItem {
        if (m.size > VaultIndex.MAX_FILE) error("o arquivo tem ${VaultIndex.size(m.size)}; o limite do cofre é ${VaultIndex.size(VaultIndex.MAX_FILE)}")
        val need = VaultCrypto.sealedSize(m.size) + 64L * 1024 * 1024
        if (freeBytes(ctx) < need) error("falta espaço no celular (preciso de ${VaultIndex.size(need)} livres)")
        val k = key(ctx)
        index(ctx) // se o índice não abre, para aqui (antes de gravar qualquer coisa)
        val name = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val tmp = File(blobs(ctx), "$name.tmp")
        val out = blob(ctx, name)
        var registered = false
        return try {
            val sha = open().use { input ->
                tmp.outputStream().use { o -> VaultCrypto.seal(input, m.size, o, k) { done -> onBytes(done, m.size) }.also { o.fd.sync() } }
            }
            // confere a cópia guardada antes de dizer que deu certo
            val back = VaultCrypto.Reader(tmp, k).use { it.sha256() }
            if (back != sha) error("a cópia guardada não bateu com o original; nada foi guardado")
            if (!tmp.renameTo(out)) error("não consegui gravar o arquivo no cofre")
            val kind = VaultIndex.kindOf(m.mime, m.name)
            val hasThumb = runCatching { makeThumb(ctx, name, kind, m.size, k) }.getOrDefault(false)
            var item: VaultItem? = null
            edit(ctx) { v -> v.added(drawer ?: v.defaultFor(kind), m.name, m.mime, m.size, System.currentTimeMillis(), name, sha, hasThumb).also { item = it.second }.first }
            (item ?: error("não consegui registrar o arquivo")).also { registered = true }
        } catch (e: Exception) {
            // nada pela metade: o que não entrou no índice sai do disco
            tmp.delete()
            if (!registered) { out.delete(); runCatching { thumb(ctx, name).delete() } }
            throw e
        }
    }

    private fun scaled(src: Bitmap, max: Int): Bitmap {
        val big = maxOf(src.width, src.height)
        if (big <= max) return src
        val f = max.toFloat() / big
        return Bitmap.createScaledBitmap(src, (src.width * f).toInt().coerceAtLeast(1), (src.height * f).toInt().coerceAtLeast(1), true)
    }

    private fun plain(ctx: Context, name: String, k: SecretKey): ByteArray =
        VaultCrypto.Reader(blob(ctx, name), k).use { r -> ByteArrayOutputStream(r.size.toInt()).also { r.copyTo(it) }.toByteArray() }

    /** Foto decifrada na memória, já na orientação certa e reduzida para caber em [maxPx]. */
    private fun decodePhoto(bytes: ByteArray, maxPx: Int): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val big = maxOf(info.size.width, info.size.height)
            var sample = 1
            while (big / (sample * 2) >= maxPx) sample *= 2
            d.setTargetSampleSize(sample)
        }
    }.getOrNull()?.let { scaled(it, maxPx) }

    private fun makeThumb(ctx: Context, name: String, kind: VaultKind, size: Long, k: SecretKey): Boolean {
        val bmp: Bitmap = when (kind) {
            VaultKind.PHOTO -> if (size > MAX_PHOTO) return false else decodePhoto(plain(ctx, name, k), THUMB_PX) ?: return false
            VaultKind.VIDEO -> {
                val src = Source(VaultCrypto.Reader(blob(ctx, name), k))
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(src)
                    (mmr.getScaledFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, THUMB_PX, THUMB_PX) ?: mmr.frameAtTime)?.let { scaled(it, THUMB_PX) } ?: return false
                } finally {
                    runCatching { mmr.release() }
                    src.close()
                }
            }
            else -> return false
        }
        val jpg = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        thumb(ctx, name).writeBytes(VaultCrypto.sealSmall(jpg, k, "mini:$name"))
        return true
    }

    /** Miniatura de um arquivo (null = não tem). */
    fun thumbOf(ctx: Context, item: VaultItem): Bitmap? = runCatching {
        if (!item.hasThumb) return null
        val jpg = VaultCrypto.openSmall(thumb(ctx, item.blob).readBytes(), key(ctx), "mini:${item.blob}")
        BitmapFactory.decodeByteArray(jpg, 0, jpg.size)
    }.getOrNull()

    /** Foto para ver na tela (null = não deu para abrir como imagem). */
    fun photoOf(ctx: Context, item: VaultItem, maxPx: Int = 2048): Bitmap? = runCatching {
        if (item.size > MAX_PHOTO) return null
        decodePhoto(plain(ctx, item.blob, key(ctx)), maxPx)
    }.getOrNull()

    /**
     * 1.107.0: foto para a tela cheia: a resolução inteira do arquivo, até [VaultIndex.FULL_PX] no lado maior, já na
     * orientação certa. null = não deu (a tela cai na versão menor de [photoOf]). O arquivo guardado não muda.
     */
    fun photoFull(ctx: Context, item: VaultItem): Bitmap? = runCatching {
        if (item.size > MAX_PHOTO) return null
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(plain(ctx, item.blob, key(ctx))))) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = VaultIndex.fit(info.size.width, info.size.height, VaultIndex.FULL_PX)
            if (w != info.size.width || h != info.size.height) d.setTargetSize(w, h)
        }
    }.getOrNull()

    /** Fonte do vídeo para o tocador: lê direto do arquivo cifrado, pedaço a pedaço. Feche depois de usar. */
    fun videoOf(ctx: Context, item: VaultItem): MediaDataSource = Source(VaultCrypto.Reader(blob(ctx, item.blob), key(ctx)))

    private class Source(private val reader: VaultCrypto.Reader) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int = reader.readAt(position, buffer, offset, size)
        override fun getSize(): Long = reader.size
        override fun close() = reader.close()
    }

    /** Tira uma cópia aberta do arquivo para onde você escolheu (e confere que saiu idêntica ao original). */
    fun export(ctx: Context, item: VaultItem, to: Uri, onBytes: (Long, Long) -> Unit = { _, _ -> }): Result<Unit> = runCatching {
        val sha = (ctx.contentResolver.openOutputStream(to, "w") ?: error("não consegui gravar no lugar escolhido")).use { out ->
            VaultCrypto.Reader(blob(ctx, item.blob), key(ctx)).use { r -> r.copyTo(out) { onBytes(it, item.size) } }
        }
        if (item.sha256.isNotEmpty() && sha != item.sha256) error("o arquivo guardado está danificado (a conferência não bateu)")
    }

    /** Confere um arquivo guardado, do começo ao fim. true = está inteiro e igual ao original. */
    fun verify(ctx: Context, item: VaultItem): Boolean = runCatching { VaultCrypto.Reader(blob(ctx, item.blob), key(ctx)).use { it.sha256() } == item.sha256 }.getOrDefault(false)

    /** Apaga um arquivo do cofre (primeiro do índice, depois do disco). */
    fun delete(ctx: Context, id: Long): Boolean = runCatching {
        val item = index(ctx).item(id) ?: return false
        edit(ctx) { it.removed(id) }
        blob(ctx, item.blob).delete()
        thumb(ctx, item.blob).delete()
        true
    }.getOrDefault(false)
}
