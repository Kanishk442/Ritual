package com.kanishk.ritual

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

val Dark = Color(0xFF14161F)
val Muted = Color(0xB3FFFFFF)
val Accent = Color(0xFFFFD28A)

fun sky(h: Int): List<Color> = when (h) {
    in 5..7 -> listOf(Color(0xFF1F2250), Color(0xFF8E3F7A), Color(0xFFD9703F))
    in 8..11 -> listOf(Color(0xFF0F3F66), Color(0xFF2A7FA8), Color(0xFFB8743A))
    in 12..15 -> listOf(Color(0xFF0B4A73), Color(0xFF1F8A8A), Color(0xFFA98A3E))
    in 16..18 -> listOf(Color(0xFF241E5C), Color(0xFFA8396B), Color(0xFFDD602F))
    else -> listOf(Color(0xFF070A1A), Color(0xFF141A3D), Color(0xFF2B2362))
}

@Composable
fun RitualTheme(content: @Composable () -> Unit) {
    var h by remember { mutableIntStateOf(LocalTime.now().hour) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); h = LocalTime.now().hour } }
    val c = sky(h)
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color.White, onPrimary = Dark, secondary = Color(0xFFCFE3FF), background = Color.Transparent, surface = Color(0xFF1A1D2B),
        surfaceVariant = Color(0x22FFFFFF), onSurface = Color.White, onBackground = Color.White, onSurfaceVariant = Muted, outline = Color(0x44FFFFFF),
        secondaryContainer = Color(0x40FFFFFF), onSecondaryContainer = Color.White
    )) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(c)).drawBehind {
            val a = Offset(size.width * .9f, size.height * .85f); val b = Offset(size.width * .1f, size.height * .1f)
            drawCircle(Brush.radialGradient(listOf(c[2].copy(alpha = .55f), Color.Transparent), center = a, radius = size.width * .8f), radius = size.width * .8f, center = a)
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .18f), Color.Transparent), center = b, radius = size.width * .7f), radius = size.width * .7f, center = b)
        }) { Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = Color.White, content = content) }
    }
}

// ---------- building blocks ----------
@Composable
fun Glass(modifier: Modifier = Modifier, radius: androidx.compose.ui.unit.Dp = 28.dp, pad: androidx.compose.ui.unit.Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(radius)
    Column(modifier.fillMaxWidth().clip(shape).background(Color(0x26000000))
        .background(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x14FFFFFF))))
        .border(1.dp, Brush.linearGradient(listOf(Color(0x77FFFFFF), Color(0x0DFFFFFF), Color(0x33FFFFFF))), shape)
        .padding(pad), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun Label(t: String) = Text(t.uppercase(), fontSize = 11.sp, letterSpacing = 1.4.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))

@Composable
fun Sec(title: String, content: @Composable ColumnScope.() -> Unit) = Glass { if (title.isNotEmpty()) Label(title); content() }

@Composable
fun Pill(text: String, icon: ImageVector? = null, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val fg = if (filled) Dark else Color.White
    Row(Modifier.alpha(if (enabled) 1f else .4f).clip(CircleShape).background(if (filled) Color.White else Color(0x26FFFFFF))
        .border(1.dp, Color(0x33FFFFFF), CircleShape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = fg)
        Text(text, fontSize = 14.sp, color = fg, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun MiniChip(text: String, onClick: () -> Unit) = Text(text, Modifier.clip(CircleShape).background(Color(0x26FFFFFF)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 12.sp)

@Composable
fun Bar(frac: Float) = Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x22FFFFFF))) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(frac.coerceIn(0f, 1f)).clip(CircleShape).background(Color.White))
}

