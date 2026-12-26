package com.coffeelabs.monitor.store

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.Sealer
import org.json.JSONObject
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * Storage do Hélio: um lugar só para tudo o que ele registra (amostras do celular, alertas, avisos do firewall,
 * Bluetooth, rede, GitHub, arquivos). É o "módulo de dados": o resto do app só usa [record] para gravar e
 * [stats] / [recent] / [between] / [clusters] para ler, então dá para trocar o que há por baixo sem mexer no resto.
 *
 * - Fica só neste celular (banco `helio_store.db`). Nada daqui sai para a internet.
 * - O conteúdo de cada registro (título e detalhes) é cifrado com uma chave do chip de segurança (AES-GCM).
 *   Ficam abertos só a hora, a origem, o tipo e o nível, que é o que o banco precisa para filtrar.
 * - Gravar nunca trava quem chamou: entra numa fila e uma linha só escreve.
 * - Com as memórias trancadas (trava de pânico) o Hélio continua gravando, mas não mostra nada até a digital.
 */
object HelioStore {
    private const val DAY = 86_400_000L
    private const val TABLE = "rows"

    @Volatile private var db: Db? = null
    @Volatile private var app: Context? = null
    private val sealer: Sealer = KeystoreSealer("helio_storage")
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "helio-storage").apply { isDaemon = true } }

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "helio_store.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE $TABLE (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, source TEXT NOT NULL, kind TEXT NOT NULL, level INTEGER NOT NULL, body BLOB NOT NULL)")
            db.execSQL("CREATE INDEX idx_rows_ts ON $TABLE(ts)")
            db.execSQL("CREATE INDEX idx_rows_source ON $TABLE(source, ts)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    /** Chamado uma vez quando o app sobe. Antes disso, [record] não faz nada. */
    fun init(ctx: Context) {
        if (db != null) return
        synchronized(this) {
            if (db != null) return
            app = ctx.applicationContext
            db = Db(ctx.applicationContext)
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_storage", Context.MODE_PRIVATE)

    /** A gravação automática está ligada? (padrão: sim) */
    fun on(ctx: Context): Boolean = prefs(ctx).getBoolean("on", true)
    fun setOn(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("on", on).apply() }

    private fun aad(ts: Long, source: String, kind: String) = "$ts|$source|$kind".toByteArray(Charsets.UTF_8)

    /**
     * Guarda um registro. Pode ser chamado de qualquer lugar e de qualquer linha de execução: volta na hora.
     * Com a gravação pausada, não guarda. Se a cifra falhar, o registro é descartado (nada fica gravado em aberto).
     */
    fun record(source: String, kind: String, level: Int, title: String, data: Map<String, String> = emptyMap(), ts: Long = System.currentTimeMillis()) {
        val ctx = app ?: return
        val helper = db ?: return
        runCatching {
            writer.execute {
                runCatching { if (on(ctx)) insert(helper.writableDatabase, ts, source, kind, level, title, data) }
            }
        }
    }

    /** Um aviso do Hélio (alerta ou pop-up) vira registro: a chave dele diz a origem e o tipo. */
    fun recordNotice(key: String, level: Int, title: String, text: String, ts: Long = System.currentTimeMillis()) =
        record(StoreLogic.sourceOf(key), StoreLogic.kindOf(key), level, title, if (text.isBlank()) emptyMap() else mapOf("texto" to text), ts)

    private fun insert(w: SQLiteDatabase, ts: Long, source: String, kind: String, level: Int, title: String, data: Map<String, String>) {
        val src = source.take(24)
        val knd = kind.take(24)
        val d = JSONObject()
        data.entries.take(24).forEach { (k, v) -> d.put(k.take(32), StoreLogic.tidy(v, StoreLogic.MAX_VALUE)) }
        val plain = JSONObject().put("t", StoreLogic.tidy(title, StoreLogic.MAX_TITLE)).put("d", d).toString().toByteArray(Charsets.UTF_8)
        val body = sealer.seal(plain, aad(ts, src, knd))
        w.insert(TABLE, null, ContentValues().apply {
            put("ts", ts); put("source", src); put("kind", knd); put("level", level.coerceIn(0, 2)); put("body", body)
        })
    }

    private fun open(id: Long, ts: Long, source: String, kind: String, level: Int, body: ByteArray): StoreRow =
        runCatching {
            val o = JSONObject(String(sealer.open(body, aad(ts, source, kind)), Charsets.UTF_8))
            val d = o.optJSONObject("d") ?: JSONObject()
            val data = LinkedHashMap<String, String>()
            d.keys().forEach { k -> data[k] = d.optString(k) }
            StoreRow(id, ts, source, kind, level, o.optString("t"), data)
        }.getOrElse { StoreRow(id, ts, source, kind, level, "(registro ilegível)") }

    /**
     * Lê registros, do mais novo para o mais antigo. [source] null = todas as origens.
     * [routine] false = sem amostras e resumos. [body] false = sem abrir o conteúdo (título vazio), para quando só importa quando e de onde.
     */
    fun between(from: Long, to: Long, source: String? = null, limit: Int = 200, routine: Boolean = true, body: Boolean = true): List<StoreRow> {
        val helper = db ?: return emptyList()
        val where = StringBuilder("ts >= ? AND ts <= ?")
        val args = ArrayList<String>().apply { add(from.toString()); add(to.toString()) }
        if (source != null) { where.append(" AND source = ?"); args += source }
        if (!routine) where.append(" AND kind NOT IN (${StoreLogic.ROUTINE_KINDS.joinToString { "'$it'" }})")
        val cols = if (body) "id, ts, source, kind, level, body" else "id, ts, source, kind, level"
        val out = ArrayList<StoreRow>()
        return runCatching {
            helper.readableDatabase.rawQuery(
                "SELECT $cols FROM $TABLE WHERE $where ORDER BY ts DESC, id DESC LIMIT ?",
                (args + limit.coerceIn(1, 5000).toString()).toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    out += if (body) open(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getInt(4), c.getBlob(5))
                    else StoreRow(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getInt(4), "")
                }
            }
            out
        }.getOrDefault(out)
    }

    /** Os últimos registros (sem a rotina, a não ser que você peça uma origem feita dela: Sistema ou Treino). */
    fun recent(source: String?, since: Long, limit: Int): List<StoreRow> =
        between(since, Long.MAX_VALUE, source, limit, routine = StoreLogic.keepsRoutine(source))

    /** Quantos registros a busca abre, do mais novo para o mais antigo (cada um precisa ser decifrado para ser lido). */
    const val SEARCH_SCAN = 1500

    /**
     * Procura um texto no título e nos detalhes dos registros (sem ligar para acento ou maiúscula), do mais novo para o mais antigo.
     * Olha os [SEARCH_SCAN] mais recentes, fora amostras e resumos; pares de treino e notas entram.
     */
    fun search(term: String, limit: Int): List<StoreRow> {
        val helper = db ?: return emptyList()
        val skip = listOf(StoreLogic.KIND_SAMPLE, StoreLogic.KIND_DAY, StoreLogic.KIND_STATUS).joinToString { "'$it'" }
        val out = ArrayList<StoreRow>()
        return runCatching {
            helper.readableDatabase.rawQuery(
                "SELECT id, ts, source, kind, level, body FROM $TABLE WHERE kind NOT IN ($skip) ORDER BY ts DESC, id DESC LIMIT $SEARCH_SCAN", null,
            ).use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val r = open(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getInt(4), c.getBlob(5))
                    if (StoreLogic.matches(r, term)) out += r
                }
            }
            out
        }.getOrDefault(out)
    }

    /** Uma nota sua ("anotar no storage: …"). Devolve false se a gravação está pausada ou o Storage ainda não subiu. */
    fun note(ctx: Context, text: String): Boolean {
        if (db == null || !on(ctx)) return false
        record(StoreLogic.NOTAS, StoreLogic.KIND_NOTE, 0, text)
        return true
    }

    /** Momentos em que origens diferentes registraram algo quase juntas, desde [since]. Só abre o conteúdo do que entra na resposta. */
    fun clusters(since: Long, max: Int = 8): List<StoreCluster> {
        val meta = between(since, Long.MAX_VALUE, limit = 2000, routine = false, body = false)
        val found = StoreLogic.clusters(meta).take(max)
        if (found.isEmpty()) return found
        val helper = db ?: return found
        return found.map { cl ->
            StoreCluster(cl.rows.map { r ->
                runCatching {
                    helper.readableDatabase.rawQuery("SELECT body FROM $TABLE WHERE id = ?", arrayOf(r.id.toString())).use { c ->
                        if (c.moveToFirst()) open(r.id, r.ts, r.source, r.kind, r.level, c.getBlob(0)) else r
                    }
                }.getOrDefault(r)
            })
        }
    }

    /** Números do Storage. Não abre o conteúdo de nenhum registro (é rápido). */
    fun stats(ctx: Context, now: Long = System.currentTimeMillis()): StoreStats {
        val helper = db ?: return StoreStats(0, 0, null, 0L, emptyList())
        return runCatching {
            val r = helper.readableDatabase
            val bySource = ArrayList<Pair<String, Int>>()
            r.rawQuery("SELECT source, COUNT(*) FROM $TABLE GROUP BY source ORDER BY COUNT(*) DESC", null).use { c ->
                while (c.moveToNext()) bySource += c.getString(0) to c.getInt(1)
            }
            val today = StoreLogic.dayStart(now, TimeZone.getDefault().getOffset(now).toLong())
            val nToday = r.rawQuery("SELECT COUNT(*) FROM $TABLE WHERE ts >= ?", arrayOf(today.toString())).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            val first = r.rawQuery("SELECT MIN(ts) FROM $TABLE", null).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
            val f = ctx.getDatabasePath("helio_store.db")
            val bytes = listOf(f, java.io.File(f.path + "-wal")).sumOf { if (it.exists()) it.length() else 0L }
            StoreStats(bySource.sumOf { it.second }, nToday, first, bytes, bySource)
        }.getOrDefault(StoreStats(0, 0, null, 0L, emptyList()))
    }

    /** Apaga tudo (pedido seu, com a digital). Devolve quantos registros saíram. */
    fun clear(): Int {
        val helper = db ?: return 0
        return runCatching {
            // espera a fila esvaziar, para nenhum registro antigo ser gravado depois da limpeza
            writer.submit(java.util.concurrent.Callable {
                val n = helper.writableDatabase.delete(TABLE, "1", null)
                runCatching { helper.writableDatabase.execSQL("VACUUM") }
                n
            }).get()
        }.getOrDefault(0)
    }

    /**
     * Manutenção (roda junto da coleta, a cada ~15 min; quase sempre não tem nada a fazer):
     * 1. amostras com mais de 30 dias viram um resumo por dia;
     * 2. o que passou de 180 dias sai.
     */
    fun maintain(now: Long = System.currentTimeMillis()) {
        val helper = db ?: return
        runCatching {
            writer.execute {
                runCatching {
                    val w = helper.writableDatabase
                    val offset = TimeZone.getDefault().getOffset(now).toLong()
                    val cut = StoreLogic.dayStart(now - StoreLogic.SAMPLE_DAYS * DAY, offset)
                    // no máximo ~10 dias de amostras por vez, do mais antigo para o mais novo
                    val old = ArrayList<StoreRow>()
                    w.rawQuery(
                        "SELECT id, ts, source, kind, level, body FROM $TABLE WHERE kind = ? AND ts < ? ORDER BY ts LIMIT 1000",
                        arrayOf(StoreLogic.KIND_SAMPLE, cut.toString()),
                    ).use { c ->
                        while (c.moveToNext()) old += open(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getInt(4), c.getBlob(5))
                    }
                    val days = old.groupBy { StoreLogic.dayStart(it.ts, offset) }
                    // o lote encheu: o último dia pode ter vindo pela metade, então fica para a próxima rodada
                    val whole = if (old.size >= 1000) days - StoreLogic.dayStart(old.last().ts, offset) else days
                    whole.forEach { (day, rows) ->
                        val sum = StoreLogic.daySummary(rows) ?: return@forEach
                        w.beginTransaction()
                        try {
                            // meio-dia daquele dia: o resumo fica no dia certo mesmo se o fuso mudar
                            insert(w, day + DAY / 2, StoreLogic.SISTEMA, StoreLogic.KIND_DAY, 0, StoreLogic.dayTitle(sum), sum)
                            w.delete(TABLE, "kind = ? AND ts >= ? AND ts < ?", arrayOf(StoreLogic.KIND_SAMPLE, day.toString(), (day + DAY).toString()))
                            w.setTransactionSuccessful()
                        } finally {
                            w.endTransaction()
                        }
                    }
                    w.delete(TABLE, "ts < ?", arrayOf((now - StoreLogic.KEEP_DAYS * DAY).toString()))
                }
            }
        }
    }
}
