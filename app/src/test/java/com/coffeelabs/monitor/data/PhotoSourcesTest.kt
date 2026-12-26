package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Exportar imagens do aparelho" (1.107.0): de qual app é cada imagem, a lista para escolher e o que falta trazer. */
class PhotoSourcesTest {
    private var next = 1L
    private fun photo(name: String, path: String?, owner: String? = null, size: Long = 1_000_000, time: Long = next) =
        DevicePhoto(next++, name, size, time, "image/jpeg", owner, path)

    @Test
    fun deQualAppEACadaImagem() {
        fun key(owner: String?, path: String?) = PhotoSources.origin(owner, path).key
        // a pasta diz mais que o app que gravou: foto da câmera restaurada por outro app continua sendo da Câmera
        assertEquals("cam", key("com.sec.android.app.camera", "DCIM/Camera/"))
        assertEquals("cam", key("com.samsung.android.scloud", "DCIM/Camera/"))
        assertEquals("shots", key(null, "DCIM/Screenshots/"))
        assertEquals("shots", key("com.android.systemui", "Pictures/Screenshots/"))
        // WhatsApp: na pasta nova (do app) e na antiga
        assertEquals("pkg:com.whatsapp", key("com.whatsapp", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/"))
        assertEquals("pkg:com.whatsapp", key(null, "WhatsApp/Media/WhatsApp Images/"))
        assertEquals("pkg:com.whatsapp.w4b", key(null, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Images/"))
        assertEquals("pkg:com.whatsapp.w4b", key(null, "WhatsApp Business/Media/WhatsApp Business Images/"))
        assertEquals("pkg:com.instagram.android", key(null, "Pictures/Instagram/"))
        assertEquals("pkg:org.telegram.messenger", key(null, "Pictures/Telegram/"))
        assertEquals("pkg:com.facebook.stella", key(null, "Download/Meta AI/"))
        assertEquals("dl", key(null, "Download/"))
        assertEquals("dl", key("com.android.chrome", "Download/"))
        // sem pasta conhecida: o app que gravou
        assertEquals("pkg:com.adobe.lrmobile", key("com.adobe.lrmobile", "Pictures/AdobeLightroom/"))
        assertEquals("pkg:br.com.app", key("br.com.app", "Android/media/br.com.app/fotos/"))
        // sem app: a pasta (até dois níveis), com o nome dela
        PhotoSources.origin(null, "Pictures/Viagem 2026/Dia 1/").let { assertEquals("dir:pictures/viagem 2026", it.key); assertEquals("Pasta Viagem 2026", it.label) }
        PhotoSources.origin(null, null).let { assertEquals("dir:", it.key); assertEquals("Armazenamento", it.label) }
        // "x" só como pasta inteira: "Pictures/Xadrez" não é o X
        assertEquals("dir:pictures/xadrez", key(null, "Pictures/Xadrez/"))
        assertEquals("pkg:com.twitter.android", key(null, "Pictures/X/"))
    }

    @Test
    fun marcaDoQueJaVeio() {
        assertEquals("img-001.jpg|10", PhotoSources.mark("IMG-001.JPG", 10))
        // o "(2)" que as Gavetas põem em nome repetido não conta
        assertEquals(PhotoSources.mark("IMG-001.jpg", 10), PhotoSources.mark("IMG-001 (2).jpg", 10))
        // tamanho diferente é outra imagem
        assertFalse(PhotoSources.mark("IMG-001.jpg", 10) == PhotoSources.mark("IMG-001.jpg", 11))
        // sem extensão e com ponto no começo
        assertEquals("foto|5", PhotoSources.mark("foto (3)", 5))
        assertEquals(".oculta|5", PhotoSources.mark(".oculta", 5))
    }

    @Test
    fun listaDeAppsParaEscolher() {
        val photos = listOf(
            photo("a.jpg", "DCIM/Camera/"), photo("b.jpg", "DCIM/Camera/"), photo("c.jpg", "DCIM/Camera/"),
            photo("w1.jpg", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", size = 2_000_000),
            photo("w2.jpg", "WhatsApp/Media/WhatsApp Images/", size = 3_000_000),
            photo("s.png", "DCIM/Screenshots/"),
            photo("vazia.jpg", "DCIM/Camera/", size = 0),
            photo("l.jpg", "Pictures/AdobeLightroom/", owner = "com.adobe.lrmobile"),
        )
        val inVault = setOf(PhotoSources.mark("a.jpg", 1_000_000), PhotoSources.mark("s.png", 1_000_000))
        val list = PhotoSources.group(photos, inVault) { pkg -> if (pkg == "com.adobe.lrmobile") "Lightroom" else null }
        assertEquals(listOf("Câmera", "WhatsApp", "Capturas de tela", "Lightroom"), list.map { it.label })
        val cam = list[0]
        assertEquals(3, cam.count); assertEquals(2, cam.fresh); assertEquals(2_000_000L, cam.freshBytes)
        assertEquals("3 imagens · 2 MB · 2 novas", PhotoSources.line(cam))
        val wa = list[1]
        assertEquals("pkg:com.whatsapp", wa.key); assertEquals("com.whatsapp", wa.pkg); assertEquals(2, wa.count); assertEquals(5_000_000L, wa.bytes)
        assertEquals("2 imagens · 4 MB", PhotoSources.line(wa))
        assertEquals("1 imagem · 976 KB · todas já estão aqui", PhotoSources.line(list[2]))
        // app desinstalado sem nome conhecido: aparece o pacote
        assertEquals("br.com.sumiu", PhotoSources.group(listOf(photo("z.jpg", "Pictures/Z/", owner = "br.com.sumiu")), emptySet()) { null }.single().label)
    }

    @Test
    fun oQueFaltaTrazer() {
        val wa = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/"
        val photos = listOf(
            photo("nova.jpg", wa, time = 300), photo("velha.jpg", wa, time = 100), photo("meio.jpg", wa, time = 200),
            photo("ja-veio.jpg", wa, time = 50), photo("velha.jpg", "WhatsApp/Media/WhatsApp Images/", time = 400),
            photo("camera.jpg", "DCIM/Camera/", time = 10), photo("vazia.jpg", wa, size = 0),
        )
        val todo = PhotoSources.todo(photos, "pkg:com.whatsapp", setOf(PhotoSources.mark("ja-veio.jpg", 1_000_000)))
        // da mais antiga para a mais nova, sem a que já veio, sem a repetida e sem a de outro app
        assertEquals(listOf("velha.jpg", "meio.jpg", "nova.jpg"), todo.map { it.name })
        assertTrue(PhotoSources.todo(photos, "pkg:nao.existe", emptySet()).isEmpty())
        // espaço: sempre sobram 500 MB no celular
        assertTrue(PhotoSources.fits(PhotoSources.RESERVE + 10, 10))
        assertFalse(PhotoSources.fits(PhotoSources.RESERVE + 9, 10))
    }

    @Test
    fun entradaDosStoriesDoInstagram() {
        assertTrue(PhotoSources.storyDoor("com.instagram.share.handleractivity.StoryShareHandlerActivity"))
        assertFalse(PhotoSources.storyDoor("com.instagram.share.handleractivity.ShareHandlerActivity"))
        assertFalse(PhotoSources.storyDoor("com.instagram.direct.share.handler.DirectShareHandlerActivity"))
        // só o nome da tela conta, não o pacote
        assertFalse(PhotoSources.storyDoor("com.instagram.story.share.FeedHandler"))
    }

    @Test
    fun recados() {
        assertEquals("Trazendo 1 de 40 · WhatsApp", PhotoSources.progress(0, 40, "WhatsApp"))
        assertEquals("Trouxe 12 imagens de WhatsApp, conferidas. Os originais continuam no celular.", PhotoSources.summary("WhatsApp", 12, 0, 0, null, null))
        assertEquals("Trouxe 1 imagem de Câmera, conferida. Os originais continuam no celular.", PhotoSources.summary("Câmera", 1, 0, 0, null, null))
        assertEquals("Nada novo de Câmera: tudo já está aqui.", PhotoSources.summary("Câmera", 0, 0, 0, null, null))
        assertEquals(
            "Trouxe 3 imagens de Câmera, conferidas. Os originais continuam no celular. 2 não entraram: arquivo ilegível. Parei (faltou espaço): faltam 7. Toque de novo para continuar de onde parou.",
            PhotoSources.summary("Câmera", 3, 2, 7, "faltou espaço", "arquivo ilegível"),
        )
        assertEquals("Não trouxe nenhuma imagem de Câmera. 1 não entrou.", PhotoSources.summary("Câmera", 0, 1, 0, null, null))
    }
}
