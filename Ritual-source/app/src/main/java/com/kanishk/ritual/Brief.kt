package com.kanishk.ritual

import android.Manifest
import android.app.Notification
import android.app.RemoteInput
import android.content.ContentUris
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CallLog
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Base64
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

fun Double.ri(): Int = if (isNaN() || isInfinite()) 0 else roundToInt()

data class Ev(val title: String, val begin: Long, val allDay: Boolean)
data class InboxItem(val app: String, val pkg: String, val sender: String, val count: Int, val snippet: String, val replyKey: String?, val time: Long)
data class WxLine(val temp: String, val desc: String, val range: String, val say: String)
data class Brief(
    val greeting: String, val wx: WxLine?, val tips: List<String>, val tests: List<Ev>, val events: List<Ev>, val tasks: List<String>,
    val bills: List<Pair<Bill, Long>>, val birthdays: List<Birthday>, val meds: List<Rem>, val inbox: List<InboxItem>, val calls: List<String>, val pending: Int
)
data class AiTask(val title: String, val due: Long?, val notes: String)

object Imp {
    private val high = listOf("whatsapp", "gmail", "com.google.android.gm", "messaging", "android.mms", "telegram", "outlook", "signal", "dialer", "truecaller", "calendar", "proton", "mail")
    private val low = listOf("reddit", "instagram", "facebook", "twitter", "youtube", "snapchat", "pinterest", "tiktok", "spotify", "amazon", "flipkart", "swiggy", "zomato", "myntra", "netflix", "hotstar", "quora", "discord", "meesho", "games", "candy")
    private fun list(k: String) = cfg(k).split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    fun important(n: Notif): Boolean {
        val p = n.pkg.lowercase()
        if (list("muteApps").any { p.contains(it) }) return false
        if (list("impApps").any { p.contains(it) }) return true
        if (low.any { p.contains(it) }) return false
        return high.any { p.contains(it) } || n.cat in setOf("msg", "email", "call", "event", "reminder", "alarm")
    }
}

object Replier {
    val map = ConcurrentHashMap<String, Notification.Action>()
    fun can(k: String?) = k != null && map.containsKey(k)
    fun send(c: Context, key: String, text: String): Boolean {
        val a = map[key] ?: return false
        val ri = a.remoteInputs?.firstOrNull() ?: return false
        return try {
            val i = Intent(); val b = Bundle(); b.putCharSequence(ri.resultKey, text)
            RemoteInput.addResultsToIntent(a.remoteInputs, i, b); a.actionIntent.send(c, 0, i); true
        } catch (e: Exception) { false }
    }
}

object QR {
    val labels = listOf("Busy", "Call later", "Thanks")
    private val def = listOf("Busy right now, will get back to you shortly.", "Can't talk now, will call you later.", "Got it, thanks!")
    fun text(i: Int) = cfg("qr${i + 1}", def[i])
}

object Bills {
    fun key(b: Bill) = "b|${YearMonth.now()}|${b.id}"
    fun paid(b: Bill) = DB.marks.contains(key(b))
    fun due(b: Bill): LocalDate { val ym = YearMonth.now(); return ym.atDay(minOf(b.day, ym.lengthOfMonth())) }
    fun days(b: Bill) = ChronoUnit.DAYS.between(LocalDate.now(), due(b))
    fun soon() = DB.bills.filter { !paid(it) }.map { it to days(it) }.filter { it.second <= it.first.lead && it.second >= -7 }.sortedBy { it.second }
    fun rel(d: Long) = when { d < 0 -> "overdue by ${-d} days"; d == 0L -> "due today"; d == 1L -> "due tomorrow"; else -> "due in $d days" }
}

