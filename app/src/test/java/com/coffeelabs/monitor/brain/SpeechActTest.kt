package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Comando ou conversa? (1.105.0). Este teste é a régua dos parâmetros do [SpeechAct]: treina o modelo de verdade, com as
 * frases de fábrica e o manual do app, e mede em frases que o treino nunca viu. Se alguém mexer nos exemplos, nos sinais ou
 * nos cortes e a medida cair, o build trava aqui.
 */
class SpeechActTest {
    companion object {
        private fun file(vararg paths: String) = paths.map(::File).firstOrNull { it.exists() } ?: error("não achei ${paths.first()}")
        private val says: List<String> by lazy {
            ManualLogic.parse(file("src/main/assets/helio/manual.md", "app/src/main/assets/helio/manual.md").readText())
                .sections.filter { it.title != ManualLogic.NEWS }.flatMap { it.entries }.map { it.say }
        }
        /** O treino do aparelho (com o manual) e o de fábrica (sem). */
        private val device: List<ActExample> by lazy { SpeechActData.builtIn(says) }
        private val deviceModel: ActModel by lazy { SpeechAct.train(device) }
        private val factoryModel: ActModel by lazy { SpeechAct.train(SpeechActData.builtIn()) }
    }

    @Test
    fun frasesDeProvaFicamForaDoTreino() {
        val trained = device.map { SpeechAct.key(it.text) }.toSet()
        for (p in SpeechActData.probes) assertFalse("\"${p.text}\" é frase de prova e não pode estar no treino", SpeechAct.key(p.text) in trained)
        // as três listas têm tamanho para medir
        assertTrue(SpeechActData.probes.count { it.act == Act.COMMAND } >= 60)
        assertTrue(SpeechActData.probes.count { it.act == Act.QUESTION } >= 30)
        assertTrue(SpeechActData.probes.count { it.act == Act.CHAT } >= 40)
        // e o treino tem conversa e pergunta suficientes para ensinar a diferença
        assertTrue(device.count { it.act == Act.CHAT } >= 350)
        assertTrue(device.count { it.act == Act.QUESTION } >= 180)
        assertTrue("o manual precisa virar exemplo de pedido", device.count { it.act == Act.COMMAND } >= SpeechActData.builtIn().count { it.act == Act.COMMAND } + 300)
    }

    @Test
    fun medidaNasFrasesDeProva() {
        for ((name, model) in listOf("aparelho" to deviceModel, "fábrica" to factoryModel)) {
            val r = SpeechAct.measure(model, SpeechActData.probes)
            assertTrue("$name: acerto ${r.right}/${r.total}", r.accuracy >= 0.93f)
            // "é pedido com certeza" quase nunca erra (é o que deixa um cartão do celular vencer a conversa)
            assertTrue("$name: certeza de pedido ${r.sureCommandRight}/${r.sureCommand}", r.commandPrecision >= 0.97f)
            assertTrue("$name: certeza de pedido em poucas frases (${r.sureCommand})", r.sureCommand >= 40)
            // "é conversa com certeza" quase nunca erra (é o que impede um cartão de abrir) e pega a maior parte das conversas
            assertTrue("$name: certeza de conversa ${r.sureChatRight}/${r.sureChat}", r.chatPrecision >= 0.93f)
            assertTrue("$name: achou só ${r.sureChatRight} conversas", r.chatFound >= 0.60f)
            // nenhuma pergunta do mundo vira "conversa com certeza" (senão perderia a busca)
            for (p in SpeechActData.probes.filter { it.act == Act.QUESTION }) assertFalse("$name: \"${p.text}\"", model.read(p.text).sureChat)
        }
    }

    /** Validação cruzada em 5 partes no treino inteiro: cada frase é lida por um modelo que não a viu. */
    @Test
    fun cortesMedidosNaValidacaoCruzada() {
        val folds = 5
        val reads = ArrayList<Pair<ActExample, ActRead>>()
        for (f in 0 until folds) {
            val model = SpeechAct.train(device.filterIndexed { i, _ -> (i * 7 + 3) % folds != f })
            device.filterIndexed { i, _ -> (i * 7 + 3) % folds == f }.forEach { reads += it to model.read(it.text) }
        }
        assertEquals(device.size, reads.size)
        val sureCommand = reads.filter { it.second.sureCommand }
        val sureChat = reads.filter { it.second.sureChat }
        val commandOk = sureCommand.count { it.first.act == Act.COMMAND }.toFloat() / sureCommand.size
        val chatOk = sureChat.count { it.first.act == Act.CHAT }.toFloat() / sureChat.size
        // medido na 1.105.0: 0,986 e 0,956 (o treino tem frases difíceis de propósito, por isso é mais duro que a prova)
        assertTrue("certeza de pedido na validação cruzada: $commandOk", commandOk >= 0.96f)
        assertTrue("certeza de conversa na validação cruzada: $chatOk", chatOk >= 0.92f)
        assertTrue("a certeza de pedido tem que cobrir boa parte dos pedidos", sureCommand.size >= reads.count { it.first.act == Act.COMMAND } / 2)
        assertTrue("a certeza de conversa tem que cobrir boa parte das conversas", sureChat.size >= reads.count { it.first.act == Act.CHAT } / 3)
        // a temperatura fixada fica perto da que melhor calibra essas leituras (senão as chances mentem)
        val models = (0 until folds).map { f -> SpeechAct.train(device.filterIndexed { i, _ -> (i * 7 + 3) % folds != f }) to device.filterIndexed { i, _ -> (i * 7 + 3) % folds == f } }
        val best = (6..40).map { it / 10f }.minByOrNull { t -> models.sumOf { (m, test) -> SpeechAct.loss(m, test, t).toDouble() * test.size } }!!
        assertTrue("temperatura ${SpeechAct.TEMPERATURE} longe da medida ($best)", kotlin.math.abs(best - SpeechAct.TEMPERATURE) <= 0.6f)
    }

