package com.coffeelabs.monitor.brain

import android.content.Context
import org.json.JSONObject

/** Um tema que o Hélio sabe explicar (vem de assets/helio/conhecimento.json). */
data class Topic(
    val id: String,
    val words: List<String>,
    val title: String,
    val explain: String,
    val normal: String,
    val attention: String,
    val tips: List<String>,
)

/**
 * Base de conhecimento do Hélio, que fica no código-fonte do app
 * (app/src/main/assets/helio/conhecimento.json). Para o Hélio saber um assunto novo
 * em todas as versões, é só acrescentar um tema nesse arquivo.
 */
object Knowledge {
    @Volatile private var topics: List<Topic>? = null

    fun topics(ctx: Context): List<Topic> = topics ?: synchronized(this) {
        topics ?: load(ctx).also { topics = it }
    }

    private fun load(ctx: Context): List<Topic> =
        parse(runCatching { ctx.assets.open("helio/conhecimento.json").bufferedReader().use { it.readText() } }.getOrDefault(""))

    /** Lê a base de conhecimento a partir do texto do JSON. */
    fun parse(text: String): List<Topic> = try {
        val arr = JSONObject(text).getJSONArray("temas")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val w = o.getJSONArray("palavras")
            val d = o.optJSONArray("dicas")
            Topic(
                o.getString("id"),
                (0 until w.length()).map { HelioMemory.norm(w.getString(it)) },
                o.getString("titulo"),
                o.getString("explica"),
                o.optString("normal"),
                o.optString("atencao"),
                if (d == null) emptyList() else (0 until d.length()).map { d.getString(it) },
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    private val markers = listOf(
        "o que e", "o que sao", "o que significa", "significa", "explica", "explique", "pra que serve", "para que serve",
        "e normal", "normal", "como funciona", "e perigoso", "devo me preocupar", "preocupar", "dica", "dicas", "o que voce avisa",
        "quanto e bom", "qual o ideal", "e ruim", "faz mal", "vale a pena", "e mito", "mito",
    )

    /** A pergunta pede explicação de um tema? Devolve o tema mais específico. */
    fun find(ctx: Context, q: String): Topic? = findIn(topics(ctx), q)

    fun findIn(all: List<Topic>, q: String): Topic? {
        if (markers.none { it in q }) return null
        return all
            .mapNotNull { t -> t.words.filter { w -> Regex("\\b${Regex.escape(w)}").containsMatchIn(q) }.maxByOrNull { it.length }?.let { t to it.length } }
            .maxByOrNull { it.second }?.first
    }
}
