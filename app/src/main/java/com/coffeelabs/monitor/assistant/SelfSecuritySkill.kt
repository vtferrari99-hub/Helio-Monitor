package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.util.HelioText

/**
 * "Você é seguro?" (1.50.0): o Hélio explica, em palavras simples, como guarda o que é seu. É para quem quer se
 * sentir seguro entender que ele é seguro. A explicação não expõe nada do funcionamento por dentro (nome de chave,
 * arquivo, tipo de cifra, horários): só o que cada proteção faz por você.
 *
 * Tudo aqui é verdade no código: conversas, lembranças e registros ficam cifrados com uma chave do chip de
 * segurança (ChatVault, HelioStore), o nome e a contagem do Hélio também (preferências trancadas do MonitorViewModel), a carteira e as chaves também (SeedVault e cofres da Wallet, chaves das APIs),
 * o backup do Google fica de fora (allowBackup = false), o backup no Drive só sobe cifrado com a senha do backup
 * (DriveBackup), a trava tranca as memórias e o Hélio confere a si mesmo (CoreCheck).
 */
object SelfSecuritySkill {

    private val ASKS = listOf(
        "voce e seguro", "vc e seguro", "helio e seguro", "voce e confiavel", "vc e confiavel", "helio e confiavel",
        "posso confiar em voce", "posso confiar no helio", "da pra confiar em voce", "da para confiar em voce",
        "como voce protege", "como vc protege", "como o helio protege", "como voce guarda", "como vc guarda",
        "meus dados estao seguros", "meus dados estao protegidos", "meus dados ficam seguros", "meus dados estao com voce",
        "voce e criptografado", "vc e criptografado", "helio e criptografado", "voce criptografa", "vc criptografa",
        "criptografia do helio", "sua criptografia", "sua seguranca", "seguranca do helio", "como funciona sua seguranca",
        "voce vaza", "vc vaza", "o helio vaza", "voce manda meus dados", "vc manda meus dados",
    )

    /** A frase pergunta sobre a segurança do próprio Hélio? */
    fun matches(raw: String): Boolean {
        val t = " " + HelioText.plain(raw).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        if (Regex(" (nao|nunca) (me )?(fale|explique|mostre) ").containsMatchIn(t)) return false
        return ASKS.any { " $it " in t || t.trim().startsWith(it) }
    }

    fun reply(): Reply = Reply(
        "Sou. Funciona assim: antes de guardar qualquer coisa sua, eu embaralho tudo com uma chave. Essa chave mora no " +
            "chip de segurança do celular, uma parte separada que não deixa ninguém tirar ela de lá, nem eu. Para ler, o " +
            "chip desembaralha aqui dentro. Por isso, se alguém copiar meus arquivos para outro aparelho, só vai ver um " +
            "monte de letra sem sentido. E o que é mais sério, como a carteira, ainda pede a sua digital antes de abrir.",
        ChatCard(
            "Como eu tranco o que é seu",
            listOf(
                "Conversas e lembranças" to "Trancadas aqui",
                "Seu nome e costumes" to "Trancados aqui",
                "Carteira e chaves" to "Trancadas, com a digital",
                "A chave do cadeado" to "Mora no chip, não sai",
                "Cópia dos arquivos" to "Não abre em outro lugar",
                "Backup do Google" to "Fico de fora",
                "Backup no Drive" to "Embaralhado com sua senha",
                "Trava" to "Tranca tudo na hora",
                "Eu mesmo" to "Confiro se fui mexido",
            ),
        ),
        chat = true,
    )
}
