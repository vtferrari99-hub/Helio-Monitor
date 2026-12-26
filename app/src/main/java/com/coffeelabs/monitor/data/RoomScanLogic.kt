package com.coffeelabs.monitor.data

/** Um achado da varredura de quarto. [level]: 0 = ok, 1 = conferir, 2 = suspeito. */
data class RoomFinding(val step: String, val title: String, val detail: String, val level: Int)

/** Um lugar para olhar com os próprios olhos (o celular não enxerga dentro das coisas). */
data class RoomSpot(val id: String, val name: String, val hint: String)

/**
 * Varredura de quarto (hotel, Airbnb, sala de reunião): rede, Bluetooth, câmera com lanterna (reflexo de lente
 * e ímã) e os lugares para olhar. No fim, um relatório. Lógica pura (sem Android).
 *
 * Nada aqui tenta senha, conecta em aparelho de outra pessoa ou ataca: só escuta o que os aparelhos anunciam
 * e o que a rede em que você já está mostra.
 */
object RoomScanLogic {
    const val NET = "Rede"
    const val BT = "Bluetooth"
    const val CAM = "Câmera e lanterna"
    const val LOOK = "Olhar de perto"

    /** Nomes de rede Wi-Fi típicos de câmera barata (muitas criam a própria rede para configurar). */
    private val camSsid = Regex(
        "(?i)(camera|cam[_-]|[_-]cam|^cam\\d|ipc[_-]|wifi_?cam|hd_?cam|v380|yoosee|jxlcam|xmeye|icsee|cloudcam|spycam|minicam|mini_?dv|dvr|nvr|ezviz|tapo_?c\\d|imou|wyze|hikvision|dahua|car_?dv|smart_?cam|ipcam|bbcam|lookcam|camhi|ctronics|annke|reolink)",
    )
    /** Nomes Bluetooth típicos de câmera, gravador ou escuta. */
    private val camBt = Regex("(?i)(camera|cam[_-]|[_-]cam|ipcam|minicam|spycam|lookcam|dvr|spy|recorder|gravador|v380|yoosee)")

    fun cameraSsid(ssid: String): Boolean = ssid.isNotBlank() && camSsid.containsMatchIn(ssid)

    fun cameraBtName(name: String?): Boolean = !name.isNullOrBlank() && camBt.containsMatchIn(name)

    /** Lugares onde câmera escondida costuma ficar num quarto. */
    val spots = listOf(
        RoomSpot("fumaca", "Detector de fumaça", "Furinho preto na frente ou luz que pisca"),
        RoomSpot("tomada", "Tomadas e carregadores USB", "Carregador \"que não carrega\", furo no meio"),
        RoomSpot("relogio", "Relógio e despertador", "Furo no mostrador, cabo que não precisava"),
        RoomSpot("tv", "TV, caixa de som e roteador", "Lente pequena na moldura, luz acesa com tudo desligado"),
        RoomSpot("quadro", "Quadros e espelhos", "Espelho: encoste o dedo; sem espaço entre dedo e reflexo, olhe atrás"),
        RoomSpot("luz", "Luminárias e ar-condicionado", "Furo ou peça preta que não combina"),
        RoomSpot("banheiro", "Banheiro e cabeceira", "Ganchos, saboneteiras, porta-objetos"),
    )

    /** Achados da rede: redes com cara de câmera e aparelhos-câmera na rede em que você está. */
    fun netFindings(ssids: List<String>, lanCameras: List<String>, onWifi: Boolean): List<RoomFinding> = buildList {
        ssids.filter { cameraSsid(it) }.distinct().forEach { add(RoomFinding(NET, "Rede com nome de câmera: $it", "Muitas câmeras baratas criam uma rede própria. Pergunte ao anfitrião o que é.", 2)) }
        lanCameras.distinct().forEach { add(RoomFinding(NET, "Câmera na rede: $it", "Aparelho que se apresenta como câmera (ou com vídeo ao vivo aberto) na rede do lugar.", 2)) }
        if (isEmpty()) add(RoomFinding(NET, "Nada com cara de câmera na rede", if (onWifi) "Redes ao redor e aparelhos da rede conferidos." else "Redes ao redor conferidas (você não está no Wi-Fi do lugar, então a rede de dentro ficou de fora).", 0))
    }

