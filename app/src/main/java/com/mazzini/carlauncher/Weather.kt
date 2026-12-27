package com.mazzini.carlauncher

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class WeatherInfo(val temp: Int, val max: Int, val min: Int, val label: String)

/** Clima via Open-Meteo (sem chave). Retorna null se nao houver internet: a tela oculta o clima. */
object Weather {
    fun fetch(lat: Double, lon: Double): WeatherInfo? {
        return try {
            val url = URL(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code" +
                    "&daily=temperature_2m_max,temperature_2m_min&timezone=auto"
            )
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val j = JSONObject(body)
            val cur = j.getJSONObject("current")
            val daily = j.getJSONObject("daily")
            WeatherInfo(
                temp = Math.round(cur.getDouble("temperature_2m")).toInt(),
                max = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0)).toInt(),
                min = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0)).toInt(),
                label = label(cur.getInt("weather_code"))
            )
        } catch (e: Exception) {
            null
        }
    }

    fun label(code: Int): String = when (code) {
        0 -> "Ensolarado"
        1 -> "Quase limpo"
        2 -> "Parcialmente nublado"
        3 -> "Nublado"
        45, 48 -> "Neblina"
        in 51..67 -> "Chuva"
        in 71..77 -> "Neve"
        in 80..82 -> "Pancadas de chuva"
        in 95..99 -> "Tempestade"
        else -> "Nublado"
    }
}

/** Localizacao aproximada pelo IP da internet (sem GPS e sem digitar cidade). Tenta dois servicos. */
object IpLocation {
    fun lookup(): Pair<Double, Double>? =
        tryUrl("https://ipwho.is/") { j ->
            if (j.optBoolean("success", false)) Pair(j.getDouble("latitude"), j.getDouble("longitude")) else null
        } ?: tryUrl("https://ipapi.co/json/") { j ->
            if (j.has("latitude")) Pair(j.getDouble("latitude"), j.getDouble("longitude")) else null
        }

    private fun tryUrl(url: String, parse: (JSONObject) -> Pair<Double, Double>?): Pair<Double, Double>? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        parse(JSONObject(body))
    } catch (e: Exception) {
        android.util.Log.w("Weather", "IP $url: ${e.message}")
        null
    }
}
