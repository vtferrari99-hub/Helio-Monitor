package com.coffeelabs.monitor.brain

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import com.coffeelabs.monitor.web.NetGate
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.tool
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Cérebro do Hélio, camada 2 (0.70.0): conversa livre com o Gemma 4 E2B (Apache 2.0, ~2,6 GB), pelo LiteRT-LM, só no celular.
 *
 * - O modelo não vem no APK: entra uma vez, pelo conector "Cérebro do Hélio" (Hugging Face, só no Wi-Fi; o download
 *   continua de onde parou se cair) ou pelo arquivo gemma-4-E2B-it.litertlm na pasta Download. Só é aceito com o SHA-256 fixado.
 * - Carrega só quando a conversa precisa (as regras e a camada 1 não resolveram) e solta depois de 2 min parado.
 *   Tenta a GPU; se não abrir neste celular, usa a CPU.
 * - O modelo NÃO age: só conversa. A única ferramenta dele é consultar o Hélio (só leitura, lista fechada em [TalkLogic.LOOKUPS]).
 */
object TalkBrain {
    const val FILE = "gemma-4-E2B-it.litertlm"
    /** Revisão fixada do repositório oficial (o arquivo não muda por baixo do Hélio). */
    const val REVISION = "b3ca0d2f076785a8f4b2219ddbd2bdb99954eae1"
    const val URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/$REVISION/$FILE"
    const val SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
    const val SIZE = 2_588_147_712L

    private const val IDLE_MS = 2 * 60_000L
    /** Pedaço lido do começo e do fim do arquivo para a conferência rápida a cada abertura (a completa é na instalação). */
    private const val PROBE = 16L * 1024 * 1024

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_conversa", Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.filesDir, "conversa").apply { mkdirs() }
    fun model(ctx: Context) = File(dir(ctx), FILE)
    private fun part(ctx: Context) = File(dir(ctx), "$FILE.part")

