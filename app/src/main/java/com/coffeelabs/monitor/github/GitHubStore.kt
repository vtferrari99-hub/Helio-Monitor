package com.coffeelabs.monitor.github

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Tipos de aviso do GitHub que você pode ligar e desligar. */
enum class GhKind(val label: String, val words: List<String>) {
    COMMITS("commits", listOf("commit", "push")),
    BUILDS("builds", listOf("build", "compila", "actions", "workflow")),
    RELEASES("releases", listOf("release", "versao", "versoes")),
    ISSUES("issues e pull requests", listOf("issue", "pull", "pr ")),
    STARS("estrelas e forks", listOf("estrela", "star", "fork")),
    SECURITY("segurança", listOf("seguranca", "publico", "colaborador", "visibilidade")),
    REPOS("repositórios novos", listOf("repositorio novo", "repositorios novos", "branch")),
    TRAFFIC("visitas aos repositórios", listOf("visita", "visualiz", "trafego", "clone")),
}

/**
 * Configuração do monitor do GitHub, guardada só no celular.
 * O token (opcional) fica criptografado com uma chave do Android Keystore,
 * que nunca sai do aparelho.
 */
class GitHubStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("github", Context.MODE_PRIVATE)

    var user: String?
        get() = prefs.getString("user", null)
        set(v) = prefs.edit().putString("user", v).apply()

    val hasToken get() = prefs.contains("token")

    /** Trancado pela trava de pânico: o token continua guardado (cifrado), mas ninguém o usa até você destrancar com a digital. */
    val panicLocked get() = prefs.getBoolean("panic_lock", false)

    /** A vigia de visitas estava ligada quando a trava trancou? (para voltar como estava) */
    val visitWasOn get() = prefs.getBoolean("panic_visit", false)

    fun lockForPanic(visitWasOn: Boolean) = prefs.edit().putBoolean("panic_lock", true).putBoolean("panic_visit", visitWasOn).apply()

    fun unlockFromPanic() = prefs.edit().remove("panic_lock").remove("panic_visit").apply()

    /** Trancado = para o Hélio é como se não houvesse token: nenhuma consulta sai com ele. */
    fun token(): String? = if (panicLocked) null else prefs.getString("token", null)?.let { decrypt(it) }

    fun setToken(t: String?) {
        if (t == null) prefs.edit().remove("token").apply()
        // token novo colado por você: vale como reconexão (o trancado é substituído)
        else prefs.edit().putString("token", encrypt(t)).remove("panic_lock").remove("panic_visit").apply()
    }

    fun isOn(k: GhKind) = prefs.getBoolean("on_${k.name}", true)
    fun setOn(k: GhKind, on: Boolean) = prefs.edit().putBoolean("on_${k.name}", on).apply()

    /** Já fez a primeira leitura? (na primeira só anota, não avisa) */
    var primed: Boolean
        get() = prefs.getBoolean("primed", false)
        set(v) = prefs.edit().putBoolean("primed", v).apply()

    var lastEventId: Long
        get() = prefs.getLong("last_event", 0L)
        set(v) = prefs.edit().putLong("last_event", v).apply()

    var eventsEtag: String?
        get() = prefs.getString("etag_events", null)
        set(v) = prefs.edit().putString("etag_events", v).apply()

    fun lastRun(repo: String) = prefs.getLong("run_$repo", 0L)
    fun setLastRun(repo: String, id: Long) = prefs.edit().putLong("run_$repo", id).apply()
    fun lastConclusion(repo: String) = prefs.getString("concl_$repo", null)
    fun setLastConclusion(repo: String, c: String?) = prefs.edit().putString("concl_$repo", c).apply()
    fun stars(repo: String) = prefs.getInt("stars_$repo", -1)
    fun setStars(repo: String, n: Int) = prefs.edit().putInt("stars_$repo", n).apply()
    fun forks(repo: String) = prefs.getInt("forks_$repo", -1)
    fun setForks(repo: String, n: Int) = prefs.edit().putInt("forks_$repo", n).apply()
    fun wasPrivate(repo: String): Boolean? = if (prefs.contains("priv_$repo")) prefs.getBoolean("priv_$repo", false) else null
    fun setPrivate(repo: String, p: Boolean) = prefs.edit().putBoolean("priv_$repo", p).apply()

    /** Nomes dos seus repositórios (para o Hélio achar "acesse kimera" sem internet). */
    var repoNames: Set<String>
        get() = prefs.getStringSet("repo_names", emptySet()) ?: emptySet()
        set(v) = prefs.edit().putStringSet("repo_names", v).apply()

    fun seen(key: String) = prefs.getString("seen_$key", null)
    fun setSeen(key: String, v: String) = prefs.edit().putString("seen_$key", v).apply()
    fun count(key: String) = prefs.getInt("cnt_$key", -1)
    fun setCount(key: String, n: Int) = prefs.edit().putInt("cnt_$key", n).apply()

    var lastDeepCheck: Long
        get() = prefs.getLong("last_deep", 0L)
        set(v) = prefs.edit().putLong("last_deep", v).apply()

    var lastCheck: Long
        get() = prefs.getLong("last_check", 0L)
        set(v) = prefs.edit().putLong("last_check", v).apply()
    var lastError: String?
        get() = prefs.getString("last_error", null)
        set(v) = prefs.edit().putString("last_error", v).apply()

    fun disconnect() {
        prefs.edit().clear().apply()
    }

    // ---------- criptografia do token ----------
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(enc: String): String? = try {
        val all = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
        String(c.doFinal(all, 12, all.size - 12))
    } catch (e: Exception) {
        null
    }

    companion object {
        private const val ALIAS = "helio_github_token"

        /** Parece um token do GitHub? (para nunca mostrar nem guardar no chat) */
        fun looksLikeToken(s: String) = Regex("^(github_pat_|ghp_|gho_)[A-Za-z0-9_]{20,}$").matches(s.trim())
        /** Como o token aparece na conversa: só o tipo ("ghp_"), nenhum caractere do segredo. */
        fun mask(s: String): String = (Regex("^(github_pat_|ghp_|gho_)").find(s.trim())?.value ?: "") + "••••••••"
        fun validUser(s: String) = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$").matches(s.trim())
    }
}
