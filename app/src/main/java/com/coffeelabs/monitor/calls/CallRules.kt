package com.coffeelabs.monitor.calls

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import org.json.JSONArray
import org.json.JSONObject

/** O que fazer com quem não está nos seus contatos. */
enum class UnknownMode(val label: String) {
    OFF("deixar tocar"),
    SILENCE("silenciar"),
    REJECT("rejeitar"),
}

/** Regras do bloqueador de chamadas. Ficam salvas no próprio celular. */
data class CallRules(
    val hidden: Boolean = true,
    val unknown: UnknownMode = UnknownMode.SILENCE,
    val international: Boolean = false,
    val unverified: Boolean = true,
    /** Números completos que você bloqueou (só dígitos, com + se tiver). */
    val numbers: Set<String> = emptySet(),
    /** Começos de número, como "0303" ou "+234". */
    val prefixes: Set<String> = emptySet(),
)

/** Uma chamada que o bloqueador rejeitou ou silenciou. */
data class BlockEntry(val time: Long, val number: String, val reason: String, val silenced: Boolean)

/** O que o bloqueador decidiu para uma chamada. */
data class Decision(val reject: Boolean, val reason: String)

object CallStore {
    private const val PREFS = "calls"
    private const val MAX_LOG = 100

    fun load(ctx: Context): CallRules {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return CallRules(
            hidden = p.getBoolean("hidden", true),
            unknown = runCatching { UnknownMode.valueOf(p.getString("unknown", "SILENCE")!!) }.getOrDefault(UnknownMode.SILENCE),
            international = p.getBoolean("intl", false),
            unverified = p.getBoolean("unverified", true),
            numbers = p.getStringSet("numbers", emptySet())!!.toSet(),
            prefixes = p.getStringSet("prefixes", emptySet())!!.toSet(),
        )
    }

    fun save(ctx: Context, r: CallRules) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("hidden", r.hidden)
            .putString("unknown", r.unknown.name)
            .putBoolean("intl", r.international)
            .putBoolean("unverified", r.unverified)
            .putStringSet("numbers", r.numbers)
            .putStringSet("prefixes", r.prefixes)
            .apply()
    }

    fun log(ctx: Context): List<BlockEntry> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("log", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                BlockEntry(o.getLong("t"), o.getString("n"), o.getString("r"), o.getBoolean("s"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun addLog(ctx: Context, e: BlockEntry) {
        val list = (listOf(e) + log(ctx)).take(MAX_LOG)
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("t", it.time).put("n", it.number).put("r", it.reason).put("s", it.silenced)) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("log", arr.toString()).apply()
    }

    /** Deixa só dígitos (e o + do começo). "(11) 99999-8888" vira "11999998888". */
    fun normalize(raw: String): String {
        val t = raw.trim()
        val digits = t.filter { it.isDigit() }
        return if (t.startsWith("+")) "+$digits" else digits
    }

    /** O Monitor Hub é o app de triagem de chamadas? Sem isso, as regras não valem. */
    fun roleHeld(ctx: Context): Boolean = try {
        ctx.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
    } catch (e: Exception) {
        false
    }

    fun contactsGranted(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun isContact(ctx: Context, number: String): Boolean {
        if (!contactsGranted(ctx) || number.isBlank()) return false
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)
                ?.use { it.moveToFirst() } == true
        } catch (e: Exception) {
            false
        }
    }

    /** Formas do mesmo número para comparar: "+5511999998888" e "11999998888". */
    private fun forms(n: String): Set<String> {
        val out = mutableSetOf(n)
        if (n.startsWith("+55")) out += n.removePrefix("+55")
        if (n.startsWith("55") && n.length >= 12) out += n.removePrefix("55")
        if (n.startsWith("0") && n.length >= 12 && !n.startsWith("0303") && !n.startsWith("0800")) out += n.drop(3) // 0 + operadora (ex.: 015)
        return out
    }

    fun inBlocklist(r: CallRules, number: String): String? {
        val f = forms(normalize(number))
        r.numbers.firstOrNull { b -> f.any { it == b || (b.length >= 8 && it.endsWith(b.removePrefix("+55"))) } }?.let { return "Na sua lista" }
        r.prefixes.firstOrNull { p -> f.any { it.startsWith(p) } }?.let { return "Começa com $it" }
        return null
    }

    fun isInternational(number: String): Boolean {
        val n = normalize(number)
        return (n.startsWith("+") && !n.startsWith("+55")) || n.startsWith("00")
    }

    /**
     * Decide o que fazer. Ordem: sua lista > contatos (sempre tocam) > número falso >
     * internacional > desconhecido. Null = deixa tocar normalmente.
     */
    fun decide(ctx: Context, r: CallRules, number: String?, hidden: Boolean, verificationFailed: Boolean): Decision? {
        if (hidden || number.isNullOrBlank()) {
            return if (r.hidden) Decision(true, "Número oculto") else null
        }
        inBlocklist(r, number)?.let { return Decision(true, it) }
        if (isContact(ctx, number)) return null
        if (r.unverified && verificationFailed) return Decision(true, "Número falsificado")
        if (r.international && isInternational(number)) return Decision(true, "Internacional")
        // Só julga "desconhecido" se puder ler os contatos; assim nenhum contato é silenciado por engano.
        if (contactsGranted(ctx)) {
            when (r.unknown) {
                UnknownMode.SILENCE -> return Decision(false, "Desconhecido")
                UnknownMode.REJECT -> return Decision(true, "Desconhecido")
                UnknownMode.OFF -> Unit
            }
        }
        return null
    }
}