object Bday {
    fun today() = LocalDate.now().let { t -> DB.birthdays.filter { it.month == t.monthValue && it.day == t.dayOfMonth } }
    fun wish(b: Birthday): Intent {
        val t = b.msg.ifBlank { cfg("wishTpl", "Happy birthday {name}! Wishing you a wonderful year ahead.") }.replace("{name}", b.name.split(" ").first())
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${b.phone.filter(Char::isDigit)}?text=${Uri.encode(t)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

object Ai {
    var lastError: String? = null
    private fun url(k: String) = "https://generativelanguage.googleapis.com/v1beta/models/${cfg("geminiModel", "gemini-3.1-flash-lite").trim().removePrefix("models/")}:generateContent?key=${k.trim()}"

    private fun call(parts: JSONArray): AiTask? {
        val key = cfg("geminiKey"); if (key.isBlank()) return null
        return try {
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                .put("generationConfig", JSONObject().put("responseMimeType", "application/json")).toString()
            val r = JSONObject(Net.post(url(key), body))
            var txt = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
            if (txt.startsWith("[")) txt = JSONArray(txt).getJSONObject(0).toString()
            val t = JSONObject(txt)
            val due = if (!t.has("due") || t.isNull("due")) null else runCatching { LocalDateTime.parse(t.getString("due")).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
            lastError = null
            AiTask(t.getString("title").take(90), due, t.optString("notes", ""))
        } catch (e: Exception) { lastError = friendly(e); null }
    }

    private fun prompt(what: String) = "Now is ${LocalDateTime.now()} (India). $what Reply with JSON only: {\"title\": short imperative action under 70 characters that names the company, person or event, \"due\": \"yyyy-MM-ddTHH:mm\" or null (only if a date or time for the action is stated), \"notes\": key facts such as date, time, venue, link, amounts and the next step, in up to 3 short lines}."

    fun text(t: String) = call(JSONArray().put(JSONObject().put("text", prompt("Turn this note into a task or reminder: $t"))))

    fun image(c: Context, uri: Uri): AiTask? = try {
        val bmp = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: throw Exception("can't open image")
        val sc = 1280f / maxOf(bmp.width, bmp.height)
        val b2 = if (sc < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * sc).toInt(), (bmp.height * sc).toInt(), true) else bmp
        val bo = ByteArrayOutputStream(); b2.compress(Bitmap.CompressFormat.JPEG, 80, bo)
        call(JSONArray().put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP))))
            .put(JSONObject().put("text", prompt("This is a phone screenshot. Ignore the status bar, clock, battery and system icons. Find the single most important thing the user must act on or remember (for example an email about a test, interview or shortlisting, a payment, an event, a message to answer, a deadline). Describe it as one task."))))
    } catch (e: Exception) { lastError = friendly(e); null }

    private fun friendly(e: Exception): String {
        val m = e.message ?: e.javaClass.simpleName
        return when {
            m.contains("HTTP 429") -> "AI rate limit reached. Try again in a minute, or add a second provider key in Me."
            m.contains("HTTP 404") -> "That model isn't available to your key. Set the model to gemini-3.1-flash-lite in Me."
            m.contains("HTTP 400") && m.contains("model") -> "Model name looks wrong. Use gemini-3.1-flash-lite in Me."
            m.contains("HTTP 403") || m.contains("API key") -> "Gemini rejected the key. Check it in Me."
            else -> m.take(120)
        }
    }

    private fun fd(name: String, desc: String, req: List<String>, vararg p: Triple<String, String, String>): JSONObject {
        val o = JSONObject().put("name", name).put("description", desc)
        if (p.isNotEmpty()) {
            val pr = JSONObject(); p.forEach { pr.put(it.first, JSONObject().put("type", it.second).put("description", it.third)) }
            val sch = JSONObject().put("type", "OBJECT").put("properties", pr)
            if (req.isNotEmpty()) sch.put("required", JSONArray(req))
            o.put("parameters", sch)
        }
        return o
    }

    private val decls: JSONArray by lazy {
        JSONArray().put(fd("web_search", "Search the web for current or factual information such as news, prices, scores, recent events, or anything you are unsure about.", listOf("query"), Triple("query", "STRING", "search query")))
            .put(fd("add_task", "Create a task or reminder for the user.", listOf("title"), Triple("title", "STRING", "short task"), Triple("due", "STRING", "local time yyyy-MM-ddTHH:mm, optional"), Triple("notes", "STRING", "details, optional")))
            .put(fd("add_bill", "Add a monthly bill reminder (rent, electricity, recharge).", listOf("name", "day"), Triple("name", "STRING", "bill name"), Triple("amount", "STRING", "amount, optional"), Triple("day", "INTEGER", "due day of month"), Triple("lead_days", "INTEGER", "remind this many days before")))
            .put(fd("add_reminder", "Add a daily recurring reminder or medicine reminder.", listOf("title", "hour", "minute"), Triple("title", "STRING", "what"), Triple("hour", "INTEGER", "0-23"), Triple("minute", "INTEGER", "0-59"), Triple("kind", "STRING", "med or reminder")))
            .put(fd("add_alarm", "Add a daily wake-up alarm.", listOf("hour", "minute"), Triple("hour", "INTEGER", "0-23"), Triple("minute", "INTEGER", "0-59")))
            .put(fd("add_birthday", "Save a birthday.", listOf("name", "month", "day"), Triple("name", "STRING", "person"), Triple("phone", "STRING", "WhatsApp number with country code, optional"), Triple("month", "INTEGER", "1-12"), Triple("day", "INTEGER", "1-31")))
            .put(fd("add_event", "Add an event to the user's Google Calendar.", listOf("title", "start"), Triple("title", "STRING", "event title"), Triple("start", "STRING", "local start yyyy-MM-ddTHH:mm"), Triple("duration_minutes", "INTEGER", "default 60"), Triple("notes", "STRING", "optional")))
            .put(fd("get_agenda", "Get the user's calendar events for the next days.", listOf(), Triple("days", "INTEGER", "1 to 7, default 1")))
            .put(fd("add_shopping", "Add items to the shopping list.", listOf("items"), Triple("items", "STRING", "comma separated items")))
            .put(fd("get_shopping", "Read the shopping list.", listOf()))
            .put(fd("email_digest", "Summarise the user's important unread emails.", listOf()))
    }

    private fun chatGemini(c: Context, hist: List<Pair<String, String>>, sys: String, onStatus: (String) -> Unit): Pair<String, List<Pair<String, String>>>? {
        val key = cfg("geminiKey").trim()
        if (key.isBlank()) { lastError = "Add your free Gemini key in Me"; return null }
        return try {
            val contents = JSONArray()
            hist.forEach { (r, t) -> contents.put(JSONObject().put("role", r).put("parts", JSONArray().put(JSONObject().put("text", t)))) }
            val tools = JSONArray().put(JSONObject().put("functionDeclarations", decls))
            var sources = emptyList<Pair<String, String>>()
            for (round in 0 until 3) {
                val body = JSONObject().put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
                    .put("contents", contents).put("tools", tools).put("generationConfig", JSONObject().put("maxOutputTokens", 700)).toString()
                val content = JSONObject(Net.post(url(key), body)).getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                val parts = content.optJSONArray("parts") ?: JSONArray()
                val calls = mutableListOf<JSONObject>(); val sb = StringBuilder()
                for (i in 0 until parts.length()) { val p = parts.getJSONObject(i); p.optJSONObject("functionCall")?.let { calls.add(it) }; sb.append(p.optString("text")) }
                if (calls.isEmpty()) { lastError = null; return sb.toString().trim().ifBlank { "Done." } to sources }
                contents.put(content)
                val resp = JSONArray()
                for (fc in calls) {
                    val name = fc.optString("name"); val args = fc.optJSONObject("args") ?: JSONObject()
                    val out = JSONObject()
                    if (name == "web_search") {
                        onStatus("Searching the web for \"${args.optString("query")}\"...")
                        val res = Web.search(args.optString("query"))
                        sources = res.take(4).map { it.title to it.url }
                        val arr = JSONArray(); res.forEach { arr.put(JSONObject().put("title", it.title).put("url", it.url).put("snippet", it.snippet)) }
                        out.put("results", arr)
                    } else { onStatus("Working on it..."); out.put("result", Actions.run(c, name, args)) }
                    resp.put(JSONObject().put("functionResponse", JSONObject().put("name", name).put("response", out)))
                }
                contents.put(JSONObject().put("role", "user").put("parts", resp))
                onStatus("Thinking...")
            }
            lastError = "No answer received"; null
        } catch (e: Exception) { lastError = friendly(e); null }
    }

    private fun geminiPlain(prompt: String, max: Int): String? {
        val key = cfg("geminiKey").trim(); if (key.isBlank()) return null
        return try {
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                .put("generationConfig", JSONObject().put("maxOutputTokens", max)).toString()
            val p = JSONObject(Net.post(url(key), body)).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            val sb = StringBuilder(); for (i in 0 until p.length()) sb.append(p.getJSONObject(i).optString("text"))
            lastError = null; sb.toString().trim().ifBlank { null }
        } catch (e: Exception) { lastError = friendly(e); null }
    }


    private fun providers(): List<String> {
        val g = cfg("groqKey").isNotBlank(); val m = cfg("geminiKey").isNotBlank()
        return if (g && m) listOf("groq", "gemini") else if (g) listOf("groq") else listOf("gemini")
    }

    private fun txt(m: JSONObject) = if (!m.has("content") || m.isNull("content")) "" else m.getString("content")

    private fun groqCall(body: JSONObject): JSONObject {
        val m = cfg("groqModel", "openai/gpt-oss-120b").trim()
        body.put("model", m)
        if (m.contains("gpt-oss")) body.put("reasoning_effort", "low")
        return JSONObject(Net.post("https://api.groq.com/openai/v1/chat/completions", body.toString(), cfg("groqKey").trim())).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
    }

    private fun groqPlain(sys: String?, prompt: String, max: Int): String? = try {
        val msgs = JSONArray(); if (sys != null) msgs.put(JSONObject().put("role", "system").put("content", sys))
        msgs.put(JSONObject().put("role", "user").put("content", prompt))
        val r = txt(groqCall(JSONObject().put("messages", msgs).put("max_tokens", max))).trim().ifBlank { null }
        if (r != null) lastError = null; r
    } catch (e: Exception) { lastError = friendly(e); null }

    fun llm(sys: String?, prompt: String, max: Int = 400): String? {
        for (p in providers()) { val r = if (p == "groq") groqPlain(sys, prompt, max) else geminiPlain(if (sys != null) sys + "\n\n" + prompt else prompt, max); if (r != null) return r }
        return null
    }

    fun plain(prompt: String): String? = llm(null, prompt, 300)

    fun chat(c: Context, hist: List<Pair<String, String>>, sys: String, onStatus: (String) -> Unit = {}): Pair<String, List<Pair<String, String>>>? {
        for (p in providers()) { val r = if (p == "groq") chatGroq(c, hist, sys, onStatus) else chatGemini(c, hist, sys, onStatus); if (r != null) return r }
        return null
    }

    private fun chatGroq(c: Context, hist: List<Pair<String, String>>, sys: String, onStatus: (String) -> Unit): Pair<String, List<Pair<String, String>>>? = try {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", sys))
        hist.forEach { (r, t) -> msgs.put(JSONObject().put("role", if (r == "user") "user" else "assistant").put("content", t)) }
        val tools = JSONArray()
        for (i in 0 until decls.length()) {
            val d = JSONObject(decls.getJSONObject(i).toString().replace("\"OBJECT\"", "\"object\"").replace("\"STRING\"", "\"string\"").replace("\"INTEGER\"", "\"integer\""))
            tools.put(JSONObject().put("type", "function").put("function", d))
        }
        var sources = emptyList<Pair<String, String>>()
        var answer: Pair<String, List<Pair<String, String>>>? = null
        for (round in 0 until 4) {
            val m = groqCall(JSONObject().put("messages", msgs).put("tools", tools).put("tool_choice", "auto").put("temperature", 0.6).put("max_tokens", 700))
            val tcs = m.optJSONArray("tool_calls")
            if (tcs == null || tcs.length() == 0) { lastError = null; answer = txt(m).trim().ifBlank { "Done." } to sources; break }
            msgs.put(JSONObject().put("role", "assistant").put("content", txt(m)).put("tool_calls", tcs))
            for (i in 0 until tcs.length()) {
                val tc = tcs.getJSONObject(i); val fn = tc.getJSONObject("function"); val name = fn.getString("name")
                val args = runCatching { JSONObject(fn.optString("arguments", "{}")) }.getOrDefault(JSONObject())
                val out: String
                if (name == "web_search") {
                    onStatus("Searching the web for \"${args.optString("query")}\"...")
                    val res = Web.search(args.optString("query")); sources = res.take(4).map { it.title to it.url }
                    val arr = JSONArray(); res.take(5).forEach { arr.put(JSONObject().put("title", it.title).put("url", it.url).put("snippet", it.snippet.take(200))) }
                    out = arr.toString().take(3500)
                } else { onStatus("Working on it..."); out = Actions.run(c, name, args) }
                msgs.put(JSONObject().put("role", "tool").put("tool_call_id", tc.getString("id")).put("content", out))
            }
            onStatus("Thinking...")
        }
        if (answer == null) lastError = "No answer received"
        answer
    } catch (e: Exception) { lastError = friendly(e); null }

    fun reply(sender: String, snippet: String, app: String): String? =
        plain("Write a short, natural reply (max 20 words) to this $app message from $sender: \"$snippet\". Match the tone and language, first person, no quotes, no preamble. Reply text only.")
}

