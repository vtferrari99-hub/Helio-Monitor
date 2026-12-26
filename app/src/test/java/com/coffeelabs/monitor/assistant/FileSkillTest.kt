package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.FileIndex
import com.coffeelabs.monitor.data.FileIndex.Entry
import com.coffeelabs.monitor.data.FileKind
import com.coffeelabs.monitor.data.Quarantine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FileSkillTest {
    private val day = 86_400_000L
    private val now = 1_700_000_000_000L
    private val files = listOf(
        Entry("Download/Boleto Luz Outubro.pdf", 120_000, now - 10 * day),
        Entry("Download/boleto-agua.pdf", 80_000, now - 400 * day),
        Entry("Download/jogo_mod.apk", 50_000_000, now - 200 * day),
        Entry("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/contrato joão e maria.pdf", 90_000, now - 2 * day),
        Entry("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/app.apk", 9_000_000, now - 2 * day),
        Entry("DCIM/Camera/IMG_0001.jpg", 3_000_000, now - 30 * day),
        Entry("Movies/viagem.mp4", 900_000_000, now - 90 * day),
    )
    private var allowed = true
    private var on = false
    private var list: List<String> = emptyList()
    private val staged = LinkedHashMap<String, List<String>>()
    private var quarantined = listOf(
        Quarantine.Item("q1", "Download/antigo.pdf", 1000, now - 2 * day),
        Quarantine.Item("q2", "Pictures/foto.jpg", 2000, now - 6 * day),
    )
    private var locked = false
    private var diff: Pair<FileIndex.Diff, Long>? = null
    private var extra: List<Entry> = emptyList()
    private var tidyDays = 30

    private fun access() = FilesAccess(
        allowed = allowed, on = on, setOn = { on = it },
        scan = { FilesReport(files.size, files.sumOf { it.size }, diff?.first, now, now - day) },
        lastDiff = { diff },
        entries = { files + extra },
        quarantine = { quarantined },
        stage = { rels -> "t${staged.size}".also { staged[it] = rels } },
        lastList = { list }, setLastList = { list = it },
        locked = locked, now = { now },
        tidyEvery = tidyDays, setTidy = { tidyDays = it },
    )
    private fun ask(s: String) = FileSkill.answer(s, access())

    @Before fun limpa() { allowed = true; on = false; list = emptyList(); staged.clear(); locked = false; diff = null; extra = emptyList(); tidyDays = 30 }

    @Test fun apagaPorNomeComDigital() {
        val r = ask("Hélio, apagar o arquivo boleto-agua.pdf")!!
        val a = r.actions.single()
        assertEquals(ChatAction.Kind.FILES, a.kind)
        assertTrue(a.danger)
        assertEquals(listOf("Download/boleto-agua.pdf"), staged[a.query!!.removePrefix("delete:")])
        assertTrue(r.text, "quarentena" in r.text && "digital" in r.text)
        // o nome com " e " não é dividido em dois pedidos
        ask("excluir arquivo contrato joão e maria")!!.let { x -> assertEquals(listOf(files[3].rel), staged[x.actions.single().query!!.removePrefix("delete:")]) }
    }

    @Test fun apagaPorTipoPastaEIdade() {
        val r = ask("apagar os apks da pasta download")!!
        assertEquals(listOf("Download/jogo_mod.apk"), staged[r.actions.single().query!!.removePrefix("delete:")])
        val w = ask("apaga os apks do whatsapp")!!
        assertEquals(listOf(files[4].rel), staged[w.actions.single().query!!.removePrefix("delete:")])
        val old = ask("apagar arquivos da pasta download com mais de 6 meses")!!
        assertEquals(setOf("Download/jogo_mod.apk", "Download/boleto-agua.pdf"), staged[old.actions.single().query!!.removePrefix("delete:")]!!.toSet())
    }

    @Test fun apagaPeloNumeroDaLista() {
        val s = ask("procurar arquivo boleto")!!
        assertTrue(s.text, s.text.startsWith("Achei 2 arquivo(s)"))
        assertEquals(2, list.size)
        val r = ask("apagar 2")!!
        assertEquals(listOf(list[0]).size, 1)
        assertEquals(1, staged.values.last().size)
        assertTrue(r.actions.single().query!!.startsWith("delete:"))
        ask("procurar arquivo boleto")
        val all = ask("apagar todos")!!
        assertEquals(2, staged[all.actions.single().query!!.removePrefix("delete:")]!!.size)
        // número que não existe: não apaga nada
        ask("procurar arquivo boleto")
        val bad = ask("apagar 1 e 7")!!
        assertTrue(bad.text, "não existe o 7" in bad.text)
        assertTrue(bad.actions.isEmpty())
    }

    @Test fun semListaNaoPegaNumero() {
        assertNull(ask("apagar 2"))
        assertNull(ask("apagar todos"))
    }

    @Test fun naoRoubaOutrosPedidos() {
        listOf(
            "apagar conversa", "limpar conversa", "apagar o alerta de RAM", "apaga a câmera da garagem", "apagar meus atalhos",
            "apagar as cópias do drive", "restaurar as memórias do drive", "vigiar arquivos", "vigiar downloads", "arquivos recebidos",
            "o que eu baixei", "mande o arquivo", "liberar espaço", "apagar as cópias do drive", "quantas cópias do backup", "mostra a câmera da sala",
            "mostrar câmera garagem", "procurar vírus", "procura vírus nos apks", "quais são os apks perigosos", "mostra as fotos", "remove o instagram",
            "tocar música Evidências", "desbloqueia 11 99999-8888", "apaga o histórico", "esqueça a senha do wifi", "recuperar espaço",
            "onde está o meu celular", "como está a bateria?", "resumo do celular", "lista de bloqueados",
        ).forEach { assertNull(it, ask(it)) }
    }

    @Test fun pedeAcesso() {
        allowed = false
        assertEquals(ChatAction.Kind.STORAGE, ask("procurar arquivo boleto")!!.actions.single().kind)
        assertEquals(ChatAction.Kind.STORAGE, ask("apagar arquivo boleto.pdf")!!.actions.single().kind)
        assertEquals(ChatAction.Kind.STORAGE, ask("monitorar arquivos")!!.actions.single().kind)
    }

    @Test fun monitorEMudancas() {
        val r = ask("monitorar meus arquivos")!!
        assertTrue(on)
        assertTrue(r.text, r.text.startsWith("Monitor de arquivos ligado ✓"))
        assertTrue(r.text, "Guardei a lista" in r.text)
        assertEquals("Movies", r.card!!.rows.first().first)
        ask("parar de monitorar arquivos")
        assertTrue(!on)
        diff = FileIndex.Diff(listOf(files[2]), emptyList(), listOf(Entry("Pictures/velha.jpg", 10, 1))) to now
        val m = ask("o que mudou nos meus arquivos")!!
        assertTrue(m.text, "1 novo(s)" in m.text && "1 sumido(s)" in m.text)
        assertTrue(m.card!!.rows.any { "jogo_mod.apk" in it.first })
        assertTrue(m.card!!.rows.any { "velha.jpg" in it.first && "sumiu" in it.second })
        // só os novos entram na lista para apagar
        assertEquals(listOf(files[2].rel), list)
        assertNotNull(ask("meus arquivos"))
        val big = ask("maiores arquivos")!!
        assertTrue(big.card!!.rows.first().first, "viagem.mp4" in big.card!!.rows.first().first)
        assertEquals("Movies/viagem.mp4", list.first())
    }

    @Test fun quarentenaERestaurar() {
        val q = ask("quarentena")!!
        assertEquals(2, q.card!!.rows.size)
        assertEquals("purge", q.actions.single().query)
        assertEquals("restore:q1", ask("restaurar 1")!!.actions.single().query)
        assertEquals("restore:q2", ask("restaurar o arquivo foto")!!.actions.single().query)
        assertEquals("restore:q1,q2", ask("restaurar todos")!!.actions.single().query)
        assertEquals("purge", ask("esvaziar a quarentena")!!.actions.single().query)
        // trava de pânico: não restaura
        locked = true
        assertEquals(ChatAction.Kind.MEM_UNLOCK, ask("restaurar 1")!!.actions.single().kind)
        locked = false
        quarantined = emptyList()
        assertTrue(ask("quarentena")!!.text.startsWith("A quarentena está vazia"))
        assertNull(ask("restaurar backup"))
    }

    @Test fun entendeOPedido() {
        val q = FileSkill.parse("os pdfs da pasta download com mais de 3 meses", "os pdfs da pasta download com mais de 3 meses")
        assertEquals(setOf("pdf"), q.exts)
        assertEquals("Download", q.folder)
        assertEquals(90 * day, q.olderThanMs)
        assertTrue(q.words.isEmpty())
        val n = FileSkill.parse("comprovante.pdf", "comprovante.pdf")
        assertEquals(listOf("comprovante"), n.words)
        assertEquals(setOf("pdf"), n.exts)
        assertEquals(setOf(FileKind.VIDEO), FileSkill.parse("videos do whatsapp").kinds)
        assertEquals("WhatsApp", FileSkill.parse("videos do whatsapp").folder)
    }

    @Test fun semUsoPorUmTempo() {
        // sem dizer o tempo: 6 meses (só a data de alteração existe no Android)
        val r = ask("arquivos sem uso")!!
        assertTrue(r.text, r.text.startsWith("Achei 2 arquivo(s) sem alteração há mais de 6 meses"))
        assertTrue(r.text, "não registra quando um arquivo foi aberto" in r.text)
        assertEquals(listOf("Download/jogo_mod.apk", "Download/boleto-agua.pdf"), list)
        assertTrue(ask("fazer uma varredura de arquivos sem uso há 1 ano")!!.text.startsWith("Achei 1 arquivo(s) sem alteração há mais de 1 ano"))
        assertTrue(ask("arquivos parados há 2 meses")!!.text.startsWith("Achei 3 arquivo(s) sem alteração há mais de 2 meses"))
        assertTrue(ask("procurar arquivos sem uso há 3 semanas na pasta download")!!.text.startsWith("Achei 2 arquivo(s)"))
        // e apagar direto
        val d = ask("apagar arquivos sem uso há 1 ano")!!
        assertEquals(listOf("Download/boleto-agua.pdf"), staged[d.actions.single().query!!.removePrefix("delete:")])
        // "apps parados" e "arquivos antigos" continuam com o Otimizar e a Limpeza
        assertNull(ask("apps parados"))
        assertNull(ask("arquivos antigos"))
    }

    @Test fun repetidosMesmoNomeETamanho() {
        assertTrue(ask("arquivos repetidos")!!.text.startsWith("Não achei arquivos repetidos"))
        extra = listOf(
            Entry("Download/IMG_0001.jpg", 3_000_000, now - 5 * day),
            Entry("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG_0001.jpg", 3_000_000, now - 4 * day),
            Entry("Download/jogo_mod (1).apk", 50_000_000, now),
            Entry("Pictures/viagem.mp4", 900_000_000, now - 1 * day),
        )
        val r = ask("arquivos duplicados")!!
        assertTrue(r.text, r.text.startsWith("Achei 2 arquivo(s) repetido(s) (mesmo nome e tamanho): 3 cópia(s) a mais"))
        // a maior perda primeiro; fica a da pasta Movies/Pictures
        assertTrue(r.card!!.rows.first().first, "viagem.mp4" in r.card!!.rows.first().first)
        assertTrue(r.card!!.rows.first().second, "fica: Movies" in r.card!!.rows.first().second)
        assertEquals("apagar as cópias repetidas", r.actions.first().query)
        assertNotNull(ask("mesmo nome e tamanho"))
        assertNotNull(ask("repetidos"))
        val d = ask("apagar as cópias repetidas")!!
        val sel = staged[d.actions.single().query!!.removePrefix("delete:")]!!
        // cada cópia leva junto a que fica (o Hélio confere o conteúdo antes)
        assertEquals(3, sel.size)
        assertTrue(sel.contains("Pictures/viagem.mp4" + FileSkill.KEEP + "Movies/viagem.mp4"))
        assertTrue(sel.contains("Download/IMG_0001.jpg" + FileSkill.KEEP + "DCIM/Camera/IMG_0001.jpg"))
        assertTrue(d.actions.single().danger)
        assertNotNull(ask("apagar arquivos duplicados"))
    }

    @Test fun avisoDeArrumacao() {
        val r = ask("arrumação")!!
        assertTrue(r.text, r.text.startsWith("Dá para liberar"))
        assertTrue(r.text, "a cada 30 dia(s)" in r.text)
        assertEquals(listOf("arquivos sem uso"), r.actions.map { it.query })
        ask("aviso de arrumação a cada 2 semanas")
        assertEquals(14, tidyDays)
        ask("parar aviso de arrumação")
        assertEquals(0, tidyDays)
        ask("ligar aviso de arrumação")
        assertEquals(30, tidyDays)
    }

    @Test fun semUsoDeixaFotosDaCameraDeFora() {
        extra = listOf(Entry("DCIM/Camera/IMG_2020.jpg", 4_000_000, now - 900 * day), Entry("DCIM/Screenshots/print.png", 400_000, now - 900 * day))
        val names = { r: Reply -> r.card!!.rows.map { it.first.substringAfter(". ") } }
        val r = ask("arquivos sem uso")!!
        assertTrue(r.text, "fora as fotos da câmera" in r.text)
        assertTrue(names(r).contains("print.png"))
        assertTrue(!names(r).contains("IMG_2020.jpg"))
        // dizendo a pasta, entram
        assertTrue(names(ask("arquivos sem uso da pasta dcim")!!).contains("IMG_2020.jpg"))
    }
}
