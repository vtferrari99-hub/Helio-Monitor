package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.AlertDesk.Act
import com.coffeelabs.monitor.data.AlertDesk.AppFinding
import com.coffeelabs.monitor.data.AlertDesk.Ask
import com.coffeelabs.monitor.data.AlertDesk.Book
import com.coffeelabs.monitor.data.AlertDesk.FlaggedFile
import com.coffeelabs.monitor.data.AlertDesk.Kind
import com.coffeelabs.monitor.data.AlertDesk.Notice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chat Alertas (1.106.0): a lista do que é suspeito e o que "Conheço" e "Não conheço" fazem. */
class AlertDeskTest {
    private val apk = FlaggedFile("/storage/emulated/0/Download/premio.apk", 1200, 50, 2, "🚨 APK perigoso baixado: Prêmio", "Pede para ler SMS. Não instale.", 900)
    private val pdf = FlaggedFile("/storage/emulated/0/Download/boleto.pdf", 300, 40, 1, "⚠️ Arquivo recebido pede atenção: boleto.pdf", "Tem um link escondido.", 800)

    private fun build(
        findings: List<AppFinding> = emptyList(), asks: List<Ask> = emptyList(), files: List<FlaggedFile> = emptyList(), known: Set<String> = emptySet(),
        notices: List<Notice> = emptyList(), muted: Set<String> = emptySet(), waiting: Set<String> = emptySet(), exists: (String) -> Boolean = { true },
    ) = AlertDesk.build(findings, asks, files, known, notices, muted, waiting, exists)

    @Test
    fun juntaAppsArquivosEAvisos() {
        val items = build(
            findings = listOf(
                AppFinding("com.x.lanterna", "Lanterna Pro", "Lê as suas notificações", 2),
                AppFinding("com.x.lanterna", "Lanterna Pro", "Pode desenhar por cima da tela", 1),
                AppFinding("com.x.lanterna", "Lanterna Pro", "Instalado fora da loja", 1),
                AppFinding("com.banco", "Banco", "✓ Conhecido · usa acessibilidade", 0), // conhecido: não entra
            ),
            asks = listOf(Ask("com.y.jogo", "Jogo Novo", "Instalado agora, fora da loja")),
            files = listOf(apk, pdf),
            notices = listOf(
                Notice(1, "ask:com.y.jogo", "App novo: Jogo Novo", "Você conhece?", 1, 500),
                Notice(2, "dl:premio.apk", apk.title, apk.text, 2, 900),
                Notice(3, "lan:aa:bb", "Aparelho novo no Wi-Fi", "Fire TV entrou na rede.", 1, 700),
                Notice(4, "lan:aa:bb", "Aparelho novo no Wi-Fi", "Fire TV entrou na rede de novo.", 1, 950),
                Notice(5, "status", "Tudo seguro", "", 0, 990),          // informação: fora
                Notice(6, "temp", "Aparelho quente", "41 °C", 1, 991),     // saúde do aparelho: fora
                Notice(7, "wallet:bot", "Hades vendeu", "com perda", 1, 992), // Wallet: fora
                Notice(8, "acc:com.z", "App virou acessibilidade", "Pode ler a tela.", 2, 100),
            ),
        )
        // risco primeiro; dentro de cada nível, apps, arquivos e depois os outros avisos
        assertEquals(listOf("app:com.x.lanterna", "file:${apk.path}", "aviso:acc:com.z", "app:com.y.jogo", "file:${pdf.path}", "aviso:lan:aa:bb"), items.map { it.id })
        val app = items.first { it.id == "app:com.x.lanterna" }
        assertEquals(Kind.APP, app.kind); assertEquals("Lanterna Pro", app.title); assertEquals(2, app.level); assertEquals("com.x.lanterna", app.pkg)
        assertEquals("Lê as suas notificações · Pode desenhar por cima da tela (+1)", app.why)
        val ask = items.first { it.id == "app:com.y.jogo" }
        assertEquals("Jogo Novo", ask.title); assertEquals(listOf(1L), ask.noticeIds); assertTrue(ask.why.contains("fora da loja"))
        val file = items.first { it.kind == Kind.FILE && it.level == 2 }
        assertEquals("premio.apk", file.title); assertEquals(apk.path, file.path); assertEquals(listOf(2L), file.noticeIds)
        // o mesmo aviso repetido vira um item só, com o texto mais novo e todos os números para apagar
        val lan = items.first { it.key == "lan:aa:bb" }
        assertEquals(Kind.OTHER, lan.kind); assertEquals("Fire TV entrou na rede de novo.", lan.why); assertEquals(setOf(3L, 4L), lan.noticeIds.toSet())
        assertEquals("6 coisas suspeitas: 2 apps, 2 arquivos e 2 avisos (3 de risco).", AlertDesk.summary(items))
        assertEquals("Nada suspeito agora.", AlertDesk.summary(emptyList()))
        assertEquals("1 coisa suspeita: 1 arquivo.", AlertDesk.summary(items.filter { it.id == "file:${pdf.path}" }))
    }

