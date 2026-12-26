package com.coffeelabs.monitor.data

import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.pkcs.RSAPrivateKey
import org.bouncycastle.asn1.pkcs.RSAPublicKey
import org.bouncycastle.asn1.sec.ECPrivateKey
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x9.ECNamedCurveTable
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers
import java.math.BigInteger
import java.security.MessageDigest

/**
 * Raio-X da chave privada achada dentro de um app (1.29.0). Para o relatório de quem precisa trocar a chave,
 * sem nunca mostrar a chave:
 * - tipo e tamanho (RSA 2048 bits, EC P-256…) e se é forte o bastante;
 * - impressão digital: SHA-256 da parte PÚBLICA da chave (a empresa compara com as chaves dela);
 * - se combina com algum certificado que vem no app (aí é a chave de um serviço de verdade).
 * Só lê. Não guarda, não exporta e não usa a chave para nada.
 */
object KeyLook {

    data class Info(
        /** "RSA", "EC P-256", "Ed25519", "DSA", "cifrada com senha", "OpenSSH". */
        val type: String,
        val bits: Int?,
        val encrypted: Boolean,
        /** null = forte o bastante; senão, o porquê de ser fraca. */
        val weak: String?,
        /** SHA-256 da chave pública (SubjectPublicKeyInfo), em hexadecimal. null = não deu para calcular. */
        val fingerprint: String?,
    ) {
        val label get() = type + (bits?.let { " $it bits" } ?: "")
    }

    private val pem = Regex("-----BEGIN ([A-Z ]*PRIVATE KEY)-----\\s*([A-Za-z0-9+/=\\s]+?)-----END [A-Z ]*PRIVATE KEY-----")
    private val pemOpen = Regex("-----BEGIN ([A-Z ]*PRIVATE KEY)-----\\s*([A-Za-z0-9+/=\\s]{120,})")

    fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** "ab12cd34…": o começo da impressão digital, para caber no cartão. */
    fun short(fp: String?): String? = fp?.let { it.take(16).chunked(4).joinToString(":") + "…" }

    private fun der(body: String): ByteArray? = runCatching { java.util.Base64.getMimeDecoder().decode(body.filter { !it.isWhitespace() }) }.getOrNull()

    /** Lê a chave do texto (PEM). null = não é uma chave privada inteira. */
    fun inspect(text: String): Info? {
        val m = pem.find(text) ?: pemOpen.find(text) ?: return null
        val kind = m.groupValues[1].trim()
        val bytes = der(m.groupValues[2]) ?: return null
        if (bytes.size < 32) return null
        return runCatching {
            when (kind) {
                "RSA PRIVATE KEY" -> rsa(RSAPrivateKey.getInstance(bytes))
                "EC PRIVATE KEY" -> ec(ECPrivateKey.getInstance(bytes), null)
                "PRIVATE KEY" -> pkcs8(PrivateKeyInfo.getInstance(bytes))
                "ENCRYPTED PRIVATE KEY" -> Info("cifrada com senha", null, true, null, null)
                "OPENSSH PRIVATE KEY" -> Info("OpenSSH", null, openSshEncrypted(bytes), null, null)
                "DSA PRIVATE KEY" -> Info("DSA", null, false, "DSA é ultrapassado", null)
                else -> Info(kind.removeSuffix(" PRIVATE KEY").ifBlank { "desconhecida" }, null, false, null, null)
            }
        }.getOrElse { Info(kind.removeSuffix(" PRIVATE KEY").ifBlank { "PKCS#8" } + " (não consegui ler por dentro)", null, false, null, null) }
    }

    private fun openSshEncrypted(b: ByteArray): Boolean {
        // "openssh-key-v1\0" + string ciphername; "none" = sem senha
        val s = String(b, 0, minOf(b.size, 64), Charsets.ISO_8859_1)
        return "none" !in s
    }

    private fun rsa(k: RSAPrivateKey): Info = rsaPub(k.modulus, k.publicExponent)

    private fun rsaPub(n: BigInteger, e: BigInteger): Info {
        val bits = n.bitLength()
        val spki = SubjectPublicKeyInfo(AlgorithmIdentifier(PKCSObjectIdentifiers.rsaEncryption, DERNull.INSTANCE), RSAPublicKey(n, e))
        return Info("RSA", bits, false, if (bits < 2048) "RSA com menos de 2048 bits já é quebrável" else null, sha256(spki.encoded))
    }

