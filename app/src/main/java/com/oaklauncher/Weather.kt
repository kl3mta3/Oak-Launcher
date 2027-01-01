package com.oaklauncher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class WeatherKind { CLEAR, PARTLY, CLOUDY, FOG, RAIN, SNOW, STORM }

data class WeatherNow(
    val temperature: Int,
    val kind: WeatherKind,
    val day: Boolean,
    val place: String,
    val celsius: Boolean,
    val asked: String,
)

object Weather {
    val now = MutableStateFlow<WeatherNow?>(null)
    val problem = MutableStateFlow<String?>(null)

    fun kindOf(code: Int): WeatherKind = when (code) {
        0 -> WeatherKind.CLEAR
        1, 2 -> WeatherKind.PARTLY
        3 -> WeatherKind.CLOUDY
        45, 48 -> WeatherKind.FOG
        in 51..67, in 80..82 -> WeatherKind.RAIN
        in 71..77, 85, 86 -> WeatherKind.SNOW
        in 95..99 -> WeatherKind.STORM
        else -> WeatherKind.CLOUDY
    }

    fun describe(kind: WeatherKind, day: Boolean): String = when (kind) {
        WeatherKind.CLEAR -> if (day) "Sunny" else "Clear"
        WeatherKind.PARTLY -> "Partly cloudy"
        WeatherKind.CLOUDY -> "Cloudy"
        WeatherKind.FOG -> "Fog"
        WeatherKind.RAIN -> "Rain"
        WeatherKind.SNOW -> "Snow"
        WeatherKind.STORM -> "Thunderstorm"
    }

    private fun read(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("User-Agent", "OakLauncher")
        try {
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private class Spot(val latitude: Double, val longitude: Double, val name: String)

    private fun locate(place: String): Spot? {
        if (place.isBlank()) {
            val found = read("https://ipwho.is/?fields=success,city,latitude,longitude")
            if (!found.optBoolean("success")) return null
            return Spot(found.getDouble("latitude"), found.getDouble("longitude"), found.optString("city"))
        }
        val query = URLEncoder.encode(place.trim(), "UTF-8")
        val results = read("https://geocoding-api.open-meteo.com/v1/search?name=$query&count=1&format=json")
            .optJSONArray("results") ?: return null
        if (results.length() == 0) return null
        val first = results.getJSONObject(0)
        return Spot(first.getDouble("latitude"), first.getDouble("longitude"), first.optString("name", place))
    }

    suspend fun refresh(place: String, celsius: Boolean): Boolean = withContext(Dispatchers.IO) {
        try {
            val spot = locate(place)
            if (spot == null) {
                problem.value = if (place.isBlank()) "Could not work out where this TV is" else "Could not find \"$place\""
                return@withContext false
            }
            val unit = if (celsius) "celsius" else "fahrenheit"
            val current = read(
                "https://api.open-meteo.com/v1/forecast?latitude=${spot.latitude}&longitude=${spot.longitude}" +
                    "&current=temperature_2m,weather_code,is_day&temperature_unit=$unit",
            ).getJSONObject("current")
            now.value = WeatherNow(
                temperature = current.getDouble("temperature_2m").roundToInt(),
                kind = kindOf(current.getInt("weather_code")),
                day = current.optInt("is_day", 1) == 1,
                place = spot.name,
                celsius = celsius,
                asked = place,
            )
            problem.value = null
            true
        } catch (e: Exception) {
            problem.value = "Could not reach the weather service"
            false
        }
    }
}

private val sunColour = Color(0xFFFFC94A)
private val moonColour = Color(0xFFE6E9F5)
private val cloudColour = Color(0xFFF2F4F8)
private val rainColour = Color(0xFF6DB7FF)

private fun DrawScope.sun(centre: Offset, radius: Float) {
    drawCircle(sunColour, radius, centre)
    for (step in 0 until 8) {
        val angle = Math.toRadians(step * 45.0)
        val from = Offset(centre.x + cos(angle).toFloat() * radius * 1.35f, centre.y + sin(angle).toFloat() * radius * 1.35f)
        val to = Offset(centre.x + cos(angle).toFloat() * radius * 1.8f, centre.y + sin(angle).toFloat() * radius * 1.8f)
        drawLine(sunColour, from, to, strokeWidth = radius * 0.28f, cap = StrokeCap.Round)
    }
}

private fun DrawScope.moon(centre: Offset, radius: Float) {
    val full = Path().apply { addOval(androidx.compose.ui.geometry.Rect(centre, radius)) }
    val bite = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(Offset(centre.x + radius * 0.45f, centre.y - radius * 0.3f), radius * 0.9f))
    }
    drawPath(Path().apply { op(full, bite, PathOperation.Difference) }, moonColour)
}

