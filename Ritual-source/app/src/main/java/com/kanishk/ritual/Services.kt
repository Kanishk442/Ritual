package com.kanishk.ritual

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.provider.MediaStore
import android.content.ContentUris
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.*
import android.graphics.Color as AColor
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class RitualApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { getSharedPreferences("crash", 0).edit().putString("log", android.util.Log.getStackTraceString(e).take(7000)).commit() } catch (x: Exception) {}
            prev?.uncaughtException(t, e)
        }
        try { DB.load(this); N.channels(this) } catch (e: Exception) {
            getSharedPreferences("crash", 0).edit().putString("log", android.util.Log.getStackTraceString(e).take(7000)).commit()
        }
    }
}

object N {
    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("alarm", "Alarms", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel("remind", "Reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel("info", "Updates", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel("watch", "Screenshot assist", NotificationManager.IMPORTANCE_MIN))
    }

    @SuppressLint("MissingPermission")
    fun post(c: Context, id: Int, title: String, text: String, actions: List<NotificationCompat.Action> = emptyList(), open: Intent? = null, ch: String = "remind") {
        val tap = PendingIntent.getActivity(c, id, (open ?: Intent(c, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(c, ch).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(tap).setAutoCancel(true)
        actions.forEach { b.addAction(it) }
        try { NotificationManagerCompat.from(c).notify(id, b.build()) } catch (e: Exception) {}
    }

    fun action(c: Context, label: String, act: String, id: String) = NotificationCompat.Action(0, label,
        PendingIntent.getBroadcast(c, id.hashCode() + act.hashCode(), Intent(c, NotifReceiver::class.java).setAction(act).putExtra("id", id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
}

object Sched {
    fun next(h: Int, m: Int, days: Int = 127): Long {
        val dm = if (days == 0) 127 else days
        val now = LocalDateTime.now(); var t = LocalDate.now().atTime(h, m); var n = 0
        while (!(t.isAfter(now) && (dm and (1 shl (t.dayOfWeek.value - 1))) != 0) && n < 9) { t = t.plusDays(1); n++ }
        return t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun pi(c: Context, type: String, id: String, cls: Class<*>): PendingIntent =
        PendingIntent.getBroadcast(c, 0, Intent(c, cls).setData(Uri.parse("ritual://$type/$id")), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun exact(c: Context, at: Long, p: PendingIntent) {
        val am = c.getSystemService(AlarmManager::class.java)
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) } catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) }
    }

    fun wake(c: Context, at: Long, type: String, id: String) {
        val am = c.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try { am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi(c, type, id, AlarmReceiver::class.java)) }
        catch (e: SecurityException) { exact(c, at, pi(c, type, id, AlarmReceiver::class.java)) }
    }

    fun snooze(c: Context, id: String) = wake(c, System.currentTimeMillis() + 5 * 60_000L, "snooze", id)

    private val dflt = mapOf("wind" to "22:30", "nudge" to "08:00", "bday" to "08:00", "bill" to "09:00", "smartDef" to "07:00")
    fun timeOf(k: String): String = DB.cfg[k + "Time"] ?: dflt[k] ?: ""
    fun rescheduleCfg(c: Context, k: String) {
        val p = timeOf(k).split(":"); if (p.size != 2) return
        val h = p[0].toIntOrNull() ?: return; val m = p[1].toIntOrNull() ?: return
        exact(c, next(h, m), pi(c, k, "x", NotifReceiver::class.java))
    }

    fun scheduleAll(c: Context) {
        DB.load(c)
        val now = System.currentTimeMillis()
        DB.alarms.filter { it.enabled }.forEach { wake(c, next(it.hour, it.minute, it.days), "alarm", it.id) }
        DB.rems.forEach { exact(c, next(it.hour, it.minute), pi(c, "rem", it.id, NotifReceiver::class.java)) }
        DB.tasks.filter { !it.done && (it.due ?: 0L) > now }.forEach { exact(c, it.due!!, pi(c, "task", it.id, NotifReceiver::class.java)) }
        listOf("wind", "nudge", "commute", "bday", "bill").forEach { rescheduleCfg(c, it) }
        DB.classes.forEach { val d = 1 shl (it.day - 1); exact(c, next(it.sh, it.sm, d), pi(c, "clsOn", it.id, NotifReceiver::class.java)); exact(c, next(it.eh, it.em, d), pi(c, "clsOff", it.id, NotifReceiver::class.java)) }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        DB.load(c)
        val host = i.data?.host; val id = i.data?.lastPathSegment ?: return
        if (host == "alarm") {
            val a = DB.alarms.find { it.id == id }
            if (a == null || !a.enabled) return
            Sched.wake(c, Sched.next(a.hour, a.minute, a.days), "alarm", id)
        } else if (host != "snooze") return
        ContextCompat.startForegroundService(c, Intent(c, AlarmService::class.java).putExtra("id", id))
    }
}

class NotifReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        DB.load(c)
        val eid = i.getStringExtra("id") ?: ""
        when (i.action) {
            "ritual.PAID" -> { DB.bills.find { it.id == eid }?.let { DB.mark(Bills.key(it)) }; NotificationManagerCompat.from(c).cancel(eid.hashCode()); return }
            "ritual.TAKEN" -> { DB.mark(medKey(today(), eid)); NotificationManagerCompat.from(c).cancel(eid.hashCode()); return }
            "ritual.DONE" -> { DB.tasks.find { it.id == eid }?.let { if (!it.done) DB.toggleTask(eid) }; NotificationManagerCompat.from(c).cancel(eid.hashCode()); return }
        }
        val host = i.data?.host; val id = i.data?.lastPathSegment ?: ""
        val pr = goAsync()
        Thread { try { handle(c, host, id) } finally { pr.finish() } }.start()
    }

    private fun handle(c: Context, host: String?, id: String) {
        when (host) {
            "rem" -> {
                val r = DB.rems.find { it.id == id } ?: return
                Sched.exact(c, Sched.next(r.hour, r.minute), Sched.pi(c, "rem", id, NotifReceiver::class.java))
                if (r.kind == "med") N.post(c, id.hashCode(), "Medicine time", r.title, listOf(N.action(c, "Taken", "ritual.TAKEN", id)))
                else N.post(c, id.hashCode(), "Reminder", r.title)
            }
            "task" -> {
                val t = DB.tasks.find { it.id == id } ?: return
                if (t.done) return
                N.post(c, id.hashCode(), "⏰ ${t.title}", t.notes.ifBlank { "Due now" }, listOf(N.action(c, "Done", "ritual.DONE", id)))
            }
            "wind" -> {
                Sched.rescheduleCfg(c, "wind")
                val weekly = LocalDate.now().dayOfWeek == java.time.DayOfWeek.SUNDAY
                N.post(c, 9001, if (weekly) "Weekly recap" else "Wind down", Recap.text(c, weekly) + "\n" + Briefing.evening(c), ch = "info")
                SmartAlarm.update(c)
            }
            "clsOn" -> { val k = DB.classes.find { it.id == id } ?: return; Sched.exact(c, Sched.next(k.sh, k.sm, 1 shl (k.day - 1)), Sched.pi(c, "clsOn", id, NotifReceiver::class.java)); setCfg("inClass", "true"); Rules.ringer(c, "SILENT") }
            "clsOff" -> { val k = DB.classes.find { it.id == id } ?: return; Sched.exact(c, Sched.next(k.eh, k.em, 1 shl (k.day - 1)), Sched.pi(c, "clsOff", id, NotifReceiver::class.java)); setCfg("inClass", "false"); Rules.ringer(c, "NORMAL") }
            "nudge" -> {
                Sched.rescheduleCfg(c, "nudge")
                val l = Briefing.nudges(c); if (l.isNotEmpty()) N.post(c, 9002, "Heads up", l.joinToString("\n"))
            }
            "bday" -> {
                Sched.rescheduleCfg(c, "bday")
                Bday.today().forEach { N.post(c, it.id.hashCode(), "Birthday: ${it.name}", if (it.phone.isBlank()) "Don't forget to wish them today." else "Tap to send your wish on WhatsApp.", open = if (it.phone.isBlank()) null else Bday.wish(it)) }
            }
            "bill" -> {
                Sched.rescheduleCfg(c, "bill")
                val vx = try { Vault.expiring() } catch (e: Exception) { 0 }
                if (vx > 0) N.post(c, 9600, "Vault reminder", "$vx document(s) expire within 30 days or have expired. Open Ritual to review.", ch = "info")
                Bills.soon().forEach { (b, d) -> N.post(c, b.id.hashCode(), "${b.name} ${Bills.rel(d)}", (if (b.amount.isNotBlank()) "Amount: Rs ${b.amount}. " else "") + "Mark as paid once done.", listOf(N.action(c, "Paid", "ritual.PAID", b.id))) }
            }
            "commute" -> {
                Sched.rescheduleCfg(c, "commute")
                val l = Briefing.nudges(c) + "Tap to play your commute playlist."
                N.post(c, 9003, "Commute time", l.joinToString("\n"), open = Intent(c, MainActivity::class.java).putExtra("play", "commute"))
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { DB.load(c); Sched.scheduleAll(c); Geo.register(c); Shot.sync(c); Rules.sync(c) }
}

class AlarmService : Service() {
    companion object { var active = false }
    private var mp: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { endAll() }
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == "STOP") { endAll(); return START_NOT_STICKY }
        val aid = i?.getStringExtra("id") ?: ""
        val wake = Intent(this, WakeActivity::class.java).putExtra("id", aid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val open = PendingIntent.getActivity(this, 1, wake, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, "alarm").setSmallIcon(R.drawable.ic_stat).setContentTitle("⏰ Wake up")
            .setContentText("Tap to start your day").setPriority(NotificationCompat.PRIORITY_MAX).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(open, true).setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(7, n)
        active = true
        startRing()
        try { startActivity(wake) } catch (e: Exception) {}
        handler.postDelayed(timeout, 5 * 60_000L)
        return START_NOT_STICKY
    }

    private fun startRing() {
        try {
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@AlarmService, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                isLooping = true; prepare(); start()
            }
        } catch (e: Exception) {}
        try { getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 400), 0)) } catch (e: Exception) {}
    }

