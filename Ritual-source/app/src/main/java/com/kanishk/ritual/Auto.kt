package com.kanishk.ritual

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.app.NotificationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.speech.RecognizerIntent
import android.telephony.SmsManager
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone

object Pending { var focus by mutableStateOf(false); var vault by mutableStateOf(false) }

fun mainPost(f: () -> Unit) { Handler(Looper.getMainLooper()).post(f) }
fun quiet() = cfg("focusOn") == "true" || cfg("inClass") == "true"

// ---------------- Rules ----------------
object Rules {
    val TRIGGERS = listOf("BT_ON" to "Bluetooth connects", "BT_OFF" to "Bluetooth disconnects", "WIFI_ON" to "Wi-Fi connects", "POWER_ON" to "Charger connects", "POWER_OFF" to "Charger disconnects")
    val ACTIONS = listOf("PLAY_MORNING" to "Play morning playlist", "PLAY_COMMUTE" to "Play commute playlist", "READ_BRIEF" to "Read briefing aloud", "SILENT" to "Silent",
        "VIBRATE" to "Vibrate", "NORMAL" to "Ring", "DRIVE_ON" to "Driving mode on", "DRIVE_OFF" to "Driving mode off", "SMART_ALARM" to "Update smart alarm", "WIFI_ON" to "Turn Wi-Fi on", "WIFI_OFF" to "Turn Wi-Fi off", "BT_ON" to "Turn Bluetooth on", "BT_OFF" to "Turn Bluetooth off", "NOTIFY" to "Show a message")

    private fun inWindow(r: Rule): Boolean {
        val f = runCatching { LocalTime.parse(r.from) }.getOrNull(); val t = runCatching { LocalTime.parse(r.to) }.getOrNull()
        if (f == null && t == null) return true
        val n = LocalTime.now()
        return when {
            f != null && t != null -> if (f <= t) n >= f && n <= t else n >= f || n <= t
            f != null -> n >= f
            else -> n <= t!!
        }
    }

    fun fire(c: Context, trigger: String, name: String) {
        DB.load(c)
        DB.rules.filter { it.enabled && it.trigger == trigger && inWindow(it) && (it.arg.isBlank() || name.contains(it.arg, true)) }.forEach { run(c, it) }
    }

    fun ringer(c: Context, a: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return
        c.getSystemService(AudioManager::class.java).ringerMode = when (a) { "SILENT" -> AudioManager.RINGER_MODE_SILENT; "VIBRATE" -> AudioManager.RINGER_MODE_VIBRATE; else -> AudioManager.RINGER_MODE_NORMAL }
    }

    fun run(c: Context, r: Rule) {
        when (r.action) {
            "PLAY_MORNING", "PLAY_COMMUTE" -> mainPost {
                val w = if (r.action == "PLAY_MORNING") "morning" else "commute"
                if (Settings.canDrawOverlays(c)) Music.play(c, w)
                else N.post(c, 9200, "Play $w playlist", "Tap to start", open = Intent(c, MainActivity::class.java).putExtra("play", w))
            }
            "READ_BRIEF" -> Thread { val b = Briefing.build(c); mainPost { val sp = Speaker(c); sp.speak(Briefing.spoken(b)) { sp.shutdown() } } }.start()
            "WIFI_ON", "WIFI_OFF", "BT_ON", "BT_OFF" -> Toggle.run(c, r.action)
            "SILENT", "VIBRATE", "NORMAL" -> ringer(c, r.action)
            "DRIVE_ON" -> { DB.cfg["driving"] = "true"; DB.saveCfg() }
            "DRIVE_OFF" -> { DB.cfg["driving"] = "false"; DB.saveCfg() }
            "SMART_ALARM" -> Thread { SmartAlarm.update(c) }.start()
            "NOTIFY" -> N.post(c, r.id.hashCode(), "Ritual", r.param.ifBlank { "Rule triggered" }, ch = "info")
        }
    }