    @Test
    fun oQueSaiDaLista() {
        val n = listOf(Notice(1, "lan:aa:bb", "Aparelho novo", "x", 1, 10), Notice(2, "dl:boleto.pdf", pdf.title, pdf.text, 1, 20))
        // silenciado, conhecido e arquivo que sumiu: fora. O aviso do arquivo não volta como "outro aviso".
        assertTrue(build(notices = n, muted = setOf("lan:aa:bb"), files = listOf(pdf), known = setOf(pdf.print)).isEmpty())
        assertTrue(build(notices = listOf(n[1]), files = listOf(pdf), exists = { false }).isEmpty())
        assertTrue(build(notices = listOf(n[1])).isEmpty())
        // o mesmo caminho com outro conteúdo é outro arquivo: volta a aparecer
        assertEquals(1, build(files = listOf(pdf.copy(size = 999)), known = setOf(pdf.print)).size)
        // app com a desinstalação pedida continua na lista, marcado como esperando
        val waiting = build(asks = listOf(Ask("com.y", "Y", "novo")), waiting = setOf("com.y")).single()
        assertTrue(waiting.waiting)
        // aviso de informação com o pacote na chave não cria item de app
        assertTrue(build(notices = listOf(Notice(9, "installed:com.ok", "Instalado", "ok", 0, 1))).isEmpty())
    }

    @Test
    fun conheco() {
        val items = build(
            findings = listOf(AppFinding("com.x", "Lanterna", "Lê notificações", 2)),
            files = listOf(pdf),
            notices = listOf(
                Notice(1, "ask:com.x", "t", "x", 1, 1), Notice(2, "dl:boleto.pdf", "t", "x", 1, 2),
                Notice(3, "lan:aa:bb", "Aparelho novo", "x", 1, 3), Notice(4, "cammic:CAMERA", "Câmera com a tela apagada", "x", 2, 4),
            ),
        )
        AlertDesk.known(items.first { it.kind == Kind.APP }).let { assertEquals("com.x", it.trustPkg); assertNull(it.mute); assertEquals(listOf(1L), it.removeNotices) }
        AlertDesk.known(items.first { it.kind == Kind.FILE }).let { assertEquals(pdf.path, it.knowFile); assertNull(it.trustPkg); assertEquals(listOf(2L), it.removeNotices) }
        // aviso de uma coisa só (aquele aparelho): para de avisar
        AlertDesk.known(items.first { it.key == "lan:aa:bb" }).let { assertEquals("lan:aa:bb", it.mute); assertTrue(it.said.contains("Paro de avisar")) }
        // câmera escondida nunca é silenciada: só sai da lista
        AlertDesk.known(items.first { it.key == "cammic:CAMERA" }).let { assertNull(it.mute); assertEquals(listOf(4L), it.removeNotices); assertTrue(it.said.contains("não silencio")) }
    }