    private fun endAll() {
        handler.removeCallbacks(timeout); active = false
        try { mp?.stop(); mp?.release() } catch (e: Exception) {}
        mp = null
        try { getSystemService(Vibrator::class.java).cancel() } catch (e: Exception) {}
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() { try { mp?.release() } catch (e: Exception) {}; super.onDestroy() }
}

class RitualListener : NotificationListenerService() {
    private val ignore = setOf("android", "com.android.systemui", "com.google.android.gms", "com.android.providers.downloads")
    private val skipCat = setOf(Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE, Notification.CATEGORY_SYSTEM, Notification.CATEGORY_STATUS)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            if (sbn.packageName == packageName || sbn.packageName in ignore || sbn.isOngoing) return
            val n = sbn.notification
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.category in skipCat) return
            val e = n.extras
            val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
            val text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            if (title.isBlank() && text.isBlank()) return
            val label = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() } catch (x: Exception) { sbn.packageName }
            Store.init(this)
            val l = Store.list<Notif>("notifs")
            if (l.lastOrNull()?.let { it.pkg == sbn.packageName && it.title == title && it.text == text } == true) return
            val key = "${sbn.packageName}|$title"
            n.actions?.forEach { a -> if (a.remoteInputs?.isNotEmpty() == true && a.title?.toString()?.contains("reply", true) == true) Replier.map[key] = a }
            l.add(Notif(sbn.packageName, label, title, text, sbn.postTime, n.category ?: "", key))
            Store.put("notifs", l.takeLast(250))
            val nn = l.last(); AutoCap.consider(applicationContext, nn)
            if (cfg("driving") == "true" && nn.cat == "msg" && Imp.important(nn)) Driving.handle(applicationContext, nn.title, nn.text, nn.key)
        } catch (x: Exception) {}
    }
}

