package com.coffeelabs.monitor.data

import org.bouncycastle.asn1.ASN1Boolean
import org.bouncycastle.asn1.ASN1Enumerated
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.ASN1OctetString
import org.bouncycastle.asn1.ASN1Primitive
import org.bouncycastle.asn1.ASN1Sequence
import org.bouncycastle.asn1.ASN1TaggedObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Raio-X do núcleo (1.21.0): a nota de integridade do Hélio e do aparelho. Lógica pura (sem Android), para dar para testar.
 * Quem coleta os fatos é o [com.coffeelabs.monitor.guard.CoreCheck].
 *
 * - App: assinatura oficial, depurador e ganchos (o mesmo [ShieldLogic] da autoconferência da 1.14.0).
 * - Aparelho: sinais de root, sistema com chave de teste, depuração USB e idade do patch de segurança.
 * - Chip: a atestação de chave (o chip assina como o celular ligou: bootloader travado e sistema oficial).
 *   É lida no próprio celular: vale como sinal forte, mas quem domina o sistema inteiro pode enganar (o Google recomenda
 *   conferir fora do aparelho; essa parte ficou de fora por decisão do dono).
 */
object CoreLogic {
    enum class Mark { OK, INFO, WARN, BAD }
    data class Item(val mark: Mark, val area: String, val text: String)

    /** O que o chip assinou. [bootState]: 0 verificado, 1 assinado por outra chave, 2 sem verificação, 3 falhou. [level]: 0 software, 1 TEE, 2 StrongBox. */
    data class Attest(val bootState: Int, val locked: Boolean, val level: Int, val osPatch: Int?)

    data class Device(
        val rootSigns: List<String> = emptyList(),
        val testKeys: Boolean = false,
        val adb: Boolean = false,
        /** Build.VERSION.SECURITY_PATCH ("2026-11-01"). */
        val securityPatch: String? = null,
        val attest: Attest? = null,
        /** Por que a atestação não veio (aparelho sem suporte, erro). */
        val attestError: String? = null,
    )

    data class Facts(val threats: List<Threat>, val device: Device, val version: String)

    data class Report(val time: Long, val items: List<Item>, val version: String) {
        /** A nota: o ponto mais grave (informação sozinha não muda o ✅). */
        val mark: Mark get() = items.filter { it.mark != Mark.INFO }.maxOfOrNull { it.mark } ?: Mark.OK
    }

    const val PATCH_WARN_MONTHS = 6L

    fun items(f: Facts, today: LocalDate): List<Item> {
        val out = mutableListOf<Item>()
        // ---- app ----
        val app = ShieldLogic.integrityOnly(f.threats)
        app.forEach { out += Item(Mark.BAD, "App", "${it.title}: ${it.detail}") }
        if (app.isEmpty()) out += Item(Mark.OK, "App", "Hélio ${f.version} com a assinatura oficial, sem depurador e sem ganchos.")
        // ---- aparelho ----
        val d = f.device
        if (d.rootSigns.isNotEmpty()) out += Item(Mark.BAD, "Aparelho", "Sinais de root: ${d.rootSigns.take(3).joinToString(", ")}.")
        if (d.testKeys) out += Item(Mark.WARN, "Aparelho", "O sistema foi assinado com chave de teste (não é o oficial da fábrica).")
        if (d.adb) out += Item(Mark.WARN, "Aparelho", "Depuração USB ligada: um computador ligado no cabo pode mexer no celular. Desligue nas Opções do desenvolvedor se não estiver usando.")
        d.securityPatch?.let { p -> patchMonths(p, today) }?.let { m ->
            out += if (m > PATCH_WARN_MONTHS) Item(Mark.WARN, "Aparelho", "Patch de segurança de ${patchName(d.securityPatch)}, há $m meses. Atualize o sistema nas configurações.")
            else Item(Mark.OK, "Aparelho", "Patch de segurança de ${patchName(d.securityPatch)}.")
        }
        if (d.rootSigns.isEmpty() && !d.testKeys) out += Item(Mark.OK, "Aparelho", "Sem sinais de root.")
        // ---- chip ----
        val a = d.attest
        when {
            a == null -> out += Item(Mark.INFO, "Chip", "Não consegui a atestação do chip${d.attestError?.let { " ($it)" }.orEmpty()}.")
            else -> {
                if (a.bootState != 0) out += Item(Mark.BAD, "Chip", "O chip diz que o sistema não é o oficial verificado (${bootName(a.bootState)}).")
                if (!a.locked) out += Item(Mark.BAD, "Chip", "O chip diz que o bootloader está aberto.")
                if (a.level == 0) out += Item(Mark.WARN, "Chip", "A atestação veio do software, não do chip: vale pouco.")
                if (a.bootState == 0 && a.locked && a.level > 0)
                    out += Item(Mark.OK, "Chip", "Bootloader travado e sistema oficial, assinado pelo ${if (a.level == 2) "StrongBox" else "chip seguro (TEE)"}.")
            }
        }
        return out
    }

