package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.assistant.NameSkill

/**
 * Configurações do Hélio (1.37.0): como ele te chama e qual conta do Drive está ativa.
 * Aqui fica só a regra (sem tela e sem internet), para poder ser testada.
 */
object SettingsLogic {
    /** O nome digitado serve? null = serve (vazio também: é "tirar o nome"). */
    fun nameProblem(raw: String): String? = when {
        raw.isBlank() -> null
        NameSkill.clean(raw) == null -> "Use 1 ou 2 palavras, só com letras (sem número nem frase)."
        else -> null
    }

    /** O nome como vai ficar guardado ("ana paula" → "Ana Paula"). null = sem nome. */
    fun nameToSave(raw: String): String? = if (raw.isBlank()) null else NameSkill.clean(raw)

    /** Dá para salvar? Só quando mudou alguma coisa e o que foi digitado serve. */
    fun canSaveName(raw: String, current: String?): Boolean = nameProblem(raw) == null && nameToSave(raw) != current

    /** "vi***@gmail.com": é assim que o e-mail aparece até você tocar em Mostrar. */
    fun mask(email: String): String {
        val at = email.indexOf('@')
        if (at < 1) return "***"
        return email.take(minOf(2, at)) + "***" + email.substring(at)
    }

    enum class Match { SAME, OTHER, NO_OWNER }

    /** A conta ativa do Drive é a mesma do dono do Hélio (login do Google)? Sem dono definido, não há o que comparar. */
    fun match(driveEmail: String, ownerEmail: String?): Match = when {
        ownerEmail.isNullOrBlank() -> Match.NO_OWNER
        driveEmail.trim().equals(ownerEmail.trim(), ignoreCase = true) -> Match.SAME
        else -> Match.OTHER
    }

    fun matchLine(m: Match): String = when (m) {
        Match.SAME -> "É a mesma conta do dono do Hélio. ✓"
        Match.OTHER -> "⚠️ É diferente da conta do dono do Hélio."
        Match.NO_OWNER -> "O Hélio ainda não tem dono definido (login do Google), então não há com o que comparar."
    }
}