suspend fun ocr(c: Context, uri: Uri): String {
    val bmp = withContext(Dispatchers.IO) { try { c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null } } ?: return ""
    val top = (bmp.height * 0.07f).toInt(); val bot = (bmp.height * 0.05f).toInt()
    val crop = try { Bitmap.createBitmap(bmp, 0, top, bmp.width, (bmp.height - top - bot).coerceAtLeast(1)) } catch (e: Exception) { bmp }
    return suspendCoroutine { k ->
        try {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromBitmap(crop, 0))
                .addOnSuccessListener { k.resume(it.text) }.addOnFailureListener { k.resume("") }
        } catch (e: Exception) { k.resume("") }
    }
}

object Heur {
    private val kw = Regex("(?i)\\b(test|exam|interview|shortlist\\w*|deadline|due|pay\\w*|bill|meeting|round|venue|assessment|submit\\w*|register\\w*|apply|travel|appointment|rent|recharge|last date|offer)\\b")
    private val junk = Regex("(?i)^(reply( all)?|forward|show quoted text|inbox|to \\w+|primary|compose)$")
    private val clock = Regex("(?i)^[\\d:.,%/ -]+(am|pm)?$")
    fun task(text: String): AiTask {
        val lines = text.lines().map { it.trim() }.filter { it.length >= 10 && !clock.matches(it) && !junk.matches(it) }
        val idx = lines.indices.maxByOrNull { kw.findAll(lines[it]).count() * 10 + minOf(lines[it].length, 70) / 10 } ?: -1
        var best = if (idx >= 0) lines[idx] else "Screenshot task"
        if (idx >= 0 && idx + 1 < lines.size && best.last() !in ".!?" && best.length + lines[idx + 1].length < 100) best += " " + lines[idx + 1]
        val notes = lines.filter { kw.containsMatchIn(it) && !best.contains(it) }.take(4).joinToString("\n")
        val rel = Regex("(?i)\\b(tomorrow|today|tonight|in \\d+ (min|hour)\\w*)\\b").containsMatchIn(text)
        val due = if (rel) Nl.parse(text).second?.takeIf { it > System.currentTimeMillis() } else null
        return AiTask(best.take(90), due, notes)
    }
}