    fun sync(c: Context) {
        try {
            val need = DB.rules.any { it.enabled } || cfg("autoSms") == "true" || cfg("stepOn") == "true" || cfg("driving") == "true"
            if (need) ContextCompat.startForegroundService(c, Intent(c, RuleService::class.java)) else c.stopService(Intent(c, RuleService::class.java))
        } catch (e: Exception) {}
    }
}

class RuleService : Service(), SensorEventListener {
    private var rcv: BroadcastReceiver? = null
    private var cb: ConnectivityManager.NetworkCallback? = null
    private var callObs: ContentObserver? = null
    private var lastCall = -1L
    private var lastWifi = 0L
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        val n = NotificationCompat.Builder(this, "watch").setSmallIcon(R.drawable.ic_stat).setContentTitle("Ritual automation").setContentText("Rules are active")
            .setPriority(NotificationCompat.PRIORITY_MIN).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(9, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(9, n)
        if (rcv == null) setup()
        return START_STICKY
    }

    @Suppress("DEPRECATION")
    private fun setup() {
        DB.load(this)
        val f = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED); addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        rcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        val d = IntentCompat.getParcelableExtra(i, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        val nm = try { d?.name ?: "" } catch (e: SecurityException) { "" }
                        Rules.fire(c, if (i.action == BluetoothDevice.ACTION_ACL_CONNECTED) "BT_ON" else "BT_OFF", nm)
                    }
                    Intent.ACTION_POWER_CONNECTED -> Rules.fire(c, "POWER_ON", "")
                    Intent.ACTION_POWER_DISCONNECTED -> Rules.fire(c, "POWER_OFF", "")
                }
            }
        }
        ContextCompat.registerReceiver(this, rcv!!, f, ContextCompat.RECEIVER_EXPORTED)
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(n: Network) {
                    if (System.currentTimeMillis() - lastWifi < 30_000) return
                    lastWifi = System.currentTimeMillis()
                    Handler(Looper.getMainLooper()).postDelayed({
                        val ssid = try { (getSystemService(WifiManager::class.java).connectionInfo?.ssid ?: "").trim('"') } catch (e: Exception) { "" }
                        Rules.fire(this@RuleService, "WIFI_ON", ssid)
                    }, 1500)
                }
            }
            cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb!!)
        } catch (e: Exception) {}
        callObs = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(s: Boolean) { missed() } }
        try { contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, callObs!!) } catch (e: Exception) {}
        try {
            if (cfg("stepOn") == "true") { val sm = getSystemService(SensorManager::class.java); sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) } }
        } catch (e: Exception) {}
    }

    private fun missed() {
        if (cfg("autoSms") != "true" || !quiet() || !has(this, Manifest.permission.READ_CALL_LOG) || !has(this, Manifest.permission.SEND_SMS)) return
        try {
            contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE), null, null, "${CallLog.Calls.DATE} DESC")?.use { c ->
                if (!c.moveToFirst()) return
                val id = c.getLong(0); val num = c.getString(1) ?: return
                if (id == lastCall || c.getInt(2) != CallLog.Calls.MISSED_TYPE || System.currentTimeMillis() - c.getLong(3) > 60_000) return
                lastCall = id
                val k = "smsAt|$num"; val last = cfg(k).toLongOrNull() ?: 0L
                if (System.currentTimeMillis() - last < 2 * 3600_000L) return
                DB.cfg[k] = System.currentTimeMillis().toString(); DB.saveCfg()
                getSystemService(SmsManager::class.java).sendTextMessage(num, null, cfg("missedMsg", "I'm busy right now and will call you back soon."), null, null)
            }
        } catch (e: Exception) {}
    }

    override fun onSensorChanged(e: SensorEvent) {
        try {
            val v = e.values[0]; val d = today(); val bk = "stepBase|$d"
            var base = cfg(bk).toFloatOrNull()
            if (base == null || v < base) { base = if (base == null) v else 0f; DB.cfg[bk] = base.toString(); DB.saveCfg() }
            val steps = (v - base).toInt(); val goal = cfg("stepGoal", "3000").toIntOrNull() ?: 3000
            val ticked = cfg("tick|$d") == "1"
            if (steps % 20 == 0 || (steps >= goal && !ticked)) {
                DB.cfg["steps"] = steps.toString(); DB.cfg["stepsDate"] = d
                if (steps >= goal && !ticked) {
                    DB.cfg["tick|$d"] = "1"
                    val re = Regex("(?i)workout|walk|run|steps|exercise")
                    DB.routines.forEach { r -> r.steps.filter { re.containsMatchIn(it.text) }.forEach { DB.mark(stepKey(d, it.id)) } }
                    N.post(this, 9400, "Step goal reached", "$steps steps today. Workout step ticked.", ch = "info")
                }
                DB.saveCfg()
            }
        } catch (x: Exception) {}
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    override fun onDestroy() {
        try { rcv?.let { unregisterReceiver(it) } } catch (e: Exception) {}
        try { cb?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } } catch (e: Exception) {}
        try { callObs?.let { contentResolver.unregisterContentObserver(it) } } catch (e: Exception) {}
        try { getSystemService(SensorManager::class.java).unregisterListener(this) } catch (e: Exception) {}
        super.onDestroy()
    }
}