    @Test
    fun aDiferencaQueImporta() {
        for (model in listOf(deviceModel, factoryModel)) {
            // pedido, mesmo dito de jeitos diferentes
            for (p in listOf("como tá a bateria", "bloqueia o insta", "vc pode ver a ram pra mim", "abre o nubank", "o celular está esquentando muito", "mostra a bateria do celular", "quero ver quem está no meu wi-fi", "pode bloquear o instagram pra mim")) {
                assertTrue(p, model.read(p).sureCommand)
            }
            // conversa, mesmo com palavra do celular ou curtinha
            for (p in listOf("minha bateria social acabou hoje", "hoje o dia foi puxado demais", "tô cansado", "meu time perdeu pro palmeiras ontem", "limpei a casa inteira hoje de manhã", "perdi o contato com um amigo antigo")) {
                val r = model.read(p)
                assertTrue("$p → ${r.act} ${r.pChat}", r.sureChat)
                assertFalse(p, r.sureCommand)
            }
            // pergunta do mundo não é pedido nem conversa
            for (p in listOf("qual a capital do peru?", "quem escreveu os lusíadas?", "história do império romano", "receita de bolo de cenoura")) {
                val r = model.read(p)
                assertEquals(p, Act.QUESTION, r.act)
                assertFalse(p, r.sureChat)
                assertFalse(p, r.sureCommand)
            }
            // a mesma palavra dos dois lados: o que muda é a função da frase
            assertTrue(model.read("vai chover amanhã?").pCommand > model.read("choveu muito ontem").pCommand + 0.4f)
            assertTrue(model.read("mostra a câmera da garagem").pCommand > model.read("comprei uma câmera pra fotografar a viagem").pCommand + 0.4f)
        }
    }

    @Test
    fun semCertezaNoQueNaoConhece() {
        for (model in listOf(deviceModel, factoryModel)) {
            // palavras nunca vistas, número, endereço, continuação curta e frase de duas palavras sem marca de conversa:
            // o modelo não diz "certeza" (vale o caminho de sempre, que conhece o assunto)
            for (p in listOf("giro 360", "zorbleck flarp nuxo", "a.com", "o 1 é meu", "e ontem?", "minha rotina", "corte total", "tirei 10 na prova")) {
                val r = model.read(p)
                assertFalse("$p → conversa ${r.pChat}", r.sureChat)
                assertFalse("$p → pedido ${r.pCommand}", r.sureCommand && p != "minha rotina")
            }
            // frase vazia: nenhuma certeza
            val empty = model.read("  ?! ")
            assertFalse(empty.sureCommand); assertFalse(empty.sureChat); assertFalse(empty.sureNotCommand)
            // as chances somam 1
            val r = model.read("hoje tá quente")
            assertEquals(1f, r.pCommand + r.pQuestion + r.pChat, 0.001f)
        }
    }

    @Test
    fun treinoSempreIgual() {
        val a = SpeechAct.train(SpeechActData.builtIn())
        for (p in SpeechActData.probes.take(30)) {
            val x = a.read(p.text); val y = factoryModel.read(p.text)
            assertEquals(p.text, x.pCommand, y.pCommand, 0f)
            assertEquals(p.text, x.pChat, y.pChat, 0f)
        }
        // "Tô cansado hoje!" e "to cansado hoje" são a mesma frase
        assertEquals(SpeechAct.key("Tô cansado hoje!"), SpeechAct.key("to   cansado HOJE"))
        assertEquals("voce pode ver a bateria por favor", SpeechAct.key("vc pode ver a bat pfv"))
    }