    fun installed(ctx: Context): Boolean = prefs(ctx).getString("probe", null) != null && model(ctx).length() == SIZE
    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean("on", true)
    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        if (!on) release()
    }

    fun inDownloads(): File? = runCatching {
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FILE).takeIf { it.isFile }
    }.getOrNull()

    /** Quanto já foi baixado (para continuar e para mostrar). */
    fun partial(ctx: Context): Long = part(ctx).length()

    /**
     * O celular está num Wi-Fi com internet? Olha todas as redes, não só a "ativa": com uma VPN ligada (o firewall do Hélio
     * ou outra), a rede ativa é a VPN e o Wi-Fi fica por baixo dela.
     */
    fun onWifi(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        fun wifi(c: NetworkCapabilities?) = c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (wifi(cm.getNetworkCapabilities(cm.activeNetwork))) return@runCatching true
        @Suppress("DEPRECATION")
        cm.allNetworks.any { wifi(cm.getNetworkCapabilities(it)) }
    }.getOrDefault(false)

    fun freeSpace(ctx: Context): Long = runCatching { StatFs(ctx.filesDir.absolutePath).availableBytes }.getOrDefault(0L)

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun sha256(f: File, onBytes: (Long) -> Unit = {}): String {
        val md = MessageDigest.getInstance("SHA-256")
        var done = 0L
        f.inputStream().use { input ->
            val buf = ByteArray(1024 * 1024)
            while (true) { val n = input.read(buf); if (n <= 0) break; md.update(buf, 0, n); done += n; onBytes(done) }
        }
        return hex(md.digest())
    }

    /** "Digital rápida": tamanho + começo + fim do arquivo. Conferida a cada abertura do app, antes de carregar. */
    private fun probe(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(f, "r").use { raf ->
            val len = raf.length()
            md.update(len.toString().toByteArray())
            val buf = ByteArray(1024 * 1024)
            for (start in listOf(0L, maxOf(0L, len - PROBE))) {
                raf.seek(start)
                var left = minOf(PROBE, len - start)
                while (left > 0) { val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n <= 0) break; md.update(buf, 0, n); left -= n }
            }
        }
        return hex(md.digest())
    }

    // ---------- instalar ----------

    @Volatile var installing = false
        private set
    /** Progresso do download/conferência (0 a 100; -1 = parado). */
    @Volatile var progress = -1
        private set
    /** O que está fazendo agora: "baixando" ou "conferindo" (a digital SHA-256 do arquivo inteiro). */
    @Volatile var phase = "baixando"
        private set
    /** Bytes já baixados (para mostrar "1,2 de 2,6 GB"). */
    @Volatile var bytes = 0L
        private set

    /** Confere a digital completa e põe o arquivo no lugar. null = deu certo; senão, o motivo. */
    fun installFrom(ctx: Context, src: File, move: Boolean): String? {
        if (src.length() != SIZE) return "o arquivo não tem o tamanho do modelo oficial, então não usei"
        val mine = !installing
        if (mine) installing = true
        try { return place(ctx, src, move) } finally { if (mine) { installing = false; progress = -1 } }
    }

    private fun place(ctx: Context, src: File, move: Boolean): String? {
        // 0.91.0: arquivo de fora da pasta do Hélio (ex.: Download) entra PRIMEIRO na pasta privada, e só essa cópia é conferida.
        // Antes o Hélio conferia o arquivo na pasta pública e copiava de novo depois: um app com acesso aos arquivos podia
        // trocar o modelo no meio. Na pasta privada, nenhum outro app mexe.
        val inside = TalkLogic.insideApp(src, ctx.filesDir, ctx.cacheDir)
        val staged = if (inside) src else {
            if (!TalkLogic.fits(freeSpace(ctx), SIZE)) return "não há espaço para copiar o modelo (precisa de uns ${TalkLogic.gb(SIZE)} GB livres)"
            phase = "copiando"
            val tmp = File(dir(ctx), "$FILE.chk")
            val ok = runCatching {
                src.inputStream().use { input -> tmp.outputStream().use { out ->
                    val buf = ByteArray(1024 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf); if (n <= 0) break
                        done += n
                        if (done > SIZE) error("maior que o modelo oficial")
                        out.write(buf, 0, n); bytes = done; progress = (done * 100 / SIZE).toInt()
                    }
                } }
                true
            }.getOrDefault(false)
            if (!ok || tmp.length() != SIZE) { tmp.delete(); return "não consegui copiar o modelo para a pasta do Hélio" }
            tmp
        }
        phase = "conferindo"
        val got = runCatching { sha256(staged) { progress = (it * 100 / SIZE).toInt() } }.getOrElse { if (!inside) staged.delete(); return "não consegui ler o arquivo" }
        if (got != SHA256) { if (!inside) staged.delete(); return "o arquivo não é o modelo oficial (a digital SHA-256 não bate), então não usei" }
        release()
        val dest = model(ctx)
        // a cópia conferida (ou o download, que já nasce na pasta privada) vira o modelo sem passar por fora de novo
        if ((!inside || move) && staged.renameTo(dest)) Unit
        else {
            if (!TalkLogic.fits(freeSpace(ctx), SIZE)) { if (!inside) staged.delete(); return "não há espaço para copiar o modelo (precisa de uns ${TalkLogic.gb(SIZE)} GB livres)" }
            val ok = runCatching { staged.copyTo(dest, overwrite = true); true }.getOrDefault(false)
            if (!inside) staged.delete()
            if (!ok) { dest.delete(); return "não consegui guardar o modelo" }
        }
        prefs(ctx).edit().putString("probe", probe(dest)).putBoolean("on", true).apply()
        checked = false
        return null
    }

    /**
     * Baixa pelo conector "Cérebro do Hélio" (liga só para isto e desliga no fim), continuando de onde parou, e instala.
     * Só no Wi-Fi. Bloqueante (vários minutos): chame fora da thread principal. null = deu certo; senão, o motivo.
     */
    fun download(ctx: Context): String? {
        if (installing) return "a instalação já está em andamento"
        if (!onWifi(ctx)) return "são uns ${TalkLogic.gb(SIZE)} GB: só baixo no Wi-Fi. Conecte num Wi-Fi seguro e peça de novo"
        val tmp = part(ctx)
        if (!TalkLogic.fits(freeSpace(ctx) + tmp.length(), SIZE)) return "não há espaço no celular (precisa de uns ${TalkLogic.gb(SIZE + 800L * 1024 * 1024)} GB livres)"
        installing = true
        phase = "baixando"
        bytes = tmp.length()
        progress = (tmp.length() * 100 / SIZE).toInt()
        val was = NetGate.enabled(NetGate.Conn.CEREBRO)
        NetGate.setEnabled(NetGate.Conn.CEREBRO, true)
        return try {
            var u = URL
            var done = false
            repeat(6) {
                if (done) return@repeat
                val from = TalkLogic.resumeFrom(tmp.length(), SIZE)
                if (from == 0L) tmp.delete()
                val conn = NetGate.open(NetGate.Conn.CEREBRO, u, connectMs = 15_000, readMs = 60_000)
                if (from > 0) conn.setRequestProperty("Range", "bytes=$from-")
                try {
                    val code = conn.responseCode
                    when {
                        // cada redirecionamento passa de novo pelo portão (só os sites do Hugging Face)
                        code in 300..399 -> u = java.net.URL(java.net.URL(u), conn.getHeaderField("Location") ?: error("redirecionamento vazio")).toString()
                        code == 200 || code == 206 -> {
                            // o servidor ignorou a continuação: recomeça do zero
                            val append = code == 206 && from > 0
                            java.io.FileOutputStream(tmp, append).use { out ->
                                val base = if (append) from else 0L
                                NetGate.copy(NetGate.Conn.CEREBRO, conn, out) { n -> bytes = base + n; progress = ((base + n) * 100 / SIZE).toInt() }
                            }
                            if (tmp.length() != SIZE) error("o download parou no meio (${TalkLogic.gb(tmp.length())} de ${TalkLogic.gb(SIZE)} GB). Peça de novo que eu continuo de onde parou")
                            done = true
                        }
                        code == 416 -> { tmp.delete(); error("o download anterior estava estragado; peça de novo") }
                        else -> error("o site respondeu $code")
                    }
                } finally { conn.disconnect() }
            }
            if (!done) error("redirecionamentos demais")
            installFrom(ctx, tmp, move = true).also { if (it != null) tmp.delete() }
        } catch (e: Exception) {
            e.message ?: "o download falhou"
        } finally {
            NetGate.setEnabled(NetGate.Conn.CEREBRO, was)
            installing = false
            progress = -1
        }
    }

    fun remove(ctx: Context) {
        release()
        prefs(ctx).edit().remove("probe").remove("backend").apply()
        dir(ctx).deleteRecursively()
        checked = false
    }

    // ---------- motor ----------

    @Volatile private var engine: Engine? = null
    @Volatile private var checked = false
    @Volatile var lastMs: Long = -1L
        private set
    @Volatile var lastError: String? = null
        private set
    /** "GPU" ou "CPU", conforme abriu. */
    fun backend(ctx: Context): String? = prefs(ctx).getString("backend", null)

    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "helio-conversa").apply { isDaemon = true } }
    private var idle: ScheduledFuture<*>? = null

    val loaded: Boolean get() = engine != null

    @Synchronized
    private fun engine(ctx: Context): Engine? {
        engine?.let { return it }
        if (!installed(ctx) || !enabled(ctx)) return null
        if (!checked) {
            if (runCatching { probe(model(ctx)) }.getOrNull() != prefs(ctx).getString("probe", null)) {
                lastError = "o arquivo da conversa mudou depois da instalação; diga \"remover conversa livre\" e instale de novo"
                return null
            }
            checked = true
        }
        fun open(b: Backend): Engine? = runCatching {
            Engine(EngineConfig(modelPath = model(ctx).absolutePath, backend = b, maxNumTokens = 2048, cacheDir = ctx.cacheDir.absolutePath)).also { it.initialize() }
        }.getOrNull()
        // a GPU é bem mais rápida; se não abrir neste celular (ou falhou antes), vai de CPU
        val tryGpu = backend(ctx) != "CPU"
        val e = (if (tryGpu) open(Backend.GPU())?.also { prefs(ctx).edit().putString("backend", "GPU").apply() } else null)
            ?: open(Backend.CPU())?.also { prefs(ctx).edit().putString("backend", "CPU").apply() }
        lastError = if (e == null) "o motor da conversa não abriu neste celular" else null
        engine = e
        return e
    }

    @Synchronized
    private fun touch() {
        idle?.cancel(false)
        idle = timer.schedule({ release() }, IDLE_MS, TimeUnit.MILLISECONDS)
    }

    @Synchronized
    fun release() {
        idle?.cancel(false)
        idle = null
        engine?.let { runCatching { it.close() } }
        engine = null
    }

    /**
     * Pergunta avulsa ao modelo, sem histórico e sem ferramentas (o Gemma Professor). Temperatura baixa: quer a resposta
     * mais provável, não criatividade. null = motor fora ou falhou.
     */
    fun ask(ctx: Context, system: String, prompt: String, maxTokens: Int = 256): String? {
        val e = engine(ctx) ?: return null
        val out = runCatching {
            e.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(system),
                    samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                    maxOutputToken = maxTokens,
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                ),
            ).use { conv ->
                conv.sendMessage(Message.user(prompt)).contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
            }
        }.onFailure { lastError = "a conversa falhou (${it.javaClass.simpleName})" }.getOrNull()
        touch()
        return out
    }

    /**
     * Responde [question] no jeito do Hélio. [history] = mensagens anteriores (true = sua), [library] = trechos da biblioteca,
     * [lookup] = consulta ao Hélio (só leitura) pela ferramenta. null = não respondeu (motor fora ou falhou): o Hélio segue como antes.
     */
    fun reply(ctx: Context, question: String, history: List<Pair<Boolean, String>>, library: String?, lookup: (String) -> String?): String? {
        val e = engine(ctx) ?: return null
        val t0 = SystemClock.elapsedRealtime()
        val helioTool = object : OpenApiTool {
            override fun getToolDescriptionJsonString(): String = TalkLogic.toolJson()
            override fun execute(paramsJsonString: String): String {
                val assunto = runCatching { org.json.JSONObject(paramsJsonString).optString("assunto") }.getOrNull()
                val ask = TalkLogic.lookup(assunto) ?: return """{"erro":"assunto fora da lista"}"""
                val text = runCatching { lookup(ask) }.getOrNull()?.let { TalkLogic.scrub(it).take(1200) } ?: "sem resposta"
                return org.json.JSONObject().put("assunto", assunto).put("helio", text).toString()
            }
        }
        val out = runCatching {
            e.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(TalkLogic.system(question)),
                    initialMessages = TalkLogic.history(history).map { (mine, t) -> if (mine) Message.user(t) else Message.model(t) },
                    tools = listOf(tool(helioTool)),
                    // mais pé no chão: menos invenção e menos frase solta no fim
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.4),
                    maxOutputToken = TalkLogic.MAX_TOKENS,
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                ),
            ).use { conv ->
                val m = conv.sendMessage(Message.user(TalkLogic.prompt(question, library)))
                m.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
            }
        }.onFailure { lastError = "a conversa falhou (${it.javaClass.simpleName})" }.getOrNull()
        lastMs = SystemClock.elapsedRealtime() - t0
        touch()
        return TalkLogic.clean(out, question)
    }
}
