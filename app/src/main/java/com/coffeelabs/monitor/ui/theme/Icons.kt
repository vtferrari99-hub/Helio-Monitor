package com.coffeelabs.monitor.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Ícones de traço (24×24), os mesmos desenhados na prévia do canvas. */
object Ic {
    private fun icon(name: String, vararg paths: String): ImageVector {
        val b = ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        for (d in paths) {
            b.addPath(
                pathData = addPathNodes(d),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    val palette by lazy { icon("palette", "M12 3a9 9 0 1 0 0 18c1.4 0 2-1 2-2 0-1.2-1-1.6-1-2.6 0-1 .8-1.9 2-1.9h2.2A3.8 3.8 0 0 0 21 10.7C21 6.4 17 3 12 3z", "M7.5 11.5h.01", "M10 7.5h.01", "M14.5 7.5h.01") }
    val plus by lazy { icon("plus", "M12 5v14", "M5 12h14") }
    val signal by lazy { icon("signal", "M5 20v-4", "M10 20v-8", "M15 20V8", "M20 20V4") }
    val pulse by lazy { icon("pulse", "M3 12h4l3-8 4 16 3-8h4") }
    val grid by lazy {
        icon(
            "grid",
            "M6 4h2a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z",
            "M16 4h2a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2h-2a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z",
            "M6 14h2a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-2a2 2 0 0 1 2-2z",
            "M16 14h2a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2h-2a2 2 0 0 1-2-2v-2a2 2 0 0 1 2-2z",
        )
    }
    val shield by lazy { icon("shield", "M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6z") }
    val shieldAlert by lazy { icon("shieldAlert", "M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6z", "M12 8v5M12 16h.01") }
    val chart by lazy { icon("chart", "M3 3v18h18", "M7 15l4-4 3 3 5-6") }
    val sparkle by lazy { icon("sparkle", "M12 3l1.8 4.6L18 9l-4.2 1.4L12 15l-1.8-4.6L6 9l4.2-1.4z", "M19 15l.8 2 2 .8-2 .8-.8 2-.8-2-2-.8 2-.8z") }
    /** 1.80.0: nuvem com chuva e raio (botão de visual levando à noite chuvosa). */
    val rain by lazy { icon("rain", "M7 15a4.5 4.5 0 0 1-.6-8.96A6 6 0 0 1 18 7.5a4 4 0 0 1-.5 7.5", "M8 18l-1 2.5M16 18l-1 2.5M12.6 13l-2 3.5h3l-2 3.5") }
    /** 1.87.0: buraco negro (a sombra e o disco em volta), no botão de visual. */
    val blackHole by lazy { icon("blackHole", "M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z", "M2.5 12.5c2.2-2.6 5.8-4 9.5-4s7.3 1.4 9.5 4c-2.2 1.6-5.8 2.7-9.5 2.7s-7.3-1.1-9.5-2.7z") }
    /** Átomo (núcleo e duas órbitas). */
    val atom by lazy { icon("atom", "M12 10.4a1.6 1.6 0 1 0 0 3.2a1.6 1.6 0 1 0 0-3.2z", "M16.75 20.23A9.5 3.6 60 1 1 7.25 3.77A9.5 3.6 60 1 1 16.75 20.23z", "M16.75 3.77A9.5 3.6 -60 1 1 7.25 20.23A9.5 3.6 -60 1 1 16.75 3.77z") }
    val sun by lazy { icon("sun", "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8z", "M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4") }
    val moon by lazy { icon("moon", "M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z") }
    /** Espaço (1.52.0): planeta com anel. */
    val planet by lazy { icon("planet", "M12 7.4a4.6 4.6 0 1 0 0 9.2a4.6 4.6 0 1 0 0-9.2z", "M15.2 7.1 L16.0 6.8 L16.9 6.6 L17.7 6.5 L18.4 6.4 L19.0 6.4 L19.6 6.4 L20.1 6.5 L20.5 6.7 L20.8 6.9 L21.0 7.2 L21.0 7.2 L21.1 7.5 L21.1 7.9 L21.0 8.3 L20.9 8.8 L20.6 9.3 L20.2 9.8 L19.7 10.4 L19.2 11.0 L18.5 11.5 L17.8 12.1 L17.1 12.7 L16.3 13.3 L15.4 13.9 L14.5 14.4 L13.5 14.9 L12.6 15.4 L11.6 15.8 L10.7 16.3 L9.8 16.6 L8.8 16.9 L8.0 17.2 L7.1 17.4 L6.3 17.5 L5.6 17.6 L5.0 17.6 L4.4 17.6 L3.9 17.5 L3.5 17.3 L3.2 17.1 L3.0 16.8 L2.9 16.5 L2.9 16.1 L3.0 15.7 L3.1 15.2 L3.4 14.7 L3.8 14.2 L4.3 13.6 L4.8 13.0 L5.5 12.5 L6.2 11.9") }
    // configurações (1.37.0): três réguas com botão (para não confundir com o sol do tema)
    val sliders by lazy { icon("sliders", "M4 7h8M16 7h4M4 12h3M11 12h9M4 17h10M18 17h2", "M14 5a2 2 0 1 0 0 4a2 2 0 1 0 0-4z", "M9 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4z", "M16 15a2 2 0 1 0 0 4a2 2 0 1 0 0-4z") }
    // anoitecer (1.36.0): meio sol pousado no horizonte
    val sunset by lazy { icon("sunset", "M3 18h18", "M7 18a5 5 0 0 1 10 0", "M12 7v3M5.2 10.8l2 2M18.8 10.8l-2 2M6 21h12") }
    val back by lazy { icon("back", "M15 18l-6-6 6-6") }
    val chevron by lazy { icon("chevron", "M9 6l6 6-6 6") }
    val chats by lazy { icon("chats", "M4 5h11a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H9l-4 3v-3H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z", "M20 9a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2v3l-3-3h-4") }
    val mic by lazy { icon("mic", "M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3z", "M5 11a7 7 0 0 0 14 0", "M12 18v3") }
    val close by lazy { icon("close", "M6 6l12 12M18 6L6 18") }
    val search by lazy { icon("search", "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14z", "M20 20l-3.5-3.5") }
    val refresh by lazy { icon("refresh", "M21 12a9 9 0 1 1-2.6-6.4", "M21 3v6h-6") }
    val send by lazy { icon("send", "M12 19V5M5 12l7-7 7 7") }
    /** Enviar arquivo (1.42.0): clipe de papel. */
    val attach by lazy { icon("attach", "M21.4 11l-9.2 9.2a6 6 0 0 1-8.5-8.5l9.2-9.2a4 4 0 0 1 5.7 5.7l-9.2 9.2a2 2 0 0 1-2.8-2.8l8.5-8.5") }
    /** Trocar (1.5.0): duas setas, uma para cada lado. */
    val swap by lazy { icon("swap", "M7 4L3 8l4 4", "M3 8h14", "M17 20l4-4-4-4", "M21 16H7") }
    val up by lazy { icon("up", "M6 15l6-6 6 6") }
    val down by lazy { icon("down", "M6 9l6 6 6-6") }
    val pen by lazy { icon("pen", "M4 20h4L19 9l-4-4L4 16z", "M13.5 6.5l4 4") }
    val trash by lazy { icon("trash", "M4 7h16", "M10 11v6M14 11v6", "M6 7l1 13h10l1-13", "M9 7V4h6v3") }
    val copy by lazy { icon("copy", "M11 9h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-8a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2z", "M5 15H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h10a1 1 0 0 1 1 1v1") }
    val clock by lazy { icon("clock", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z", "M12 7v5l3 2") }
    val restore by lazy { icon("restore", "M3 12a9 9 0 1 0 2.6-6.4", "M3 3v6h6") }
    val check by lazy { icon("check", "M5 12l5 5 9-10") }
    /** 2.1.0: ícones dos cabeçalhos novos (Casa, sites e a tela da digital). */
    val home by lazy { icon("home", "M3 11l9-8 9 8", "M5 9.5V20a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V9.5", "M10 21v-6h4v6") }
    val globe by lazy { icon("globe", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z", "M3 12h18", "M12 3c2.6 2.6 3.8 5.6 3.8 9s-1.2 6.4-3.8 9c-2.600-2.600-3.800-5.600-3.800-9s1.200-6.400 3.800-9z") }
    val finger by lazy { icon("finger", "M12 11v3c0 2.4-.5 4.6-1.4 6.6", "M8.600 19.400c.6-1.600.9-3.400.9-5.400v-3a2.500 2.500 0 0 1 5 0v3c0 2.600-.4 5-1.200 7.200", "M5.800 17c.3-1 .4-2 .4-3v-3a5.800 5.800 0 0 1 11.600 0v3c0 1.800-.2 3.500-.5 5.200", "M4 7.800A9 9 0 0 1 20 7.800") }
    val folder by lazy { icon("folder", "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z") }
    val battery by lazy { icon("battery", "M3 8h15v8H3z", "M21 11v2", "M6 11h6") }
    val storage by lazy { icon("storage", "M4 7h16M4 12h16M4 17h16") }
    val data by lazy { icon("data", "M4 18l5-5 4 4 7-7", "M15 10h5v5") }
    val code by lazy { icon("code", "M8 8l-4 4 4 4M16 8l4 4-4 4M13 6l-2 12") }
    val lock by lazy { icon("lock", "M7 11h10a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2z", "M8 11V7a4 4 0 0 1 8 0v4") }
    val bell by lazy { icon("bell", "M6 16v-5a6 6 0 0 1 12 0v5l2 2H4z", "M10 20a2 2 0 0 0 4 0") }
    val image by lazy { icon("image", "M5 4h14a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M4 16l5-5 4 4 3-3 4 4", "M15 8h.01") }
    val video by lazy { icon("video", "M4 6h11a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1z", "M16 10l5-3v10l-5-3") }
    val music by lazy { icon("music", "M9 18V5l11-2v13", "M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0z", "M20 16a3 3 0 1 1-6 0a3 3 0 1 1 6 0z") }
    val doc by lazy { icon("doc", "M6 3h8l5 5v12a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M14 3v5h5", "M9 13h6M9 17h6") }
    val box by lazy { icon("box", "M3 7l9-4 9 4-9 4z", "M3 7v10l9 4 9-4V7", "M12 11v10") }
    val download by lazy { icon("download", "M12 4v11M7 10l5 5 5-5", "M5 20h14") }
    // Wallet (1.1.1): olho (mostrar/esconder valores), carteira e robô do bot
    val eye by lazy { icon("eye", "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z") }
    val eyeOff by lazy { icon("eyeOff", "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z", "M3 3l18 18") }
    val wallet by lazy { icon("wallet", "M4 7h15a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a2 2 0 0 1 2-2h11", "M16 13h.01") }
    val bot by lazy { icon("bot", "M6 9h12a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z", "M12 5v4", "M12 3h.01", "M9 14h.01M15 14h.01") }
    // som no Hélio (1.43.0): tocar, pausar, anterior e próxima
    val play by lazy { icon("play", "M8 5l11 7-11 7z") }
    val speaker by lazy { icon("speaker", "M4 9.5v5h3.5L12 18.5v-13L7.5 9.5z", "M15.5 9a4 4 0 0 1 0 6", "M18 6.5a7.5 7.5 0 0 1 0 11") }
    val pause by lazy { icon("pause", "M8 5v14M16 5v14") }
    val skipPrev by lazy { icon("skipPrev", "M7 5v14", "M19 6l-9 6 9 6z") }
    val skipNext by lazy { icon("skipNext", "M17 5v14", "M5 6l9 6-9 6z") }
}
