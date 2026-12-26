package com.coffeelabs.monitor.guard

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.coffeelabs.monitor.BuildConfig
import com.coffeelabs.monitor.data.CoreLogic
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.work.Alerts
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.time.LocalDate

/**
 * Raio-X do núcleo (1.21.0): junta os fatos do app, do aparelho e do chip e dá a nota ([CoreLogic]).
 * Roda ao abrir o Hélio, ao voltar para ele e a cada 15 minutos com ele aberto. A atestação do chip (mais pesada)
 * roda no máximo uma vez por dia. Nota 🚨 tranca o sensível (Wallet, Gavetas, subcarteiras, endereços de uso único e sites)
 * e avisa. Nada sai do celular.
 */
object CoreCheck {
    private const val PREFS = "helio_core"
    private const val ALIAS = "helio_core_attest"
    private const val ATTEST_TTL = 24 * 3_600_000L
    private const val MIN_GAP = 60_000L

    @Volatile var last: CoreLogic.Report? = null
        private set
    @Volatile private var lastRun = 0L

    /** Confere agora. [quick] = pula se a última foi há menos de 1 minuto (volta ao app, timer). */
    @Synchronized fun run(ctx: Context, quick: Boolean = false, forceAttest: Boolean = false): CoreLogic.Report? {
        val now = System.currentTimeMillis()
        if (quick && now - lastRun < MIN_GAP) return last
        lastRun = now
        return runCatching {
            val app = ctx.applicationContext
            val facts = CoreLogic.Facts(WalletShield.threats(app, forceHooks = true), device(app, forceAttest), BuildConfig.VERSION_NAME)
            val r = CoreLogic.report(facts, LocalDate.now(), now)
            last = r
            if (r.mark == CoreLogic.Mark.BAD) lockSensitive(app, r)
            r
        }.getOrNull()
    }

    private fun lockSensitive(ctx: Context, r: CoreLogic.Report) {
        com.coffeelabs.monitor.assistant.WalletBus.lock()
        com.coffeelabs.monitor.store.HelioVault.lock()
        runCatching { com.coffeelabs.monitor.store.SubWalletStore.init(ctx); com.coffeelabs.monitor.store.SubWalletStore.lockAll("o núcleo do Hélio não está inteiro") }
        runCatching { com.coffeelabs.monitor.store.ReceiveSlotStore.init(ctx); com.coffeelabs.monitor.store.ReceiveSlotStore.dropKeys() }
        val bad = r.items.filter { it.mark == CoreLogic.Mark.BAD }
        Alerts(ctx).raise(
            "core:${bad.joinToString("|") { it.area }}", Severity.HIGH, "Núcleo do Hélio mexido",
            bad.joinToString(" ") { it.text } + " Tranquei a Wallet, as Gavetas, as subcarteiras e os sites. Abra o Hélio para seguir com as travas.",
            cooldownMs = 6 * 3_600_000L,
        )
    }

    fun device(ctx: Context, forceAttest: Boolean = false): CoreLogic.Device {
        val roots = CoreLogic.suPaths.filter { runCatching { File(it).exists() }.getOrDefault(false) } +
            CoreLogic.rootPackages.filter { (pkg, _) -> runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false) }.values
        val (attest, why) = attest(ctx, forceAttest)
        return CoreLogic.Device(
            rootSigns = roots.distinct(),
            testKeys = Build.TAGS?.contains("test-keys") == true,
            adb = runCatching { Settings.Global.getInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1 }.getOrDefault(false),
            securityPatch = Build.VERSION.SECURITY_PATCH,
            attest = attest, attestError = why,
        )
    }

    /** A atestação do chip, guardada por 1 dia (gerar a chave leva até 1 segundo). */
    private fun attest(ctx: Context, force: Boolean): Pair<CoreLogic.Attest?, String?> {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = p.getLong("at", 0L)
        if (!force && System.currentTimeMillis() - at < ATTEST_TTL && p.contains("state"))
            return CoreLogic.Attest(p.getInt("state", 3), p.getBoolean("locked", false), p.getInt("level", 0), p.getInt("patch", 0).takeIf { it > 0 }) to null
        return runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            gen.initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setAttestationChallenge(nonce)
                    .build(),
            )
            gen.generateKeyPair()
            try {
                val chain = ks.getCertificateChain(ALIAS)?.mapNotNull { it as? X509Certificate }.orEmpty()
                // vale a primeira extensão vindo da raiz para a folha (o Google manda não confiar nas outras)
                val ext = chain.asReversed().firstNotNullOfOrNull { it.getExtensionValue(CoreLogic.ATTEST_OID) }
                    ?: return@runCatching null to "o chip não mandou a atestação"
                val a = CoreLogic.parseAttestation(ext) ?: return@runCatching null to "atestação em formato desconhecido"
                p.edit().putLong("at", System.currentTimeMillis()).putInt("state", a.bootState).putBoolean("locked", a.locked)
                    .putInt("level", a.level).putInt("patch", a.osPatch ?: 0).apply()
                a to null
            } finally {
                runCatching { ks.deleteEntry(ALIAS) }
            }
        }.getOrElse { null to "o aparelho não fez a atestação" }
    }
}
