package com.coffeelabs.monitor.data

/**
 * Teclado de senhas do Hélio (1.68.0): regras puras, sem Android.
 * O teclado não lê nem guarda o que você digita. Ele só escreve, no campo onde você estava, a senha que você escolheu
 * na gaveta Senhas depois da digital. A senha passa de uma tela para a outra só na memória, por no máximo 30 s.
 */
object KeysLogic {
    const val HANDOFF_MS = 30_000L

    /** Onde a senha vai ser escrita: o app e o campo que estavam com o teclado do Hélio quando você pediu. */
    data class Target(val pkg: String, val field: Int, val at: Long)

    /**
     * A senha escolhida pode ser escrita neste campo? Só no mesmo app, no mesmo campo (ou quando o app não diz qual é o
     * campo, como páginas da web) e dentro de 30 s. Fora disso a senha é descartada sem escrever nada.
     */
    fun fits(t: Target?, pkg: String?, field: Int, now: Long): Boolean =
        t != null && pkg != null && pkg == t.pkg && (field == t.field || t.field == 0 || field == 0) && now - t.at in 0..HANDOFF_MS

    fun expired(t: Target?, now: Long): Boolean = t == null || now - t.at !in 0..HANDOFF_MS

    // tipos de campo do Android (InputType), copiados aqui para a regra continuar pura
    private const val MASK_CLASS = 0x0000000f
    private const val MASK_VARIATION = 0x00000ff0
    private const val CLASS_TEXT = 1
    private const val CLASS_NUMBER = 2

    /** É campo de senha? (texto: senha, senha visível ou senha da web; número: PIN) */
    fun isPasswordField(inputType: Int): Boolean {
        val cls = inputType and MASK_CLASS
        val v = inputType and MASK_VARIATION
        return (cls == CLASS_TEXT && (v == 0x80 || v == 0x90 || v == 0xe0)) || (cls == CLASS_NUMBER && v == 0x10)
    }

    /** A fala do Hélio no teclado, guiando o próximo passo. */
    fun guide(isPassword: Boolean, app: String?, hasSecrets: Boolean?): String {
        val where = app?.let { " no $it" } ?: ""
        return when {
            hasSecrets == false -> "Sua gaveta Senhas está vazia. Abra o Hélio, Gavetas › Senhas, e guarde a primeira. Depois volte aqui."
            isPassword -> "Campo de senha$where. Toque em \"Escolher senha\", confirme com a digital e eu escrevo pra você."
            else -> "Este campo$where não parece de senha. Se for mesmo, toque em \"Escolher senha\". Se não, volte ao seu teclado."
        }
    }
}