@Composable
fun Item(lead: String?, title: String, sub: String? = null, trail: String? = null, accent: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        if (lead != null) Text(lead, Modifier.width(76.dp), fontSize = 13.sp, color = Muted, lineHeight = 20.sp)
        else Box(Modifier.padding(top = 8.dp, end = 12.dp).size(6.dp).clip(CircleShape).background(if (accent) Accent else Color(0x99FFFFFF)))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = if (accent) Accent else Color.White, lineHeight = 20.sp)
            if (sub != null) Text(sub, fontSize = 12.sp, color = Muted, maxLines = 2)
        }
        if (trail != null) Text(trail, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
fun Page(content: LazyListScope.() -> Unit) = LazyColumn(Modifier.fillMaxSize().statusBarsPadding(),
    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 140.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)

@Composable
fun Title(t: String, sub: String? = null) = Column { if (sub != null) Label(sub); Text(t, fontSize = 34.sp, fontWeight = FontWeight.Light) }

@Composable
fun TextDialog(title: String, hint: String, onOk: (String) -> Unit, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { OutlinedTextField(t, { t = it }, placeholder = { Text(hint) }) },
        confirmButton = { TextButton({ if (t.isNotBlank()) onOk(t.trim()); onDismiss() }) { Text("Add") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

fun pickTime(c: Context, h: Int, m: Int, onPick: (Int, Int) -> Unit) { TimePickerDialog(c, { _, hh, mm -> onPick(hh, mm) }, h, m, false).show() }

val TABS = listOf("Today" to Icons.Filled.Today, "Ask" to Icons.Filled.AutoAwesome, "Plan" to Icons.Filled.TaskAlt, "Automate" to Icons.Filled.Alarm, "Me" to Icons.Filled.Person)

@Composable
fun FloatNav(tab: Int, onTab: (Int) -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(32.dp)
    Row(modifier.padding(horizontal = 18.dp, vertical = 12.dp).fillMaxWidth().clip(shape).background(Color(0x990B1020))
        .border(1.dp, Brush.linearGradient(listOf(Color(0x77FFFFFF), Color(0x10FFFFFF))), shape).padding(6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        TABS.forEachIndexed { i, t ->
            val sel = tab == i
            Column(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(if (sel) Color(0x33FFFFFF) else Color.Transparent).clickable { onTab(i) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(t.second, null, Modifier.size(22.dp), tint = if (sel) Color.White else Muted)
                Text(t.first, fontSize = 10.sp, color = if (sel) Color.White else Muted)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun App() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val land = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var charging by remember { mutableStateOf(Power.charging(ctx)) }
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { charging = Power.plugged(i) } }
        ContextCompat.registerReceiver(ctx, r, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { ctx.unregisterReceiver(r) }
    }
    fun startFocus() {
        setCfg("focusOn", "true")
        if (!ctx.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) {
            Toast.makeText(ctx, "Allow Do Not Disturb access so calls-only mode can work", Toast.LENGTH_LONG).show()
            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        } else Focus.enter(ctx)
        focus = true
    }
    fun endFocus() { Focus.exit(ctx); setCfg("focusOn", "false"); focus = false }
    LaunchedEffect(Pending.focus) { if (Pending.focus) { Pending.focus = false; startFocus() } }
    LaunchedEffect(land, charging) {
        if (!land || !charging) { asked = false; if (focus && !charging) endFocus() }
        else if (!focus && !asked) { asked = true; ask = true }
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { Sched.scheduleAll(ctx); Geo.register(ctx); Shot.sync(ctx); Rules.sync(ctx); SmartAlarm.update(ctx) } }
    Box(Modifier.fillMaxSize()) {
        if (Pending.vault) VaultScreen { Pending.vault = false } else if (focus) FocusScreen { endFocus() } else {
            when (tab) { 0 -> TodayScreen { startFocus() }; 1 -> ChatScreen(); 2 -> PlanScreen(); 3 -> AutomateScreen(); else -> MeScreen() }
            if (!WindowInsets.isImeVisible) FloatNav(tab, { tab = it }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
    }
    if (ask && !focus) AlertDialog(onDismissRequest = { ask = false }, title = { Text("Switch to focus mode?") },
        text = { Text("Clock, remaining tasks and a timer on a dark screen. Phone goes to vibrate and only calls come through.") },
        confirmButton = { TextButton({ ask = false; startFocus() }) { Text("Yes") } }, dismissButton = { TextButton({ ask = false }) { Text("Not now") } })
}

// ---------- Brief (briefing + catch me up) ----------
@Composable
fun BriefView(b: Brief, onChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    var dlg by remember { mutableStateOf<InboxItem?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (b.tests.isNotEmpty() || b.events.isNotEmpty()) {
            Label("Schedule")
            b.tests.forEach { Item(if (it.allDay) "All day" else fmtT(it.begin), it.title, trail = "Test", accent = true) }
            b.events.forEach { Item(if (it.allDay) "All day" else fmtT(it.begin), it.title) }
        }
        if (b.tasks.isNotEmpty()) { Label("Due today"); b.tasks.forEach { Item(null, it) } }
        if (b.bills.isNotEmpty()) {
            Label("Bills")
            b.bills.forEach { (bill, d) -> Item(null, bill.name, if (bill.amount.isNotBlank()) "Rs ${bill.amount}" else null, Bills.rel(d), accent = d <= 0) }
        }
        if (b.birthdays.isNotEmpty()) {
            Label("Birthdays")
            b.birthdays.forEach { bd ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Item(null, bd.name, "Today") }
                    if (bd.phone.isNotBlank()) MiniChip("Send wish") { try { ctx.startActivity(Bday.wish(bd)) } catch (e: Exception) { Toast.makeText(ctx, "WhatsApp not available", Toast.LENGTH_SHORT).show() } }
                }
            }
        }
        if (b.meds.isNotEmpty()) { Label("Medicines"); b.meds.forEach { Item(fmtHM(it.hour, it.minute), it.title) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Label("Catch me up") }
            if (b.inbox.isNotEmpty() || b.calls.isNotEmpty()) MiniChip("Mark all read") { CatchUp.markAllRead(b.inbox); onChanged() }
        }
        if (b.inbox.isEmpty() && b.calls.isEmpty()) Text(if (NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)) "Nothing important in the last 24 hours." else "Turn on notification access in Me to see important messages here.", fontSize = 14.sp, color = Muted)
        b.inbox.forEach { m ->
            Item(null, m.sender, m.snippet.ifBlank { null }, "${m.app}${if (m.count > 1) "  ·  ${m.count}" else ""}")
            if (Replier.can(m.replyKey)) Row(Modifier.padding(start = 18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniChip("Dismiss") { CatchUp.dismiss(m); onChanged() }
                MiniChip("Smart reply") { dlg = m }
                QR.labels.forEachIndexed { i, l ->
                    MiniChip(l) { Toast.makeText(ctx, if (Replier.send(ctx, m.replyKey!!, QR.text(i))) "Reply sent to ${m.sender}" else "Couldn't send, open the chat", Toast.LENGTH_SHORT).show() }
                }
            } else Row(Modifier.padding(start = 18.dp)) { MiniChip("Dismiss") { CatchUp.dismiss(m); onChanged() } }
        }
        if (b.calls.isNotEmpty()) { Label("Missed calls"); b.calls.forEach { Item(null, it) } }
        if (b.pending > 0) Text("${b.pending} more tasks pending without a date", fontSize = 12.sp, color = Muted)
    }
    SmartReplyDialog(dlg) { dlg = null }
}

// ---------- Today ----------
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(onFocus: () -> Unit) {
    val ctx = LocalContext.current
    val speaker = remember { Speaker(ctx) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    var brief by remember { mutableStateOf<Brief?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { try { brief = withContext(Dispatchers.IO) { Briefing.build(ctx) } } catch (e: Exception) {} }
    var np by remember { mutableStateOf<Np?>(null) }
    LaunchedEffect(Unit) { while (true) { np = try { NowPlaying.read(ctx) } catch (e: Exception) { null }; delay(500) } }
    val now = LocalDateTime.now()
    val done = DB.routines.sumOf { r -> r.steps.count { DB.marks.contains(stepKey(today(), it.id)) } }
    val total = DB.routines.sumOf { it.steps.size }
    Page {
        item {
            Column(Modifier.padding(top = 6.dp)) {
                Label(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")))
                Text(when (now.hour) { in 4..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" } + ",\n" + cfg("addr", "sir"),
                    fontSize = 40.sp, fontWeight = FontWeight.Light, lineHeight = 46.sp)
                Spacer(Modifier.height(8.dp))
                Text("$done of $total routine steps done  ·  ${DB.tasks.count { !it.done }} tasks open" + (if (cfg("stepsDate") == today()) "  ·  ${cfg("steps")} steps" else ""), fontSize = 13.sp, color = Muted)
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Read aloud", Icons.Filled.VolumeUp, filled = true) { brief?.let { b -> speaker.speak(Briefing.spoken(b)) { CatchUp.markAllRead(b.inbox.take(4)); reload++ } } }
                Pill("Stop") { speaker.stop() }
                Pill("Talk", Icons.Filled.Mic) { ctx.startActivity(Intent(ctx, AssistActivity::class.java)) }
                Pill("Focus", Icons.Filled.Timer) { onFocus() }
                Pill("Refresh") { brief = null; reload++ }
            }
        }
        item { WeatherCard(reload) }
        val n = np
        if (n != null) item { NowPlayingCard(n) }
        item { Sec("Briefing") { val b = brief; if (b == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color.White, trackColor = Color(0x33FFFFFF)) else BriefView(b) { reload++ } } }
        item { MailCard(speaker) }
        item {
            Sec("Playlists") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Morning", Icons.Filled.PlayArrow) { Music.play(ctx, "morning") }; Pill("Commute", Icons.Filled.PlayArrow) { Music.play(ctx, "commute") } }
                if (n == null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ Music.key(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS) }) { Icon(Icons.Filled.SkipPrevious, null) }
                    IconButton({ Music.key(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }) { Icon(Icons.Filled.PlayArrow, null) }
                    IconButton({ Music.key(ctx, KeyEvent.KEYCODE_MEDIA_NEXT) }) { Icon(Icons.Filled.SkipNext, null) }
                    Text("Enable notification access to see what's playing", fontSize = 11.sp, color = Muted)
                }
            }
        }
        item {
            Sec("Routines") {
                DB.routines.forEach { r ->
                    val d = r.steps.count { DB.marks.contains(stepKey(today(), it.id)) }
                    Row { Text(r.name, Modifier.weight(1f)); Text("$d/${r.steps.size}", color = Muted) }
                    Bar(if (r.steps.isEmpty()) 0f else d / r.steps.size.toFloat())
                }
            }
        }
        val meds = DB.rems.filter { it.kind == "med" }
        if (meds.isNotEmpty()) item {
            Sec("Medicines") {
                meds.forEach { r ->
                    val k = medKey(today(), r.id)
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(DB.marks.contains(k), { DB.toggle(k) }); Text(r.title, Modifier.weight(1f)); Text(fmtHM(r.hour, r.minute), color = Muted, fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
fun WeatherCard(reload: Int) {
    val ctx = LocalContext.current
    var w by remember { mutableStateOf(Weather.cached()) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, tick) {
        val r = withContext(Dispatchers.IO) { val (la, lo) = Loc.get(ctx); Weather.fetch(la, lo) }
        if (r != null) { w = r; err = null } else err = Weather.err ?: "offline"
    }
    Sec("Weather") {
        val x = w
        if (x == null) Text(if (err != null) "Weather unavailable ($err). Tap to retry." else "Loading weather...", Modifier.clickable { tick++ }, color = Muted)
        else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${x.temp.ri()}°", fontSize = 64.sp, fontWeight = FontWeight.Thin)
                Column(Modifier.padding(start = 14.dp, bottom = 14.dp)) {
                    Text(Weather.desc(x.code).replaceFirstChar { it.uppercase() }, fontSize = 17.sp)
                    Text("High ${x.hi.ri()}°   Low ${x.lo.ri()}°   ·   Rain ${x.rain}%   UV ${x.uv.ri()}", fontSize = 12.sp, color = Muted)
                }
            }
            Weather.nudges(x).forEach { Item(null, it) }
            if (err != null) Text("Showing last update. Tap to retry.", Modifier.clickable { tick++ }, fontSize = 11.sp, color = Muted)
        }
    }
}

fun fmtMs(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

@Composable
fun WavyBar(frac: Float, playing: Boolean, onSeek: (Float) -> Unit) {
    val cols = sky(LocalTime.now().hour).map { lerp(it, Color.White, 0.5f) }
    val tr = rememberInfiniteTransition(label = "wave")
    val ph by tr.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "phase")
    val amp by animateFloatAsState(if (playing) 1f else 0f, label = "amp")
    Canvas(Modifier.fillMaxWidth().height(28.dp).pointerInput(Unit) { detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } }) {
        val w = size.width; val my = size.height / 2; val x0 = w * frac.coerceIn(0f, 1f)
        val a = 5.dp.toPx() * amp; val k = (2 * PI / 28.dp.toPx()).toFloat()
        val path = Path(); path.moveTo(0f, my)
        var x = 0f
        while (x <= x0) { path.lineTo(x, my + a * sin(k * x + ph)); x += 3f }
        drawPath(path, Brush.horizontalGradient(cols, 0f, max(x0, 1f)), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
        drawLine(Color(0x40FFFFFF), Offset(x0, my), Offset(w, my), 4.dp.toPx(), StrokeCap.Round)
        drawCircle(Color.White, 6.dp.toPx(), Offset(x0, my))
    }
}

@Composable
fun NowPlayingCard(n: Np) {
    Sec("Now playing") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val img = remember(n.art) { n.art?.asImageBitmap() }
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x33FFFFFF))) { if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(n.title, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(n.artist, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        WavyBar(if (n.dur > 0) n.pos.toFloat() / n.dur else 0f, n.playing) { f -> if (n.dur > 0) n.ctrl.transportControls.seekTo((f * n.dur).toLong()) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(fmtMs(n.pos), fontSize = 11.sp, color = Muted); Text(fmtMs(n.dur), fontSize = 11.sp, color = Muted) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            IconButton({ n.ctrl.transportControls.skipToPrevious() }) { Icon(Icons.Filled.SkipPrevious, null) }
            Spacer(Modifier.width(12.dp))
            Pill(if (n.playing) "Pause" else "Play", if (n.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, filled = true) { if (n.playing) n.ctrl.transportControls.pause() else n.ctrl.transportControls.play() }
            Spacer(Modifier.width(12.dp))
            IconButton({ n.ctrl.transportControls.skipToNext() }) { Icon(Icons.Filled.SkipNext, null) }
        }
    }
}

// ---------- Focus ----------
@Composable
fun FocusScreen(onExit: () -> Unit) {
    val ctx = LocalContext.current
    DisposableEffect(Unit) {
        val w = (ctx as? Activity)?.window
        if (w != null) {
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowInsetsControllerCompat(w, w.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
        }
        onDispose { if (w != null) { w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); WindowInsetsControllerCompat(w, w.decorView).show(WindowInsetsCompat.Type.systemBars()) } }
    }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = LocalDateTime.now() } }
    var mins by remember { mutableIntStateOf(25) }
    var left by remember { mutableIntStateOf(25 * 60) }
    var run by remember { mutableStateOf(false) }
    LaunchedEffect(run) {
        while (run && left > 0) { delay(1000); left-- }
        if (run && left <= 0) {
            run = false
            try { ctx.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 400), -1)) } catch (e: Exception) {}
        }
    }
    val dim = Color(0x99FFFFFF)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 28.dp).offset(x = (now.minute % 4 * 3).dp, y = (now.minute % 3 * 3).dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1.2f)) {
                Text("%02d:%02d".format(now.hour, now.minute), fontSize = 110.sp, fontWeight = FontWeight.Thin, color = Color(0xDDFFFFFF))
                Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")).uppercase(), fontSize = 13.sp, letterSpacing = 2.sp, color = dim)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("%02d:%02d".format(left / 60, left % 60), fontSize = 46.sp, fontWeight = FontWeight.Light, color = Color(0xDDFFFFFF))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(if (run) "Pause" else "Start", filled = true) { run = !run }
                    Pill("Reset") { run = false; left = mins * 60 }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(15, 25, 45).forEach { m -> MiniChip("$m min") { run = false; mins = m; left = m * 60 } } }
                Label("Remaining")
                val t = DB.tasks.filter { !it.done }.sortedBy { it.due ?: Long.MAX_VALUE }.take(5)
                if (t.isEmpty()) Text("All clear", color = dim)
                t.forEach { Row(Modifier.clickable { DB.toggleTask(it.id) }) { Item(null, it.title, sub = it.due?.let { d -> fmtDT(d) }) } }
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(24.dp)) { Pill("End focus", Icons.Filled.Close) { onExit() } }
    }
}

// ---------- Routines ----------
@Composable
fun RoutinesScreen(header: @Composable () -> Unit) {
    var dlg by remember { mutableStateOf(false) }
    Page {
        item { header() }
        item { Pill("New routine", Icons.Filled.Add) { dlg = true } }
        items(DB.routines.toList(), key = { it.id }) { RoutineCard(it) }
    }
    if (dlg) TextDialog("New routine", "e.g. Study session", { DB.routines.add(Routine(uid(), it, "", emptyList())); DB.save() }, { dlg = false })
}

@Composable
fun RoutineCard(r: Routine) {
    var edit by remember { mutableStateOf(false) }
    var add by remember { mutableStateOf(false) }
    Sec("") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.name, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Light)
            val s = streak(r); if (s > 0) Text("$s day streak", fontSize = 12.sp, color = Accent, modifier = Modifier.padding(end = 6.dp))
            IconButton({ edit = !edit }) { Icon(Icons.Filled.Edit, null) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            (6 downTo 0).forEach { n -> Box(Modifier.size(9.dp).clip(CircleShape).background(if (fullOn(r, LocalDate.now().minusDays(n.toLong()))) Color.White else Color(0x33FFFFFF))) }
        }
        r.steps.forEach { st ->
            val k = stepKey(today(), st.id)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(DB.marks.contains(k), { DB.toggle(k) }); Text(st.text, Modifier.weight(1f))
                if (edit) IconButton({ DB.updRoutine(r.id) { x -> x.copy(steps = x.steps.filter { it.id != st.id }) } }) { Icon(Icons.Filled.Delete, null) }
            }
        }
        if (edit) Row { TextButton({ add = true }) { Text("Add step") }; TextButton({ DB.routines.removeAll { it.id == r.id }; DB.save() }) { Text("Delete routine") } }
    }
    if (add) TextDialog("New step", "e.g. Stretch for 10 minutes", { t -> DB.updRoutine(r.id) { x -> x.copy(steps = x.steps + Step(uid(), t)) } }, { add = false })
}

// ---------- Tasks ----------
@Composable
fun TasksScreen(header: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    val vr = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!t.isNullOrBlank()) scope.launch { val k = Capture.make(ctx, t, "voice"); Toast.makeText(ctx, "Added: ${k.title}", Toast.LENGTH_SHORT).show() }
    }
    val sorted = DB.tasks.sortedWith(compareBy<TaskItem>({ it.done }, { it.due ?: Long.MAX_VALUE }))
    Page {
        item { header() }
        item {
            Glass(pad = 10.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("call mom tomorrow 6pm") }, singleLine = true, shape = RoundedCornerShape(20.dp))
                    IconButton({
                        try { vr.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a task or reminder")) }
                        catch (e: Exception) { Toast.makeText(ctx, "No speech recogniser found", Toast.LENGTH_SHORT).show() }
                    }) { Icon(Icons.Filled.Mic, null) }
                    IconButton({ val t = text; text = ""; if (t.isNotBlank()) scope.launch { Capture.make(ctx, t) } }) { Icon(Icons.Filled.Add, null) }
                }
                Text("Share a screenshot or text to Ritual, or enable the screenshot popup in Me.", fontSize = 12.sp, color = Muted)
            }
        }
        items(sorted, key = { it.id }) { t ->
            Glass(radius = 22.dp, pad = 10.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(t.done, { DB.toggleTask(t.id) })
                    Column(Modifier.weight(1f)) {
                        Text(t.title, color = if (t.done) Muted else Color.White)
                        t.due?.let {
                            Text(fmtDT(it), fontSize = 12.sp, color = Accent)
                            MiniChip("Add to calendar") { scope.launch { val ok = withContext(Dispatchers.IO) { Cal.add(ctx, t) }; Toast.makeText(ctx, if (ok) "Added to calendar" else "Grant calendar access in Me", Toast.LENGTH_SHORT).show() } }
                        }
                        if (t.notes.isNotBlank()) Text(t.notes.take(140), fontSize = 11.sp, color = Muted, maxLines = 2)
                    }
                    IconButton({ DB.tasks.removeAll { it.id == t.id }; DB.save() }) { Icon(Icons.Filled.Delete, null) }
                }
            }
        }
    }
}