// ---------------- Smart alarm ----------------
object SmartAlarm {
    fun update(c: Context) {
        if (cfg("smart") != "true") return
        try {
            val ready = cfg("smartReady", "60").toIntOrNull() ?: 60
            val p = Sched.timeOf("smartDef").split(":")
            var wake = LocalTime.of(p[0].toInt(), p[1].toInt())
            val first = Briefing.events(c, 1).filter { !it.allDay }.minByOrNull { it.begin }
            if (first != null) {
                val w = Instant.ofEpochMilli(first.begin).atZone(ZoneId.systemDefault()).toLocalTime().minusMinutes(ready.toLong())
                if (w.isBefore(wake)) wake = w
            }
            val a = AlarmItem("smart", wake.hour, wake.minute, 127, true, true)
            mainPost {
                val i = DB.alarms.indexOfFirst { it.id == "smart" }
                if (i >= 0) DB.alarms[i] = a else DB.alarms.add(a)
                DB.save(); Sched.scheduleAll(c)
            }
        } catch (e: Exception) {}
    }
}

// ---------------- Auto-capture, driving, recap, calendar, backup ----------------
object AutoCap {
    private val kw = Regex("(?i)\\b(bill|due|payment|pay now|recharge|emi|statement|outstanding|rent|premium|renew\\w*|test|exam|interview|shortlist\\w*|assessment|registration|last date|deadline|appointment|booking confirmed)\\b")
    private val otp = Regex("(?i)\\b(otp|verification code|one.time password|do not share)\\b")
    fun consider(c: Context, n: Notif) {
        if (cfg("autoCap") != "true") return
        val t = n.title + ". " + n.text; val p = n.pkg.lowercase()
        val src = p.contains("messaging") || p.contains("mms") || p.endsWith(".gm") || p.contains("mail") || p.contains("outlook") ||
            cfg("impApps").split(",").any { it.isNotBlank() && p.contains(it.trim().lowercase()) }
        if (!src || otp.containsMatchIn(t) || !kw.containsMatchIn(t)) return
        val h = t.take(80).hashCode().toString()
        val seen = Store.list<String>("autoSeen"); if (h in seen) return
        seen.add(h); Store.put("autoSeen", seen.takeLast(150))
        val dk = "autoN|" + today(); val n0 = cfg(dk).toIntOrNull() ?: 0; if (n0 >= 15) return
        DB.cfg[dk] = (n0 + 1).toString(); DB.saveCfg()
        CoroutineScope(Dispatchers.IO).launch { val k = Capture.make(c, t.take(400), "auto"); N.post(c, 9300, "Task added from ${n.app}", k.title, ch = "info") }
    }
}

