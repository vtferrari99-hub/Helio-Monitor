package com.coffeelabs.monitor.brain

import org.json.JSONObject
import java.security.MessageDigest

/**
 * "Dono do Hélio": a conta Google que entrou primeiro. Lógica pura, para dar para testar.
 *
 * O login não substitui a digital/PIN (que funciona sem internet e é a chave do dia a dia).
 * Ele diz DE QUEM é este Hélio: depois que há um dono, outra conta não entra aqui
 * e o backup no Drive só conecta na conta do dono.
 * O Hélio guarda só o e-mail e um resumo (hash) do número da conta. Nenhuma senha, nenhum token.
 */
object OwnerRules {
    /** O que o Google respondeu sobre a conta que entrou. */
    data class Identity(val sub: String, val email: String, val verified: Boolean)
    data class Owner(val subHash: String, val email: String, val since: Long)

    sealed class Verdict {
        /** Primeiro login: esta conta vira a dona. */
        data class First(val owner: Owner) : Verdict()
        /** É o dono de sempre. */
        object Same : Verdict()
        /** Outra conta tentou entrar. */
        data class Other(val ownerMasked: String) : Verdict()
        /** O Google não confirmou o e-mail desta conta: não serve para ser dono. */
        object Unverified : Verdict()
    }

    fun subHash(sub: String): String =
        MessageDigest.getInstance("SHA-256").digest("helio-dono:$sub".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** Resposta do Google (userinfo). Sem número de conta ou sem e-mail: não vale. */
    fun parseUserInfo(json: String): Identity? = runCatching {
        val o = JSONObject(json)
        val sub = o.optString("sub").trim()
        val email = o.optString("email").trim().lowercase()
        if (sub.length !in 5..64 || !sub.all { it.isLetterOrDigit() } || !emailRx.matches(email)) return null
        // o Google manda true ou "true", conforme o endereço usado
        Identity(sub, email, o.opt("email_verified")?.toString() == "true")
    }.getOrNull()

    private val emailRx = Regex("^[a-z0-9._%+-]{1,64}@[a-z0-9.-]{1,180}\\.[a-z]{2,24}$")

    /** "vitoria.exemplo@gmail.com" → "vi***@gmail.com" (é assim que o Hélio mostra o dono na conversa). */
    fun mask(email: String): String {
        val at = email.indexOf('@')
        if (at < 1) return "***"
        return email.take(minOf(2, at)) + "***" + email.substring(at)
    }

    fun judge(current: Owner?, id: Identity, now: Long): Verdict = when {
        !id.verified -> Verdict.Unverified
        current == null -> Verdict.First(Owner(subHash(id.sub), id.email, now))
        current.subHash == subHash(id.sub) -> Verdict.Same
        else -> Verdict.Other(mask(current.email))
    }

    /** Convite para entrar com o Google ao abrir o app. */
    enum class Nudge { FIRST, REMINDER }
    const val REMIND_EVERY = 24 * 3600_000L

    /**
     * Sem dono definido, o Hélio convida: no PRIMEIRO acesso sempre; depois lembra no máximo uma vez por dia,
     * até você entrar ou pedir para ele não avisar mais. Com dono, ou com o modo offline ligado, não fala nada.
     * O convite nunca trava o app: sem login tudo continua funcionando.
     */
    fun nudge(hasOwner: Boolean, firstShown: Boolean, lastNudge: Long, muted: Boolean, offline: Boolean, now: Long): Nudge? = when {
        hasOwner || offline -> null
        !firstShown -> Nudge.FIRST
        muted -> null
        now - lastNudge >= REMIND_EVERY -> Nudge.REMINDER
        else -> null
    }

    /** A conta do Drive é a do dono? (sem dono definido, ou sem o Drive dizer o e-mail, não há o que comparar) */
    fun driveMatches(owner: Owner?, driveEmail: String?): Boolean =
        owner == null || driveEmail.isNullOrBlank() || driveEmail.trim().lowercase() == owner.email
}
