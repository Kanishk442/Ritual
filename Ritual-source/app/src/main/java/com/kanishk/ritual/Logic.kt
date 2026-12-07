package com.kanishk.ritual

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CallLog
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

fun fmtT(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a"))
fun fmtDT(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE d MMM, h:mm a"))
fun fmtHM(h: Int, m: Int): String = LocalTime.of(h, m).format(DateTimeFormatter.ofPattern("h:mm a"))

object Net {
    fun get(u: String, ua: String? = null): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000
        if (ua != null) c.setRequestProperty("User-Agent", ua)
        return c.inputStream.bufferedReader().use { it.readText() }
    }
    fun post(u: String, body: String, bearer: String? = null): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 30000; c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        val t = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code >= 400) throw Exception("HTTP $code " + t.take(160))
        return t
    }
}

object Loc {
    @Suppress("MissingPermission")
    fun get(c: Context): Pair<Double, Double> {
        try {
            if (has(c, Manifest.permission.ACCESS_FINE_LOCATION) || has(c, Manifest.permission.ACCESS_COARSE_LOCATION)) {
                val lm = c.getSystemService(LocationManager::class.java)
                for (p in lm.getProviders(true)) lm.getLastKnownLocation(p)?.let { return it.latitude to it.longitude }
            }
        } catch (e: Exception) {}
        return (cfg("lat").toDoubleOrNull() ?: 28.6139) to (cfg("lon").toDoubleOrNull() ?: 77.2090)
    }
}

data class Wx(val temp: Double, val hi: Double, val lo: Double, val rain: Int, val uv: Double, val code: Int)

object Weather {
    var err: String? = null
    fun fetch(lat: Double, lon: Double): Wx? = try {
        val u = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max&timezone=auto&forecast_days=1"
        val j = JSONObject(Net.get(u)); val d = j.getJSONObject("daily")
        val w = Wx(j.getJSONObject("current").optDouble("temperature_2m"), d.getJSONArray("temperature_2m_max").optDouble(0),
            d.getJSONArray("temperature_2m_min").optDouble(0), d.getJSONArray("precipitation_probability_max").optInt(0),
            d.getJSONArray("uv_index_max").optDouble(0), d.getJSONArray("weather_code").optInt(0))
        if (w.temp.isNaN()) throw Exception("no data")
        err = null; save(w); w
    } catch (e: Exception) { err = e.message ?: e.javaClass.simpleName; null }

    fun get(lat: Double, lon: Double): Wx? = fetch(lat, lon) ?: cached()

    fun cached(): Wx? = try {
        val j = JSONObject(cfg("wxCache")); Wx(j.getDouble("t"), j.getDouble("h"), j.getDouble("l"), j.getInt("r"), j.getDouble("u"), j.getInt("c"))
    } catch (e: Exception) { null }

    private fun save(w: Wx) {
        if (listOf(w.temp, w.hi, w.lo, w.uv).any { it.isNaN() }) return
        DB.cfg["wxCache"] = JSONObject().put("t", w.temp).put("h", w.hi).put("l", w.lo).put("r", w.rain).put("u", w.uv).put("c", w.code).toString(); DB.saveCfg()
    }

    fun desc(c: Int) = when (c) {
        0 -> "clear"; 1, 2 -> "partly cloudy"; 3 -> "overcast"; 45, 48 -> "foggy"
        in 51..57 -> "drizzling"; in 61..67 -> "rainy"; in 71..77 -> "snowy"; in 80..82 -> "showery"; in 95..99 -> "stormy"
        else -> "mixed"
    }

    fun nudges(w: Wx): List<String> {
        val l = mutableListOf<String>()
        if (w.uv >= 6) l += "Don't forget your sunscreen, UV index is ${w.uv.roundToInt()} today."
        if (w.rain >= 50) l += "Carry an umbrella, ${w.rain} percent chance of rain."
        if (w.hi >= 36) l += "It will be hot, up to ${w.hi.roundToInt()} degrees. Stay hydrated."
        if (w.lo <= 10) l += "It's cold today, take a jacket."
        return l
    }
}

object Nl {
    private fun ms(d: LocalDateTime) = d.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun clean(s: String, m: String) = s.replace(m, " ")
        .replace(Regex("(?i)^\\s*(remind me to|remind me|reminder|todo|task)\\s*:?"), "")
        .replace(Regex("\\s+"), " ").trim().trimEnd(',', '.', ' ')

    fun parse(raw: String): Pair<String, Long?> = try { parse0(raw) } catch (e: Exception) { raw.trim() to null }

    private fun parse0(raw: String): Pair<String, Long?> {
        var s = raw.trim(); val now = LocalDateTime.now()
        Regex("(?i)\\bin (\\d+) ?(minutes?|mins?|hours?|hrs?)\\b").find(s)?.let {
            val n = it.groupValues[1].toLong(); val m = if (it.groupValues[2].startsWith("h", true)) n * 60 else n
            return clean(s, it.value) to ms(now.plusMinutes(m))
        }
        var date: LocalDate? = null
        Regex("(?i)\\btomorrow\\b").find(s)?.let { date = now.toLocalDate().plusDays(1); s = clean(s, it.value) }
        Regex("(?i)\\b(today|tonight)\\b").find(s)?.let { date = now.toLocalDate(); s = clean(s, it.value) }
        for (d in DayOfWeek.values()) Regex("(?i)\\b(on |next )?${d.name}\\b").find(s)?.let {
            date = now.toLocalDate().with(TemporalAdjusters.next(d)); s = clean(s, it.value)
        }
        var time: LocalTime? = null
        val r1 = Regex("(?i)\\b(?:at )?(\\d{1,2})(?::(\\d{2}))? ?(am|pm)\\b").find(s)
        if (r1 != null) {
            var h = r1.groupValues[1].toInt() % 12; if (r1.groupValues[3].lowercase() == "pm") h += 12
            time = LocalTime.of(h, r1.groupValues[2].ifEmpty { "0" }.toInt()); s = clean(s, r1.value)
        } else {
            Regex("(?i)\\bat (\\d{1,2})(?::(\\d{2}))?\\b").find(s)?.let {
                time = LocalTime.of(it.groupValues[1].toInt() % 24, it.groupValues[2].ifEmpty { "0" }.toInt()); s = clean(s, it.value)
            }
        }
        if (date == null && time == null) return clean(s, "") to null
        var dt = LocalDateTime.of(date ?: now.toLocalDate(), time ?: LocalTime.of(9, 0))
        if (dt.isBefore(now) && date == null) dt = dt.plusDays(1)
        return clean(s, "") to ms(dt)
    }
}

object Music {
    fun key(c: Context, code: Int) {
        val am = c.getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    fun play(c: Context, which: String) {
        val uri = cfg(which + "Uri"); val pkg = cfg(which + "Pkg")
        if (uri.isBlank() && pkg.isBlank()) { Toast.makeText(c, "Set a playlist link / app in Me → Settings", Toast.LENGTH_LONG).show(); return }
        val i = if (uri.isNotBlank()) Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply { if (pkg.isNotBlank()) setPackage(pkg) }
        else c.packageManager.getLaunchIntentForPackage(pkg)
        try { i?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } catch (e: Exception) {
            try { if (uri.isNotBlank()) c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e2: Exception) {}
        }
        Handler(Looper.getMainLooper()).postDelayed({ key(c, KeyEvent.KEYCODE_MEDIA_PLAY) }, 5000)
    }
}