object Capture {
    private suspend fun add(c: Context, t: TaskItem) {
        withContext(Dispatchers.Main) { DB.tasks.add(0, t); DB.save(); Sched.scheduleAll(c) }
        if (cfg("autoCal") == "true" && t.due != null) withContext(Dispatchers.IO) { Cal.add(c, t) }
    }

    fun warn(): String = if (cfg("geminiKey").isBlank()) "\nAdd a Gemini key in Me for smart extraction" else Ai.lastError?.let { "\nGemini: " + it.take(90) } ?: ""

    suspend fun make(c: Context, raw: String, src: String = "text"): TaskItem {
        val text = raw.trim()
        val t = withContext(Dispatchers.IO) {
            val a = Ai.text(text)
            if (a != null) TaskItem(uid(), a.title, a.due, notes = a.notes)
            else Nl.parse(text).let { TaskItem(uid(), it.first.ifBlank { text }, it.second) }
        }
        add(c, t); return t
    }

    suspend fun fromImage(c: Context, uri: Uri): TaskItem? {
        val a = withContext(Dispatchers.IO) {
            Ai.image(c, uri) ?: run {
                val text = ocr(c, uri)
                if (text.isBlank()) null else Ai.text(text.take(1800)) ?: Heur.task(text)
            }
        } ?: return null
        val t = TaskItem(uid(), a.title, a.due, notes = a.notes)
        add(c, t); return t
    }
}