private fun DrawScope.cloud(left: Float, top: Float, width: Float, colour: Color = cloudColour) {
    val height = width * 0.42f
    drawRoundRect(colour, Offset(left, top + height * 0.55f), Size(width, height * 0.75f), CornerRadius(height * 0.4f))
    drawCircle(colour, width * 0.24f, Offset(left + width * 0.34f, top + height * 0.55f))
    drawCircle(colour, width * 0.18f, Offset(left + width * 0.62f, top + height * 0.66f))
}

@Composable
fun WeatherIcon(kind: WeatherKind, day: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sky: DrawScope.(Offset, Float) -> Unit = { centre, radius -> if (day) sun(centre, radius) else moon(centre, radius * 1.5f) }
        when (kind) {
            WeatherKind.CLEAR -> sky(Offset(w / 2, h / 2), w * 0.22f)
            WeatherKind.PARTLY -> {
                sky(Offset(w * 0.66f, h * 0.34f), w * 0.15f)
                cloud(w * 0.06f, h * 0.36f, w * 0.72f)
            }
            WeatherKind.CLOUDY -> {
                cloud(w * 0.30f, h * 0.14f, w * 0.60f, cloudColour.copy(alpha = 0.6f))
                cloud(w * 0.08f, h * 0.32f, w * 0.78f)
            }
            WeatherKind.FOG -> {
                for (line in 0 until 4) {
                    val y = h * (0.26f + line * 0.16f)
                    val inset = if (line % 2 == 0) w * 0.12f else w * 0.22f
                    drawLine(cloudColour, Offset(inset, y), Offset(w - inset, y), strokeWidth = h * 0.07f, cap = StrokeCap.Round)
                }
            }
            WeatherKind.RAIN -> {
                cloud(w * 0.10f, h * 0.10f, w * 0.80f)
                for (drop in 0 until 3) {
                    val x = w * (0.34f + drop * 0.18f)
                    drawLine(rainColour, Offset(x, h * 0.68f), Offset(x - w * 0.06f, h * 0.88f), strokeWidth = w * 0.06f, cap = StrokeCap.Round)
                }
            }
            WeatherKind.SNOW -> {
                cloud(w * 0.10f, h * 0.10f, w * 0.80f)
                for (flake in 0 until 3) {
                    drawCircle(Color.White, w * 0.05f, Offset(w * (0.30f + flake * 0.20f), h * (if (flake == 1) 0.86f else 0.76f)))
                }
            }
            WeatherKind.STORM -> {
                cloud(w * 0.10f, h * 0.08f, w * 0.80f, Color(0xFFC9CED8))
                val bolt = Path().apply {
                    moveTo(w * 0.54f, h * 0.56f)
                    lineTo(w * 0.38f, h * 0.78f)
                    lineTo(w * 0.50f, h * 0.78f)
                    lineTo(w * 0.42f, h * 0.98f)
                    lineTo(w * 0.66f, h * 0.70f)
                    lineTo(w * 0.53f, h * 0.70f)
                    close()
                }
                drawPath(bolt, sunColour)
            }
        }
    }
}

@Composable
fun WeatherBadge(config: LauncherConfig, modifier: Modifier = Modifier) {
    val now by Weather.now.collectAsState()
    LaunchedEffect(config.weatherPlace, config.weatherCelsius) {
        var misses = 0
        while (true) {
            val worked = Weather.refresh(config.weatherPlace, config.weatherCelsius)
            misses = if (worked) 0 else misses + 1
            delay(if (worked) 30 * 60_000L else minOf(misses * 10_000L, 2 * 60_000L))
        }
    }
    val shown = now?.takeIf { it.asked == config.weatherPlace && it.celsius == config.weatherCelsius }
    if (shown == null) {
        Column(modifier) {
            Text("", fontSize = 22.sp, fontWeight = FontWeight.Light)
            Text("", fontSize = 12.sp)
        }
        return
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        WeatherIcon(shown.kind, shown.day, Modifier.size(40.dp))
        Column {
            Text("${shown.temperature}°", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Light)
            if (shown.place.isNotBlank()) {
                Text(shown.place, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
            }
        }
    }
}
