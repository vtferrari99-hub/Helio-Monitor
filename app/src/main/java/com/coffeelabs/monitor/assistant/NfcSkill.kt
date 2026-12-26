package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.DocCheck
import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.data.NfcItem
import com.coffeelabs.monitor.data.NfcKind
import com.coffeelabs.monitor.data.NfcLogic
import com.coffeelabs.monitor.data.NfcTag
import com.coffeelabs.monitor.data.SafeCheck

/** Leitor NFC visto pela conversa. */
class NfcAccess(
    /** null = o celular não tem NFC; false = desligado; true = pronto. */
    val state: Boolean?,
    /** Nome do app instalado com esse pacote, ou null se não está instalado. */
    val appLabel: (String) -> String? = { null },
)

/**
 * "ler tag", "ler NFC", "o que tem nessa tag?", "gravar tag radar".
 * O Hélio lê a tag ANTES de o celular agir: enquanto ele espera, nenhum link abre e nenhum app é chamado.
 * Ele conta o que a tag faria e confere os links com a mesma checagem das mensagens. Nunca abre nada sozinho.
 * Gravar: só tags que abrem o Hélio e pedem uma consulta da lista fixa de [NfcLogic.COMMANDS].
 */
object NfcSkill {
    const val TOPIC = "Leitor NFC"

    private const val THING = "(?:tags?|etiquetas?|nfc)"
    private val readRx = Regex("\\b(?:ler|leia|le|escanear|escaneia|verificar|verifica|conferir|confere|checar|checa|analisar|analisa|testar|testa)\\b.*\\b$THING\\b|\\bleitor (?:de )?(?:nfc|tags?)\\b|\\bler (?:um |o |esse |este )?cartao\\b|\\bo que tem (?:nessa|nesta|na|nesse|neste|no) (?:tag|etiqueta|cartao)\\b|\\b(?:essa|esta) (?:tag|etiqueta) e segura\\b")
    private val writeRx = Regex("\\b(?:gravar|grava|grave|criar|cria|crie|escrever|escreve|escreva|fazer|faz|faca|programar|programa)\\b.*\\b(?:tags?|etiquetas?)\\b")

    private fun clean(raw: String) = HelioNorm.of(raw).replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()

    fun isAbout(q: String): Boolean = readRx.containsMatchIn(q) || writeRx.containsMatchIn(q)

    private fun readButton(label: String = "Ler tag") = ChatAction(label, ChatAction.Kind.NFC, query = "read")

    /** null = a frase não é comigo. */
    fun answer(raw: String, a: NfcAccess): Reply? {
        val q = clean(raw)
        val write = writeRx.containsMatchIn(q)
        if (!write && !readRx.containsMatchIn(q)) return null
        when (a.state) {
            null -> return Reply("Este celular não tem NFC, então não dá para ler nem gravar tags por aqui.")
            false -> return Reply("O NFC está desligado. Ligue e peça de novo.", null, listOf(ChatAction("Abrir NFC", ChatAction.Kind.FIX, fix = FixAction.NFC_PANEL)))
            else -> Unit
        }
        if (write) {
            val id = NfcLogic.commandFor(q)
            if (id == null) return Reply(
                "Eu gravo tags que abrem o Hélio e já pedem uma consulta. Nenhuma delas desliga, libera ou trava nada, então uma tag copiada por outra pessoa não faz estrago. Qual você quer?",
                null, NfcLogic.COMMANDS.map { (k, v) -> ChatAction(v.first, ChatAction.Kind.NFC, query = "write:$k") },
            )
            return Reply(
                "Vou gravar uma tag que abre o Hélio e pede: ${NfcLogic.COMMANDS.getValue(id).first}. Isso apaga o que houver na tag. Toque em Gravar e encoste a tag atrás do celular.",
                null, listOf(ChatAction("Gravar", ChatAction.Kind.NFC, query = "write:$id")),
            )
        }
        return Reply(
            "Toque em Ler tag e encoste a tag (ou o cartão) atrás do celular. Enquanto eu espero, só eu recebo a tag: nenhum link abre e nenhum app é chamado. Depois eu conto o que ela faria.",
            null, listOf(readButton()),
        )
    }

    fun waiting(writeId: String?): Reply =
        Reply(if (writeId == null) "Pode encostar. Tenho 30 segundos." else "Pode encostar a tag para gravar. Tenho 30 segundos; segure até eu avisar.")

    fun failed(why: String): Reply = Reply("Não deu: $why.", null, listOf(readButton("Tentar ler de novo")))

