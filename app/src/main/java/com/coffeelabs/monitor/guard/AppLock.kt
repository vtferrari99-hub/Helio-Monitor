package com.coffeelabs.monitor.guard

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * Trava de abertura do Hélio: digital (ou rosto) ou o PIN/senha do próprio celular.
 * Pede de novo quando o Hélio fica mais de 30 s fora da tela.
 * Usa o sistema do Android: o Hélio nunca vê nem guarda a digital ou o PIN.
 */
object AppLock {
    private const val GRACE = 30_000L
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_applock", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", false)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
    }

    /** O celular tem PIN/senha/padrão? Sem isso não dá para travar. */
    fun deviceSecure(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    private var lastHidden = 0L
    private var unlockedThisRun = false

    fun onHidden() { lastHidden = System.currentTimeMillis() }

    /** Precisa pedir a digital agora? */
    fun needsUnlock(ctx: Context): Boolean {
        if (!enabled(ctx) || !deviceSecure(ctx)) return false
        if (!unlockedThisRun) return true
        return lastHidden > 0 && System.currentTimeMillis() - lastHidden > GRACE
    }

    fun markUnlocked() { unlockedThisRun = true; lastHidden = 0L }

    /** Mostra o pedido de digital/PIN do Android. */
    /** Guardado aqui para o Android não descartar o pedido no meio. */
    private var signal: CancellationSignal? = null

    /** Motivo usado quando VOCÊ fechou a tela da digital (não é erro). */
    const val CANCELED = "cancelado"

    fun prompt(activity: Activity, title: String, onOk: () -> Unit, onFail: (String) -> Unit) {
        val started = android.os.SystemClock.elapsedRealtime()
        // se a digital não abrir, cai na tela de PIN/digital do próprio Android
        val fallback: (String) -> Unit = { why -> if (!confirmWithPin(activity, title, onOk, onFail)) onFail(why) }
        val b = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle("Digital ou o PIN do celular")
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            b.setDeviceCredentialAllowed(true)
        }
        val s = CancellationSignal().also { signal = it }
        runCatching {
            b.build().authenticate(
                s, activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
                    override fun onAuthenticationError(code: Int, msg: CharSequence) {
                        val shownFor = android.os.SystemClock.elapsedRealtime() - started
                        val userClosed = code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                            code == 13 || // botão "cancelar" da tela
                            (code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED && shownFor > 1500)
                        if (userClosed) onFail(CANCELED) else fallback("$msg (código $code)")
                    }
                },
            )
        }.onFailure { fallback(it.message ?: "não foi possível pedir a digital") }
    }

    /**
     * Só a digital cadastrada, sem PIN nem padrão. Para destrancar o que a trava de pânico fechou:
     * quem descobriu o PIN do celular não passa por aqui.
     */
    /**
     * Digital que destrava uma chave do chip (Wallet, 1.2.0): o [cipher] só funciona depois do toque.
     * Sem PIN: a chave da semente aceita só a digital forte.
     */
    fun promptBiometricCipher(activity: Activity, title: String, subtitle: String, cipher: javax.crypto.Cipher, onOk: (javax.crypto.Cipher) -> Unit, onFail: (String) -> Unit) {
        val s = CancellationSignal().also { signal = it }
        runCatching {
            val b = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButton("Cancelar", activity.mainExecutor) { _, _ -> onFail(CANCELED) }
            if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            b.build().authenticate(
                BiometricPrompt.CryptoObject(cipher), s, activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val c = result.cryptoObject?.cipher
                        if (c == null) onFail("o Android não devolveu a chave") else onOk(c)
                    }
                    override fun onAuthenticationError(code: Int, msg: CharSequence) {
                        val userClosed = code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED || code == 13
                        onFail(if (userClosed) CANCELED else "$msg (código $code)")
                    }
                },
            )
        }.onFailure { onFail(it.message ?: "não foi possível pedir a digital") }
    }

    fun promptBiometric(activity: Activity, title: String, onOk: () -> Unit, onFail: (String) -> Unit) {
        val s = CancellationSignal().also { signal = it }
        runCatching {
            val b = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setSubtitle("Só com a sua digital")
                .setNegativeButton("Cancelar", activity.mainExecutor) { _, _ -> onFail(CANCELED) }
            if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            b.build().authenticate(
                s, activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
                    override fun onAuthenticationError(code: Int, msg: CharSequence) {
                        val userClosed = code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED || code == 13
                        onFail(if (userClosed) CANCELED else "$msg (código $code)")
                    }
                },
            )
        }.onFailure { onFail(it.message ?: "não foi possível pedir a digital") }
    }

    /** Tela de confirmação do próprio Android (PIN, padrão ou digital). Devolve false se não deu para abrir. */
    private fun confirmWithPin(activity: Activity, title: String, onOk: () -> Unit, onFail: (String) -> Unit): Boolean {
        val ca = activity as? androidx.activity.ComponentActivity ?: return false
        val km = activity.getSystemService(KeyguardManager::class.java) ?: return false
        if (!km.isDeviceSecure) return false
        @Suppress("DEPRECATION")
        val intent = km.createConfirmDeviceCredentialIntent(title, "Confirme com a digital ou o PIN do celular") ?: return false
        val holder = arrayOfNulls<androidx.activity.result.ActivityResultLauncher<android.content.Intent>>(1)
        val launcher = ca.activityResultRegistry.register(
            "helio_pin_${System.nanoTime()}",
            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
        ) { r ->
            holder[0]?.unregister()
            if (r.resultCode == Activity.RESULT_OK) onOk() else onFail(CANCELED)
        }
        holder[0] = launcher
        return runCatching { launcher.launch(intent); true }.getOrElse { launcher.unregister(); false }
    }
}