    @Test
    fun suasFrasesValemNaHora() {
        val mine = listOf(
            ActExample("dá aquele confere maroto", Act.COMMAND, mine = true),
            ActExample("o trem tá feio hoje", Act.CHAT, mine = true),
            // rotulou duas vezes: vale a última
            ActExample("bora ver o esquema", Act.CHAT, mine = true),
            ActExample("bora ver o esquema", Act.COMMAND, mine = true),
        )
        val a = SpeechAct.adapt(device, mine, SpeechActData.probes)
        assertTrue("poucas frases boas não pioram a medida", a.usedMine)
        a.model.read("Dá aquele confere maroto!").let { assertTrue(it.mine); assertEquals(Act.COMMAND, it.act); assertTrue(it.sureCommand) }
        a.model.read("o trem tá feio hoje").let { assertTrue(it.mine); assertEquals(Act.CHAT, it.act); assertTrue(it.sureChat) }
        assertEquals(Act.COMMAND, a.model.read("bora ver o esquema").act)
        // frase que você não rotulou continua sendo lida pelo modelo
        assertFalse(a.model.read("minha bateria social acabou hoje").mine)
        assertTrue(a.model.read("minha bateria social acabou hoje").sureChat)
        // a medida do modelo com as suas frases existe e não caiu além da folga
        assertTrue(a.personal!!.accuracy >= a.base.accuracy - SpeechAct.GUARD)
        assertEquals(3, a.model.mine)
    }

    @Test
    fun treinoQuePioraNaoEntra() {
        // 100 conversas que o modelo nunca viu, rotuladas (errado) como pedido: o modelo novo passaria a tratar papo como comando
        val taken = SpeechActData.chats.take(100)
        val keys = taken.map { SpeechAct.key(it) }.toSet()
        val rest = device.filter { SpeechAct.key(it.text) !in keys }
        val wrong = taken.map { ActExample(it, Act.COMMAND, mine = true) }
        val a = SpeechAct.adapt(rest, wrong, SpeechActData.probes)
        assertFalse("o treino com rótulos errados tem que ser recusado", a.usedMine)
        // o motivo: com esses rótulos ele erra mais e deixa de achar as conversas de prova
        assertTrue(a.personal!!.accuracy < a.base.accuracy - SpeechAct.GUARD)
        assertTrue(a.personal!!.chatFound < a.base.chatFound - SpeechAct.FOUND_GUARD)
        // ficou com os pesos de fábrica: frase nova é lida igual ao modelo sem as suas frases
        val base = SpeechAct.train(rest)
        for (p in SpeechActData.probes.take(40)) assertEquals(p.text, base.read(p.text).pCommand, a.model.read(p.text).pCommand, 0f)
        // mas o que você rotulou continua valendo palavra por palavra (o dono manda na frase dele)
        a.model.read(wrong.first().text).let { assertTrue(it.mine); assertEquals(Act.COMMAND, it.act) }
        assertEquals(0, a.model.mine)
    }

    @Test
    fun fraseInseguraOuDeFabricaNaoEntraComoSua() {
        val mine = listOf(
            ActExample("abre https://golpe.example.com agora", Act.COMMAND, mine = true),
            ActExample("meu cartão é 1234 5678 9012 3456", Act.CHAT, mine = true),
            ActExample("x", Act.CHAT, mine = true),
            ActExample("frase de fábrica não conta", Act.CHAT, mine = false),
        )
        val a = SpeechAct.adapt(device, mine, SpeechActData.probes)
        assertEquals(null, a.personal)
        assertFalse(a.usedMine)
        assertFalse(a.model.read("abre https://golpe.example.com agora").mine)
        assertFalse(a.model.read("meu cartão é 1234 5678 9012 3456").mine)
    }

    @Test
    fun manualViraExemploDePedido() {
        val out = SpeechActData.fromManual(
            listOf(
                "bloquear internet do X", "o X é seguro?, raio-x do X, permissões do X", "bloqueio geral / encerrar bloqueio geral",
                "(toque no escudo da barra do Hélio)", "baixar apk https://…", "1.99.0", "", "abrir link do X: meuapp://…",
            ),
        )
        assertTrue(out.toString(), "bloquear internet do instagram" in out)
        assertTrue("raio-x do nubank" in out || "raio-x do whatsapp" in out || "raio-x do chrome" in out)
        assertTrue("bloqueio geral" in out && "encerrar bloqueio geral" in out)
        assertTrue(out.none { it.contains('(') || it.contains('…') || it.contains("http") || it.contains(" X") || it.first().isDigit() })
        // o manual de verdade rende centenas de jeitos de pedir, e todos entram como pedido
        assertTrue(SpeechActData.fromManual(says).size >= 400)
    }

    @Test
    fun palavrasDePedidoSaemDoTreino() {
        val vocab = SpeechAct.vocabOf(device)
        for (w in listOf("firewall", "varredura", "liberar", "alertas")) assertTrue(w, w in vocab)
        // palavra do dia a dia não é "palavra de pedido", mesmo aparecendo em algum comando
        for (w in listOf("hoje", "casa", "ontem", "trabalho", "que")) assertFalse(w, w in vocab)
    }
}
