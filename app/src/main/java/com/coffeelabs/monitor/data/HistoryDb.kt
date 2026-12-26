package com.coffeelabs.monitor.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.HOUR
import com.coffeelabs.monitor.util.MINUTE

data class Sample(
    val ts: Long,
    val battery: Int,
    val tempC: Double,
    val charging: Boolean,
    val ramUsed: Long,
    val ramTotal: Long,
    val storageFree: Long,
    val storageTotal: Long,
    val thermal: Int,
) {
    val ramPct: Float get() = if (ramTotal > 0) ramUsed * 100f / ramTotal else 0f
}

data class EventRow(
    val id: Long,
    val ts: Long,
    val severity: Severity,
    val type: String,
    val title: String,
    val message: String,
)

class HistoryDb private constructor(ctx: Context) :
    SQLiteOpenHelper(ctx, "history.db", null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE samples (ts INTEGER PRIMARY KEY, battery INTEGER, temp REAL, " +
                "charging INTEGER, ram_used INTEGER, ram_total INTEGER, storage_free INTEGER, " +
                "storage_total INTEGER, thermal INTEGER)"
        )
        db.execSQL(
            "CREATE TABLE events (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, " +
                "severity TEXT, type TEXT, title TEXT, message TEXT)"
        )
        db.execSQL("CREATE INDEX idx_events_ts ON events(ts)")
        createTrash(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createTrash(db)
    }

    private fun createTrash(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS trash (id INTEGER PRIMARY KEY AUTOINCREMENT, original TEXT, " +
                "trash_path TEXT, size INTEGER, deleted_at INTEGER)"
        )
    }

    fun addTrash(original: String, trashPath: String, size: Long, deletedAt: Long) {
        val cv = ContentValues().apply {
            put("original", original)
            put("trash_path", trashPath)
            put("size", size)
            put("deleted_at", deletedAt)
        }
        writableDatabase.insert("trash", null, cv)
    }

    fun trashItems(): List<TrashItem> {
        val out = ArrayList<TrashItem>()
        readableDatabase.rawQuery(
            "SELECT id, original, trash_path, size, deleted_at FROM trash ORDER BY deleted_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(TrashItem(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getLong(3), c.getLong(4)))
            }
        }
        return out
    }

    fun removeTrash(id: Long) {
        writableDatabase.delete("trash", "id = ?", arrayOf(id.toString()))
    }

    fun insertSample(s: Sample) {
        val cv = ContentValues().apply {
            put("ts", s.ts)
            put("battery", s.battery)
            put("temp", s.tempC)
            put("charging", if (s.charging) 1 else 0)
            put("ram_used", s.ramUsed)
            put("ram_total", s.ramTotal)
            put("storage_free", s.storageFree)
            put("storage_total", s.storageTotal)
            put("thermal", s.thermal)
        }
        writableDatabase.insertWithOnConflict("samples", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun samplesSince(since: Long): List<Sample> {
        val out = ArrayList<Sample>()
        readableDatabase.rawQuery(
            "SELECT ts, battery, temp, charging, ram_used, ram_total, storage_free, storage_total, thermal " +
                "FROM samples WHERE ts >= ? ORDER BY ts",
            arrayOf(since.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Sample(
                        c.getLong(0), c.getInt(1), c.getDouble(2), c.getInt(3) == 1,
                        c.getLong(4), c.getLong(5), c.getLong(6), c.getLong(7), c.getInt(8)
                    )
                )
            }
        }
        return out
    }

    fun addEvent(ts: Long, severity: Severity, type: String, title: String, message: String) {
        val cv = ContentValues().apply {
            put("ts", ts)
            put("severity", severity.name)
            put("type", type)
            put("title", title)
            put("message", message)
        }
        writableDatabase.insert("events", null, cv)
        // Storage: o mesmo evento entra no histórico longo, com a origem tirada do tipo ("gh" → GitHub, "temp" → Sistema…)
        com.coffeelabs.monitor.store.HelioStore.recordNotice(
            type, when (severity) { Severity.HIGH -> 2; Severity.MEDIUM -> 1; else -> 0 }, title, message, ts,
        )
    }

    fun events(limit: Int): List<EventRow> {
        val out = ArrayList<EventRow>()
        readableDatabase.rawQuery(
            "SELECT id, ts, severity, type, title, message FROM events ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.coerceAtLeast(0).toString())
        ).use { c ->
            while (c.moveToNext()) {
                val sev = runCatching { Severity.valueOf(c.getString(2)) }.getOrDefault(Severity.INFO)
                out.add(EventRow(c.getLong(0), c.getLong(1), sev, c.getString(3) ?: "", c.getString(4) ?: "", c.getString(5) ?: ""))
            }
        }
        return out
    }

    fun prune(now: Long = System.currentTimeMillis()) {
        writableDatabase.delete("samples", "ts < ?", arrayOf((now - 30 * DAY).toString()))
        writableDatabase.delete("events", "ts < ?", arrayOf((now - 90 * DAY).toString()))
    }

    companion object {
        @Volatile
        private var instance: HistoryDb? = null

        fun get(ctx: Context): HistoryDb =
            instance ?: synchronized(this) {
                instance ?: HistoryDb(ctx.applicationContext).also { instance = it }
            }
    }
}

object HistoryStats {
    /** Média de %/hora gasta enquanto descarregando (ignora lacunas e recargas). */
    fun drainPerHour(samples: List<Sample>): Double? {
        var drop = 0.0
        var ms = 0L
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val dt = b.ts - a.ts
            if (dt <= 0 || dt > 2 * HOUR) continue
            if (a.charging || b.charging) continue
            if (b.battery > a.battery) continue
            drop += (a.battery - b.battery)
            ms += dt
        }
        if (ms < 30 * MINUTE) return null
        return drop / (ms / HOUR.toDouble())
    }
}