    /** Achados do Bluetooth: rastreadores que não são seus e nomes com cara de câmera ou gravador. */
    fun btFindings(hits: List<RadarHit>): List<RoomFinding> = buildList {
        hits.filter { it.suspect }.forEach { add(RoomFinding(BT, "${it.tracker?.short ?: "Rastreador"} por perto", "Sinal ${RadarLogic.band(it.rssi)}. Use \"caçar rastreador\" para achar onde está.", 1)) }
        hits.filter { !it.mine && cameraBtName(it.name) }.forEach { add(RoomFinding(BT, "Bluetooth com nome suspeito: ${it.name}", "Nome de câmera ou gravador. Sinal ${RadarLogic.band(it.rssi)}.", 2)) }
        if (isEmpty()) add(RoomFinding(BT, "Bluetooth sem nada estranho", "${hits.size} aparelho(s) por perto, nenhum rastreador nem nome de câmera.", 0))
    }

    /** Achados da passada com a câmera: reflexos confirmados e ímã forte. */
    fun camFindings(glints: Int, magnet: Boolean, cells: Int): List<RoomFinding> = buildList {
        if (cells < 20 && glints == 0) {
            add(RoomFinding(CAM, "Passada com a câmera não feita", "Abra a câmera, passe a lanterna devagar pelo quarto.", 1))
            return@buildList
        }
        if (glints > 0) add(RoomFinding(CAM, "$glints reflexo(s) parado(s) no mesmo lugar", "Pode ser lente. Vá até o ponto marcado e olhe de perto com a lanterna.", 2))
        if (magnet) add(RoomFinding(CAM, "Ímã forte em algum ponto", "Alto-falante, motor ou fixação. Confira o que tem ali.", 1))
        if (glints == 0 && !magnet) add(RoomFinding(CAM, "Câmera e ímã sem nada estranho", "Nenhum reflexo parado e nenhum ímã forte na passada.", 0))
    }

    fun lookFindings(checked: Set<String>, flagged: Set<String>): List<RoomFinding> = buildList {
        spots.filter { it.id in flagged }.forEach { add(RoomFinding(LOOK, "Estranho: ${it.name}", "Você marcou para conferir.", 2)) }
        val left = spots.count { it.id !in checked && it.id !in flagged }
        if (left > 0) add(RoomFinding(LOOK, "$left lugar(es) sem olhar", spots.filter { it.id !in checked && it.id !in flagged }.joinToString(", ") { it.name.lowercase() }, 1))
        else if (flagged.isEmpty()) add(RoomFinding(LOOK, "Lugares conferidos", "Todos os ${spots.size} lugares olhados, nada estranho.", 0))
    }

    /** Nível do relatório inteiro e a frase do Hélio. */
    fun verdict(all: List<RoomFinding>): Pair<Int, String> {
        val worst = all.maxOfOrNull { it.level } ?: 0
        val bad = all.count { it.level == 2 }
        return worst to when (worst) {
            2 -> "Achei $bad coisa(s) para levar a sério. Confira cada uma; se confirmar câmera, não mexa, fotografe e fale com o anfitrião ou a polícia."
            1 -> "Nada grave, mas ficaram pontos para conferir."
            else -> "Quarto limpo no que eu consigo ver: rede, Bluetooth, reflexos e ímã sem nada estranho."
        }
    }

    fun report(all: List<RoomFinding>): String {
        val (_, line) = verdict(all)
        return line + "\n" + all.joinToString("\n") { (if (it.level == 2) "🚨 " else if (it.level == 1) "⚠️ " else "✓ ") + it.step + ": " + it.title }
    }
}
