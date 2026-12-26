package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBookTest {
    private val fresh = ChatBook.fresh()

    @Test fun comecaNoGeralComOsChatsDeFabrica() {
        assertEquals("geral", fresh.room.id)
        assertEquals(listOf("Geral", "Casa", "Segurança", "Storm", "Firewall", "Storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), fresh.rooms.map { it.name })
    }

    @Test fun geralNaoGuardaNada() {
        assertNull(fresh.remember("o portão abre com o controle azul").first)
        assertTrue(fresh.say(true, "oi", 1L).room.log.isEmpty())
    }

    @Test fun cadaChatTemAPropriaMemoria() {
        val casa = fresh.open("casa").remember("a TV da sala é o aparelho 6").first!!
        assertEquals(1, casa.room.facts.size)
        assertTrue(casa.open("storm").room.facts.isEmpty())
        assertEquals(1, casa.open("storm").open("casa").room.facts.size)
    }

    @Test fun naoGuardaSegredoNemRepetido() {
        val casa = fresh.open("casa")
        assertNull(casa.remember("meu token é ghp_abcdefghijklmnopqrstu").first)
        assertNull(casa.remember("cartão 4111 1111 1111 1111").first)
        val one = casa.remember("Rotina da noite às 23h").first!!
        assertNull(one.remember("rotina da noite as 23h").first)
        assertNotNull(one.remember("o técnico vem na terça").first)
    }

    @Test fun limiteDeLembrancasEFalas() {
        var b = fresh.open("casa")
        repeat(ChatBook.MAX_FACTS) { b = b.remember("lembrança número $it do teste").first!! }
        assertNull(b.remember("mais uma lembrança além do limite").first)
        repeat(ChatBook.MAX_LINES + 30) { b = b.say(it % 2 == 0, "fala $it", it.toLong()) }
        assertEquals(ChatBook.MAX_LINES, b.room.log.size)
        assertEquals("fala ${ChatBook.MAX_LINES + 29}", b.room.log.last().text)
    }

    @Test fun esquecerUmETudo() {
        var b = fresh.open("casa").remember("primeira coisa aqui").first!!.remember("segunda coisa aqui").first!!
        b = b.forget(1).first!!
        assertEquals(listOf("segunda coisa aqui"), b.room.facts)
        assertNull(b.forget(5).first)
        assertTrue(b.forgetAll().room.facts.isEmpty())
    }

    @Test fun criarRenomearApagar() {
        val (b, why) = fresh.create("trabalho")
        assertNull(why)
        assertEquals("Trabalho", b!!.room.name)
        assertNull(b.create("TRABALHO").first)
        assertNull(b.create("x").first)
        val r = b.rename(b.room.id, "Serviço").first!!
        assertEquals("Serviço", r.room.name)
        // o Geral também muda de nome (continua sendo o chat sem memória)
        assertEquals("Dia a dia", r.rename("geral", "Dia a dia").first!!.rooms.first { it.id == "geral" }.name)
        assertNull(r.rename("geral", "serviço").first)            // nome de outro chat
        assertNull(r.rename("nao-existe", "Outro").first)
        val d = r.delete(r.room.id)
        assertEquals("geral", d.room.id)
        assertEquals(13, d.rooms.size)
        assertEquals(13, d.delete("geral").rooms.size)
        assertEquals(13, d.delete("manual").rooms.size) // o Manual é fixo
    }

    @Test fun limiteDeChats() {
        var b = fresh
        // o Manual e o chat dos sites (fixos) não contam no limite
        repeat(ChatBook.MAX_ROOMS - fresh.rooms.count { it.id !in setOf("manual", "usbc", "fundos", "alertas", "earth") }) { b = b.create("Chat extra $it").first!! }
        assertEquals(ChatBook.MAX_ROOMS, b.rooms.count { it.id !in setOf("manual", "usbc", "fundos", "alertas", "earth") })
        assertNull(b.create("Mais um").first)
    }

    @Test fun achaPeloNomeFalado() {
        assertEquals("seguranca", fresh.find("segurança")?.id)
        assertEquals("seguranca", fresh.find("da seguranca")?.id)
        assertEquals("firewall", fresh.find("fire")?.id)
        assertEquals("storage", fresh.find("stora")?.id)
        assertNull(fresh.find("gpt e bom"))
    }

    @Test fun lembraQuandoAPerguntaBate() {
        val b = fresh.open("casa").remember("a senha do portão está com o Carlos").first!!.remember("o técnico da internet vem na terça").first!!
        assertEquals("a senha do portão está com o Carlos", b.recall("com quem está a senha do portão?"))
        assertEquals("o técnico da internet vem na terça", b.recall("quando o tecnico vem?")?.takeIf { true } ?: b.recall("quando vem o tecnico da internet"))
        assertNull(b.recall("como está a bateria?"))
        assertNull(b.open("storm").recall("com quem está a senha do portão?"))
    }

    @Test fun pedidoDeTrocaNaoFicaNoChatAntigo() {
        val b = fresh.open("casa").say(true, "oi", 1).say(false, "olá", 2).say(true, "abrir chat pesquisas", 3)
        assertEquals(2, b.dropDangling().room.log.size)
        assertEquals(2, b.dropDangling().dropDangling().room.log.size)
    }

    @Test fun gravaELeDeVolta() {
        val b = fresh.create("Trabalho").first!!.remember("reunião toda segunda às 9h").first!!.say(true, "oi \"helio\"", 5).say(false, "olá", 6)
        val back = ChatBook.fromJson(b.toJson())
        assertEquals("geral", back.room.id) // sempre abre no Geral
        val t = back.open("trabalho").room
        assertEquals(listOf("reunião toda segunda às 9h"), t.facts)
        // 1.0.0: o chat recomeça limpo e a conversa de antes vai para as últimas conversas
        assertTrue(t.log.isEmpty())
        assertEquals(listOf("oi \"helio\"", "olá"), t.past.single().lines.map { it.text })
        assertTrue(t.past.single().lines.first().fromUser)
        assertEquals(5L, t.past.single().time)
        // e as últimas conversas também voltam do arquivo
        val again = ChatBook.fromJson(back.open("trabalho").toJson()).rooms.first { it.id == "trabalho" }
        assertEquals("oi \"helio\"", again.past.single().title)
        assertEquals(14, back.rooms.size)
    }

    @Test fun chatRecomecaLimpoEGuardaAConversa() {
        val b = fresh.open("casa").say(true, "quem está no wi-fi?", 10).say(false, "3 aparelhos", 11)
        val voltou = b.open("geral").open("casa").room
        assertTrue(voltou.log.isEmpty())
        assertEquals("quem está no wi-fi?", voltou.past.first().title)
        // conversa só com fala do Hélio não vira lembrança
        val soHelio = fresh.open("casa").say(false, "Chat Casa.", 1).open("geral").open("casa").room
        assertTrue(soHelio.log.isEmpty() && soHelio.past.isEmpty())
        // o Geral nunca guarda conversas
        assertTrue(fresh.say(true, "oi", 1).open("casa").open("geral").room.past.isEmpty())
    }

    @Test fun reabreEApagaConversaAntiga() {
        var b = fresh.open("casa").say(true, "primeira", 1).open("geral").open("casa").say(true, "segunda", 2)
        b = b.reopen(0)
        assertEquals("primeira", b.room.log.first().text)
        assertEquals("segunda", b.room.past.single().title)
        b = b.dropPast(0)
        assertTrue(b.room.past.isEmpty())
        assertEquals(b, b.reopen(5))
        // no máximo 10 por chat, a mais nova primeiro
        var c = fresh.open("casa")
        for (i in 1..12) c = c.say(true, "pergunta $i", i.toLong()).open("geral").open("casa")
        assertEquals(ChatBook.MAX_PAST, c.room.past.size)
        assertEquals("pergunta 12", c.room.past.first().title)
    }

    @Test fun arquivoAntigoGanhaOStormUmaVez() {
        // arquivo de antes do Storm (v1): cinco chats de fábrica + um seu
        val old = """{"v":1,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa","f":["a TV é o aparelho 6"]},{"id":"seguranca","n":"Segurança"},{"id":"pesquisas","n":"Pesquisas"},{"id":"github","n":"GitHub"},{"id":"trabalho","n":"Trabalho"}]}"""
        val up = ChatBook.fromJson(old)
        assertEquals(listOf("Geral", "Casa", "Segurança", "Pesquisas", "GitHub", "Trabalho", "Storm", "Firewall", "Storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        assertEquals(listOf("a TV é o aparelho 6"), up.open("casa").room.facts) // nada do que já existia muda
        // você apagou o Storm: gravado na versão nova, ele não volta sozinho
        val gone = ChatBook.fromJson(up.delete("storm").toJson())
        assertFalse(gone.rooms.any { it.id == "storm" })
        assertTrue(gone.rooms.any { it.id == "firewall" })
    }

    @Test fun arquivoDeAntesDoFirewallGanhaOChatUmaVez() {
        // arquivo já com o Storm (v2): só o Firewall chega, no fim, e nada do que existia muda
        val v2 = """{"v":2,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa","f":["a TV é o aparelho 6"]},{"id":"storm","n":"Storm"}]}"""
        val up = ChatBook.fromJson(v2)
        assertEquals(listOf("Geral", "Casa", "Storm", "Firewall", "Storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        assertEquals(listOf("a TV é o aparelho 6"), up.open("casa").room.facts)
        // quem apagou o Storm na v2 não ganha ele de volta
        assertEquals(listOf("Geral", "Firewall", "Storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), ChatBook.fromJson("""{"v":2,"rooms":[{"id":"geral","n":"Geral"}]}""").rooms.map { it.name })
        // você apagou o Firewall: gravado na versão nova, ele não volta sozinho
        assertFalse(ChatBook.fromJson(up.delete("firewall").toJson()).rooms.any { it.id == "firewall" })
        // já existe um chat seu chamado Firewall: fica o seu
        assertEquals(listOf("Geral", "firewall", "Storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), ChatBook.fromJson("""{"v":2,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"firewall"}]}""").rooms.map { it.name })
    }

    @Test fun arquivoDeAntesDoStorageGanhaOChatUmaVez() {
        // arquivo já com Storm e Firewall (v3): só o Storage chega, no fim, e nada do que existia muda
        val v3 = """{"v":3,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa","f":["a TV é o aparelho 6"]},{"id":"firewall","n":"Firewall"}]}"""
        val up = ChatBook.fromJson(v3)
        assertEquals(listOf("Geral", "Casa", "Firewall", "Storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        assertEquals(listOf("a TV é o aparelho 6"), up.open("casa").room.facts)
        assertEquals("storage", up.find("storage")?.id)
        // quem apagou o Firewall na v3 não ganha ele de volta
        assertEquals(listOf("Geral", "Storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), ChatBook.fromJson("""{"v":3,"rooms":[{"id":"geral","n":"Geral"}]}""").rooms.map { it.name })
        // você apagou o Storage: gravado na versão nova, ele não volta sozinho
        assertFalse(ChatBook.fromJson(up.delete("storage").toJson()).rooms.any { it.id == "storage" })
        // já existe um chat seu chamado Storage: fica o seu
        assertEquals(listOf("Geral", "storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), ChatBook.fromJson("""{"v":3,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"storage"}]}""").rooms.map { it.name })
        // 12 chats (o limite): o Storage não entra
        val full = (1..12).joinToString(",") { """{"id":"c$it","n":"Chat $it"}""" }
        assertFalse(ChatBook.fromJson("""{"v":3,"rooms":[{"id":"geral","n":"Geral"},$full]}""").rooms.any { it.id == "storage" })
    }

    @Test fun stormNaoEntraSeNaoCouberOuSeJaExiste() {
        // já existe um chat seu chamado Storm: fica o seu
        val mine = """{"v":1,"rooms":[{"id":"geral","n":"Geral"},{"id":"storm2","n":"storm","f":["meu chat"]}]}"""
        assertEquals(listOf("Geral", "storm", "Firewall", "Storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), ChatBook.fromJson(mine).rooms.map { it.name })
        // 12 chats (o limite): não entra mais nenhum
        val full = (1..12).joinToString(",") { """{"id":"c$it","n":"Chat $it"}""" }
        assertEquals(ChatBook.MAX_ROOMS, ChatBook.fromJson("""{"v":1,"rooms":[{"id":"geral","n":"Geral"},$full]}""").rooms.count { it.id !in setOf("manual", "usbc", "fundos", "alertas", "earth") })
    }

    @Test fun manualEhFixo() {
        assertEquals("manual", fresh.rooms.last().id)
        // arquivo de qualquer versão sem o Manual: ele aparece, no fim
        val old = ChatBook.fromJson("""{"v":7,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa"}]}""")
        assertEquals(listOf("Geral", "Casa", "USBc", "Fundos", "Alertas", "Earth", "Manual"), old.rooms.map { it.name })
        // apagar não tira, e gravado e lido de novo continua lá
        assertTrue(ChatBook.fromJson(old.delete("manual").toJson()).rooms.any { it.id == "manual" })
        // não guarda falas nem lembranças
        val inside = old.open("manual")
        assertTrue(inside.inManual)
        assertTrue(inside.say(true, "bateria", 1).room.log.isEmpty())
        assertNull(inside.remember("minha senha do wifi é x").first)
        // 13 chats seus + o Manual
        val full = (1..12).joinToString(",") { """{"id":"c$it","n":"Chat $it"}""" }
        val book = ChatBook.fromJson("""{"v":7,"rooms":[{"id":"geral","n":"Geral"},$full]}""")
        assertEquals(18, book.rooms.size) // + USBc, Fundos, Alertas e Earth, que chegam mesmo no limite (não contam nele)
        assertTrue(book.rooms.any { it.id == "manual" })
        // um chat seu chamado Manual: o fixo vira "Manual do Hélio"
        assertEquals(listOf("Geral", "manual", "USBc", "Fundos", "Alertas", "Earth", "Manual do Hélio"), ChatBook.fromJson("""{"v":7,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"manual"}]}""").rooms.map { it.name })
    }

    @Test fun arquivoDeAntesDoCampoGanhaOChatUmaVez() {
        // arquivo já com Storm, Firewall e Storage (v4): só o Campo chega, no fim, e nada do que existia muda
        val v4 = """{"v":4,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa","f":["a TV é o aparelho 6"]},{"id":"storage","n":"Storage"}]}"""
        val up = ChatBook.fromJson(v4)
        assertEquals(listOf("Geral", "Casa", "Storage", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        assertEquals(listOf("a TV é o aparelho 6"), up.open("casa").room.facts)
        assertEquals("campo", up.find("campo")?.id)
        // você apagou o Campo: gravado na versão nova, ele não volta sozinho
        assertFalse(ChatBook.fromJson(up.delete("campo").toJson()).rooms.any { it.id == "campo" })
        // já existe um chat seu chamado Campo: fica o seu
        assertEquals(listOf("Geral", "campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), ChatBook.fromJson("""{"v":4,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"campo"}]}""").rooms.map { it.name })
        // 12 chats (o limite): o Campo não entra
        val full = (1..12).joinToString(",") { """{"id":"c$it","n":"Chat $it"}""" }
        assertFalse(ChatBook.fromJson("""{"v":4,"rooms":[{"id":"geral","n":"Geral"},$full]}""").rooms.any { it.id == "campo" })
    }

    @Test fun arquivoDeAntesDaWalletGanhaOChatUmaVez() {
        // arquivo já com o Campo (v5): só a Wallet chega, no fim, e nada do que existia muda
        val v5 = """{"v":5,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa","f":["a TV é o aparelho 6"]},{"id":"campo","n":"Campo"}]}"""
        val up = ChatBook.fromJson(v5)
        assertEquals(listOf("Geral", "Casa", "Campo", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        assertEquals(listOf("a TV é o aparelho 6"), up.open("casa").room.facts)
        assertEquals("wallet", up.find("wallet")?.id)
        // 1.18.0: a Wallet não tem mais a opção de apagar
        assertTrue(ChatBook.fromJson(up.delete("wallet").toJson()).rooms.any { it.id == "wallet" })
        // já existe um chat seu chamado Wallet: fica o seu
        assertEquals(listOf("Geral", "wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), ChatBook.fromJson("""{"v":5,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"wallet"}]}""").rooms.map { it.name })
        // 12 chats (o limite): a Wallet não entra
        val full = (1..12).joinToString(",") { """{"id":"c$it","n":"Chat $it"}""" }
        assertFalse(ChatBook.fromJson("""{"v":5,"rooms":[{"id":"geral","n":"Geral"},$full]}""").rooms.any { it.id == "wallet" })
        // a Wallet não guarda falas no Geral: abrir e falar fica no chat dela
        assertEquals(1, up.open("wallet").say(true, "gráfico do sol", 1).room.log.size)
    }

    @Test fun chatsFixosNaoSaem() {
        // 1.18.0: Wallet, Bots training e Segurança dos sites não têm a opção de apagar
        for (id in listOf("wallet", "usbc", "fundos", "alertas", "earth", "geral", "manual")) {
            assertEquals(fresh.rooms.size, fresh.delete(id).rooms.size)
            assertTrue(ChatBook.isFixed(id))
        }
        assertFalse(ChatBook.isFixed("casa"))
        // arquivo de antes (v7): o chat dos sites chega uma vez, antes do Manual
        val up = ChatBook.fromJson("""{"v":7,"rooms":[{"id":"geral","n":"Geral"},{"id":"wallet","n":"Wallet"},{"id":"bots","n":"Bots training"}]}""")
        assertEquals(listOf("Geral", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        // gravado na versão nova: não duplica
        assertEquals(up.rooms.map { it.id }, ChatBook.fromJson(up.toJson()).rooms.map { it.id })
    }

    @Test fun chatOrfeuSaiuDaLista() {
        // 1.43.0: a música foi para o próprio Hélio, no chat inicial. Nenhum arquivo ganha mais o chat Orfeu.
        assertFalse(fresh.rooms.any { it.id == "orfeu" })
        val v8 = """{"v":8,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa","f":["a TV é o aparelho 6"]},{"id":"wallet","n":"Wallet"},{"id":"bots","n":"Bots training"},{"id":"sites","n":"Segurança dos sites"}]}"""
        val up = ChatBook.fromJson(v8)
        assertEquals(listOf("Geral", "Casa", "Wallet", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        assertEquals(listOf("a TV é o aparelho 6"), up.rooms.first { it.id == "casa" }.facts)
        // arquivo da 1.42.0 (v10) com o Orfeu de fábrica vazio: ele some, e gravado de novo não volta
        val v10 = """{"v":10,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa"},{"id":"orfeu","n":"Orfeu","a":"Música: a esfera dança com o que estiver tocando"},{"id":"sites","n":"Segurança dos sites"}]}"""
        val gone = ChatBook.fromJson(v10)
        assertEquals(listOf("Geral", "Casa", "USBc", "Fundos", "Alertas", "Earth", "Manual"), gone.rooms.map { it.name })
        assertFalse(ChatBook.fromJson(gone.toJson()).rooms.any { it.id == "orfeu" })
        // você tinha escrito algo no Orfeu: nada seu é apagado sem pedir. Ele fica como um chat comum, com as falas
        val used = """{"v":10,"rooms":[{"id":"geral","n":"Geral"},{"id":"orfeu","n":"Orfeu","l":[{"u":true,"t":"aumenta o som","h":5}]},{"id":"sites","n":"Segurança dos sites"}]}"""
        val kept = ChatBook.fromJson(used)
        assertEquals(listOf("Geral", "Orfeu", "USBc", "Fundos", "Alertas", "Earth", "Manual"), kept.rooms.map { it.name })
        assertEquals("aumenta o som", kept.rooms.first { it.id == "orfeu" }.log.single().text)
        // e pode ser apagado como qualquer chat seu
        assertFalse(ChatBook.isFixed("orfeu"))
        assertFalse(ChatBook.fromJson(kept.delete("orfeu").toJson()).rooms.any { it.id == "orfeu" })
        // com uma lembrança guardada nele, também fica
        assertTrue(ChatBook.fromJson("""{"v":10,"rooms":[{"id":"geral","n":"Geral"},{"id":"orfeu","n":"Orfeu","f":["gosto de som baixo à noite"]}]}""").rooms.any { it.id == "orfeu" })
        // um chat seu chamado Orfeu (outro id) continua seu
        assertEquals(listOf("Geral", "orfeu", "USBc", "Fundos", "Alertas", "Earth", "Manual"), ChatBook.fromJson("""{"v":8,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"orfeu"},{"id":"sites","n":"Segurança dos sites"}]}""").rooms.map { it.name })
    }

    @Test fun chatUsbcFixoChegaEmQualquerArquivo() {
        // 1.70.0: o USBc chega em qualquer arquivo, depois do API e antes do Manual, não conta no limite e não se apaga
        val up = ChatBook.fromJson("""{"v":12,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa"},{"id":"sites","n":"Segurança dos sites"}]}""")
        assertEquals(listOf("Geral", "Casa", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        assertEquals(up.rooms.size, up.delete("usbc").rooms.size)
        assertTrue(ChatBook.isFixed("usbc"))
        assertEquals("usbc", up.find("usbc")?.id)
        // gravado e lido de novo: não duplica
        assertEquals(up.rooms.map { it.id }, ChatBook.fromJson(up.toJson()).rooms.map { it.id })
        // um chat seu chamado USBc fica o seu; o fixo vira "USBc do Hélio"
        val mine = ChatBook.fromJson("""{"v":12,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"USBc"}]}""")
        assertTrue(mine.rooms.any { it.id == "meu" && it.name == "USBc" })
        assertEquals("USBc do Hélio", mine.rooms.first { it.id == "usbc" }.name)
    }

    @Test fun fundosChegaFixo() {
        // 1.88.0: o Fundos chega em qualquer arquivo, depois do BTC e antes do Manual, não conta no limite e não se apaga
        val up = ChatBook.fromJson("""{"v":14,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa"},{"id":"sites","n":"Segurança dos sites"}]}""")
        assertEquals(listOf("Geral", "Casa", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        assertEquals(up.rooms.size, up.delete("fundos").rooms.size)
        assertTrue(ChatBook.isFixed("fundos"))
        // um chat seu chamado Fundos fica o seu; o fixo vira "Fundos do Hélio"
        val mine = ChatBook.fromJson("""{"v":14,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"Fundos"}]}""")
        assertTrue(mine.rooms.any { it.id == "meu" && it.name == "Fundos" })
        assertEquals("Fundos do Hélio", mine.rooms.first { it.id == "fundos" }.name)
    }

    @Test fun earthChegaFixo() {
        // 2.5.0: o Earth chega em qualquer arquivo, depois dos Alertas e antes do Manual, não conta no limite e não se apaga
        val up = ChatBook.fromJson("""{"v":15,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa"}]}""")
        assertEquals(listOf("Alertas", "Earth", "Manual"), up.rooms.map { it.name }.takeLast(3))
        assertEquals(up.rooms.size, up.delete("earth").rooms.size)
        assertTrue(ChatBook.isFixed("earth") && "earth" in ChatBook.OUTSIDE_LIMIT)
        val mine = ChatBook.fromJson("""{"v":15,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"Earth"}]}""")
        assertTrue(mine.rooms.any { it.id == "meu" && it.name == "Earth" })
        assertEquals("Earth do Hélio", mine.rooms.first { it.id == "earth" }.name)
    }

    @Test fun alertasChegaFixo() {
        // 1.106.0: o Alertas chega em qualquer arquivo, depois dos Jogos e antes do Manual, não conta no limite e não se apaga
        val up = ChatBook.fromJson("""{"v":15,"rooms":[{"id":"geral","n":"Geral"},{"id":"casa","n":"Casa"},{"id":"sites","n":"Segurança dos sites"}]}""")
        assertEquals(listOf("Geral", "Casa", "USBc", "Fundos", "Alertas", "Earth", "Manual"), up.rooms.map { it.name })
        assertEquals(up.rooms.size, up.delete("alertas").rooms.size)
        assertTrue(ChatBook.isFixed("alertas"))
        assertTrue("alertas" in ChatBook.OUTSIDE_LIMIT)
        // as conversas que já estavam no chat continuam (o arquivo guardado vence o de fábrica)
        val kept = ChatBook.fromJson("""{"v":15,"rooms":[{"id":"geral","n":"Geral"},{"id":"alertas","n":"Alertas","d":"meu texto"}]}""")
        assertEquals(1, kept.rooms.count { it.id == "alertas" })
        // um chat seu chamado Alertas fica o seu; o fixo vira "Alertas do Hélio"
        val mine = ChatBook.fromJson("""{"v":15,"rooms":[{"id":"geral","n":"Geral"},{"id":"meu","n":"Alertas"}]}""")
        assertTrue(mine.rooms.any { it.id == "meu" && it.name == "Alertas" })
        assertEquals("Alertas do Hélio", mine.rooms.first { it.id == "alertas" }.name)
    }
}