// ---------- Automate ----------
val ACTS = listOf("NONE" to "None", "SILENT" to "Silent", "VIBRATE" to "Vibrate", "NORMAL" to "Ring", "WIFI_ON" to "Wi-Fi on", "WIFI_OFF" to "Wi-Fi off", "BT_ON" to "Bluetooth on", "BT_OFF" to "Bluetooth off")

@Composable
fun AutomateScreen() {
    val ctx = LocalContext.current
    var remDlg by remember { mutableStateOf(false) }
    var placeDlg by remember { mutableStateOf(false) }
    var billDlg by remember { mutableStateOf(false) }
    var bdayDlg by remember { mutableStateOf(false) }
    Page {
        item { Title("Automate", "Alarms, bills, places") }
        item {
            Sec("Alarms") {
                DB.alarms.toList().forEach { AlarmRow(it) }
                Pill("Add alarm", Icons.Filled.Add) { pickTime(ctx, 6, 30) { h, m -> DB.alarms.add(AlarmItem(uid(), h, m)); DB.save(); Sched.scheduleAll(ctx) } }
            }
        }
        item { RulesSection() }
        item { TimetableSection() }
        item {
            Sec("Bills and payments") {
                DB.bills.toList().forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val k = Bills.key(b)
                        Checkbox(DB.marks.contains(k), { DB.toggle(k) })
                        Box(Modifier.weight(1f)) { Item(null, b.name, "Due on day ${b.day} · remind ${b.lead} days before" + if (b.amount.isNotBlank()) " · Rs ${b.amount}" else "", if (Bills.paid(b)) "Paid" else Bills.rel(Bills.days(b))) }
                        IconButton({ DB.bills.removeAll { it.id == b.id }; DB.save() }) { Icon(Icons.Filled.Delete, null) }
                    }
                }
                Pill("Add bill", Icons.Filled.Receipt) { billDlg = true }
            }
        }
        item {
            Sec("Birthdays") {
                DB.birthdays.toList().sortedBy { it.month * 40 + it.day }.forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Item(null, b.name, "${b.day} ${java.time.Month.of(b.month).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)}") }
                        if (b.phone.isNotBlank()) MiniChip("Wish") { try { ctx.startActivity(Bday.wish(b)) } catch (e: Exception) { Toast.makeText(ctx, "WhatsApp not available", Toast.LENGTH_SHORT).show() } }
                        IconButton({ DB.birthdays.removeAll { it.id == b.id }; DB.save() }) { Icon(Icons.Filled.Delete, null) }
                    }
                }
                Pill("Add birthday", Icons.Filled.Cake) { bdayDlg = true }
                Text("On the day you get a notification; one tap opens WhatsApp with the message ready to send.", fontSize = 11.sp, color = Muted)
            }
        }
        item {
            Sec("Medicines and reminders") {
                DB.rems.toList().forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Item(null, r.title, if (r.kind == "med") "Medicine" else "Reminder") }
                        TextButton({ pickTime(ctx, r.hour, r.minute) { h, m -> val i = DB.rems.indexOfFirst { it.id == r.id }; if (i >= 0) { DB.rems[i] = r.copy(hour = h, minute = m); DB.save(); Sched.scheduleAll(ctx) } } }) { Text(fmtHM(r.hour, r.minute)) }
                        IconButton({ DB.rems.removeAll { it.id == r.id }; DB.save() }) { Icon(Icons.Filled.Delete, null) }
                    }
                }
                Pill("Add daily reminder", Icons.Filled.Add) { remDlg = true }
            }
        }
        item {
            Sec("Places") {
                DB.places.toList().forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Item(null, p.name, "Arrive: ${(ACTS.firstOrNull { it.first == p.enterAction }?.second ?: "Wi-Fi panel")}  ·  Leave: ${(ACTS.firstOrNull { it.first == p.exitAction }?.second ?: "Wi-Fi panel")}  ·  ${p.radius.toInt()} m") }
                        IconButton({ DB.places.removeAll { it.id == p.id }; DB.save(); Geo.register(ctx) }) { Icon(Icons.Filled.Delete, null) }
                    }
                }
                Pill("Add place", Icons.Filled.MyLocation) { placeDlg = true }
                Text("Needs location set to Allow all the time. Wi-Fi and Bluetooth switching uses the Ritual accessibility service (enable it in Me, Permissions).", fontSize = 11.sp, color = Muted)
            }
        }
    }
    if (remDlg) RemDialog { remDlg = false }
    if (placeDlg) PlaceDialog { placeDlg = false }
    if (billDlg) BillDialog { billDlg = false }
    if (bdayDlg) BdayDialog { bdayDlg = false }
}

