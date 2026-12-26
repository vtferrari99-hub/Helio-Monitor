package com.coffeelabs.monitor.data

/** Uma característica de um serviço Bluetooth LE: [props] = o que ela aceita (ler, escrever, avisar); [value] = o que foi lido, se foi. */
class GattChar(val uuid: String, val props: Int, val value: ByteArray? = null)

class GattService(val uuid: String, val chars: List<GattChar>)

/** Resultado do raio-X de um aparelho pareado. [error] = por que não deu (ou parou no meio). */
class XrayReport(val name: String, val addr: String, val services: List<GattService>, val error: String? = null)

/** Raio-X de aparelho Bluetooth LE. Lógica pura (sem Android): dá nome aos serviços e mede o que fica exposto. */
object GattLogic {
    const val READ = 0x02
    const val WRITE_NO_RESPONSE = 0x04
    const val WRITE = 0x08
    const val NOTIFY = 0x10
    const val INDICATE = 0x20

    /** Características que o raio-X lê (só informações do próprio aparelho; nada pessoal). */
    val WANTED = listOf(0x2A00, 0x2A29, 0x2A24, 0x2A26, 0x2A27, 0x2A28, 0x2A19)

    private val services = mapOf(
        0x1800 to "Identificação (nome do aparelho)", 0x1801 to "Controle da conexão", 0x180A to "Informações do aparelho", 0x180F to "Bateria",
        0x180D to "Batimentos cardíacos", 0x1812 to "Teclado/mouse (HID)", 0x1805 to "Hora", 0x1811 to "Alertas", 0x1802 to "Alerta imediato",
        0x1803 to "Perda de conexão", 0x1804 to "Potência do sinal", 0x1816 to "Cadência (bicicleta)", 0x1818 to "Potência (bicicleta)",
        0x181A to "Sensores de ambiente", 0x181C to "Dados do usuário", 0x181D to "Balança", 0x1810 to "Pressão arterial", 0x1809 to "Termômetro",
        0x1814 to "Corrida", 0x1826 to "Aparelho de ginástica", 0x183B to "Sensor binário", 0x184E to "Controle de áudio", 0x184F to "Transmissão de áudio",
        0x1843 to "Controle de volume", 0x1844 to "Volume (canais)", 0x1848 to "Controle de mídia", 0x1850 to "Áudio LE (publicado)", 0x1853 to "Áudio LE (comum)",
        0x1854 to "Aparelho auditivo", 0xFE2C to "Pareamento rápido do Google", 0xFD5A to "Samsung SmartTag", 0xFD69 to "Samsung", 0xFEAA to "Google (Eddystone)",
        0xFEED to "Tile", 0xFE9F to "Google", 0xFD6F to "Aviso de exposição", 0xFEF3 to "Google", 0xFE59 to "Atualização de firmware (Nordic)",
        0xFE95 to "Xiaomi", 0xFEE0 to "Xiaomi/Huami", 0xFEE7 to "Tencent", 0xFDF0 to "Google", 0xFD87 to "Google",
    )

    /** "0000180f-0000-1000-8000-00805f9b34fb" → 0x180F; serviço próprio (128 bits) → null. */
    fun short(uuid: String): Int? {
        val u = uuid.lowercase()
        if (u.length != 36 || !u.startsWith("0000") || !u.endsWith("-0000-1000-8000-00805f9b34fb")) return null
        return u.substring(4, 8).toIntOrNull(16)
    }

    fun serviceName(uuid: String): String = short(uuid)?.let { services[it] ?: "Serviço padrão 0x%04X".format(it) } ?: "Serviço próprio do fabricante"

    private fun str(b: ByteArray?) = b?.let { String(it, Charsets.UTF_8).trim { c -> c <= ' ' }.filter { c -> !c.isISOControl() }.take(60) }?.takeIf { it.isNotEmpty() }

    private fun value(r: XrayReport, id: Int): ByteArray? = r.services.asSequence().flatMap { it.chars.asSequence() }.firstOrNull { short(it.uuid) == id }?.value

    /** O que o aparelho diz de si mesmo: (rótulo, valor). Só o que ele respondeu. */
    fun facts(r: XrayReport): List<Pair<String, String>> = buildList {
        str(value(r, 0x2A00))?.let { add("Nome no ar" to it) }
        str(value(r, 0x2A29))?.let { add("Fabricante" to it) }
        str(value(r, 0x2A24))?.let { add("Modelo" to it) }
        (str(value(r, 0x2A26)) ?: str(value(r, 0x2A28)))?.let { add("Versão do programa" to it) }
        str(value(r, 0x2A27))?.let { add("Versão da peça" to it) }
        value(r, 0x2A19)?.firstOrNull()?.let { b -> (b.toInt() and 0xFF).takeIf { it in 0..100 }?.let { add("Bateria" to "$it%") } }
    }

    /** Quantas características aceitam cada coisa: (leitura, escrita, avisos). */
    fun exposure(r: XrayReport): Triple<Int, Int, Int> {
        val all = r.services.flatMap { it.chars }
        return Triple(all.count { it.props and READ != 0 }, all.count { it.props and (WRITE or WRITE_NO_RESPONSE) != 0 }, all.count { it.props and (NOTIFY or INDICATE) != 0 })
    }

    /** O aparelho se apresenta como teclado/mouse? (normal em controles e teclados; estranho em fone ou lâmpada) */
    fun actsAsKeyboard(r: XrayReport): Boolean = r.services.any { short(it.uuid) == 0x1812 }

    /** Aceita atualização de programa pelo ar por um serviço conhecido? */
    fun hasFirmwareUpdate(r: XrayReport): Boolean = r.services.any { short(it.uuid) == 0xFE59 }

    /** Serviços próprios do fabricante (não dá para saber o que fazem só de olhar). */
    fun vendorServices(r: XrayReport): Int = r.services.count { short(it.uuid) == null }
}
