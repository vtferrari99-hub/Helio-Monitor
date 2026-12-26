package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WalletPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WalletSkillTest {
    private val addr = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
    private var book = ChatBook.fresh()
    private val list = ArrayList<Pair<String, String>>()
    private fun access() = RoomsAccess(book = { book }, apply = { book = it }, locked = false, lock = { })
    private fun ask(s: String): Reply? = WalletSkill.answer(
        s, access(),
        watched = { list.map { it.first } },
        add = { a, n -> WalletLogic.add(list.map { com.coffeelabs.monitor.data.WatchedAddress(it.first, it.second) }, a, n).let { (next, why) -> if (next != null) { list.clear(); next.forEach { list += it.address to it.nick } }; why } },
        remove = { a -> list.removeAll { it.first == a } },
    )?.also { r -> r.room?.let { book = book.open(it) } }

    @Before fun limpa() {
        WalletBus.tab.value = WalletTab.GRAFICO
        WalletBus.period.value = WalletPeriod.H4
        WalletBus.hideValues.value = false
        WalletBus.unlocked.value = false
        WalletBus.showChat.value = false
    }

    @Test fun abreDeQualquerChat() {
        assertEquals("wallet", ask("abrir carteira")!!.room)
        assertEquals("wallet", book.room.id)
        book = book.open("geral")
        val r = ask("Hélio, gráfico da Solana 1d")!!
        assertEquals("wallet", r.room)
        assertEquals(WalletTab.GRAFICO, WalletBus.tab.value)
        assertEquals(WalletPeriod.D1, WalletBus.period.value)
        book = book.open("geral")
        assertEquals("wallet", ask("saldo da carteira")!!.room)
        assertEquals(WalletTab.SALDO, WalletBus.tab.value)
        // já dentro: não troca de chat
        assertNull(ask("wallet")!!.room)
    }

    @Test fun usdcVaiParaOSaldo() {
        val r = ask("gráfico do usdc")!!
        assertTrue(r.text.contains("1 para 1"))
        assertEquals(WalletTab.SALDO, WalletBus.tab.value)
    }

    @Test fun dentroDaWallet() {
        book = book.open("wallet")
        ask("1h"); assertEquals(WalletPeriod.H1, WalletBus.period.value)
        ask("velas de 4 h"); assertEquals(WalletPeriod.H4, WalletBus.period.value)
        ask("diário"); assertEquals(WalletPeriod.D1, WalletBus.period.value)
        ask("saldo"); assertEquals(WalletTab.SALDO, WalletBus.tab.value)
        ask("gráfico"); assertEquals(WalletTab.GRAFICO, WalletBus.tab.value)
        val before = WalletBus.reload.value
        ask("atualizar"); assertEquals(before + 1, WalletBus.reload.value)
        ask("esconder valores"); assertTrue(WalletBus.hideValues.value)
        ask("mostrar valores"); assertFalse(WalletBus.hideValues.value)
        assertTrue(ask("ajuda")!!.text.contains("digital"))
        // pedido da Wallet com a conversa aberta volta para a tela dela
        WalletBus.showChat.value = true
        ask("saldo"); assertFalse(WalletBus.showChat.value)
    }

    @Test fun enderecos() {
        book = book.open("wallet")
        assertTrue(ask("adicionar endereço")!!.text.contains("Cola o endereço"))
        val r = ask("adicionar endereço $addr Conta principal")!!
        assertTrue(r.text.contains("Toke…Q5DA"))
        assertEquals(addr to "Conta principal", list.single())
        assertTrue(ask("adicionar endereço $addr")!!.text.contains("já está"))
        // tirar precisa da Wallet aberta pela digital
        assertTrue(ask("tirar endereço 1")!!.text.contains("digital"))
        WalletBus.unlocked.value = true
        assertTrue(ask("tirar endereço 3")!!.text.contains("Não achei"))
        assertTrue(ask("tirar endereço 1")!!.text.contains("Tirei"))
        assertTrue(list.isEmpty())
    }

    @Test fun botPelaConversa() {
        // 1.4.0: o bot existe. Ligar e retomar só abrem a tela (a digital é lá); comprar não faz parte dele.
        book = book.open("wallet")
        assertTrue(ask("ligar o bot")!!.text.contains("digital"))
        assertEquals(WalletTab.BOT, WalletBus.tab.value)
        // sem carteira, comprar manda para Receber; com carteira, abre a aba Trocar preenchida (1.5.0)
        assertTrue(ask("comprar sol")!!.text.contains("ainda não há uma"))
        WalletBus.swapDraft.value = null
        assertTrue(askHas("comprar sol com 10 usdc")!!.text.contains("digital"))
        assertEquals(WalletTab.TROCAR, WalletBus.tab.value)
        assertEquals(SwapDraft(true, "10"), WalletBus.swapDraft.value)
        askHas("vender 0,1 sol"); assertEquals(SwapDraft(false, "0,1"), WalletBus.swapDraft.value)
        askHas("trocar 25 usdc por sol"); assertEquals(SwapDraft(true, "25"), WalletBus.swapDraft.value)
        askHas("comprar usdc"); assertEquals(SwapDraft(false, null), WalletBus.swapDraft.value)
        // de outro chat: a frase fechada abre a Wallet; frase solta não
        book = ChatBook.fresh()
        assertEquals("wallet", askHas("comprar 0,5 sol")!!.room)
        assertEquals(WalletTab.TROCAR, WalletBus.tab.value)
        book = ChatBook.fresh()
        assertNull(askHas("quero comprar oculos de sol amanha"))
        assertEquals("wallet", askHas("abrir trocar")!!.room)
        book = book.open("wallet")
        // pausar vale de qualquer chat e usa o que o Hélio devolve
        book = ChatBook.fresh()
        var paused = 0
        val r = WalletSkill.answer("pausar o bot", access(), pauseBot = { paused++; "Bot pausado." })!!
        assertEquals("Bot pausado.", r.text); assertEquals(1, paused)
        // regra pela conversa: só preenche
        WalletBus.botDraft.value = null
        val q = askHas("bot ganho 8 perda 4,5")!!
        assertEquals("wallet", q.room)
        assertEquals(WalletTab.BOT, WalletBus.tab.value)
        assertEquals(BotDraft("8", "4,5", null), WalletBus.botDraft.value)
        assertTrue(q.text.contains("nada liga sozinho"))
        WalletBus.botDraft.value = null
        askHas("proteger 0,5 sol ganho 10% perda 5%")
        assertEquals(BotDraft("10", "5", "0,5"), WalletBus.botDraft.value)
        // sem carteira: manda para Receber
        WalletBus.botDraft.value = null
        assertTrue(ask("bot ganho 8 perda 4")!!.text.contains("ainda não há uma"))
        assertNull(WalletBus.botDraft.value)
        // no Hélio Monitor não há bot que compra sozinho: a frase só explica, nada é montado
        book = ChatBook.fresh()
        WalletBus.stratDraft.value = null
        val st = askHas("cria um bot que compra 20 usdc de sol quando cair 7%")!!
        assertNull(st.room)
        assertNull(WalletBus.stratDraft.value)
        assertTrue(st.text.contains("não existe aqui"))
        // proteger (só vende) continua no bot antigo
        WalletBus.stratDraft.value = null; WalletBus.botDraft.value = null
        askHas("bot ganho 8 perda 4")
        assertNull(WalletBus.stratDraft.value); assertNotNull(WalletBus.botDraft.value)
        WalletBus.botDraft.value = null
        // pausar os bots vale de qualquer chat
        book = ChatBook.fresh()
        assertEquals("Bot pausado.", WalletSkill.answer("pausar os bots", access(), pauseBot = { "Bot pausado." })!!.text)
        // abrir o bot de outro chat
        book = ChatBook.fresh()
        assertEquals("wallet", askHas("abrir o bot")!!.room)
        assertEquals(WalletTab.BOT, WalletBus.tab.value)
        // fora da Wallet, frase comum com "bot" não é com ela
        book = ChatBook.fresh()
        assertNull(ask("esse bot do telegram é seguro?"))
    }

    private fun askHas(s: String) = WalletSkill.answer(s, access(), hasWallet = { true })?.also { r -> r.room?.let { book = book.open(it) } }

    @Test fun enviarPelaConversaSoPreencheATela() {
        WalletBus.sendDraft.value = null
        // sem carteira: manda para Receber
        book = book.open("wallet")
        assertTrue(ask("enviar 0,1 sol para o João")!!.text.contains("Ainda não há carteira"))
        assertEquals(WalletTab.RECEBER, WalletBus.tab.value)
        // com carteira: abre Enviar preenchido, de qualquer chat
        book = ChatBook.fresh()
        val r = askHas("enviar 0,25 sol para $addr")!!
        assertEquals("wallet", r.room)
        assertTrue(r.text.contains("digital"))
        assertEquals(WalletTab.ENVIAR, WalletBus.tab.value)
        val d = WalletBus.sendDraft.value!!
        assertEquals(com.coffeelabs.monitor.data.SendAsset.SOL, d.asset)
        assertEquals("0,25", d.amount)
        assertEquals(addr, d.to)
        askHas("mandar 10 usdc")
        assertEquals(com.coffeelabs.monitor.data.SendAsset.USDC, WalletBus.sendDraft.value!!.asset)
        assertEquals("10", WalletBus.sendDraft.value!!.amount)
        // dentro da Wallet, "enviar" sozinho abre a aba
        WalletBus.tab.value = WalletTab.GRAFICO
        askHas("enviar")
        assertEquals(WalletTab.ENVIAR, WalletBus.tab.value)
        // fora dela, "enviar mensagem" não é da Wallet
        book = ChatBook.fresh()
        assertNull(askHas("enviar mensagem para o joão"))
    }

    @Test fun fraseSecretaNuncaPelaConversa() {
        book = book.open("wallet")
        for (q in listOf("guardar a semente", "ver frase secreta", "mostrar a seed", "chave privada")) {
            val r = ask(q)!!
            assertEquals(q, WalletTab.RECEBER, WalletBus.tab.value)
            assertFalse(q, r.text.contains("abandon"))
        }
        assertTrue(ask("criar carteira")!!.text.contains("Criar carteira"))
        assertTrue(ask("importar carteira")!!.text.contains("nunca aqui na conversa"))
        assertTrue(ask("restaurar do drive")!!.text.contains("Restaurar do Drive"))
        // com carteira no celular as respostas mudam
        val has = { s: String -> WalletSkill.answer(s, RoomsAccess(book = { book }, apply = { book = it }, locked = false, lock = { }), hasWallet = { true })!!.text }
        assertTrue(has("ver frase secreta").contains("digital"))
        assertTrue(has("criar carteira").contains("Já existe"))
        assertTrue(has("apagar carteira").contains("Tirar a carteira"))
        assertTrue(has("receber").contains("QR"))
    }

    @Test fun receberDeQualquerChat() {
        assertEquals("wallet", ask("receber sol")!!.room)
        assertEquals(WalletTab.RECEBER, WalletBus.tab.value)
        book = ChatBook.fresh()
        WalletBus.tab.value = WalletTab.GRAFICO
        assertEquals("wallet", ask("meu endereço solana")!!.room)
        assertEquals(WalletTab.RECEBER, WalletBus.tab.value)
        book = ChatBook.fresh()
        assertNull(ask("receber"))
        assertNull(ask("vou receber visita hoje"))
    }

    @Test fun pedidoDeFaseFuturaAbreAAbaDela() {
        book = book.open("wallet")
        askHas("enviar 0,1 sol para o João"); assertEquals(WalletTab.ENVIAR, WalletBus.tab.value)
        ask("ligar o bot"); assertEquals(WalletTab.BOT, WalletBus.tab.value)
        askHas("comprar sol"); assertEquals(WalletTab.TROCAR, WalletBus.tab.value)
        ask("receber sol"); assertEquals(WalletTab.RECEBER, WalletBus.tab.value)
        ask("guardar a semente"); assertEquals(WalletTab.RECEBER, WalletBus.tab.value)
        assertEquals(listOf(true, true, true, true, true, true, true), WalletTab.values().map { it.ready })
        assertEquals(listOf(1, 2, 3, 4, 1, 4, 5), WalletTab.values().map { it.phase })
        // 1.3.1: o saldo vem primeiro e o gráfico fica antes do bot
        assertEquals(listOf(WalletTab.SALDO, WalletTab.RECEBER, WalletTab.ENVIAR, WalletTab.TROCAR, WalletTab.GRAFICO, WalletTab.BOT, WalletTab.ETH), WalletTab.values().toList())
        ask("saldo na rede ethereum"); assertEquals(WalletTab.ETH, WalletBus.tab.value)
        ask("meu endereço na base"); assertEquals(WalletTab.ETH, WalletBus.tab.value)
        ask("receber eth"); assertEquals(WalletTab.ETH, WalletBus.tab.value)
        ask("receber sol"); assertEquals(WalletTab.RECEBER, WalletBus.tab.value)
        // 1.12.2: extrato da Ethereum e da Base
        askHas("extrato da base"); assertEquals(WalletTab.SALDO, WalletBus.tab.value)
        assertEquals(com.coffeelabs.monitor.data.EvmNet.BASE to com.coffeelabs.monitor.data.EvmAsset.ETH, WalletBus.evmExtrato.value)
        askHas("extrato do usdc na ethereum")
        assertEquals(com.coffeelabs.monitor.data.EvmNet.ETHEREUM to com.coffeelabs.monitor.data.EvmAsset.USDC, WalletBus.evmExtrato.value)
        askHas("extrato do sol"); assertEquals(null, WalletBus.evmExtrato.value)
    }

    @Test fun extratoPorMoeda() {
        book = ChatBook.fresh()
        val r = askHas("extrato do usdc")!!
        assertEquals("wallet", r.room)
        assertEquals(WalletTab.SALDO, WalletBus.tab.value)
        assertEquals(com.coffeelabs.monitor.data.SendAsset.USDC, WalletBus.extrato.value)
        WalletBus.tab.value = WalletTab.GRAFICO
        askHas("extrato")
        assertEquals(WalletTab.SALDO, WalletBus.tab.value)
        assertEquals(com.coffeelabs.monitor.data.SendAsset.SOL, WalletBus.extrato.value)
        askHas("entradas e saídas do usdc")
        assertEquals(com.coffeelabs.monitor.data.SendAsset.USDC, WalletBus.extrato.value)
        // sem carteira: manda criar
        assertTrue(ask("extrato")!!.text.contains("Receber"))
        // fora da Wallet, "extrato" sozinho é de outro assunto (banco, etc.)
        book = ChatBook.fresh()
        assertNull(askHas("extrato"))
    }

    @Test fun foraDaWalletNaoPegaFraseComum() {
        for (q in listOf("saldo", "gráfico", "1h", "atualizar", "sol hoje", "como está o tempo com sol?", "enviar mensagem", "gráfico da bateria")) {
            assertNull(q, ask(q))
        }
    }

    @Test fun walletApagada() {
        // 1.18.0: a Wallet não tem mais a opção de apagar; quem apagou antes fica sem ela
        assertTrue(book.delete("wallet").rooms.any { it.id == "wallet" })
        book = book.copy(rooms = book.rooms.filter { it.id != "wallet" })
        assertTrue(ask("wallet")!!.text.contains("novo chat Wallet"))
        assertNotNull(ask("gráfico do sol"))
    }
}

class WalletTrancaTest {
    /** 2.1.0: trancar esconde os valores de novo e esquece o total lido. */
    @org.junit.Test fun trancarEscondeTudo() {
        WalletBus.unlocked.value = true
        WalletBus.hideValues.value = false
        WalletBus.total.value = "R$ 10,00"
        WalletBus.lock()
        org.junit.Assert.assertFalse(WalletBus.unlocked.value)
        org.junit.Assert.assertTrue(WalletBus.hideValues.value)
        org.junit.Assert.assertNull(WalletBus.total.value)
    }
}