@Composable
fun AlarmRow(a: AlarmItem) {
    val ctx = LocalContext.current
    fun up(n: AlarmItem) { val i = DB.alarms.indexOfFirst { it.id == a.id }; if (i >= 0) { DB.alarms[i] = n; DB.save(); Sched.scheduleAll(ctx) } }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ pickTime(ctx, a.hour, a.minute) { h, m -> up(a.copy(hour = h, minute = m)) } }) { Text("%02d:%02d".format(a.hour, a.minute), fontSize = 34.sp, fontWeight = FontWeight.Light) }
            Spacer(Modifier.weight(1f))
            Switch(a.enabled, { up(a.copy(enabled = it)) })
            IconButton({ DB.alarms.removeAll { it.id == a.id }; DB.save() }) { Icon(Icons.Filled.Delete, null) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, l -> FilterChip(selected = a.days and (1 shl i) != 0, onClick = { up(a.copy(days = a.days xor (1 shl i))) }, label = { Text(l) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(a.puzzle, { up(a.copy(puzzle = it)) }); Text("Solve a maths problem to dismiss", fontSize = 13.sp) }
    }
}

@Composable
fun RemDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("med") }
    var h by remember { mutableIntStateOf(9) }
    var m by remember { mutableIntStateOf(0) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Daily reminder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, placeholder = { Text("Vitamin D / Call mom") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = kind == "med", onClick = { kind = "med" }, label = { Text("Medicine") })
                    FilterChip(selected = kind == "nudge", onClick = { kind = "nudge" }, label = { Text("Reminder") })
                }
                OutlinedButton({ pickTime(ctx, h, m) { a, b -> h = a; m = b } }) { Text("Time: " + fmtHM(h, m)) }
            }
        },
        confirmButton = { TextButton({ if (title.isNotBlank()) { DB.rems.add(Rem(uid(), title.trim(), h, m, kind)); DB.save(); Sched.scheduleAll(ctx) }; onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BillDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var amt by remember { mutableStateOf("") }
    var day by remember { mutableStateOf("1") }
    var lead by remember { mutableStateOf("2") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Monthly bill") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Rent", "Electricity", "Mobile recharge", "Credit card", "Water", "Internet").forEach { FilterChip(selected = name == it, onClick = { name = it }, label = { Text(it) }) } }
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(amt, { amt = it.filter(Char::isDigit) }, label = { Text("Amount (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(day, { day = it.filter(Char::isDigit).take(2) }, label = { Text("Due day of month (1-31)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(lead, { lead = it.filter(Char::isDigit).take(2) }, label = { Text("Remind how many days before") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        },
        confirmButton = {
            TextButton({
                val d = day.toIntOrNull() ?: 0
                if (name.isNotBlank() && d in 1..31) { DB.bills.add(Bill(uid(), name.trim(), amt, d, lead.toIntOrNull() ?: 2)); DB.save(); Sched.scheduleAll(ctx); onDismiss() }
                else Toast.makeText(ctx, "Enter a name and a valid day", Toast.LENGTH_SHORT).show()
            }) { Text("Save") }
        }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
fun BdayDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var mo by remember { mutableIntStateOf(0) }
    var dy by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Birthday") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("WhatsApp number with country code") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedButton({ val n = LocalDate.now(); DatePickerDialog(ctx, { _, _, m, d -> mo = m + 1; dy = d }, n.year, n.monthValue - 1, n.dayOfMonth).show() }) { Text(if (mo == 0) "Pick date" else "$dy/$mo") }
                OutlinedTextField(msg, { msg = it }, label = { Text("Custom message (optional, {name} works)") })
            }
        },
        confirmButton = {
            TextButton({
                if (name.isNotBlank() && mo > 0) { DB.birthdays.add(Birthday(uid(), name.trim(), phone.trim(), mo, dy, msg.trim())); DB.save(); onDismiss() }
                else Toast.makeText(ctx, "Add a name and date", Toast.LENGTH_SHORT).show()
            }) { Text("Save") }
        }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@SuppressLint("MissingPermission")
fun curLoc(c: Context, cb: (Double, Double) -> Unit) {
    if (!has(c, Manifest.permission.ACCESS_FINE_LOCATION)) { Toast.makeText(c, "Grant location in Me, Permissions first", Toast.LENGTH_LONG).show(); return }
    LocationServices.getFusedLocationProviderClient(c).getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).addOnSuccessListener { l ->
        if (l != null) cb(l.latitude, l.longitude) else Toast.makeText(c, "Couldn't get location", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaceDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var lat by remember { mutableStateOf<Double?>(null) }
    var lon by remember { mutableStateOf(0.0) }
    var radius by remember { mutableStateOf("150") }
    var ea by remember { mutableStateOf("NONE") }
    var xa by remember { mutableStateOf("NONE") }
    var em by remember { mutableStateOf("") }
    var xm by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("New place") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name (College, Home)") }, singleLine = true)
                OutlinedButton({ curLoc(ctx) { a, b -> lat = a; lon = b } }) { Text(if (lat == null) "Use my current location" else "Location set") }
                OutlinedTextField(radius, { radius = it.filter(Char::isDigit) }, label = { Text("Radius (m)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("When I arrive"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ACTS.forEach { FilterChip(selected = ea == it.first, onClick = { ea = it.first }, label = { Text(it.second) }) } }
                OutlinedTextField(em, { em = it }, label = { Text("Message on arrival") })
                Text("When I leave"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ACTS.forEach { FilterChip(selected = xa == it.first, onClick = { xa = it.first }, label = { Text(it.second) }) } }
                OutlinedTextField(xm, { xm = it }, label = { Text("Message on leaving") })
            }
        },
        confirmButton = {
            TextButton({
                val la = lat
                if (name.isNotBlank() && la != null) { DB.places.add(PlaceItem(uid(), name.trim(), la, lon, (radius.toFloatOrNull() ?: 150f).coerceAtLeast(100f), ea, xa, em, xm)); DB.save(); Geo.register(ctx); onDismiss() }
                else Toast.makeText(ctx, "Add a name and set location", Toast.LENGTH_SHORT).show()
            }) { Text("Save") }
        }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

// ---------- Me ----------
@Composable
fun CfgField(label: String, key: String, hint: String = "") {
    OutlinedTextField(DB.cfg[key] ?: "", { DB.cfg[key] = it; DB.saveCfg() }, Modifier.fillMaxWidth(), label = { Text(label) }, placeholder = { Text(hint) }, singleLine = true, shape = RoundedCornerShape(16.dp))
}

@Composable
fun TimeCfg(label: String, base: String) {
    val ctx = LocalContext.current
    val cur = Sched.timeOf(base)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton({
            val p = cur.split(":")
            pickTime(ctx, p.getOrNull(0)?.toIntOrNull() ?: 8, p.getOrNull(1)?.toIntOrNull() ?: 0) { h, m -> DB.cfg[base + "Time"] = "%02d:%02d".format(h, m); DB.saveCfg(); Sched.scheduleAll(ctx) }
        }) { Text(cur.ifEmpty { "Off" }) }
        if (cur.isNotEmpty()) IconButton({ DB.cfg[base + "Time"] = ""; DB.saveCfg() }) { Icon(Icons.Filled.Close, null) }
    }
}

@Composable
fun MeScreen() {
    val ctx = LocalContext.current
    val sp = remember { Speaker(ctx) }
    DisposableEffect(Unit) { onDispose { sp.shutdown() } }
    var vn by remember { mutableStateOf(cfg("voice", "Auto (male British)")) }
    var shot by remember { mutableStateOf(cfg("shotWatch") == "true") }
    val weekAgo = System.currentTimeMillis() - 7 * 86400_000L
    Page {
        item { Title("Me", "Settings and insights") }
        item {
            Sec("This week") {
                Item(null, "Tasks completed", trail = "${DB.tasks.count { it.done && it.doneAt > weekAgo }}")
                DB.routines.forEach { r -> Item(null, r.name, "Streak ${streak(r)} days", "${(0..6).count { fullOn(r, LocalDate.now().minusDays(it.toLong())) }}/7 days") }
            }
        }
        item {
            Sec("Assistant voice") {
                Text(vn, fontSize = 13.sp, color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Next voice", Icons.Filled.VolumeUp) {
                        val vs = sp.voices()
                        if (vs.isEmpty()) Toast.makeText(ctx, "No offline English voices. Install voice data in Google Speech Services.", Toast.LENGTH_LONG).show()
                        else { val v = vs[(vs.indexOfFirst { it.name == vn } + 1) % vs.size]; vn = v.name; DB.cfg["voice"] = v.name; DB.saveCfg(); sp.setVoice(v.name); sp.speak(listOf("Good morning, ${cfg("addr", "sir")}. All systems are ready.")) }
                    }
                    Pill("Auto") { DB.cfg["voice"] = ""; DB.saveCfg(); vn = "Auto (male British)"; sp.pick(); sp.speak(listOf("At your service, ${cfg("addr", "sir")}.")) }
                }
                Text("Tip: install the English (UK) voice data in Google Speech Services for the deep British male voices.", fontSize = 11.sp, color = Muted)
            }
        }
        item {
            Sec("AI and screenshots") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Screenshot popup"); Text("After a screenshot, a Ritual button appears. Tap it and Gemini turns the screenshot into a task.", fontSize = 12.sp, color = Muted) }
                    Switch(shot, { shot = it; DB.cfg["shotWatch"] = it.toString(); DB.saveCfg(); Shot.sync(ctx) })
                }
                Text("Groq (free, console.groq.com) gives fast, smart chat and voice. Gemini (free, aistudio.google.com) reads screenshots and is the backup. Add either or both.", fontSize = 11.sp, color = Muted)
                CfgField("Groq API key", "groqKey", "gsk_...")
                CfgField("Groq model", "groqModel", "openai/gpt-oss-120b")
                CfgField("Gemini API key", "geminiKey")
                CfgField("Gemini model", "geminiModel", "gemini-3.1-flash-lite")
            }
        }
        item {
            Sec("Preferences") {
                CfgField("How should I address you?", "addr", "sir")
                CfgField("Morning playlist link", "morningUri", "https://music.youtube.com/playlist?list=")
                CfgField("Morning music app package", "morningPkg", "com.metrolist.music")
                CfgField("Commute playlist or podcast link", "commuteUri", "https://")
                CfgField("Commute app package", "commutePkg", "com.metrolist.music")
                TimeCfg("Daily weather nudge", "nudge"); TimeCfg("Commute prompt", "commute"); TimeCfg("Evening wind-down", "wind")
                TimeCfg("Birthday check", "bday"); TimeCfg("Bill check", "bill")
                CfgField("Birthday wish template", "wishTpl", "Happy birthday {name}! Wishing you a wonderful year ahead.")
                CfgField("Quick reply: Busy", "qr1", "Busy right now, will get back to you shortly.")
                CfgField("Quick reply: Call later", "qr2", "Can't talk now, will call you later.")
                CfgField("Quick reply: Thanks", "qr3", "Got it, thanks!")
                CfgField("Always important apps (comma separated)", "impApps", "bank, classroom")
                CfgField("Always muted apps (comma separated)", "muteApps", "linkedin")
                CfgField("Fallback latitude", "lat", "28.6139"); CfgField("Fallback longitude", "lon", "77.2090")
            }
        }
        item { AssistSection() }
        item { EmailSettings() }
        item { CalendarSection() }
        item { VaultSection() }
        item { AutomationSettings() }
        item { ToolsSection() }
        item { PermSection() }
    }
}

@Composable
fun PermSection() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val lo = LocalLifecycleOwner.current
    DisposableEffect(lo) {
        val ob = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        lo.lifecycle.addObserver(ob); onDispose { lo.lifecycle.removeObserver(ob) }
    }
    val req = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++; Geo.register(ctx); Shot.sync(ctx) }
    val bg = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++; Geo.register(ctx) }
    val nm = ctx.getSystemService(NotificationManager::class.java)
    val pkg = ctx.packageName
    fun open(a: String, withPkg: Boolean = false) = try { ctx.startActivity(Intent(a).apply { if (withPkg) data = Uri.parse("package:$pkg") }) } catch (e: Exception) {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
    }
    @Suppress("UNUSED_EXPRESSION") tick
    Sec("Permissions") {
        @Composable fun row(label: String, ok: Boolean, fix: () -> Unit) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (ok) Color(0xFF7BE0A4) else Color(0x66FFFFFF)))
                Spacer(Modifier.width(10.dp)); Text(label, Modifier.weight(1f), fontSize = 14.sp)
                if (!ok) TextButton(onClick = fix) { Text("Grant") }
            }
        }
        row("Notifications", Build.VERSION.SDK_INT < 33 || has(ctx, Manifest.permission.POST_NOTIFICATIONS)) { req.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) }
        row("Calendar", has(ctx, Manifest.permission.READ_CALENDAR)) { req.launch(arrayOf(Manifest.permission.READ_CALENDAR)) }
        row("Call log (missed calls)", has(ctx, Manifest.permission.READ_CALL_LOG)) { req.launch(arrayOf(Manifest.permission.READ_CALL_LOG)) }
        row("Location", has(ctx, Manifest.permission.ACCESS_FINE_LOCATION)) { req.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
        if (Build.VERSION.SDK_INT >= 29) row("Location: allow all the time", has(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)) { bg.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
        row("Photos (screenshot popup)", has(ctx, Shot.perm())) { req.launch(arrayOf(Shot.perm())) }
        row("Display over other apps (popup)", Settings.canDrawOverlays(ctx)) { open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) }
        row("Microphone (voice assistant)", has(ctx, Manifest.permission.RECORD_AUDIO)) { req.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
        row("Calendar write (add events)", has(ctx, Manifest.permission.WRITE_CALENDAR)) { req.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) }
        row("SMS (text missed callers)", has(ctx, Manifest.permission.SEND_SMS)) { req.launch(arrayOf(Manifest.permission.SEND_SMS)) }
        if (Build.VERSION.SDK_INT >= 31) row("Bluetooth (rules by device)", has(ctx, Manifest.permission.BLUETOOTH_CONNECT)) { req.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT)) }
        if (Build.VERSION.SDK_INT >= 29) row("Activity recognition (steps)", has(ctx, Manifest.permission.ACTIVITY_RECOGNITION)) { req.launch(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION)) }
        row("Auto-toggle Wi-Fi and Bluetooth (accessibility)", (Settings.Secure.getString(ctx.contentResolver, "enabled_accessibility_services") ?: "").contains(pkg)) { open(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        row("Notification access (Catch me up, replies)", NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(pkg)) { open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
        row("Do Not Disturb access (focus, silent)", nm.isNotificationPolicyAccessGranted) { open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }
        row("Battery unrestricted (alarms)", ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(pkg)) { open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true) }
        if (Build.VERSION.SDK_INT >= 34) row("Full-screen alarm screen", nm.canUseFullScreenIntent()) { open(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, true) }
        Text("If an option is greyed out: App info, three-dot menu, Allow restricted settings.", fontSize = 11.sp, color = Muted)
    }
}