object CatchUp {
    fun calls(c: Context): List<String> {
        if (!has(c, Manifest.permission.READ_CALL_LOG)) return emptyList()
        val since = maxOf(System.currentTimeMillis() - 24 * 3600_000L, cfg("callsSeen").toLongOrNull() ?: 0L)
        val out = mutableListOf<String>()
        try {
            c.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME),
                "${CallLog.Calls.TYPE}=? AND ${CallLog.Calls.DATE}>?", arrayOf(CallLog.Calls.MISSED_TYPE.toString(), since.toString()), "${CallLog.Calls.DATE} DESC")?.use { cur ->
                while (cur.moveToNext()) out += cur.getString(1)?.takeIf { it.isNotBlank() } ?: cur.getString(0) ?: "Unknown"
            }
        } catch (e: Exception) {}
        return out.groupingBy { it }.eachCount().map { if (it.value > 1) "${it.key} (${it.value})" else it.key }
    }

    private val generic = Regex("(?i)^\\d+ (new )?(messages?|emails?)( from \\d+ chats?)?$|checking for new messages")

    fun inbox(): List<InboxItem> {
        val since = System.currentTimeMillis() - 24 * 3600_000L
        return Store.list<Notif>("notifs").filter { it.time > since && Imp.important(it) && !it.title.equals(it.app, true) && !generic.containsMatchIn(it.text) }
            .groupBy { it.pkg + "|" + it.title }.values.map { l ->
                val x = l.last(); InboxItem(x.app, x.pkg, x.title.ifBlank { x.app }, l.size, x.text.take(100), x.key.ifBlank { null }, x.time)
            }.filter { it.time > (cfg("dis|" + it.pkg + "|" + it.sender).toLongOrNull() ?: 0L) }.sortedByDescending { it.time }.take(8)
    }

    fun dismiss(m: InboxItem) { DB.cfg["dis|" + m.pkg + "|" + m.sender] = System.currentTimeMillis().toString(); DB.saveCfg() }
    fun markAllRead(items: List<InboxItem>) { items.forEach { DB.cfg["dis|" + it.pkg + "|" + it.sender] = System.currentTimeMillis().toString() }; DB.cfg["callsSeen"] = System.currentTimeMillis().toString(); DB.saveCfg() }
}

