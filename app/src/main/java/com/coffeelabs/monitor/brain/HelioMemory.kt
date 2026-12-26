package com.coffeelabs.monitor.brain

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer

/** Um alerta criado por você: "me avise se a RAM passar de 90%". */
data class AlertRule(val metric: String, val op: String, val value: Double, val unit: String) {
    val id get() = "$metric$op${value.toInt()}$unit"
    val metricLabel get() = when (metric) {
        "ram" -> "RAM"
        "bateria" -> "Bateria"
        "espaco" -> "Espaço livre"
        else -> metric
    }
    fun describe(): String {
        val v = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString().replace('.', ',')
        return "$metricLabel ${if (op == ">") "acima de" else "abaixo de"} $v$unit"
    }
}

/** Algo que você ensinou: "aprenda: senha do wifi = está atrás do roteador". */
data class Taught(val question: String, val answer: String)

/**
 * Memória do Hélio, guardada só no celular (arquivo helio/memoria.json).
 * Cresce a cada conversa: o que você ensina, alertas que você cria e
 * os assuntos que você mais pergunta (que viram as primeiras sugestões).
 */
class HelioMemory private constructor(private val file: File) {

    private var taught = mutableListOf<Taught>()
    private var rules = mutableListOf<AlertRule>()
    private val topics = LinkedHashMap<String, Int>()
    /** Banco de "mais usados" (precisa existir antes do load() do init). */
    private val uses = LinkedHashMap<String, Use>()
    /** Frases que o Hélio não entendeu (para ele ser treinado depois). Precisa existir antes do load(). */
    private val missed = ArrayList<String>()
    /** Perguntas do Hélio (1.30.0): o que você respondeu (tema → resposta) e o estado da política. Precisa existir antes do load(). */
    private val perfil = LinkedHashMap<String, String>()
    private var perguntas = PoliticaDePerguntas.Estado()

    /** Guarda uma frase não entendida: no máximo 30, sem números (telefones, endereços) e sem textos longos. */
    @Synchronized fun recordMiss(text: String) {
        val t = text.trim()
        if (t.length !in 3..60 || t.any { it.isDigit() } || '•' in t || '@' in t) return
        if (missed.any { it.equals(t, ignoreCase = true) }) return
        missed.add(t)
        while (missed.size > 30) missed.removeAt(0)
        save()
    }
    @Synchronized fun perguntasEstado(): PoliticaDePerguntas.Estado = perguntas
    @Synchronized fun salvarPerguntas(e: PoliticaDePerguntas.Estado) { perguntas = e.copy(enviadasEm = e.enviadasEm.takeLast(20)); save() }
    @Synchronized fun perfil(): Map<String, String> = LinkedHashMap(perfil)
    @Synchronized fun anotar(tema: String, resposta: String) { perfil[tema] = resposta.take(120); save() }
    /** Esquece as respostas e volta a poder perguntar (os temas recusados continuam recusados). */
    @Synchronized fun esquecerPerfil() { perfil.clear(); perguntas = perguntas.copy(perguntados = emptySet()); save() }
    @Synchronized fun misses(): List<String> = missed.toList()
    @Synchronized fun clearMisses() { missed.clear(); save() }
    var interactions = 0
        private set
    var since = System.currentTimeMillis()
        private set

    init { load() }

    @Synchronized fun rules(): List<AlertRule> = rules.toList()
    @Synchronized fun taught(): List<Taught> = taught.toList()
    @Synchronized fun topTopics(n: Int): List<String> =
        topics.entries.sortedByDescending { it.value }.take(n).map { it.key }

    @Synchronized fun addRule(r: AlertRule) {
        rules.removeAll { it.metric == r.metric && it.op == r.op }
        rules.add(r)
        save()
    }

    /** Remove os alertas de uma métrica (ou todos, se null). Devolve quantos saíram. */
    @Synchronized fun removeRules(metric: String?): Int {
        val before = rules.size
        if (metric == null) rules.clear() else rules.removeAll { it.metric == metric }
        save()
        return before - rules.size
    }

    @Synchronized fun teach(question: String, answer: String) {
        val key = norm(question)
        taught.removeAll { norm(it.question) == key }
        taught.add(Taught(question.trim(), answer.trim()))
        save()
    }

    @Synchronized fun forget(question: String): Boolean {
        val q = norm(question)
        val hit = taught.firstOrNull { similar(norm(it.question), q) >= 0.6 } ?: return false
        taught.remove(hit)
        save()
        return true
    }

    /** Procura algo que você ensinou e que parece com a pergunta. */
    @Synchronized fun recall(question: String): Taught? {
        val q = norm(question)
        return taught
            .map { it to similar(norm(it.question), q) }
            .filter { it.second >= 0.6 }
            .maxByOrNull { it.second }?.first
    }

    @Synchronized fun bump(topic: String?) {
        interactions++
        if (topic != null) topics[topic] = (topics[topic] ?: 0) + 1
        save()
    }

    // ---------- banco de "mais usados" ----------
    /** Uso de um pedido: total, último uso e quantas vezes em cada parte do dia (madrugada, manhã, tarde, noite). */
    private class Use(var count: Int, var last: Long, val periods: IntArray = IntArray(4))