// ---------- Wake ----------
@Composable
fun WakeScreen(alarmId: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val a = DB.alarms.find { it.id == alarmId }
    var phase by remember { mutableIntStateOf(0) }
    val speaker = remember { Speaker(ctx) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    val x = remember { (11..49).random() }
    val y = remember { (12..39).random() }
    var ans by remember { mutableStateOf("") }
    var brief by remember { mutableStateOf<Brief?>(null) }
    fun stopAlarm() { ctx.startService(Intent(ctx, AlarmService::class.java).setAction("STOP")) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(LocalDateTime.now().format(DateTimeFormatter.ofPattern("h:mm")), fontSize = 88.sp, fontWeight = FontWeight.Thin)
        Spacer(Modifier.height(12.dp))
        if (phase == 0) {
            Text("Wake up, ${cfg("addr", "sir")}", fontSize = 20.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(20.dp))
            if (a?.puzzle == true) {
                Glass(pad = 16.dp) {
                    Text("Solve to dismiss", fontSize = 12.sp, color = Muted); Text("$x + $y", fontSize = 28.sp, fontWeight = FontWeight.Light)
                    OutlinedTextField(ans, { ans = it.filter(Char::isDigit) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                Spacer(Modifier.height(16.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("I'm up", filled = true, enabled = a?.puzzle != true || ans == (x + y).toString()) { stopAlarm(); phase = 1 }
                Pill("Snooze 5 min") { stopAlarm(); Sched.snooze(ctx, alarmId); onClose() }
            }
        } else {
            LaunchedEffect(Unit) {
                val b = withContext(Dispatchers.IO) { Briefing.build(ctx) }; brief = b
                speaker.speak(Briefing.spoken(b)) { Music.play(ctx, "morning") }
            }
            val b = brief
            Glass { if (b == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color.White, trackColor = Color(0x33FFFFFF)) else BriefView(b) }
            Spacer(Modifier.height(16.dp))
            Pill("Start my day", filled = true) { speaker.stop(); ctx.startActivity(Intent(ctx, MainActivity::class.java)); onClose() }
        }
    }
}

@Composable
fun CrashScreen(log: String, onRetry: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title("Ritual hit an error", "Crash report")
        Text("Copy this and send it over so it can be fixed.", color = Muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Copy log", filled = true) {
                ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("ritual-crash", log))
                Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
            }
            Pill("Try again") { onRetry() }
        }
        Glass(pad = 12.dp) { Text(log, fontSize = 10.sp, lineHeight = 13.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
    }
}

// ---------- Plan (tasks, routines, lists, agenda) ----------
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanScreen() {
    var seg by remember { mutableIntStateOf(0) }
    val head: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Title("Plan", "Tasks, lists and agenda")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Tasks", "Routines", "Lists", "Agenda").forEachIndexed { i, l -> Pill(l, filled = seg == i) { seg = i } }
            }
        }
    }
    when (seg) { 0 -> TasksScreen(head); 1 -> RoutinesScreen(head); 2 -> ListsScreen(head); else -> AgendaScreen(head) }
}

// ---------- Ask (multi-chat assistant) ----------
data class Msg(val role: String, val text: String, val sources: List<Pair<String, String>> = emptyList())
data class Convo(val id: String, val title: String, val msgs: List<Msg>, val ts: Long)

object Chats {
    val list = mutableStateListOf<Convo>()
    var cur by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var status by mutableStateOf("Thinking...")
    private var loaded = false
    private var runId = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val current: Convo? get() = list.firstOrNull { it.id == cur }
    fun ensure(c: Context) { if (loaded) return; Store.init(c); list.addAll(Store.list<Convo>("chats")); cur = list.maxByOrNull { it.ts }?.id; loaded = true }
    private fun save() { Store.put("chats", list.toList().takeLast(40)) }
    private fun upd(id: String, f: (Convo) -> Convo) { val i = list.indexOfFirst { it.id == id }; if (i >= 0) { list[i] = f(list[i]); save() } }
    fun stop() { runId++; busy = false; status = "Thinking..." }
    fun newChat() { stop(); cur = null }
    fun clear() { stop(); current?.let { c -> upd(c.id) { it.copy(msgs = emptyList()) } } }
    fun delete(id: String) { if (cur == id) stop(); list.removeAll { it.id == id }; if (cur == id) cur = list.maxByOrNull { it.ts }?.id; save() }

    fun send(c: Context, q: String) {
        if (q.isBlank() || busy) return
        var id = cur
        if (id == null || list.none { it.id == id }) { id = uid(); list.add(Convo(id, q.trim().take(32), emptyList(), System.currentTimeMillis())); cur = id }
        val cid: String = id!!
        upd(cid) { it.copy(msgs = it.msgs + Msg("user", q.trim()), ts = System.currentTimeMillis()) }
        busy = true; val run = ++runId
        val hist = list.first { it.id == cid }.msgs.takeLast(14).filter { !it.text.startsWith("Couldn't reach") }
            .map { (if (it.role == "user") "user" else "model") to it.text }.dropWhile { it.first != "user" }
        scope.launch(Dispatchers.IO) {
            val r = try { Ai.chat(c, hist, chatContext()) { if (run == runId) status = it } } catch (e: Exception) { null }
            withContext(Dispatchers.Main) {
                if (run == runId) {
                    upd(cid) { it.copy(msgs = it.msgs + (if (r != null) Msg("model", r.first, r.second) else Msg("model", "Couldn't reach the AI. " + (Ai.lastError ?: "Try again."))), ts = System.currentTimeMillis()) }
                    busy = false; status = "Thinking..."
                }
            }
        }
    }
}

fun md(s: String) = s.replace("**", "").replace(Regex("(?m)^\\s*[*-] "), "• ").replace(Regex("(?m)^#+\\s*"), "")

@Composable
fun HistoryDialog(onClose: () -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text("Chats") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (Chats.list.isEmpty()) Text("No chats yet", color = Muted)
                Chats.list.sortedByDescending { it.ts }.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { Chats.cur = c.id; onClose() }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.title.ifBlank { "New chat" }, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(fmtDT(c.ts) + "  ·  ${c.msgs.size} messages", fontSize = 11.sp, color = Muted)
                        }
                        IconButton({ Chats.delete(c.id) }) { Icon(Icons.Filled.Delete, null) }
                    }
                }
            }
        },
        confirmButton = { TextButton({ Chats.newChat(); onClose() }) { Text("New chat") } }, dismissButton = { TextButton(onClose) { Text("Close") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val speaker = remember { Speaker(ctx) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    LaunchedEffect(Unit) { Chats.ensure(ctx) }
    var text by remember { mutableStateOf("") }
    var showHist by remember { mutableStateOf(false) }
    val ls = rememberLazyListState()
    val ime = WindowInsets.isImeVisible
    val msgs = Chats.current?.msgs ?: emptyList()
    val vr = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { Chats.send(ctx, it) }
    }
    LaunchedEffect(msgs.size, Chats.busy, Chats.cur) { if (msgs.isNotEmpty()) ls.animateScrollToItem((msgs.size - 1 + if (Chats.busy) 1 else 0).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Title("Ask", "Ritual, your assistant") }
            IconButton({ showHist = true }) { Icon(Icons.Filled.History, null) }
            IconButton({ Chats.newChat() }) { Icon(Icons.Filled.Add, null) }
            IconButton({ Chats.clear() }) { Icon(Icons.Filled.Delete, null) }
        }
        LazyColumn(Modifier.weight(1f), state = ls, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (msgs.isEmpty()) item {
                Glass {
                    val hello = when (LocalTime.now().hour) { in 4..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
                    Text("$hello. I'm Ritual, your assistant. I can search the web, set up tasks, bills, reminders, alarms and birthdays, plan your day and draft replies. What shall we do?", fontSize = 15.sp, lineHeight = 21.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("What can you do?", "Plan my day", "Latest tech news", "Remind me to drink water at 5 pm").forEach { MiniChip(it) { Chats.send(ctx, it) } }
                    }
                }
            }
            items(msgs.size) { i ->
                val m = msgs[i]; val user = m.role == "user"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
                    Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(22.dp)).background(if (user) Color.White else Color(0x33FFFFFF)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(md(m.text), color = if (user) Dark else Color.White, fontSize = 15.sp, lineHeight = 21.sp)
                        if (!user) {
                            if (m.sources.isNotEmpty()) {
                                Label("Sources")
                                m.sources.forEach { (t, u) ->
                                    Text(t.ifBlank { u }, Modifier.clickable { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }, fontSize = 12.sp, color = Accent)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MiniChip("Listen") { speaker.speak(listOf(md(m.text))) }
                                MiniChip("Save as task") { scope.launch { val k = Capture.make(ctx, md(m.text).take(200)); Toast.makeText(ctx, "Added: " + k.title, Toast.LENGTH_SHORT).show() } }
                            }
                        }
                    }
                }
            }
            if (Chats.busy) item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    Text(Chats.status, color = Muted, fontSize = 13.sp)
                    MiniChip("Stop") { Chats.stop() }
                }
            }
        }
        Glass(Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = if (ime) 8.dp else 116.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), radius = 30.dp, pad = 6.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("Ask Ritual") }, singleLine = true, shape = RoundedCornerShape(24.dp))
                IconButton({
                    try { vr.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)) }
                    catch (e: Exception) { Toast.makeText(ctx, "No speech recogniser found", Toast.LENGTH_SHORT).show() }
                }) { Icon(Icons.Filled.Mic, null) }
                IconButton({ val q = text; text = ""; Chats.send(ctx, q) }) { Icon(Icons.Filled.Send, null) }
            }
        }
    }
    if (showHist) HistoryDialog { showHist = false }
}

