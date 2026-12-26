package com.coffeelabs.monitor.brain

import android.content.Context
import android.os.Environment
import android.os.SystemClock
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.web.NetGate
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Cérebro do Hélio, camada 1 (0.69.0): o EmbeddingGemma 2 Text 270M (Apache 2.0, ~165 MB), que transforma cada frase
 * num vetor de sentido. Roda SÓ no celular, pelo LiteRT-LM, na CPU. Nada do que você escreve sai do aparelho.
 *
 * - O modelo não vem no APK: entra uma vez, por um destes caminhos:
 *   1. "instalar cérebro do Hélio": liga o conector "Cérebro do Hélio" só para esse download (Hugging Face) e desliga no fim;
 *   2. você deixa o arquivo embeddinggemma-2-text-270m.litertlm na pasta Download (o Hélio acha sozinho, sem internet).
 * - Nos dois casos o arquivo só é aceito se o SHA-256 bater com o fixado aqui. Diferente: recusa e apaga.
 *   Antes de carregar, o Hélio confere a digital de novo (uma vez por abertura do app).
 * - Os vetores das suas frases ficam num cache cifrado com chave do Keystore (não abre fora deste celular).
 * - O motor carrega na primeira pergunta que as regras não entendem e solta depois de 5 min parado.
 */
object SenseBrain {
    const val FILE = "embeddinggemma-2-text-270m.litertlm"
    /** Revisão fixada do repositório oficial (o arquivo não muda por baixo do Hélio). */
    const val REVISION = "9be6e8b90982095dc05c2bd162e4b954ee4dbac7"
    const val URL = "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/$REVISION/$FILE"
    const val SHA256 = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb"
    const val SIZE = 164_626_432L

    private const val IDLE_MS = 5 * 60_000L
    /** Quantos exemplos novos ele aprende durante uma pergunta (o resto entra em segundo plano). */
    private const val INLINE_LEARN = 24

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_cerebro", Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.filesDir, "cerebro").apply { mkdirs() }
    fun model(ctx: Context) = File(dir(ctx), FILE)
    private fun cacheFile(ctx: Context) = File(dir(ctx), "vetores.bin")

