package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.store.StoreCluster
import com.coffeelabs.monitor.store.StoreLogic
import com.coffeelabs.monitor.store.StoreRow
import com.coffeelabs.monitor.store.StoreStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreSkillTest {
    private val min = 60_000L
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val now = 1_800_000_000_000L
    private val zone = java.util.TimeZone.getTimeZone("GMT-03:00")
    // 2027-01-15 05:00 em Brasília: "hoje" começou há 5 horas
    private val today = StoreLogic.dayStart(now, -3 * hour)

    private var on = true
    private var locked = false
    private var room: String? = "storage"
    private var rows = listOf(
        StoreRow(1, now - 3 * day, StoreLogic.GITHUB, "gh", 1, "Alguém baixou o código"),
        StoreRow(6, now - 26 * hour, StoreLogic.APPS, "install", 0, "App instalado: Instagram"),
        StoreRow(7, now - 25 * hour, StoreLogic.TREINO, StoreLogic.KIND_TRAIN, 0, StoreLogic.trainTitle("qm ta no wifi", "quem está no meu wifi", "joinha"), mapOf("frase" to "qm ta no wifi", "origem" to "joinha")),
        StoreRow(2, now - 2 * hour, StoreLogic.BLUETOOTH, "bt", 1, "Bluetooth novo: Fone X"),
        StoreRow(3, now - 2 * hour + 2 * min, StoreLogic.FIREWALL, "fw", 2, "Firewall barrou Instagram"),
        StoreRow(4, now - hour, StoreLogic.SISTEMA, StoreLogic.KIND_SAMPLE, 0, "Bateria 80% · 30,0 °C · RAM 60%"),
        StoreRow(5, now - 30 * min, StoreLogic.REDE, "lan", 0, "Aparelho novo no Wi-Fi"),
    )
    private var asked = mutableListOf<Triple<String?, Long, Int>>()
    private var ranges = mutableListOf<Pair<Long, Long>>()
    private var notes = mutableListOf<String>()

    private fun access() = StoreAccess(
        locked = locked, on = on, resume = { on = true },
        stats = { StoreStats(rows.size, rows.count { it.ts >= today }, rows.minOfOrNull { it.ts }, 40_960L, rows.groupBy { it.source }.map { it.key to it.value.size }) },
        recent = { src, since, limit ->
            asked += Triple(src, since, limit)
            rows.filter { (src == null || it.source == src) && it.ts >= since && (StoreLogic.keepsRoutine(src) || !StoreLogic.routine(it.kind)) }.sortedByDescending { it.ts }.take(limit)
        },
        range = { from, to, limit -> ranges += from to to; rows.filter { it.ts >= from && it.ts < to && !StoreLogic.routine(it.kind) }.sortedByDescending { it.ts }.take(limit) },
        search = { term, limit -> rows.filter { StoreLogic.matches(it, term) }.sortedByDescending { it.ts }.take(limit) },
        note = { text -> if (on) { notes += text; rows = rows + StoreRow(99, now, StoreLogic.NOTAS, StoreLogic.KIND_NOTE, 0, text) }; on },
        clusters = { since -> StoreLogic.clusters(rows.filter { it.ts >= since }) },
        now = { now }, zone = zone, room = room,
    )

    /** Pedido feito de dentro do chat Storage. */
    private fun inRoom(s: String): Reply? { room = null; return StoreSkill.answer(s, access(), StoreSkill.ROOM) }
    /** Pedido feito de outro chat. */
    private fun away(s: String): Reply? { room = "storage"; return StoreSkill.answer(s, access(), "geral") }

    @Test fun foraDoChatSoRespondeQuandoDizStorage() {
        listOf("hoje", "ultimos registros", "cruzamentos", "pausar gravação", "limpar dados", "registros do firewall", "ajuda", "status", "parar", "apagar tudo", "firewall", "como está a bateria?").forEach {
            assertNull(it, away(it))
        }
        listOf("storage", "Storage", "abrir storage", "hélio, como está o storage?", "ver o storage").forEach {
            val r = away(it)
            assertNotNull(it, r)
            assertEquals(it, "Storage", r!!.card?.title)
            // a resposta leva para o chat Storage
            assertEquals(it, "storage", r.room)
        }
        // sem o módulo de dados ligado na conversa, a frase segue para as outras habilidades
        assertNull(StoreSkill.answer("storage", null, "geral"))
    }

    @Test fun dentroDoChatBastaOPedidoEOQueNaoEDeleSegueAdiante() {
        assertEquals("Entrou hoje", inRoom("hoje")!!.card!!.title)
        assertEquals("Últimos registros", inRoom("últimos registros")!!.card!!.title)
        assertEquals("Cruzamentos", inRoom("cruzamentos")!!.card!!.title)
        assertEquals("Storage", inRoom("status")!!.card!!.title)
        assertNull(inRoom("hoje")!!.room) // já está no chat
        // perguntas comuns feitas dentro do chat Storage não são sequestradas
        listOf("vai chover hoje?", "como está a bateria?", "parar", "firewall", "apagar tudo", "abrir chat casa", "limpar conversa", "tocar música", "quem está no meu wifi?").forEach {
            assertNull(it, inRoom(it))
        }
    }

    @Test fun estadoMostraNumerosEOrigens() {
        val r = away("storage")!!
        assertTrue(r.text, "7 registro(s) guardado(s), 4 de hoje" in r.text)
        val rows = r.card!!.rows.toMap()
        assertEquals("ligada", rows["Gravação automática"])
        assertEquals("1", rows["🧱 Firewall"])
        assertEquals("1", rows["🐙 GitHub"])
        assertTrue(rows.containsKey("Desde") && rows.containsKey("Espaço no celular"))
        assertEquals(Tone.GOOD, r.card!!.tone)
        assertEquals(listOf("storage hoje", "storage cruzamentos", null), r.actions.map { if (it.kind == ChatAction.Kind.ASK) it.query else null })
        // pausar é pela digital: o botão é do tipo que passa pela confirmação
        assertTrue(r.actions.any { it.kind == ChatAction.Kind.FILES && it.query == StoreSkill.PAUSE && it.danger })
        // os botões da resposta funcionam de qualquer chat
        r.actions.filter { it.kind == ChatAction.Kind.ASK }.forEach { assertNotNull(it.query, away(it.query!!)) }
    }

    @Test fun vazioExplicaComoEnche() {
        rows = emptyList()
        val r = away("storage")!!
        assertTrue(r.text, "Ainda não guardei nada" in r.text)
        assertNull(r.card)
        assertTrue(inRoom("últimos registros")!!.text.startsWith("Ainda não há registros no Storage."))
        assertTrue(inRoom("hoje")!!.text.startsWith("Hoje ainda não entrou nenhum aviso."))
        assertEquals("O Storage já está vazio.", away("limpar storage")!!.text)
        on = false
        assertTrue(away("storage")!!.actions.single().query == "retomar storage")
    }

    @Test fun hojeEUltimosNaoTrazemRotina() {
        val hoje = away("storage hoje")!!
        assertEquals(listOf("Aparelho novo no Wi-Fi", "🔴 Firewall barrou Instagram", "🟡 Bluetooth novo: Fone X"), hoje.card!!.rows.map { it.second })
        assertEquals(Triple<String?, Long, Int>(null, today, 15), asked.last())
        assertEquals(Tone.BAD, hoje.card!!.tone)
        assertTrue(hoje.card!!.rows.first().first.endsWith("· 📶 Rede"))
        listOf("o que entrou no storage hoje", "registros de hoje no storage", "o que entrou hoje no storage").forEach { assertEquals(it, "Entrou hoje", away(it)!!.card!!.title) }
        val ult = away("storage últimos")!!
        // o par de treino e a amostra são rotina: não aparecem aqui
        assertEquals(5, ult.card!!.rows.size)
        assertEquals(0L, asked.last().second)
        assertTrue(ult.text, ult.text.startsWith("5 registro(s)."))
    }

    @Test fun porOrigem() {
        mapOf(
            "storage firewall" to "🧱 Firewall", "storage do wifi" to "📶 Rede", "registros do firewall no storage" to "🧱 Firewall",
            "storage github" to "🐙 GitHub", "helio, registros do bluetooth no storage" to "🔷 Bluetooth", "storage sistema" to "📱 Sistema",
        ).forEach { (q, title) -> assertEquals(q, title, away(q)!!.card!!.title) }
        // a origem Sistema traz as amostras
        assertEquals(StoreLogic.SISTEMA, asked.last().first)
        assertEquals("Bateria 80% · 30,0 °C · RAM 60%", away("storage sistema")!!.card!!.rows.single().second)
        assertEquals("🧱 Firewall", inRoom("registros do firewall")!!.card!!.title)
        assertEquals("📶 Rede", inRoom("dados da rede")!!.card!!.title)
        // origem que não existe: dentro do chat segue adiante; com "storage" na frase, mostra o estado
        assertNull(inRoom("registros do instagram"))
        assertEquals("Storage", away("storage do instagram")!!.card!!.title)
        rows = rows.filter { it.source != StoreLogic.GITHUB }
        assertEquals("Ainda não há registros de GitHub no Storage.", away("storage github")!!.text)
    }

    @Test fun cruzamentos() {
        val r = away("storage cruzamentos")!!
        assertEquals(1, r.card!!.rows.size)
        val (when_, what) = r.card!!.rows.single()
        assertTrue(when_, when_.endsWith("· Bluetooth + Firewall"))
        assertEquals("🔴 Bluetooth novo: Fone X → Firewall barrou Instagram", what)
        assertTrue(r.text, "1 momento(s) nas últimas 24 horas" in r.text && "1 com alerta grave" in r.text)
        assertEquals(Tone.BAD, r.card!!.tone)
        listOf("cruzamentos do storage", "cruzar dados do storage", "storage cruzar").forEach { assertEquals(it, "Cruzamentos", away(it)!!.card!!.title) }
        assertTrue("nos últimos 7 dias" in away("storage cruzamentos da semana")!!.text)
        assertTrue("nos últimos 7 dias" in inRoom("cruzamentos dos últimos 7 dias")!!.text)
        // nada junto: diz que é o normal e oferece a semana
        rows = rows.filter { it.source != StoreLogic.FIREWALL }
        val none = inRoom("cruzamentos")!!
        assertNull(none.card)
        assertTrue(none.text, "Esse é o normal" in none.text)
        assertEquals("storage cruzamentos da semana", none.actions.single().query)
        assertTrue(inRoom("cruzamentos da semana")!!.actions.isEmpty())
    }

    @Test fun pausarELimparPedemADigitalERetomarEDireto() {
        listOf("pausar storage", "pausar gravação do storage", "desligar a gravação automática do storage", "parar coleta do storage").forEach {
            val r = away(it)!!
            assertEquals(it, StoreSkill.PAUSE, r.actions.single().query)
            assertEquals(it, ChatAction.Kind.FILES, r.actions.single().kind)
            assertTrue(it, on) // nada muda antes da digital
        }
        assertEquals(StoreSkill.PAUSE, inRoom("pausar gravação")!!.actions.single().query)
        listOf("limpar storage", "apagar o storage", "zerar storage", "apagar tudo do storage", "limpar os registros do storage").forEach {
            val r = away(it)!!
            assertEquals(it, StoreSkill.CLEAR, r.actions.single().query)
            assertTrue(it, r.actions.single().danger && "7 registro(s)" in r.text)
        }
        assertEquals(StoreSkill.CLEAR, inRoom("apagar registros")!!.actions.single().query)
        assertEquals(StoreSkill.CLEAR, inRoom("limpar todos os dados")!!.actions.single().query)
        // já ligada: retomar não faz nada
        assertTrue("já está ligada" in away("retomar storage")!!.text)
        on = false
        assertTrue("já está pausada" in away("pausar storage")!!.text)
        assertTrue(away("storage")!!.text.startsWith("⏸️ Gravação pausada."))
        assertTrue(away("storage hoje")!!.text.endsWith("A gravação está pausada."))
        assertFalse(on)
        assertTrue("ligada de novo" in inRoom("retomar gravação")!!.text)
        assertTrue(on)
        on = false
        assertTrue("ligada de novo" in away("ligar storage")!!.text)
        assertTrue(on)
        // "voltar pro storage" é abrir o chat, não ligar a gravação
        on = false
        assertEquals("Storage", away("voltar pro storage")!!.card!!.title)
        assertFalse(on)
    }

    @Test fun trancadoNaoMostraNemMuda() {
        locked = true
        on = false
        listOf("storage", "storage hoje", "storage firewall", "storage cruzamentos", "limpar storage", "pausar storage", "retomar storage").forEach {
            room = null
            val r = StoreSkill.answer(it, access(), "geral")!!
            assertTrue(it, "trancado" in r.text)
            assertEquals(it, ChatAction.Kind.MEM_UNLOCK, r.actions.single().kind)
            assertNull(it, r.card)
            assertNull(it, r.room)
        }
        assertFalse(on)
        assertTrue(asked.isEmpty())
        assertTrue("trancado" in StoreSkill.hello(access()).text)
    }

    @Test fun boasVindasEAjuda() {
        room = null
        val h = StoreSkill.hello(access())
        assertTrue(h.text, h.text.startsWith("Chat Storage."))
        assertEquals("Storage", h.card!!.title)
        val a = inRoom("ajuda")!!
        assertEquals("O que pedir aqui", a.card!!.title)
        assertEquals("O que pedir aqui", away("storage ajuda")!!.card!!.title)
        // o que a ajuda ensina funciona de dentro do chat
        a.card!!.rows.map { it.first }.forEach { assertNotNull(it, StoreSkill.note(it, access(), StoreSkill.ROOM) ?: inRoom(it)) }
    }

    @Test fun paresDeTreinoEntramComoOrigemPropria() {
        val r = away("storage treino")!!
        assertEquals("🎓 Treino", r.card!!.title)
        assertEquals("👍 \"qm ta no wifi\" → quem está no meu wifi", r.card!!.rows.single().second)
        listOf("storage pares de treino", "storage dos pares", "registros do treino no storage").forEach { assertEquals(it, "🎓 Treino", away(it)!!.card!!.title) }
        assertEquals("🎓 Treino", inRoom("registros do treino")!!.card!!.title)
        assertEquals("1", away("storage")!!.card!!.rows.toMap()["🎓 Treino"])
        // par de treino é rotina: não entra em "hoje"/"últimos" nem vira cruzamento com um aviso
        assertTrue(StoreLogic.routine(StoreLogic.KIND_TRAIN))
        assertEquals("❓ \"abre o treco\" (sem resposta)", StoreLogic.trainTitle("abre o treco", null, "sem_resposta"))
        assertEquals("✏️ \"bat\" → como está a bateria", StoreLogic.trainTitle("bat", "como está a bateria", "correcao"))
        assertEquals("\"bateria\" → Bateria", StoreLogic.trainTitle("bateria", "Bateria", "entendeu"))
    }

    @Test fun buscaPorTexto() {
        val r = away("storage buscar instagram")!!
        assertEquals("Busca: instagram", r.card!!.title)
        assertEquals(listOf("🔴 Firewall barrou Instagram", "App instalado: Instagram"), r.card!!.rows.map { it.second })
        assertTrue(r.text, r.text.startsWith("2 registro(s) com \"instagram\"."))
        listOf("buscar instagram no storage", "procurar por instagram no storage", "storage achar registros com instagram", "helio, storage busca instagram").forEach {
            assertEquals(it, 2, away(it)!!.card!!.rows.size)
        }
        // acha também nos detalhes (a frase de um par de treino) e sem ligar para acento
        assertEquals(1, away("storage buscar wifi")!!.card!!.rows.count { "qm ta no wifi" in it.second })
        assertEquals(1, inRoom("buscar código")!!.card!!.rows.size)
        assertEquals(2, inRoom("procurar instagram")!!.card!!.rows.size)
        assertTrue("Não achei \"netflix\"" in inRoom("buscar netflix")!!.text)
        // dentro do chat, busca que é de outra habilidade segue adiante; com "storage" na frase é minha
        listOf("buscar arquivo contrato", "procurar atualização", "achar meu celular", "buscar na internet bitcoin", "procurar apps perigosos", "buscar fotos duplicadas").forEach { assertNull(it, inRoom(it)) }
        assertNotNull(away("storage buscar arquivo"))
        assertNull(away("buscar instagram"))
    }

    @Test fun porDia() {
        val day0 = today
        // ontem: o app instalado (o par de treino é rotina)
        val o = away("storage ontem")!!
        assertEquals(day0 - day to day0, ranges.last())
        assertEquals(listOf("App instalado: Instagram"), o.card!!.rows.map { it.second })
        assertTrue(o.card!!.title, o.card!!.title.startsWith("Entrou em 14/01/2027"))
        away("storage anteontem"); assertEquals(day0 - 2 * day to day0 - day, ranges.last())
        // "dia 14" = ontem; "dia 15" = hoje; "dia 20" ainda não chegou neste mês, então é o de dezembro
        away("storage dia 14"); assertEquals(day0 - day to day0, ranges.last())
        away("o que entrou no storage dia 15"); assertEquals(day0 to day0 + day, ranges.last())
        away("storage dia 20"); assertEquals(day0 - 26 * day to day0 - 25 * day, ranges.last())
        // com mês: 12/01 foi há três dias (o do GitHub); 20/11 ainda não chegou neste ano, então é o do ano passado
        val gh = away("storage 12/01")!!
        assertEquals(day0 - 3 * day to day0 - 2 * day, ranges.last())
        assertEquals(listOf("🟡 Alguém baixou o código"), gh.card!!.rows.map { it.second })
        away("storage 20/11"); assertEquals(day0 - 56 * day to day0 - 55 * day, ranges.last())
        away("storage dia 20/11/2026"); assertEquals(day0 - 56 * day to day0 - 55 * day, ranges.last())
        away("registros de 14/01/27 no storage"); assertEquals(day0 - day to day0, ranges.last())
        assertEquals(day0 - day to day0, inRoom("ontem").let { ranges.last() })
        assertNotNull(inRoom("dia 14"))
        // dia sem nada, data que não existe e data no futuro
        val n = ranges.size
        assertTrue("Nenhum aviso guardado em 10/01/2027" in away("storage 10/01")!!.text)
        assertEquals("Essa data não existe. Exemplos: \"storage ontem\", \"storage dia 20\", \"storage 20/11\".", away("storage 31/02")!!.text)
        assertTrue("Não entendi a data" in away("storage dia 40")!!.text)
        assertEquals("Esse dia ainda não chegou.", away("storage 20/11/2030")!!.text)
        assertEquals(n + 1, ranges.size)
        // perguntas com data que não são do Storage seguem adiante de dentro do chat
        listOf("vai chover dia 20?", "o que tem pra ontem", "lembrete dia 20").forEach { assertNull(it, inRoom(it)) }
    }

    @Test fun notas() {
        fun note(s: String, here: String = "geral"): Reply? { room = if (here == StoreSkill.ROOM) null else "storage"; return StoreSkill.note(s, access(), here) }
        val r = note("Hélio, anotar no storage: troquei a senha do Wi-Fi hoje")!!
        assertEquals(listOf("troquei a senha do Wi-Fi hoje"), notes)
        assertTrue(r.text, r.text.startsWith("Anotado no Storage. ✓"))
        assertEquals("storage", r.room)
        assertEquals("storage notas", r.actions.single().query)
        note("anote no storage que o técnico da internet veio às 14h")
        note("registre isso no storage - Câmera da garagem ficou offline")
        assertEquals(listOf("o técnico da internet veio às 14h", "Câmera da garagem ficou offline"), notes.drop(1))
        // dentro do chat não precisa dizer "no storage"
        assertNull(note("anotar: comprei um roteador novo", StoreSkill.ROOM)!!.room)
        note("nota: IP da câmera 192.168.0.41", StoreSkill.ROOM)
        assertEquals(listOf("comprei um roteador novo", "IP da câmera 192.168.0.41"), notes.drop(3))
        // a nota aparece por origem, na busca e em "hoje"; não vira cruzamento
        assertEquals(5, away("storage notas")!!.card!!.rows.size)
        assertEquals("📝 Notas", away("storage notas")!!.card!!.title)
        assertEquals(1, away("storage buscar roteador")!!.card!!.rows.size)
        assertTrue(away("storage hoje")!!.card!!.rows.any { it.second == "comprei um roteador novo" })
        assertEquals(1, away("storage cruzamentos")!!.card!!.rows.size)
        // o que não é nota para o Storage segue para as lembranças dos chats e o resto
        listOf("anote que a TV é o aparelho 6", "lembre que o portão abre às 7h", "anotar: comprar pão", "registrar ponto", "storage", "anotar no caderno: x").forEach { assertNull(it, note(it)) }
        assertNull(note("lembre que a senha mudou", StoreSkill.ROOM))
        assertNull(note("anote que a TV é o aparelho 6", StoreSkill.ROOM))
        // segredo, nota vazia ou longa demais, gravação pausada e trava: não guarda
        val n = notes.size
        assertTrue("token" in note("anotar no storage: ghp_" + "abcdefghijklmnopqrstuvwxyz0123456789")!!.text)
        assertTrue("cartão" in note("anotar no storage: cartão 4111 1111 1111 1111")!!.text)
        assertTrue("longo demais" in note("anotar no storage: " + "palavra ".repeat(30))!!.text)
        assertTrue("Não entendi" in note("anotar no storage: ok")!!.text)
        on = false
        assertTrue("pausada" in note("anotar no storage: teste com a gravação pausada")!!.text)
        on = true; locked = true
        assertEquals(ChatAction.Kind.MEM_UNLOCK, note("anotar no storage: teste com a trava")!!.actions.single().kind)
        assertEquals(n, notes.size)
    }
}