// ---------- Rules, timetable, automation settings, tools ----------
@Composable
fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f), fontSize = 14.sp); Switch(on, onChange) }
}

fun setCfg(k: String, v: String) { DB.cfg[k] = v; DB.saveCfg() }

@Composable
fun RulesSection() {
    val ctx = LocalContext.current
    var dlg by remember { mutableStateOf(false) }
    Sec("Rules") {
        DB.rules.toList().forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Item(null, (Rules.TRIGGERS.firstOrNull { it.first == r.trigger }?.second ?: r.trigger) + (if (r.arg.isNotBlank()) ": " + r.arg else ""),
                        "Then " + (Rules.ACTIONS.firstOrNull { it.first == r.action }?.second ?: r.action) + (if (r.from.isNotBlank() || r.to.isNotBlank()) "  ·  ${r.from.ifBlank { "any" }} to ${r.to.ifBlank { "any" }}" else ""))
                }
                Switch(r.enabled, { v -> val i = DB.rules.indexOfFirst { it.id == r.id }; if (i >= 0) { DB.rules[i] = r.copy(enabled = v); DB.save(); Rules.sync(ctx) } })
                IconButton({ DB.rules.removeAll { it.id == r.id }; DB.save(); Rules.sync(ctx) }) { Icon(Icons.Filled.Delete, null) }
            }
        }
        SwitchRow("Driving mode (reads messages, auto-replies)", cfg("driving") == "true") { setCfg("driving", it.toString()); Rules.sync(ctx) }
        Pill("Add rule", Icons.Filled.Add) { dlg = true }
        Text("Example: Bluetooth connects, car name, then play commute playlist and read briefing. Wi-Fi rules need location permission.", fontSize = 11.sp, color = Muted)
    }
    if (dlg) RuleDialog { dlg = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var trig by remember { mutableStateOf("BT_ON") }
    var arg by remember { mutableStateOf("") }
    var act by remember { mutableStateOf("PLAY_COMMUTE") }
    var param by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("New rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("When")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Rules.TRIGGERS.forEach { FilterChip(selected = trig == it.first, onClick = { trig = it.first }, label = { Text(it.second) }) } }
                if (!trig.startsWith("POWER")) OutlinedTextField(arg, { arg = it }, label = { Text(if (trig.startsWith("BT")) "Device name contains (blank = any)" else "Network name contains (blank = any)") }, singleLine = true)
                Text("Do")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Rules.ACTIONS.forEach { FilterChip(selected = act == it.first, onClick = { act = it.first }, label = { Text(it.second) }) } }
                if (act == "NOTIFY") OutlinedTextField(param, { param = it }, label = { Text("Message") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ pickTime(ctx, 20, 0) { h, m -> from = "%02d:%02d".format(h, m) } }) { Text(if (from.isBlank()) "After: any" else "After $from") }
                    OutlinedButton({ pickTime(ctx, 23, 0) { h, m -> to = "%02d:%02d".format(h, m) } }) { Text(if (to.isBlank()) "Before: any" else "Before $to") }
                }
            }
        },
        confirmButton = { TextButton({ DB.rules.add(Rule(uid(), trig, arg.trim(), act, param.trim(), from, to)); DB.save(); Rules.sync(ctx); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

val DAYN = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

@Composable
fun TimetableSection() {
    val ctx = LocalContext.current
    var dlg by remember { mutableStateOf(false) }
    Sec("Class timetable") {
        DB.classes.toList().sortedBy { it.day * 2000 + it.sh * 60 + it.sm }.forEach { k ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Item(null, k.name, "${DAYN[k.day - 1]}  %02d:%02d to %02d:%02d  ·  silent during class".format(k.sh, k.sm, k.eh, k.em)) }
                IconButton({ DB.classes.removeAll { it.id == k.id }; DB.save() }) { Icon(Icons.Filled.Delete, null) }
            }
        }
        Pill("Add class", Icons.Filled.Add) { dlg = true }
        Text("Phone goes silent when class starts and back to ring when it ends (needs Do Not Disturb access).", fontSize = 11.sp, color = Muted)
    }
    if (dlg) ClassDialog { dlg = false; Sched.scheduleAll(ctx) }
}

@Composable
fun ClassDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var days by remember { mutableStateOf(setOf<Int>()) }
    var s by remember { mutableStateOf(9 to 0) }
    var e by remember { mutableStateOf(10 to 0) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("New class") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Subject") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { DAYN.forEachIndexed { i, d -> FilterChip(selected = (i + 1) in days, onClick = { days = if ((i + 1) in days) days - (i + 1) else days + (i + 1) }, label = { Text(d.take(1)) }) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ pickTime(ctx, s.first, s.second) { h, m -> s = h to m } }) { Text("Start " + fmtHM(s.first, s.second)) }
                    OutlinedButton({ pickTime(ctx, e.first, e.second) { h, m -> e = h to m } }) { Text("End " + fmtHM(e.first, e.second)) }
                }
            }
        },
        confirmButton = {
            TextButton({
                if (name.isNotBlank() && days.isNotEmpty()) { days.forEach { DB.classes.add(ClassItem(uid(), it, s.first, s.second, e.first, e.second, name.trim())) }; DB.save(); onDismiss() }
                else Toast.makeText(ctx, "Add a subject and pick days", Toast.LENGTH_SHORT).show()
            }) { Text("Save") }
        }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
