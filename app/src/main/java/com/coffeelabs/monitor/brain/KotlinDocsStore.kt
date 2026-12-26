package com.coffeelabs.monitor.brain

import android.content.Context

/** Abre o manual do Kotlin (assets) uma vez só e guarda na memória enquanto o app está aberto. */
object KotlinDocsStore {
    @Volatile private var cache: List<DocSection>? = null

    fun get(ctx: Context): List<DocSection> = cache ?: synchronized(this) {
        cache ?: runCatching { ctx.assets.open(KotlinDocs.ASSET).use { KotlinDocs.read(it) } }
            .getOrDefault(emptyList())
            .also { if (it.isNotEmpty()) cache = it }
    }
}