object Geo {
    @SuppressLint("MissingPermission")
    fun register(c: Context) {
        try {
            if (!has(c, android.Manifest.permission.ACCESS_FINE_LOCATION)) return
            if (Build.VERSION.SDK_INT >= 29 && !has(c, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)) return
            val cl = LocationServices.getGeofencingClient(c)
            val pi = PendingIntent.getBroadcast(c, 0, Intent(c, GeofenceReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            val places = DB.places.toList()
            cl.removeGeofences(pi).addOnCompleteListener {
                if (places.isNotEmpty()) {
                    val gs = places.map {
                        Geofence.Builder().setRequestId(it.id).setCircularRegion(it.lat, it.lon, it.radius).setExpirationDuration(Geofence.NEVER_EXPIRE)
                            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT).build()
                    }
                    cl.addGeofences(GeofencingRequest.Builder().setInitialTrigger(0).addGeofences(gs).build(), pi)
                }
            }
        } catch (e: Exception) {}
    }

    fun act(c: Context, p: PlaceItem, action: String, msg: String, enter: Boolean) {
        val am = c.getSystemService(AudioManager::class.java); val nm = c.getSystemService(NotificationManager::class.java)
        val title = (if (enter) "Arrived: " else "Left: ") + p.name
        var text = msg; var open: Intent? = null
        when (action) {
            "SILENT", "VIBRATE", "NORMAL" -> {
                if (nm.isNotificationPolicyAccessGranted) {
                    am.ringerMode = when (action) { "SILENT" -> AudioManager.RINGER_MODE_SILENT; "VIBRATE" -> AudioManager.RINGER_MODE_VIBRATE; else -> AudioManager.RINGER_MODE_NORMAL }
                    text = "$text Phone set to ${action.lowercase()}.".trim()
                } else text = "$text Grant Do Not Disturb access in Ritual → Me to switch sound modes.".trim()
            }
            "WIFI_ON", "WIFI_OFF", "BT_ON", "BT_OFF" -> { Toggle.run(c, action); text = "$text Turning ${if (action.startsWith("WIFI")) "Wi-Fi" else "Bluetooth"} ${if (action.endsWith("ON")) "on" else "off"}.".trim() }
            "WIFI" -> {
                open = Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
                text = "$text Tap to toggle Wi-Fi.".trim()
            }
        }
        if (text.isNotBlank()) N.post(c, p.id.hashCode() + if (enter) 1 else 2, title, text, open = open)
    }
}

class GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        DB.load(c)
        val e = GeofencingEvent.fromIntent(i) ?: return
        if (e.hasError()) return
        val enter = e.geofenceTransition == Geofence.GEOFENCE_TRANSITION_ENTER
        if (!enter && e.geofenceTransition != Geofence.GEOFENCE_TRANSITION_EXIT) return
        e.triggeringGeofences?.forEach { g ->
            DB.places.find { it.id == g.requestId }?.let { p -> Geo.act(c, p, if (enter) p.enterAction else p.exitAction, if (enter) p.enterMsg else p.exitMsg, enter) }
        }
    }
}