    private fun ec(k: ECPrivateKey, curveFromOuter: ASN1ObjectIdentifier?): Info {
        val curve = curveFromOuter ?: (k.parametersObject as? ASN1ObjectIdentifier)
            ?: return Info("EC", null, false, null, null)
        val x9 = ECNamedCurveTable.getByOID(curve)
        val name = ECNamedCurveTable.getName(curve) ?: curve.id
        val pretty = when (name) { "secp256r1", "prime256v1" -> "P-256"; "secp384r1" -> "P-384"; "secp521r1" -> "P-521"; else -> name }
        val bits = x9?.curve?.fieldSize
        val pub: ByteArray? = (k.publicKey as? org.bouncycastle.asn1.ASN1BitString)?.bytes ?: x9?.let { it.g.multiply(k.key).normalize().getEncoded(false) }
        val fp = pub?.let { sha256(SubjectPublicKeyInfo(AlgorithmIdentifier(X9ObjectIdentifiers.id_ecPublicKey, curve), it).encoded) }
        return Info("EC $pretty", bits, false, if (bits != null && bits < 224) "curva pequena demais" else null, fp)
    }

    private val ED25519 = ASN1ObjectIdentifier("1.3.101.112")
    private val DSA = ASN1ObjectIdentifier("1.2.840.10040.4.1")

    private fun pkcs8(p: PrivateKeyInfo): Info {
        val alg = p.privateKeyAlgorithm.algorithm
        return when (alg) {
            PKCSObjectIdentifiers.rsaEncryption -> rsa(RSAPrivateKey.getInstance(p.parsePrivateKey()))
            X9ObjectIdentifiers.id_ecPublicKey -> ec(ECPrivateKey.getInstance(p.parsePrivateKey()), p.privateKeyAlgorithm.parameters as? ASN1ObjectIdentifier)
            ED25519 -> {
                val sk = org.bouncycastle.asn1.ASN1OctetString.getInstance(p.parsePrivateKey()).octets
                val pk = ByteArray(32).also { org.bouncycastle.math.ec.rfc8032.Ed25519.generatePublicKey(sk, 0, it, 0) }
                Info("Ed25519", 256, false, null, sha256(SubjectPublicKeyInfo(AlgorithmIdentifier(ED25519), pk).encoded))
            }
            DSA -> Info("DSA", null, false, "DSA é ultrapassado", null)
            else -> Info("PKCS#8 (${alg.id})", null, false, null, null)
        }
    }

    // ---------- certificados que vêm no app ----------

    data class Cert(val subject: String, val fingerprint: String)

    private val certPem = Regex("-----BEGIN CERTIFICATE-----\\s*([A-Za-z0-9+/=\\s]{200,}?)-----END CERTIFICATE-----")

    /** Certificados em texto (PEM) dentro de [text]: nome e impressão digital da chave pública deles. */
    fun certsIn(text: String): List<Cert> = certPem.findAll(text).mapNotNull { m -> der(m.groupValues[1])?.let { certOf(it) } }.toList()

    /** Um certificado em binário (DER, arquivo .cer/.crt/.der). */
    fun certOf(der: ByteArray): Cert? = runCatching {
        val c = java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as java.security.cert.X509Certificate
        val cn = Regex("CN=([^,]+)").find(c.subjectX500Principal.name)?.groupValues?.get(1) ?: c.subjectX500Principal.name
        Cert(cn.take(80), sha256(c.publicKey.encoded))
    }.getOrNull()

    // ---------- onde está ----------

    private val libPrefixes = listOf(
        "Lorg/bouncycastle/", "Lorg/spongycastle/", "Lcom/google/", "Landroidx/", "Lkotlin", "Lokhttp3/", "Lokio/", "Lio/", "Lorg/apache/",
        "Lcom/facebook/", "Lcom/squareup/", "Lretrofit2/", "Lorg/conscrypt/", "Lcom/nimbusds/", "Lio/jsonwebtoken/", "Lnet/", "Lorg/jose4j/",
    )
    private val testWords = Regex("(?i)(test|sample|example|exemplo|demo|mock|fixture|dummy|fake)")

    /** "com.acmepay.app.Config" a partir de "Lcom/acmepay/app/Config;". */
    fun javaName(desc: String): String = desc.removePrefix("L").removeSuffix(";").replace('/', '.')

    /**
     * A chave está em código de biblioteca (de terceiros) ou do próprio app? [pkg] = pacote do app (ajuda a decidir).
     * null = não sei.
     */
    fun inLibrary(desc: String, pkg: String?): Boolean? {
        if (pkg != null) {
            val own = "L" + pkg.split('.').take(2).joinToString("/") + "/"
            if (desc.startsWith(own)) return false
        }
        if (libPrefixes.any { desc.startsWith(it) }) return true
        return if (pkg != null) true else null
    }

    /** O nome da classe ou do arquivo fala em teste/exemplo? (pista, não certeza) */
    fun looksTest(where: String): Boolean = testWords.containsMatchIn(where)
}