    fun written(id: String): Reply = Reply(
        "Tag gravada ✓ Encostar o celular nela abre o Hélio e pede: ${NfcLogic.COMMANDS[id]?.first ?: id}. Qualquer pessoa pode regravar uma tag comum; se ela ficar em lugar público, confira de vez em quando com \"ler tag\".",
        null, listOf(readButton("Conferir a tag")),
    )

    private fun level(l: DocCheck.Level) = when (l) { DocCheck.Level.BAD -> 2; DocCheck.Level.WARN -> 1; else -> 0 }

    /** O que a tag faria, em palavras, com o veredito. Nada dela é executado. */
    fun report(tag: NfcTag, a: NfcAccess): Reply {
        val chip = NfcLogic.chip(tag.techs)
        if (NfcLogic.isCard(tag)) return Reply(
            "É um $chip. Desses eu só digo o tipo: não leio número, saldo nem nada de dentro.",
            null, listOf(readButton("Ler outra")),
        )
        if (tag.items.isEmpty()) return Reply(
            "Tag em branco ($chip)" + (tag.size?.let { ", com $it bytes de espaço" } ?: "") + ". Não faz nada ao encostar." +
                when (tag.writable) { true -> " Aceita gravação."; false -> " Está protegida contra gravação."; null -> "" },
            null, listOf(readButton("Ler outra")),
        )
        var worst = 0
        val notes = ArrayList<String>()
        val rows = tag.items.map { it to describe(it, a) }.map { (item, d) ->
            worst = maxOf(worst, d.third)
            d.second?.let { notes += it }
            "${icon(item, d.third)} ${item.title}" to d.first
        }
        val head = when (worst) {
            2 -> "⚠️ Não use essa tag. Li sem abrir nada, e o que ela faz tem cara de golpe."
            1 -> "Li a tag sem abrir nada. Ela pede atenção antes de você aceitar o que faz."
            else -> "Li a tag sem abrir nada. Não achei nada de errado no que ela faz."
        }
        val extra = buildList {
            add("Chip" to chip)
            when (tag.writable) {
                true -> add("Gravação" to "aberta: qualquer pessoa pode trocar o conteúdo")
                false -> add("Gravação" to "protegida")
                null -> Unit
            }
        }
        return Reply(
            head + (if (notes.isEmpty()) "" else " " + notes.distinct().take(3).joinToString(" ")),
            ChatCard("Tag NFC", rows + extra, when (worst) { 2 -> Tone.BAD; 1 -> Tone.NEUTRAL; else -> Tone.GOOD }),
            listOf(readButton("Ler outra")),
        )
    }

    private fun icon(i: NfcItem, risk: Int) = when {
        risk == 2 -> "⛔"
        risk == 1 -> "⚠️"
        i.kind == NfcKind.HELIO -> "⚡"
        else -> "✓"
    }

    /** (o que aparece na linha, observação para a fala, risco 0..2) */
    internal fun describe(i: NfcItem, a: NfcAccess): Triple<String, String?, Int> = when (i.kind) {
        NfcKind.LINK -> {
            val r = SafeCheck.link(i.url ?: i.detail)
            val risk = level(r.level)
            val why = r.findings.filter { level(it.level) > 0 }.take(2).joinToString(" ") { it.text }
            Triple(i.detail.take(120), if (risk > 0) "O link (${r.host}): $why" else null, risk)
        }
        NfcKind.APP -> {
            val pkg = i.pkg
            val label = pkg?.let { a.appLabel(it) }
            when {
                pkg == null -> Triple(i.detail, i.warn, 1)
                label != null -> Triple("$label (instalado)", null, 0)
                else -> Triple(pkg, "A tag manda abrir um app que você não tem ($pkg): encostar leva à loja para instalar. Só instale se souber de quem é.", 1)
            }
        }
        NfcKind.WIFI -> Triple(i.detail, i.warn, 1)
        NfcKind.PHONE, NfcKind.SMS, NfcKind.BLUETOOTH -> Triple(i.detail, i.warn, 1)
        NfcKind.TEXT -> {
            // texto com link dentro: confere o link também
            val bad = SafeCheck.urls(i.detail).map { SafeCheck.link(it) }.maxOfOrNull { level(it.level) } ?: 0
            Triple(i.detail.take(160), if (bad > 0) "O texto traz um link suspeito." else null, bad)
        }
        else -> Triple(i.detail, i.warn, 0)
    }
}