object Power {
    fun plugged(i: Intent?) = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    fun charging(c: Context) = plugged(c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
}

object Focus {
    private var oldRinger = -1
    private var oldFilter = -1
    fun enter(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java); val am = c.getSystemService(AudioManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return
        oldRinger = am.ringerMode; oldFilter = nm.currentInterruptionFilter
        am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        nm.notificationPolicy = NotificationManager.Policy(NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS, NotificationManager.Policy.PRIORITY_SENDERS_ANY, NotificationManager.Policy.PRIORITY_SENDERS_ANY)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    }
    fun exit(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java); val am = c.getSystemService(AudioManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return
        if (oldFilter >= 0) nm.setInterruptionFilter(oldFilter)
        if (oldRinger >= 0) am.ringerMode = oldRinger
        oldFilter = -1; oldRinger = -1
    }
}

object Shot {
    fun perm() = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES else android.Manifest.permission.READ_EXTERNAL_STORAGE
    fun sync(c: Context) {
        try {
            if (cfg("shotWatch") == "true" && has(c, perm())) ContextCompat.startForegroundService(c, Intent(c, ShotService::class.java))
            else c.stopService(Intent(c, ShotService::class.java))
        } catch (e: Exception) {}
    }
}

class ShotService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val h = Handler(Looper.getMainLooper())
    private var lastId = -1L
    private var view: View? = null
    private var obs: ContentObserver? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        val n = NotificationCompat.Builder(this, "watch").setSmallIcon(R.drawable.ic_stat).setContentTitle("Ritual screenshot assist")
            .setContentText("Watching for screenshots").setPriority(NotificationCompat.PRIORITY_MIN).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(8, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(8, n)
        if (obs == null) {
            obs = object : ContentObserver(h) { override fun onChange(selfChange: Boolean) { check() } }
            contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs!!)
        }
        return START_STICKY
    }

    private fun check() {
        try {
            val u = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            contentResolver.query(u, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.DATA),
                null, null, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { cur ->
                if (cur.moveToFirst()) {
                    val id = cur.getLong(0); val name = cur.getString(1) ?: ""; val path = cur.getString(3) ?: ""
                    if (id != lastId && (name.contains("screenshot", true) || path.contains("screenshot", true)) && System.currentTimeMillis() / 1000 - cur.getLong(2) < 20) {
                        lastId = id; show(ContentUris.withAppendedId(u, id))
                    }
                }
            }
        } catch (e: Exception) {}
    }

    private fun dismiss() { view?.let { try { getSystemService(WindowManager::class.java).removeView(it) } catch (e: Exception) {} }; view = null }

    private fun show(uri: Uri) {
        if (!Settings.canDrawOverlays(this)) {
            N.post(this, 9100, "Screenshot captured", "Tap to turn it into a task",
                open = Intent(this, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), ch = "info")
            return
        }
        dismiss()
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * d).toInt(), (10 * d).toInt(), (18 * d).toInt(), (10 * d).toInt())
            background = GradientDrawable().apply { cornerRadius = 40 * d; setColor(0xE61C2030.toInt()); setStroke((1 * d).toInt(), 0x55FFFFFF) }
        }
        box.addView(ImageView(this).apply { setImageResource(R.drawable.ic_stat); layoutParams = LinearLayout.LayoutParams((26 * d).toInt(), (26 * d).toInt()) })
        box.addView(TextView(this).apply { text = "Add to Ritual"; setTextColor(AColor.WHITE); textSize = 14f; setPadding((10 * d).toInt(), 0, 0, 0) })
        box.setOnClickListener {
            dismiss(); Toast.makeText(this, "Reading screenshot...", Toast.LENGTH_SHORT).show()
            scope.launch { val t = Capture.fromImage(this@ShotService, uri); Toast.makeText(this@ShotService, if (t != null) "Added: " + t.title + Capture.warn() else "Couldn't read screenshot", Toast.LENGTH_LONG).show() }
        }
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.END; x = (16 * d).toInt(); y = (220 * d).toInt()
        }
        try { getSystemService(WindowManager::class.java).addView(box, lp); view = box; h.postDelayed({ dismiss() }, 8000) } catch (e: Exception) {}
    }

    override fun onDestroy() { obs?.let { contentResolver.unregisterContentObserver(it) }; dismiss(); scope.cancel(); super.onDestroy() }
}