object Briefing {
    private val testRe = Regex("(?i)\\b(test|exam|quiz|viva|assessment)\\b")

    fun events(c: Context, offset: Int): List<Ev> {
        val hidIds = cfg("calHide").split(",").filter { it.isNotBlank() }.joinToString(",")
        val hid: String? = if (hidIds.isBlank()) null else "${CalendarContract.Instances.CALENDAR_ID} NOT IN ($hidIds)"
        if (!has(c, Manifest.permission.READ_CALENDAR)) return emptyList()
        val s = LocalDate.now().plusDays(offset.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val b = CalendarContract.Instances.CONTENT_URI.buildUpon(); ContentUris.appendId(b, s); ContentUris.appendId(b, s + 86400000L)
        val out = mutableListOf<Ev>()
        try {
            c.contentResolver.query(b.build(), arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY), hid, null, CalendarContract.Instances.BEGIN)
                ?.use { while (it.moveToNext()) out += Ev(it.getString(0) ?: "Event", it.getLong(1), it.getInt(2) == 1) }
        } catch (e: Exception) {}
        return out
    }

    fun evText(e: Ev) = e.title + if (e.allDay) "" else " at " + fmtT(e.begin)

    fun build(c: Context): Brief = try { build0(c) } catch (e: Exception) {
        Brief("Good day, ${cfg("addr", "sir")}", null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), 0)
    }

    private inline fun <T> safe(d: T, f: () -> T): T = try { f() } catch (e: Exception) { d }

    private fun build0(c: Context): Brief {
        val now = LocalDateTime.now()
        val part = when (now.hour) { in 4..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
        val (la, lo) = safe(28.6139 to 77.2090) { Loc.get(c) }
        val w = safe<Wx?>(null) { Weather.get(la, lo) }
        val wx = safe<WxLine?>(null) {
            w?.let {
                WxLine("${it.temp.ri()}°", Weather.desc(it.code).replaceFirstChar { ch -> ch.uppercase() }, "High ${it.hi.ri()}°   Low ${it.lo.ri()}°",
                    "It's ${it.temp.ri()} degrees and ${Weather.desc(it.code)}, with a high of ${it.hi.ri()} and a low of ${it.lo.ri()}.")
            }
        }
        val ev = safe(emptyList<Ev>()) { events(c, 0) }
        val tests = ev.filter { testRe.containsMatchIn(it.title) }
        val end = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return Brief(
            "$part, ${cfg("addr", "sir")}", wx, safe(emptyList<String>()) { w?.let { Weather.nudges(it) } ?: emptyList() }, tests, ev - tests.toSet(),
            safe(emptyList<String>()) { DB.tasks.filter { !it.done && it.due != null && it.due < end }.map { it.title } },
            safe(emptyList<Pair<Bill, Long>>()) { Bills.soon() }, safe(emptyList<Birthday>()) { Bday.today() },
            safe(emptyList<Rem>()) { DB.rems.filter { it.kind == "med" && !DB.marks.contains(medKey(today(), it.id)) } },
            safe(emptyList<InboxItem>()) { CatchUp.inbox() }, safe(emptyList<String>()) { CatchUp.calls(c) }, safe(0) { DB.tasks.count { !it.done && it.due == null } }
        )
    }

    fun spoken(b: Brief): List<String> {
        val o = mutableListOf<String>()
        o += "${b.greeting}. It's ${LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM"))}."
        b.wx?.let { o += it.say }; o += b.tips
        b.tests.forEach { o += "Heads up: ${evText(it)}." }
        if (b.events.isNotEmpty()) o += "On your calendar: " + b.events.joinToString("; ") { evText(it) } + "."
        if (b.tasks.isNotEmpty()) o += "Tasks for today: " + b.tasks.joinToString("; ") + "."
        if (b.bills.isNotEmpty()) o += "Bills: " + b.bills.joinToString("; ") { "${it.first.name} ${Bills.rel(it.second)}" } + "."
        b.birthdays.forEach { o += "It's ${it.name}'s birthday today." }
        if (b.meds.isNotEmpty()) o += "Medicines: " + b.meds.joinToString("; ") { it.title + " at " + fmtHM(it.hour, it.minute) } + "."
        if (b.inbox.isNotEmpty()) o += "Important messages: " + b.inbox.take(4).joinToString("; ") { "${it.count} from ${it.sender} on ${it.app}" } + "."
        if (b.calls.isNotEmpty()) o += "Missed calls from " + b.calls.take(4).joinToString(", ") + "."
        o += "Have a great day."
        return o
    }

    fun nudges(c: Context): List<String> { val (la, lo) = Loc.get(c); return Weather.fetch(la, lo)?.let { Weather.nudges(it) } ?: emptyList() }

    fun evening(c: Context): String {
        val p = mutableListOf<String>()
        p += "${DB.tasks.count { !it.done }} tasks still pending."
        val meds = DB.rems.filter { it.kind == "med" && !DB.marks.contains(medKey(today(), it.id)) }
        if (meds.isNotEmpty()) p += "Not marked taken: ${meds.joinToString(", ") { it.title }}."
        val ev = events(c, 1).take(3)
        if (ev.isNotEmpty()) p += "Tomorrow: " + ev.joinToString("; ") { evText(it) } + "."
        p += "Time to wind down."
        return p.joinToString(" ")
    }
}