    private fun period(now: Long): Int {
        val h = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY)
        return when (h) { in 0..5 -> 0; in 6..11 -> 1; in 12..17 -> 2; else -> 3 }
    }

    /** Guarda um pedido que o Hélio entendeu (só no celular, no máximo 40). */
    @Synchronized fun recordUse(label: String, now: Long = System.currentTimeMillis()) {
        // cheio: sai o menos usado (e mais antigo) para dar lugar ao novo
        if (label !in uses && uses.size >= 40) uses.entries.minWithOrNull(compareBy({ it.value.count }, { it.value.last }))?.let { uses.remove(it.key) }
        val u = uses.getOrPut(label) { Use(0, now) }
        u.count++; u.last = now; u.periods[period(now)]++
        save()
    }

    /** Os n mais usados, puxando para cima o que você costuma pedir neste horário e o que usou nos últimos dias. */
    @Synchronized fun topUses(n: Int, now: Long = System.currentTimeMillis()): List<String> {
        val p = period(now)
        val day = 86_400_000L
        return uses.entries.sortedByDescending { (_, u) ->
            val recent = when { now - u.last < day -> 2.0; now - u.last < 7 * day -> 1.0; else -> 0.0 }
            u.count + u.periods[p] * 1.5 + recent
        }.take(n).map { it.key }
    }

    /** Os n mais usados de todos os tempos, com quantas vezes. */
    @Synchronized fun usesWithCount(n: Int): List<Pair<String, Int>> =
        uses.entries.sortedByDescending { it.value.count }.take(n).map { it.key to it.value.count }

    @Synchronized fun clearUses() { uses.clear(); topics.clear(); save() }

    // ---------- arquivo ----------
    private fun load() {
        try {
            if (!file.exists()) return
            val o = JSONObject(file.readText())
            interactions = o.optInt("interacoes", 0)
            since = o.optLong("desde", since)
            o.optJSONArray("ensinado")?.let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let { taught.add(Taught(it.getString("p"), it.getString("r"))) }
            }
            o.optJSONArray("alertas")?.let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let {
                    rules.add(AlertRule(it.getString("m"), it.getString("op"), it.getDouble("v"), it.getString("u")))
                }
            }
            o.optJSONObject("assuntos")?.let { t -> t.keys().forEach { k -> topics[k] = t.getInt(k) } }
            o.optJSONArray("naoEntendi")?.let { a -> for (i in 0 until a.length()) missed.add(a.getString(i)) }
            o.optJSONObject("perfil")?.let { t -> t.keys().forEach { k -> perfil[k] = t.getString(k) } }
            o.optJSONObject("perguntas")?.let { p ->
                fun set(n: String) = p.optJSONArray(n)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()
                perguntas = PoliticaDePerguntas.Estado(
                    set("naoPerguntar"),
                    p.optJSONArray("enviadasEm")?.let { a -> (0 until a.length()).map { a.getLong(it) } }.orEmpty(),
                    set("perguntados"),
                )
            }
            o.optJSONObject("usos")?.let { t ->
                t.keys().forEach { k ->
                    val a = t.getJSONArray(k)
                    uses[k] = Use(a.getInt(0), a.getLong(1), IntArray(4) { i -> a.optInt(2 + i, 0) })
                }
            }
            // versão antiga: os assuntos viram o começo do banco de usos
            if (uses.isEmpty()) topics.forEach { (k, v) -> uses[k] = Use(v, 0L) }
        } catch (e: Exception) {
            // arquivo estragado: começa de novo sem travar o app
        }
    }

    private fun save() {
        try {
            val o = JSONObject()
            o.put("versao", 1)
            o.put("interacoes", interactions)
            o.put("desde", since)
            o.put("ensinado", JSONArray().apply { taught.forEach { put(JSONObject().put("p", it.question).put("r", it.answer)) } })
            o.put("alertas", JSONArray().apply { rules.forEach { put(JSONObject().put("m", it.metric).put("op", it.op).put("v", it.value).put("u", it.unit)) } })
            o.put("assuntos", JSONObject().apply { topics.forEach { (k, v) -> put(k, v) } })
            o.put("naoEntendi", JSONArray().apply { missed.forEach { put(it) } })
            o.put("perfil", JSONObject().apply { perfil.forEach { (k, v) -> put(k, v) } })
            o.put("perguntas", JSONObject()
                .put("naoPerguntar", JSONArray().apply { perguntas.naoPerguntar.forEach { put(it) } })
                .put("enviadasEm", JSONArray().apply { perguntas.enviadasEm.forEach { put(it) } })
                .put("perguntados", JSONArray().apply { perguntas.perguntados.forEach { put(it) } }))
            o.put("usos", JSONObject().apply {
                uses.forEach { (k, u) -> put(k, JSONArray().put(u.count).put(u.last).apply { u.periods.forEach { put(it) } }) }
            })
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(o.toString(2))
            tmp.renameTo(file)
        } catch (e: Exception) {
            // sem espaço ou erro de disco: tenta de novo na próxima vez
        }
    }

    companion object {
        @Volatile private var instance: HelioMemory? = null
        /** Só para testes: memória num arquivo qualquer. */
        fun at(file: File): HelioMemory = HelioMemory(file)

        fun get(ctx: Context): HelioMemory =
            instance ?: synchronized(this) {
                instance ?: HelioMemory(File(File(ctx.applicationContext.filesDir, "helio"), "memoria.json")).also { instance = it }
            }

        fun norm(s: String): String =
            com.coffeelabs.monitor.util.HelioText.plain(s)
                .replace(Regex("[^a-z0-9 ]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

        private val stop = setOf("o", "a", "os", "as", "de", "do", "da", "e", "eh", "que", "qual", "quais", "meu", "minha", "um", "uma", "helio", "me", "por", "favor")

        /** Parecido = quantas palavras importantes em comum (0 a 1). */
        fun similar(a: String, b: String): Double {
            val x = a.split(' ').filter { it.length > 1 && it !in stop }.toSet()
            val y = b.split(' ').filter { it.length > 1 && it !in stop }.toSet()
            if (x.isEmpty() || y.isEmpty()) return 0.0
            return (x intersect y).size.toDouble() / maxOf(x.size, y.size)
        }
    }
}
