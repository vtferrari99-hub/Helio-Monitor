package com.coffeelabs.monitor.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val MINUTE = 60_000L
const val HOUR = 3_600_000L
const val DAY = 86_400_000L

/** Formatadores em pt-BR usados em todo o app. */
object Fmt {
    private val br: Locale = Locale.forLanguageTag("pt-BR")

    fun bytes(b: Long?): String {
        if (b == null || b < 0) return "—"
        if (b < 1024) return "$b B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var v = b / 1024.0
        var i = 0
        while (v >= 1024 && i < units.lastIndex) {
            v /= 1024
            i++
        }
        return String.format(br, "%.1f %s", v, units[i])
    }

    fun speed(bytesPerSecond: Long): String = bytes(bytesPerSecond) + "/s"

    fun dec(v: Double, digits: Int = 1): String = String.format(br, "%.${digits}f", v)

    fun duration(ms: Long): String {
        if (ms < MINUTE) return if (ms <= 0) "0 min" else "<1 min"
        val totalMin = ms / MINUTE
        val d = totalMin / 1440
        val h = (totalMin % 1440) / 60
        val m = totalMin % 60
        return when {
            d > 0 -> "${d}d ${h}h"
            h > 0 -> "${h}h ${m}min"
            else -> "${m} min"
        }
    }

    fun dateTime(ts: Long): String = SimpleDateFormat("dd/MM HH:mm", br).format(Date(ts))

    fun date(ts: Long): String = SimpleDateFormat("dd/MM/yyyy", br).format(Date(ts))

    fun ago(ts: Long): String {
        val d = System.currentTimeMillis() - ts
        return when {
            d < MINUTE -> "agora"
            d < HOUR -> "há ${d / MINUTE} min"
            d < DAY -> "há ${d / HOUR} h"
            else -> "há ${d / DAY} dias"
        }
    }
}