    fun installed(ctx: Context): Boolean = prefs(ctx).getBoolean("ok", false) && model(ctx).length() == SIZE
    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean("on", true)
    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        if (!on) release()
    }

    /** Arquivo deixado na pasta Download (caminho sem internet). */
    fun inDownloads(): File? = runCatching {
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FILE).takeIf { it.isFile }
    }.getOrNull()

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) { val n = input.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // ---------- instalar ----------

    @Volatile var installing = false
        private set
    /** Progresso do download (0 a 100; -1 = parado). */
    @Volatile var progress = -1
        private set

    /** Copia (ou move) o arquivo para a pasta do Hélio, se a digital bater. null = deu certo; senão, o motivo. */
    fun installFrom(ctx: Context, src: File, move: Boolean): String? {
        if (src.length() != SIZE) return "o arquivo não tem o tamanho do modelo oficial, então não usei"
        // 0.91.0: primeiro o arquivo entra na pasta privada do Hélio e só então é conferido (a cópia conferida é a que fica).
        // Antes a conferência era na pasta Download e a cópia vinha depois: dava para trocar o arquivo no meio.
        val tmp = File(dir(ctx), "$FILE.tmp")
        tmp.delete()
        val ok = if (move && src.renameTo(tmp)) true else runCatching { src.copyTo(tmp, overwrite = true); true }.getOrDefault(false)
        if (!ok) { tmp.delete(); return "não consegui guardar o modelo" }
        if (tmp.length() != SIZE) { tmp.delete(); return "o arquivo não tem o tamanho do modelo oficial, então não usei" }
        val got = runCatching { sha256(tmp) }.getOrElse { tmp.delete(); return "não consegui ler o arquivo" }
        if (got != SHA256) { tmp.delete(); return "o arquivo não é o modelo oficial (a digital SHA-256 não bate), então não usei" }
        release()
        val dest = model(ctx)
        dest.delete()
        if (!tmp.renameTo(dest)) { tmp.delete(); return "não consegui guardar o modelo" }
        prefs(ctx).edit().putBoolean("ok", true).putBoolean("on", true).apply()
        checked = false
        return null
    }

    /**
     * Baixa pelo conector "Cérebro do Hélio" (liga só para isto e desliga no fim) e instala.
     * Bloqueante (uns minutos): chame fora da thread principal. null = deu certo; senão, o motivo.
     */
    fun download(ctx: Context): String? {
        if (installing) return "a instalação já está em andamento"
        installing = true
        progress = 0
        val tmp = File(ctx.cacheDir, "$FILE.part")
        val was = NetGate.enabled(NetGate.Conn.CEREBRO)
        NetGate.setEnabled(NetGate.Conn.CEREBRO, true)
        return try {
            var u = URL
            var done = false
            repeat(5) {
                if (done) return@repeat
                val conn = NetGate.open(NetGate.Conn.CEREBRO, u, connectMs = 15_000, readMs = 60_000)
                try {
                    val code = conn.responseCode
                    if (code in 300..399) {
                        // cada redirecionamento passa de novo pelo portão (só os sites do Hugging Face)
                        u = java.net.URL(java.net.URL(u), conn.getHeaderField("Location") ?: error("redirecionamento vazio")).toString()
                    } else {
                        if (code != 200) error("o site respondeu $code")
                        tmp.outputStream().use { NetGate.copy(NetGate.Conn.CEREBRO, conn, it) { n -> progress = (n * 100 / SIZE).toInt().coerceAtMost(100) } }
                        done = true
                    }
                } finally { conn.disconnect() }
            }
            if (!done) error("redirecionamentos demais")
            installFrom(ctx, tmp, move = true)
        } catch (e: Exception) {
            e.message ?: "o download falhou"
        } finally {
            tmp.delete()
            NetGate.setEnabled(NetGate.Conn.CEREBRO, was)
            installing = false
            progress = -1
        }
    }

    /** Trava de pânico: solta o motor e tira da memória os vetores das suas frases (o arquivo cifrado fica). */
    fun lockDown() {
        release()
        synchronized(this) { cache.clear(); cacheLoaded = false; dirty = false }
    }

    fun remove(ctx: Context) {
        release()
        synchronized(this) { cache.clear(); cacheLoaded = false }
        prefs(ctx).edit().remove("ok").apply()
        dir(ctx).deleteRecursively()
        checked = false
    }

    // ---------- motor ----------

    @Volatile private var engine: EmbeddingEngine? = null
    @Volatile private var checked = false
    @Volatile var lastMs: Long = -1L
        private set
    @Volatile var lastError: String? = null
        private set
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "helio-cerebro").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private var idle: ScheduledFuture<*>? = null

    val loaded: Boolean get() = engine != null

    @Synchronized
    private fun engine(ctx: Context): EmbeddingEngine? {
        engine?.let { return it }
        if (!installed(ctx) || !enabled(ctx)) return null
        // confere a digital do modelo uma vez por abertura do app (alguém trocou o arquivo? não carrega)
        if (!checked) {
            val got = runCatching { sha256(model(ctx)) }.getOrNull()
            if (got != SHA256) {
                lastError = "o arquivo do cérebro mudou depois da instalação; diga \"remover cérebro do Hélio\" e instale de novo"
                return null
            }
            checked = true
        }
        return runCatching {
            EmbeddingEngine(EmbeddingEngineConfig(modelPath = model(ctx).absolutePath, backend = Backend.CPU(), cacheDir = ctx.cacheDir.absolutePath))
                .also { it.initialize() }
        }.onFailure { lastError = "o motor não abriu neste celular (${it.javaClass.simpleName})" }
            .onSuccess { lastError = null }
            .getOrNull()
            ?.also { engine = it }
    }

    @Synchronized
    private fun touch() {
        idle?.cancel(false)
        idle = timer.schedule({ release() }, IDLE_MS, TimeUnit.MILLISECONDS)
    }

    /** Solta o motor (memória de volta para o celular). Os vetores já calculados continuam no cache. */
    @Synchronized
    fun release() {
        idle?.cancel(false)
        idle = null
        engine?.let { runCatching { it.close() } }
        engine = null
    }

    private fun embed(e: EmbeddingEngine, prefixed: String): FloatArray? = runCatching {
        SenseLogic.fit(e.computeEmbedding(listOf(InputData.Text(prefixed)), EmbeddingOptions(normalize = true)).embedding)
    }.getOrNull()

    // ---------- cache de vetores (cifrado) ----------

    private val cache = LinkedHashMap<String, FloatArray>()
    @Volatile private var cacheLoaded = false
    @Volatile private var dirty = false
    private val sealer by lazy { KeystoreSealer("helio_cerebro") }
    private val aad = "helio-cerebro-v1:$SHA256".toByteArray()

    @Synchronized
    private fun loadCache(ctx: Context) {
        if (cacheLoaded) return
        cacheLoaded = true
        val f = cacheFile(ctx)
        if (!f.isFile) return
        runCatching { cache.putAll(SenseLogic.unpack(sealer.open(f.readBytes(), aad))) }
            .onFailure { f.delete() } // chave nova (reinstalou o app) ou arquivo estragado: recomeça
    }

    @Synchronized
    private fun saveCache(ctx: Context, keep: Set<String>) {
        if (!dirty) return
        // só ficam os vetores de frases que ainda existem (correção desfeita, pesquisa esquecida: o vetor some junto)
        cache.keys.retainAll(keep)
        runCatching {
            val tmp = File(dir(ctx), "vetores.tmp")
            tmp.writeBytes(sealer.seal(SenseLogic.pack(cache), aad))
            tmp.renameTo(cacheFile(ctx))
        }
        dirty = false
    }

    /** Quantos exemplos já têm vetor (para o "cérebro do Hélio" mostrar). */
    fun learned(ctx: Context): Int = synchronized(this) { loadCache(ctx); cache.size }

    // ---------- perguntas ----------

    /**
     * Os pedidos mais parecidos com [question]. null = o cérebro não está pronto (não instalado, desligado ou o motor
     * não abriu): aí o Hélio segue como antes. Aprende na hora os exemplos novos (até [INLINE_LEARN] por pergunta).
     */
    fun guess(ctx: Context, question: String, examples: List<SenseExample>): List<SenseGuess>? {
        val e = engine(ctx) ?: return null
        val t0 = SystemClock.elapsedRealtime()
        loadCache(ctx)
        val q = embed(e, SenseLogic.key(SenseLogic.CLASSIFY, question)) ?: return null
        var learnedNow = 0
        val vectors = ArrayList<Pair<SenseExample, FloatArray>>(examples.size)
        var missing = false
        for (ex in examples) {
            val k = SenseLogic.key(SenseLogic.CLASSIFY, ex.text)
            val v = synchronized(this) { cache[k] } ?: if (learnedNow < INLINE_LEARN) {
                learnedNow++
                embed(e, k)?.also { synchronized(this) { cache[k] = it; dirty = true } }
            } else { missing = true; null }
            if (v != null) vectors += ex to v
        }
        lastMs = SystemClock.elapsedRealtime() - t0
        touch()
        if (missing) warm(ctx, examples, emptyList()) else if (dirty) timer.execute { saveCache(ctx, keys(examples, null)) }
        return SenseLogic.rank(q, vectors)
    }

    /** A pesquisa guardada mais parecida com [question]: (tema, quanto parece). null = cérebro fora ou biblioteca vazia. */
    fun study(ctx: Context, question: String, docs: List<Pair<String, String>>): Pair<String, Float>? {
        if (docs.isEmpty()) return null
        val e = engine(ctx) ?: return null
        loadCache(ctx)
        val q = embed(e, SenseLogic.key(SenseLogic.QUERY, question)) ?: return null
        var best: Pair<String, Float>? = null
        var learnedNow = 0
        for ((topic, text) in docs) {
            val k = SenseLogic.key(SenseLogic.DOC, text)
            val v = synchronized(this) { cache[k] } ?: if (learnedNow < INLINE_LEARN) {
                learnedNow++
                embed(e, k)?.also { synchronized(this) { cache[k] = it; dirty = true } }
            } else null
            if (v != null) { val s = SenseLogic.cosine(q, v); if (best == null || s > best.second) best = topic to s }
        }
        touch()
        return best
    }

    /** Trechos aprendidos na hora por pergunta (o resto aprende em segundo plano, para a resposta não demorar). */
    private const val INLINE_PASSAGES = 8

    /**
     * Cérebro em trechos (1.26.0): os [k] trechos mais parecidos com [question], com o cosseno. null = cérebro fora.
     * Os trechos sem vetor aprendem aos poucos: até [INLINE_PASSAGES] na hora, o resto em segundo plano.
     */
    fun passages(ctx: Context, question: String, docs: List<String>, k: Int = Trechos.K): List<Pair<String, Double>>? {
        if (docs.isEmpty()) return emptyList()
        val e = engine(ctx) ?: return null
        loadCache(ctx)
        val q = embed(e, SenseLogic.key(SenseLogic.QUERY, question)) ?: return null
        val index = IndiceVetorial()
        var learnedNow = 0
        var missing = false
        for (d in docs) {
            val key = SenseLogic.key(SenseLogic.DOC, d)
            val v = synchronized(this) { cache[key] } ?: if (learnedNow < INLINE_PASSAGES) {
                learnedNow++
                embed(e, key)?.also { synchronized(this) { cache[key] = it; dirty = true } }
            } else { missing = true; null }
            if (v != null) index.adicionar(Trecho(d, v))
        }
        touch()
        if (missing) warmPassages(ctx, docs) else if (dirty) timer.execute { saveCache(ctx, synchronized(this) { cache.keys.toSet() }) }
        return index.melhores(q, k)
    }

    /** Aprende em segundo plano os trechos que faltam, sem apagar nenhum outro vetor. */
    private fun warmPassages(ctx: Context, docs: List<String>) {
        if (warming) return
        warming = true
        timer.execute {
            try {
                val e = engine(ctx) ?: return@execute
                for (d in docs) {
                    val key = SenseLogic.key(SenseLogic.DOC, d)
                    if (synchronized(this) { cache.containsKey(key) }) continue
                    if (engine == null) break
                    embed(e, key)?.let { v -> synchronized(this) { cache[key] = v; dirty = true } }
                }
                saveCache(ctx, synchronized(this) { cache.keys.toSet() })
                touch()
            } finally { warming = false }
        }
    }

    private fun keys(examples: List<SenseExample>, docs: List<Pair<String, String>>?): Set<String> {
        val k = examples.mapTo(HashSet()) { SenseLogic.key(SenseLogic.CLASSIFY, it.text) }
        // sem a lista das pesquisas, mantém os vetores delas como estão
        if (docs == null) synchronized(this) { cache.keys.filterTo(k) { it.startsWith(SenseLogic.DOC) } }
        else docs.mapTo(k) { SenseLogic.key(SenseLogic.DOC, it.second) }
        return k
    }

    @Volatile private var warming = false

    /** Aprende em segundo plano os vetores que faltam (depois de instalar, ou quando entram frases novas). */
    fun warm(ctx: Context, examples: List<SenseExample>, docs: List<Pair<String, String>>) {
        if (warming || !installed(ctx) || !enabled(ctx)) return
        warming = true
        timer.execute {
            try {
                val e = engine(ctx) ?: return@execute
                loadCache(ctx)
                val texts = examples.map { SenseLogic.key(SenseLogic.CLASSIFY, it.text) } + docs.map { SenseLogic.key(SenseLogic.DOC, it.second) }
                for (k in texts) {
                    if (synchronized(this) { cache.containsKey(k) }) continue
                    if (engine == null) break // soltaram o motor no meio (falta de memória): para aqui
                    embed(e, k)?.let { v -> synchronized(this) { cache[k] = v; dirty = true } }
                }
                saveCache(ctx, keys(examples, docs.takeIf { it.isNotEmpty() }))
                touch()
            } finally { warming = false }
        }
    }
}