class Speaker(c: Context) {
    var onBeat: (() -> Unit)? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: (() -> Unit)? = null

    init {
        tts = TextToSpeech(c.applicationContext) { s ->
            if (s == TextToSpeech.SUCCESS) { pick(); ready = true; pending?.invoke(); pending = null }
        }
    }

    fun voices(): List<Voice> = try { tts?.voices?.filter { it.locale.language == "en" && !it.isNetworkConnectionRequired }?.sortedBy { it.name } ?: emptyList() } catch (e: Exception) { emptyList() }

    fun pick() {
        val t = tts ?: return
        t.language = Locale("en", "GB")
        val vs = voices(); val want = cfg("voice")
        val v = vs.firstOrNull { it.name == want && want.isNotEmpty() }
            ?: listOf("rjs", "gbd", "gbb", "ahp", "end", "iom", "iol").firstNotNullOfOrNull { k -> vs.firstOrNull { it.name.contains(k) } }
            ?: vs.firstOrNull { !it.name.contains("female", true) && it.name.contains("male", true) }
        if (v != null) t.voice = v
        t.setPitch(0.82f); t.setSpeechRate(0.96f)
    }

    fun setVoice(n: String) { voices().firstOrNull { it.name == n }?.let { tts?.voice = it } }

    fun speak(lines: List<String>, onDone: () -> Unit = {}) {
        if (lines.isEmpty()) return
        val go = {
            val t = tts!!
            t.stop()
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(u: String?) {}
                override fun onRangeStart(u: String?, s: Int, e: Int, f: Int) { onBeat?.let { b -> Handler(Looper.getMainLooper()).post { b() } } }
                override fun onError(u: String?) {}
                override fun onDone(u: String?) { if (u == "end") Handler(Looper.getMainLooper()).post(onDone) }
            })
            lines.forEachIndexed { i, l -> t.speak(l, TextToSpeech.QUEUE_ADD, null, if (i == lines.lastIndex) "end" else "l$i") }
        }
        if (ready) go() else pending = go
    }
    fun stop() { tts?.stop() }
    fun shutdown() { tts?.stop(); tts?.shutdown() }
}

