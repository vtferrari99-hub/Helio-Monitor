package com.coffeelabs.monitor.weather

import android.content.Context
import org.json.JSONObject
import java.net.URLEncoder

/** Uma cidade encontrada pelo nome. */
data class Place(val name: String, val region: String?, val lat: Double, val lon: Double)

data class DayForecast(val date: String, val code: Int, val max: Double, val min: Double, val rainChance: Int, val uv: Double)

data class WeatherReport(
    val place: Place,
    val temp: Double,
    val feels: Double,
    val humidity: Int,
    val wind: Double,
    val code: Int,
    val isDay: Boolean,
    val days: List<DayForecast>,
    val time: Long,
)

/**
 * Clima pela Open-Meteo: grátis, sem cadastro e sem chave.
 * Só manda o nome da cidade (ou coordenadas da cidade), nunca a sua localização exata.
 */
object WeatherClient {

    /** Sai sempre pelo portão de internet do Hélio (lista fechada de endereços, HTTPS, limites). */
    private fun get(url: String): JSONObject =
        JSONObject(com.coffeelabs.monitor.web.NetGate.fetch(com.coffeelabs.monitor.web.NetGate.Conn.CLIMA, url))

    /** Procura a cidade pelo nome; prefere uma do Brasil quando há várias com o mesmo nome. */
    fun find(name: String): Place? {
        val q = URLEncoder.encode(name.trim(), "UTF-8")
        val arr = get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=8&language=pt&format=json")
            .optJSONArray("results") ?: return null
        if (arr.length() == 0) return null
        var pick = arr.getJSONObject(0)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("country_code") == "BR") { pick = o; break }
        }
        return Place(
            name = pick.getString("name"),
            region = pick.optString("admin1").ifBlank { pick.optString("country") }.ifBlank { null },
            lat = pick.getDouble("latitude"),
            lon = pick.getDouble("longitude"),
        )
    }

    fun forecast(p: Place): WeatherReport {
        val o = get(
            "https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max" +
                "&timezone=auto&forecast_days=4",
        )
        val cur = o.getJSONObject("current")
        val d = o.getJSONObject("daily")
        val dates = d.getJSONArray("time")
        val days = (0 until dates.length()).map { i ->
            DayForecast(
                date = dates.getString(i),
                code = d.getJSONArray("weather_code").optInt(i),
                max = d.getJSONArray("temperature_2m_max").optDouble(i),
                min = d.getJSONArray("temperature_2m_min").optDouble(i),
                rainChance = d.getJSONArray("precipitation_probability_max").optInt(i, 0),
                uv = d.getJSONArray("uv_index_max").optDouble(i, 0.0),
            )
        }
        return WeatherReport(
            place = p,
            temp = cur.optDouble("temperature_2m"),
            feels = cur.optDouble("apparent_temperature"),
            humidity = cur.optInt("relative_humidity_2m"),
            wind = cur.optDouble("wind_speed_10m"),
            code = cur.optInt("weather_code"),
            isDay = cur.optInt("is_day", 1) == 1,
            days = days,
            time = System.currentTimeMillis(),
        )
    }

    /** Código do tempo (padrão WMO) em português, com um símbolo. */
    fun describe(code: Int, day: Boolean = true): Pair<String, String> = when (code) {
        0 -> (if (day) "☀️" else "🌙") to "céu limpo"
        1 -> (if (day) "🌤️" else "🌙") to "quase sem nuvens"
        2 -> "⛅" to "parcialmente nublado"
        3 -> "☁️" to "nublado"
        45, 48 -> "🌫️" to "neblina"
        51, 53, 55, 56, 57 -> "🌦️" to "garoa"
        61, 63, 66, 80, 81 -> "🌧️" to "chuva"
        65, 67, 82 -> "🌧️" to "chuva forte"
        71, 73, 75, 77, 85, 86 -> "❄️" to "neve"
        95 -> "⛈️" to "tempestade"
        96, 99 -> "⛈️" to "tempestade com granizo"
        else -> "🌡️" to "tempo variável"
    }
}

/** Cidade escolhida e a última previsão (vale 15 min, para não gastar internet à toa). */
class WeatherStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("weather", Context.MODE_PRIVATE)

    val city: Place?
        get() {
            val n = prefs.getString("name", null) ?: return null
            return Place(n, prefs.getString("region", null), prefs.getFloat("lat", 0f).toDouble(), prefs.getFloat("lon", 0f).toDouble())
        }

    fun setCity(p: Place) {
        prefs.edit().putString("name", p.name).putString("region", p.region)
            .putFloat("lat", p.lat.toFloat()).putFloat("lon", p.lon.toFloat()).apply()
        cache = null
    }

    @Volatile private var cache: WeatherReport? = null

    fun report(p: Place): WeatherReport {
        cache?.let { if (it.place == p && System.currentTimeMillis() - it.time < 15 * 60_000L) return it }
        return WeatherClient.forecast(p).also { cache = it }
    }
}