fun AutomationSettings() {
    val ctx = LocalContext.current
    Sec("Automation") {
        SwitchRow("Smart alarm from tomorrow's first event", cfg("smart") == "true") { setCfg("smart", it.toString()); Thread { SmartAlarm.update(ctx) }.start() }
        CfgField("Get-ready time (minutes)", "smartReady", "60"); TimeCfg("Default wake time", "smartDef")
        SwitchRow("Auto-capture tasks from bills, emails and SMS", cfg("autoCap") == "true") { setCfg("autoCap", it.toString()) }
        SwitchRow("Add timed tasks to Google Calendar", cfg("autoCal") == "true") { setCfg("autoCal", it.toString()) }
        SwitchRow("Text missed callers while in focus or class", cfg("autoSms") == "true") { setCfg("autoSms", it.toString()); Rules.sync(ctx) }
        CfgField("Missed call text", "missedMsg", "I'm busy right now and will call you back soon.")
        SwitchRow("Count steps and tick the workout step", cfg("stepOn") == "true") { setCfg("stepOn", it.toString()); Rules.sync(ctx) }
        CfgField("Step goal", "stepGoal", "3000")
        CfgField("Driving auto-reply", "driveMsg", "I'm driving right now, will reply when I stop.")
    }
}

@Composable
fun ToolsSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rec by remember { mutableStateOf("") }
    val exp = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) { ctx.contentResolver.openOutputStream(u)?.use { it.write(Backup.export().toByteArray()) }; Toast.makeText(ctx, "Backup saved", Toast.LENGTH_SHORT).show() }
    }
    val imp = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) { val ok = try { Backup.import(ctx, ctx.contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() } ?: "") } catch (e: Exception) { false }; Toast.makeText(ctx, if (ok) "Backup restored" else "Not a valid backup", Toast.LENGTH_SHORT).show() }
    }
    Sec("Recap and backup") {
        Pill("AI recap now", Icons.Filled.AutoAwesome) { scope.launch { rec = "Writing..."; rec = withContext(Dispatchers.IO) { Recap.text(ctx, false) } } }
        if (rec.isNotBlank()) Text(rec, fontSize = 14.sp)
        Text("A recap also arrives each evening, and a weekly one on Sundays.", fontSize = 11.sp, color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Export backup") { exp.launch("ritual-backup.json") }; Pill("Import backup") { imp.launch(arrayOf("application/json", "*/*")) } }
        Text("The backup includes settings and your Gemini key. Keep the file private.", fontSize = 11.sp, color = Muted)
    }
}

@Composable
fun SmartReplyDialog(m: InboxItem?, onClose: () -> Unit) {
    if (m == null) return
    val ctx = LocalContext.current
    var txt by remember(m) { mutableStateOf("Drafting...") }
    LaunchedEffect(m) { txt = withContext(Dispatchers.IO) { Ai.reply(m.sender, m.snippet, m.app) } ?: "" }
    AlertDialog(onDismissRequest = onClose, title = { Text("Reply to ${m.sender}") },
        text = { OutlinedTextField(txt, { txt = it }, placeholder = { Text(Ai.lastError ?: "Type a reply") }) },
        confirmButton = { TextButton({ val ok = m.replyKey?.let { Replier.send(ctx, it, txt) } == true; Toast.makeText(ctx, if (ok) "Sent" else "Couldn't send, open the chat", Toast.LENGTH_SHORT).show(); onClose() }) { Text("Send") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}