data class Np(val title: String, val artist: String, val art: Bitmap?, val playing: Boolean, val pos: Long, val dur: Long, val ctrl: MediaController)

object NowPlaying {
    fun read(c: Context): Np? {
        val msm = c.getSystemService(MediaSessionManager::class.java)
        val list = try { msm.getActiveSessions(ComponentName(c, RitualListener::class.java)) } catch (e: SecurityException) { return null }
        val ctl = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull() ?: return null
        val md = ctl.metadata ?: return null
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: return null
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val st = ctl.playbackState; val playing = st?.state == PlaybackState.STATE_PLAYING
        val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        var pos = st?.position ?: 0L
        if (playing && st != null) pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        return Np(title, artist, art, playing, if (dur > 0) pos.coerceIn(0, dur) else pos, dur, ctl)
    }
}

fun chatContext(voice: Boolean = false): String {
    val tasks = DB.tasks.filter { !it.done }.take(10).joinToString("; ") { it.title + (it.due?.let { d -> " (due " + fmtDT(d) + ")" } ?: "") }
    val bills = Bills.soon().joinToString("; ") { "${it.first.name} ${Bills.rel(it.second)}" }
    return "You are Ritual, the personal assistant living in the user's phone. Personality: calm, sharp and quietly loyal, with dry British wit, a little like Jarvis. Warm but never gushing; a touch of humour, an occasional gentle jab; proactive, so suggest the next helpful step. " +
        "Keep replies short (under 120 words) unless asked for detail. Plain text only, no markdown headings. Address the user as ${cfg("addr", "sir")} at most once per conversation. " +
        "What you can do: search the web with web_search for anything current or factual; create tasks, monthly bills, daily reminders, alarms and birthdays with the add_* tools (call the tool, then confirm in one short sentence); check and add Google Calendar events (get_agenda, add_event); manage the shopping list (add_shopping, get_shopping); summarise important unread email (email_digest); plan the day from the user's tasks and bills; draft messages; explain things. " +
        "The app also has routines, focus mode, automation rules, a class timetable, smart alarm and Catch me up, which the user manages in the other tabs. If asked what you can do, answer from this list in a friendly short list. " +
        "Now: ${LocalDateTime.now()} (India). Pending tasks: ${tasks.ifEmpty { "none" }}. Bills: ${bills.ifEmpty { "none" }}. Birthdays today: ${Bday.today().joinToString { it.name }.ifEmpty { "none" }}." + (if (voice) " You are speaking aloud right now: answer in one to three short sentences, no lists, no symbols." else "")
}

data class WebHit(val title: String, val url: String, val snippet: String)

object Web {
    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    private fun clean(s: String) = android.text.Html.fromHtml(s, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private fun ddg(q: String): List<WebHit> {
        val h = Net.get("https://html.duckduckgo.com/html/?q=${enc(q)}", UA)
        val a = Regex("<a[^>]*class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(h).toList()
        val sn = Regex("<a[^>]*class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(h).toList()
        return a.take(6).mapIndexed { i, m ->
            var u = m.groupValues[1]; val k = u.indexOf("uddg=")
            u = if (k >= 0) java.net.URLDecoder.decode(u.substring(k + 5).substringBefore("&"), "UTF-8") else if (u.startsWith("//")) "https:$u" else u
            WebHit(clean(m.groupValues[2]), u, clean(sn.getOrNull(i)?.groupValues?.get(1) ?: ""))
        }
    }

    private fun news(q: String): List<WebHit> {
        val x = Net.get("https://news.google.com/rss/search?q=${enc(q)}&hl=en-IN&gl=IN&ceid=IN:en", UA)
        return Regex("<item>.*?<title>(.*?)</title>.*?<link>(.*?)</link>", RegexOption.DOT_MATCHES_ALL).findAll(x).take(6)
            .map { WebHit(clean(it.groupValues[1]), it.groupValues[2].trim(), "") }.toList()
    }

    fun search(q: String): List<WebHit> {
        val newsy = Regex("(?i)news|latest|today|headline|score|match|result").containsMatchIn(q)
        return try { if (newsy) news(q).ifEmpty { ddg(q) } else ddg(q).ifEmpty { news(q) } }
        catch (e: Exception) { try { news(q) } catch (e2: Exception) { emptyList() } }
    }
}