object Driving {
    private var sp: Speaker? = null
    private val last = HashMap<String, Long>()
    fun handle(c: Context, title: String, text: String, key: String) {
        mainPost { if (sp == null) sp = Speaker(c); sp!!.speak(listOf("Message from $title. $text")) }
        if (cfg("driveReply", "true") == "true" && Replier.can(key) && !text.take(30).contains(": ")) {
            val now = System.currentTimeMillis()
            if (now - (last[key] ?: 0L) > 30 * 60_000L) { last[key] = now; Replier.send(c, key, cfg("driveMsg", "I'm driving right now, will reply when I stop.")) }
        }
    }
}

object Recap {
    fun text(c: Context, weekly: Boolean): String {
        val days = if (weekly) 7 else 1; val since = System.currentTimeMillis() - days * 86400_000L
        val done = DB.tasks.count { it.done && it.doneAt > since }
        val rt = DB.routines.joinToString("; ") { r -> "${r.name} ${(0 until days).count { fullOn(r, LocalDate.now().minusDays(it.toLong())) }}/$days days, streak ${streak(r)}" }
        val bills = Bills.soon().joinToString("; ") { "${it.first.name} ${Bills.rel(it.second)}" }
        val facts = "Tasks done: $done. Open: ${DB.tasks.count { !it.done }}. Routines: $rt. Bills: ${bills.ifEmpty { "none" }}." + (if (cfg("stepsDate") == today()) " Steps today: ${cfg("steps")}." else "")
        return Ai.plain("Write a warm, concise ${if (weekly) "weekly" else "evening"} recap for the user in 3 short sentences using only these facts. Plain text. $facts") ?: facts
    }
}

object Cal {
    fun calendars(c: Context): List<Triple<Long, String, String>> {
        if (!has(c, Manifest.permission.READ_CALENDAR)) return emptyList()
        val out = mutableListOf<Triple<Long, String, String>>()
        try {
            c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.ACCOUNT_NAME), null, null, null)
                ?.use { while (it.moveToNext()) out += Triple(it.getLong(0), it.getString(1) ?: "", it.getString(2) ?: "") }
        } catch (e: Exception) {}
        return out
    }

    private fun writeId(c: Context): Long {
        cfg("calId").toLongOrNull()?.let { return it }
        var id = -1L
        try {
            c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL}>=? AND ${CalendarContract.Calendars.VISIBLE}=1", arrayOf("500"), null)?.use { if (it.moveToFirst()) id = it.getLong(0) }
        } catch (e: Exception) {}
        return id
    }

    fun addEvent(c: Context, title: String, start: Long, end: Long, notes: String = ""): Boolean {
        if (!has(c, Manifest.permission.WRITE_CALENDAR) || !has(c, Manifest.permission.READ_CALENDAR)) return false
        return try {
            val id = writeId(c); if (id < 0) return false
            val v = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, id); put(CalendarContract.Events.TITLE, title); put(CalendarContract.Events.DESCRIPTION, notes)
                put(CalendarContract.Events.DTSTART, start); put(CalendarContract.Events.DTEND, end); put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            }
            val u = c.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v)
            if (u != null) c.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, ContentUris.parseId(u)); put(CalendarContract.Reminders.MINUTES, 15); put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            })
            u != null
        } catch (e: Exception) { false }
    }

    fun add(c: Context, t: TaskItem): Boolean = t.due?.let { addEvent(c, t.title, it, it + 30 * 60_000L, t.notes) } ?: false
}