    @Test
    fun oQueNuncaSilencia() {
        for (k in listOf("lan:aa:bb", "bt:11:22", "track:33", "guest:x", "rid:y", "upnp:z", "risk:9", "usb:1234")) assertTrue(k, AlertDesk.canMute(k))
        for (k in listOf(
            "acc:com.x", "adm:com.x", "cert:x", "sig:com.x", "root", "spot:x", "core:x", "shield:OVERLAY", "cammic:CAMERA", "cammic:MIC", "vpn", "wifi",
            "link:site.com", "gh:1", "localports:8080", "lan:many", "usb:pc", "usb:adb", "usb:relock", "usb:kbd:1234", "lan:", "lan", "",
        )) assertFalse(k, AlertDesk.canMute(k))
        // o caderno também recusa (mesmo que alguém peça)
        assertTrue(Book().mute("cammic:CAMERA", "Câmera", 1).mutes.isEmpty())
        assertTrue(Book.fromJson("""{"mutes":[{"k":"acc:com.x","t":"x","d":1},{"k":"lan:aa","t":"TV","d":2}]}""").muted == setOf("lan:aa"))
    }

    @Test
    fun naoConheco() {
        val app = build(asks = listOf(Ask("com.y", "Jogo", "novo"))).single()
        AlertDesk.unknown(app).let { assertEquals(Act.UNINSTALL, it.act); assertEquals("com.y", it.pkg); assertTrue(it.said.contains("Android")) }
        val file = build(files = listOf(apk)).single()
        AlertDesk.unknown(file).let { assertEquals(Act.DELETE_FILE, it.act); assertEquals(apk.path, it.path); assertTrue(it.said.contains("digital") && it.said.contains("${Quarantine.DAYS} dias")) }
        // não é app nem arquivo: nada é excluído, e o Hélio diz o que fazer com cada tipo
        for ((key, word) in listOf("lan:aa" to "roteador", "track:1" to "rastreador", "usb:1" to "cabo", "cammic:CAMERA" to "quem usou a câmera", "acc:com.x" to "pânico", "qualquer:1" to "pânico", "link:x" to "barrado")) {
            val other = build(notices = listOf(Notice(1, key, "t", "x", 2, 1))).single()
            val plan = AlertDesk.unknown(other)
            assertEquals(key, Act.NOTHING, plan.act); assertNull(plan.pkg); assertNull(plan.path)
            assertTrue("$key → ${plan.said}", plan.said.startsWith("Não é app nem arquivo") && plan.said.contains(word))
        }
    }

    @Test
    fun cadernoGuardaELe() {
        var b = Book().flagged(apk).flagged(pdf).flagged(apk.copy(time = 1000, text = "de novo"))
        assertEquals(listOf(apk.path, pdf.path), b.files.map { it.path })           // um registro por caminho, o mais novo na frente
        assertEquals("de novo", b.files.first().text)
        assertTrue(Book().flagged(apk.copy(level = 0)).files.isEmpty())              // arquivo sem problema não entra
        b = b.knowFile(pdf.path)
        assertEquals(setOf(pdf.print), b.known); assertEquals(listOf(apk.path), b.files.map { it.path })
        assertEquals(b, b.knowFile("/nao/existe"))
        b = b.mute("lan:aa:bb", "Fire TV", 5).mute("bt:11", "Fone", 6).mute("lan:aa:bb", "Fire TV da sala", 7)
        assertEquals(listOf("lan:aa:bb", "bt:11"), b.mutes.map { it.key }); assertEquals("Fire TV da sala", b.mutes.first().title)
        assertEquals(b, Book.fromJson(b.toJson()))
        assertEquals(listOf("bt:11"), b.unmute("lan:aa:bb").mutes.map { it.key })
        assertTrue(b.dropFile(apk.path).files.isEmpty())
        // arquivo ilegível ou vazio: caderno novo, sem travar
        assertEquals(Book(), Book.fromJson(null)); assertEquals(Book(), Book.fromJson("{quebrado")); assertEquals(Book(), Book.fromJson("{}"))
        // limites
        var big = Book()
        repeat(AlertDesk.MAX_FILES + 20) { big = big.flagged(apk.copy(path = "/d/a$it.apk")) }
        assertEquals(AlertDesk.MAX_FILES, big.files.size)
        assertEquals("/d/a${AlertDesk.MAX_FILES + 19}.apk", big.files.first().path)
    }
}
