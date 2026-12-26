package com.coffeelabs.monitor.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Câmeras cadastradas. Tudo (inclusive usuário e senha) fica criptografado com uma chave
 * do chip de segurança do celular; não vai para backup nem sai do aparelho.
 */
object CamStore {
    private const val ALIAS = "helio_cams"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_cams", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    private fun seal(text: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    private fun open(data: String): String {
        val all = Base64.decode(data, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
        return String(c.doFinal(all, 12, all.size - 12))
    }

    @Synchronized fun list(ctx: Context): List<CamLogic.Cam> = runCatching {
        val raw = prefs(ctx).getString("list", null) ?: return emptyList()
        val a = JSONArray(open(raw))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            CamLogic.Cam(o.getString("id"), o.getString("n"), o.getString("ip"), o.optInt("pt", 554), o.getString("u"), o.getString("p"), o.getString("pa"))
        }
    }.getOrDefault(emptyList())

    @Synchronized private fun save(ctx: Context, cams: List<CamLogic.Cam>) {
        val a = JSONArray()
        cams.forEach { a.put(JSONObject().put("id", it.id).put("n", it.name).put("ip", it.ip).put("pt", it.port).put("u", it.user).put("p", it.pass).put("pa", it.path)) }
        prefs(ctx).edit().putString("list", seal(a.toString())).apply()
    }

    /** Guarda (ou troca, se já existir uma nesse endereço). No máximo 16 câmeras. */
    @Synchronized fun put(ctx: Context, cam: CamLogic.Cam): Boolean = runCatching {
        val rest = list(ctx).filter { it.ip != cam.ip }
        if (rest.size >= 16) return false
        save(ctx, rest + cam)
        true
    }.getOrDefault(false)

    @Synchronized fun remove(ctx: Context, id: String) { runCatching { save(ctx, list(ctx).filter { it.id != id }) } }

    fun last(ctx: Context): String? = prefs(ctx).getString("last", null)
    fun setLast(ctx: Context, id: String) { prefs(ctx).edit().putString("last", id).apply() }
}