    fun report(f: Facts, today: LocalDate, now: Long) = Report(now, items(f, today), f.version)

    /** A fala do Hélio: a nota e o que pesa. */
    fun speak(r: Report): String {
        val bad = r.items.filter { it.mark == Mark.BAD }
        val warn = r.items.filter { it.mark == Mark.WARN }
        return when (r.mark) {
            Mark.BAD -> "🚨 Núcleo mexido: ${bad.first().text.trimEnd('.').replaceFirstChar { it.lowercase() }}." +
                (if (bad.size > 1) " E mais ${bad.size - 1} ponto(s) grave(s)." else "") + " Tranquei a Wallet, as Gavetas, as subcarteiras e os sites."
            Mark.WARN -> "⚠️ Núcleo inteiro, com ${warn.size} ponto(s) de atenção: ${warn.first().text.trimEnd('.').replaceFirstChar { it.lowercase() }}."
            else -> "✅ Núcleo inteiro: " + r.items.filter { it.mark == Mark.OK }.joinToString(" ") { it.text }.take(260)
        }
    }

    fun patchMonths(p: String, today: LocalDate): Long? = runCatching {
        ChronoUnit.MONTHS.between(LocalDate.parse(p.take(10)), today).coerceAtLeast(0)
    }.getOrNull()

    private val months = listOf("janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro")
    fun patchName(p: String?): String = runCatching { LocalDate.parse(p!!.take(10)).let { "${months[it.monthValue - 1]} de ${it.year}" } }.getOrDefault(p.orEmpty())

    fun bootName(s: Int) = when (s) { 0 -> "verificado"; 1 -> "assinado por outra chave"; 2 -> "sem verificação"; 3 -> "verificação falhou"; else -> "estado $s" }

    // ---------- marcas de root (só leitura de caminhos e pacotes conhecidos) ----------

    val suPaths = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/data/local/xbin/su", "/data/local/bin/su", "/data/local/su",
        "/system/sd/xbin/su", "/system/bin/failsafe/su", "/system/app/Superuser.apk", "/sbin/.magisk", "/cache/.disable_magisk", "/dev/.magisk.unblock",
    )
    val rootPackages = mapOf(
        "com.topjohnwu.magisk" to "Magisk", "io.github.vvb2060.magisk" to "Magisk Alpha", "eu.chainfire.supersu" to "SuperSU",
        "me.weishu.kernelsu" to "KernelSU", "me.bmax.apatch" to "APatch", "com.koushikdutta.superuser" to "Superuser", "com.noshufou.android.su" to "Superuser",
        "org.lsposed.manager" to "LSPosed", "de.robv.android.xposed.installer" to "Xposed",
    )

    // ---------- atestação (ASN.1 da extensão 1.3.6.1.4.1.11129.2.1.17) ----------

    const val ATTEST_OID = "1.3.6.1.4.1.11129.2.1.17"
    private const val TAG_ROOT_OF_TRUST = 704
    private const val TAG_OS_PATCH = 706

    /**
     * Lê a descrição da chave (KeyDescription) que o chip pôs no certificado: nível de segurança da atestação,
     * RootOfTrust (bootloader travado e estado do boot verificado) e o patch do sistema. [extension] = o valor da extensão
     * (já sem o OCTET STRING de fora). null = não é uma descrição válida.
     */
    fun parseAttestation(extension: ByteArray): Attest? = runCatching {
        val seq = ASN1Sequence.getInstance(ASN1Primitive.fromByteArray(unwrap(extension)))
        val level = ASN1Enumerated.getInstance(seq.getObjectAt(1)).value.toInt()
        val sw = ASN1Sequence.getInstance(seq.getObjectAt(6))
        val hw = ASN1Sequence.getInstance(seq.getObjectAt(7))
        val rot = (find(hw, TAG_ROOT_OF_TRUST) ?: find(sw, TAG_ROOT_OF_TRUST))?.let { ASN1Sequence.getInstance(it) } ?: return null
        val locked = ASN1Boolean.getInstance(rot.getObjectAt(1)).isTrue
        val state = ASN1Enumerated.getInstance(rot.getObjectAt(2)).value.toInt()
        val patch = (find(hw, TAG_OS_PATCH) ?: find(sw, TAG_OS_PATCH))?.let { ASN1Integer.getInstance(it).value.toInt() }
        Attest(state, locked, level, patch)
    }.getOrNull()

    /** A extensão às vezes chega embrulhada num OCTET STRING (como vem de getExtensionValue). */
    private fun unwrap(b: ByteArray): ByteArray = runCatching {
        val p = ASN1Primitive.fromByteArray(b)
        if (p is ASN1OctetString) p.octets else b
    }.getOrDefault(b)

    private fun find(list: ASN1Sequence, tag: Int): org.bouncycastle.asn1.ASN1Encodable? =
        list.objects.toList().mapNotNull { it as? ASN1TaggedObject }.firstOrNull { it.tagNo == tag }?.explicitBaseObject
}