object Backup {
    private val keys = listOf("routines", "tasks", "alarms", "rems", "places", "marks", "birthdays", "bills", "classes", "rules", "cfg", "chats", "shop")
    fun export(): String { val o = JSONObject(); keys.forEach { o.put(it, Store.sp.getString(it, null) ?: "[]") }; return o.toString() }
    fun import(c: Context, s: String): Boolean = try {
        val o = JSONObject(s); val e = Store.sp.edit()
        keys.forEach { if (o.has(it)) e.putString(it, o.getString(it)) }
        e.commit(); DB.reload(c); Sched.scheduleAll(c); true
    } catch (x: Exception) { false }
}

// ---------------- Chat actions ----------------
object Actions {
    fun run(c: Context, name: String, a: JSONObject): String = try {
        when (name) {
            "add_task" -> {
                val due = a.optString("due").takeIf { it.isNotBlank() }?.let { runCatching { LocalDateTime.parse(it).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull() }
                val t = TaskItem(uid(), a.getString("title"), due, notes = a.optString("notes"))
                mainPost { DB.tasks.add(0, t); DB.save(); Sched.scheduleAll(c) }; "Task added"
            }
            "add_bill" -> { val b = Bill(uid(), a.getString("name"), a.optString("amount"), a.getInt("day"), a.optInt("lead_days", 2)); mainPost { DB.bills.add(b); DB.save(); Sched.scheduleAll(c) }; "Bill added" }
            "add_reminder" -> { val r = Rem(uid(), a.getString("title"), a.getInt("hour"), a.getInt("minute"), if (a.optString("kind") == "med") "med" else "nudge"); mainPost { DB.rems.add(r); DB.save(); Sched.scheduleAll(c) }; "Daily reminder added" }
            "add_alarm" -> { val al = AlarmItem(uid(), a.getInt("hour"), a.getInt("minute")); mainPost { DB.alarms.add(al); DB.save(); Sched.scheduleAll(c) }; "Alarm added" }
            "add_birthday" -> { val b = Birthday(uid(), a.getString("name"), a.optString("phone"), a.getInt("month"), a.getInt("day")); mainPost { DB.birthdays.add(b); DB.save() }; "Birthday added" }
            "add_event" -> {
                val st = LocalDateTime.parse(a.getString("start")).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                if (Cal.addEvent(c, a.getString("title"), st, st + a.optInt("duration_minutes", 60) * 60_000L, a.optString("notes"))) "Event added to the calendar" else "Couldn't add the event; calendar access is missing"
            }
            "get_agenda" -> (0 until a.optInt("days", 1).coerceIn(1, 7)).joinToString("\n") { d ->
                val ev = Briefing.events(c, d); LocalDate.now().plusDays(d.toLong()).toString() + ": " + (if (ev.isEmpty()) "free" else ev.joinToString("; ") { Briefing.evText(it) })
            }
            "add_shopping" -> { Shop.add(a.getString("items")); "Added to the shopping list" }
            "get_shopping" -> DB.shop.filter { !it.done }.joinToString(", ") { it.text }.ifEmpty { "The shopping list is empty" }
            "email_digest" -> Mail.digest(c) ?: "No digest available"
            else -> "Unknown action"
        }
    } catch (e: Exception) { "Failed: " + e.message }
}

// ---------------- Widget, tiles, voice capture ----------------
class TaskWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { DB.load(c); for (i in ids) m.updateAppWidget(i, build(c)) }
    companion object {
        fun build(c: Context): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget_tasks)
            val t = DB.tasks.filter { !it.done }.sortedBy { it.due ?: Long.MAX_VALUE }
            v.setTextViewText(R.id.w_title, "TODAY  ·  ${t.size} OPEN")
            v.setTextViewText(R.id.w_body, if (t.isEmpty()) "All clear" else t.take(5).joinToString("\n") { "• " + it.title.take(34) })
            v.setOnClickPendingIntent(R.id.w_add, PendingIntent.getActivity(c, 1, Intent(c, VoiceCaptureActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            v.setOnClickPendingIntent(R.id.w_body, PendingIntent.getActivity(c, 2, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            return v
        }
        fun refresh(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            for (i in m.getAppWidgetIds(ComponentName(c, TaskWidget::class.java))) m.updateAppWidget(i, build(c))
        }
    }
}

private fun TileService.go(i: Intent) {
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
    else @Suppress("DEPRECATION") startActivityAndCollapse(i)
}

class VoiceTile : TileService() {
    override fun onStartListening() { qsTile?.apply { state = Tile.STATE_INACTIVE; label = "Add task"; updateTile() } }
    override fun onClick() { go(Intent(this, VoiceCaptureActivity::class.java)) }
}

class FocusTile : TileService() {
    override fun onStartListening() { qsTile?.apply { state = Tile.STATE_INACTIVE; label = "Focus mode"; updateTile() } }
    override fun onClick() { go(Intent(this, MainActivity::class.java).putExtra("focus", true)) }
}

class VoiceCaptureActivity : ComponentActivity() {
    private val vr = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (t.isNullOrBlank()) finish()
        else lifecycleScope.launch { val k = Capture.make(this@VoiceCaptureActivity, t); Toast.makeText(this@VoiceCaptureActivity, "Added: " + k.title, Toast.LENGTH_LONG).show(); finish() }
    }
    override fun onCreate(s: Bundle?) {
        super.onCreate(s); DB.load(this)
        try { vr.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a task")) }
        catch (e: Exception) { finish() }
    }
}

object Toggle {
    @Suppress("DEPRECATION")
    fun run(c: Context, code: String) {
        val wifi = code.startsWith("WIFI"); val on = code.endsWith("_ON")
        if (wifi && Build.VERSION.SDK_INT < 29) { try { c.applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled = on; return } catch (e: Exception) {} }
        if (!ToggleService.request(if (wifi) "wifi" else "bt", on))
            mainPost { N.post(c, 9500, "Enable auto-toggle", "Turn on the Ritual accessibility service so it can switch Wi-Fi and Bluetooth by itself. Tap to open settings.", open = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), ch = "info") }
    }
}

class ToggleService : AccessibilityService() {
    companion object {
        var inst: ToggleService? = null
        private var kind = ""
        private var on = true
        private var at = 0L
        private var active = false
        fun request(k: String, o: Boolean): Boolean {
            val s = inst ?: return false
            kind = k; on = o; at = System.currentTimeMillis(); active = true
            mainPost { s.begin() }
            return true
        }
    }
    override fun onServiceConnected() { inst = this }
    override fun onUnbind(i: Intent?): Boolean { inst = null; return super.onUnbind(i) }

    private fun begin() {
        val i = if (kind == "wifi") Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS) else Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { active = false }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (!active) return
        if (System.currentTimeMillis() - at > 10_000) { active = false; return }
        val root = rootInActiveWindow ?: return
        val all = ArrayList<AccessibilityNodeInfo>(); collect(root, all)
        val sw = all.filter { it.isCheckable }
        val hint = if (kind == "wifi") "wi" else "bluetooth"
        val target = sw.firstOrNull { label(it).contains(hint, true) } ?: sw.firstOrNull() ?: return
        active = false
        if (target.isChecked != on) {
            var n: AccessibilityNodeInfo? = target
            while (n != null && !n.isClickable) n = n.parent
            (n ?: target).performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        Handler(Looper.getMainLooper()).postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 700)
    }

    private fun label(n: AccessibilityNodeInfo): String {
        var s = ""; var x: AccessibilityNodeInfo? = n; var d = 0
        while (x != null && d < 3) {
            s += " " + (x.text ?: "") + " " + (x.contentDescription ?: "")
            for (i in 0 until x.childCount) s += " " + (x.getChild(i)?.text ?: "")
            x = x.parent; d++
        }
        return s
    }

    private fun collect(n: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) { out.add(n); for (i in 0 until n.childCount) n.getChild(i)?.let { collect(it, out) } }
    override fun onInterrupt() {}
}
