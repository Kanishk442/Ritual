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
import android.graphics.Bitmap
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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------- Lists, Agenda, Mail, Vault, Calendar, Assistant settings ----------
@Composable
fun ListsScreen(header: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    val vr = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { Shop.add(it) }
    }
    Page {
        item { header() }
        item {
            Glass(pad = 10.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("milk, eggs and bread") }, singleLine = true, shape = RoundedCornerShape(20.dp))
                    IconButton({
                        try { vr.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, "Say what to add")) }
                        catch (e: Exception) { Toast.makeText(ctx, "No speech recogniser found", Toast.LENGTH_SHORT).show() }
                    }) { Icon(Icons.Filled.Mic, null) }
                    IconButton({ val t = text; text = ""; if (t.isNotBlank()) Shop.add(t) }) { Icon(Icons.Filled.Add, null) }
                }
                Text("Shopping list. You can also tell Ritual in Ask or by voice: \"add milk and eggs\".", fontSize = 12.sp, color = Muted)
            }
        }
        items(DB.shop.toList(), key = { it.id }) { s ->
            Glass(radius = 20.dp, pad = 8.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(s.done, { Shop.toggle(s.id) }); Text(s.text, Modifier.weight(1f), color = if (s.done) Muted else Color.White)
                    IconButton({ DB.shop.removeAll { it.id == s.id }; DB.save() }) { Icon(Icons.Filled.Delete, null) }
                }
            }
        }
        if (DB.shop.any { it.done }) item { Pill("Clear checked items") { DB.shop.removeAll { it.done }; DB.save() } }
    }
}

@Composable
fun AgendaScreen(header: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var dlg by remember { mutableStateOf(false) }
    var days by remember { mutableStateOf<List<Pair<LocalDate, List<Ev>>>>(emptyList()) }
    LaunchedEffect(tick) { days = withContext(Dispatchers.IO) { (0..6).map { LocalDate.now().plusDays(it.toLong()) to (try { Briefing.events(ctx, it) } catch (e: Exception) { emptyList<Ev>() }) } } }
    Page {
        item { header() }
        item { Pill("Add event", Icons.Filled.Add) { dlg = true } }
        if (!has(ctx, Manifest.permission.READ_CALENDAR)) item { Text("Grant calendar access in Me, Permissions.", color = Muted) }
        items(days.size) { i ->
            val (d, ev) = days[i]
            Sec(if (i == 0) "Today" else if (i == 1) "Tomorrow" else d.format(DateTimeFormatter.ofPattern("EEE d MMM"))) {
                if (ev.isEmpty()) Text("Free", color = Muted, fontSize = 13.sp) else ev.forEach { Item(if (it.allDay) "All day" else fmtT(it.begin), it.title) }
            }
        }
    }
    if (dlg) EventDialog { dlg = false; tick++ }
}

@Composable
fun EventDialog(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var h by remember { mutableIntStateOf(10) }
    var m by remember { mutableIntStateOf(0) }
    var dur by remember { mutableIntStateOf(60) }
    AlertDialog(onDismissRequest = onDone, title = { Text("New event") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedButton({ DatePickerDialog(ctx, { _, y, mo, d -> date = LocalDate.of(y, mo + 1, d) }, date.year, date.monthValue - 1, date.dayOfMonth).show() }) { Text(date.toString()) }
                OutlinedButton({ pickTime(ctx, h, m) { a, b -> h = a; m = b } }) { Text(fmtHM(h, m)) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(30, 60, 90).forEach { FilterChip(selected = dur == it, onClick = { dur = it }, label = { Text("$it min") }) } }
            }
        },
        confirmButton = {
            TextButton({
                val st = LocalDateTime.of(date, LocalTime.of(h, m)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                val ok = title.isNotBlank() && Cal.addEvent(ctx, title.trim(), st, st + dur * 60_000L)
                Toast.makeText(ctx, if (ok) "Added to your Google Calendar" else "Couldn't add. Grant calendar access in Me", Toast.LENGTH_SHORT).show(); onDone()
            }) { Text("Save") }
        }, dismissButton = { TextButton(onDone) { Text("Cancel") } })
}

@Composable
fun MailCard(speaker: Speaker) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var txt by remember { mutableStateOf(cfg("mailDigest")) }
    var busy by remember { mutableStateOf(false) }
    Sec("Email digest") {
        if (cfg("mailUser").isBlank()) Text("Add your Gmail and an app password in Me to get a short digest of important unread mail.", fontSize = 13.sp, color = Muted)
        else {
            if (txt.isBlank()) Text("Tap Summarise for your important unread emails.", fontSize = 13.sp, color = Muted) else Text(txt, fontSize = 14.sp, lineHeight = 20.sp)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color.White, trackColor = Color(0x33FFFFFF))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Summarise", Icons.Filled.AutoAwesome, filled = true) {
                    scope.launch {
                        busy = true
                        txt = withContext(Dispatchers.IO) { try { Mail.digest(ctx) ?: "" } catch (e: Exception) { "Couldn't read mail: " + (e.message ?: "check address, app password and IMAP").take(90) } }
                        setCfg("mailDigest", txt); busy = false
                    }
                }
                if (txt.isNotBlank()) Pill("Listen") { speaker.speak(listOf(txt)) }
            }
        }
    }
}

@Composable
fun EmailSettings() {
    val ctx = LocalContext.current
    var pw by remember { mutableStateOf("") }
    Sec("Email digest (Gmail)") {
        Text("1) Turn on 2-Step Verification. 2) In Gmail settings, Forwarding and POP/IMAP, enable IMAP. 3) Google Account, Security, App passwords: create one and paste it below. Only subjects and short previews of unread mail are sent to your AI provider to be summarised. Nothing is stored on a server.", fontSize = 12.sp, color = Muted)
        CfgField("Gmail address", "mailUser", "you@gmail.com")
        OutlinedTextField(pw, { pw = it }, Modifier.fillMaxWidth(), label = { Text(if (cfg("mailPw").isBlank()) "App password" else "App password (saved, type to replace)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(16.dp))
        Pill("Save password") { if (pw.isNotBlank()) { setCfg("mailPw", Vault.encStr(pw.replace(" ", ""))); pw = ""; Toast.makeText(ctx, "Saved (encrypted)", Toast.LENGTH_SHORT).show() } }
    }
}

@Composable
fun CalendarSection() {
    val ctx = LocalContext.current
    var cals by remember { mutableStateOf<List<Triple<Long, String, String>>>(emptyList()) }
    LaunchedEffect(Unit) { cals = withContext(Dispatchers.IO) { Cal.calendars(ctx) } }
    Sec("Google Calendar") {
        Text("Ritual uses the Google account synced on this phone, so your Google Calendar events appear everywhere and new events are written back to it. Pick what to show and where new events go.", fontSize = 12.sp, color = Muted)
        if (cals.isEmpty()) Text("No calendars found. Grant calendar access below and make sure Google Calendar sync is on.", fontSize = 13.sp)
        val hidden = cfg("calHide").split(",").filter { it.isNotBlank() }
        cals.forEach { (id, name, acct) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(id.toString() !in hidden, { on -> setCfg("calHide", (if (on) hidden - id.toString() else hidden + id.toString()).joinToString(",")) })
                Column(Modifier.weight(1f)) { Text(name, fontSize = 14.sp, maxLines = 1); Text(acct, fontSize = 11.sp, color = Muted, maxLines = 1) }
                RadioButton(cfg("calId") == id.toString(), { setCfg("calId", id.toString()) })
            }
        }
        if (cals.isNotEmpty()) Text("Checkbox: show in briefing. Radio: new events go here.", fontSize = 11.sp, color = Muted)
    }
}

@Composable
fun AssistSection() {
    val ctx = LocalContext.current
    Sec("Voice assistant") {
        Text("Set Ritual as your digital assistant, then use your power-button gesture or corner swipe to talk to it from anywhere, hands-free, with spoken replies. Pick Ritual under Digital assistant app. If your phone lets you map a double-press of the power button to the assistant, choose that there.", fontSize = 12.sp, color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Set as assistant", Icons.Filled.Mic, filled = true) { try { ctx.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) } catch (e: Exception) { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
            Pill("Try it") { ctx.startActivity(Intent(ctx, AssistActivity::class.java)) }
        }
    }
}

@Composable
fun VaultSection() {
    Sec("Document vault") {
        Text("IDs, warranties and certificates, stored only on this phone. Files are encrypted with a key held in the hardware keystore, unlocked with your fingerprint or screen lock, hidden from screenshots, excluded from backups, and never uploaded or sent to any AI.", fontSize = 12.sp, color = Muted)
        Pill("Open vault", Icons.Filled.Lock, filled = true) { Pending.vault = true }
    }
}

@Composable
fun VaultScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val act = ctx as? FragmentActivity
    var ok by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var viewing by remember { mutableStateOf<VaultDoc?>(null) }
    var pickUri by remember { mutableStateOf<Uri?>(null) }
    fun unlock() { if (act != null) Vault.auth(act, { Vault.load(); ok = true }, { msg = it }) }
    LaunchedEffect(Unit) { unlock() }
    DisposableEffect(ok) {
        val w = act?.window
        if (ok) w?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { w?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(ok) { if (ok) { delay(180_000); ok = false; Vault.docs.clear() } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pickUri = it }
    if (!ok) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Title("Vault", "Locked")
            if (msg.isNotBlank()) Text(msg, color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Unlock", Icons.Filled.Lock, filled = true) { unlock() }; Pill("Close") { onClose() } }
        }
    } else {
        Page {
            item { Title("Vault", "Encrypted on this phone") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Add document", Icons.Filled.Add, filled = true) { pick.launch(arrayOf("image/*", "application/pdf")) }
                    Pill("Lock") { ok = false; Vault.docs.clear(); onClose() }
                }
            }
            if (Vault.docs.isEmpty()) item { Text("Nothing here yet. Add a photo or PDF of an ID, warranty or certificate.", color = Muted, fontSize = 14.sp) }
            items(Vault.docs.toList(), key = { it.id }) { d ->
                Glass(radius = 22.dp, pad = 14.dp) {
                    val left = d.expiry?.let { (it - System.currentTimeMillis()) / 86400_000L }
                    Item(null, d.name, d.type + (if (left == null) "" else if (left < 0) "  ·  Expired" else "  ·  Expires in $left days"), accent = left != null && left < 30)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { MiniChip("View") { viewing = d }; MiniChip("Delete") { Vault.delete(ctx, d) } }
                }
            }
        }
    }
    viewing?.let { DocViewDialog(it) { viewing = null } }
    pickUri?.let { u -> AddDocDialog(u) { pickUri = null } }
}

@Composable
fun DocViewDialog(d: VaultDoc, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var pages by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    LaunchedEffect(d) { pages = withContext(Dispatchers.IO) { try { Vault.render(ctx, d) } catch (e: Exception) { emptyList() } } }
    AlertDialog(onDismissRequest = onClose, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn), title = { Text(d.name) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { if (pages.isEmpty()) CircularProgressIndicator(color = Color.White); pages.forEach { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) } } },
        confirmButton = { TextButton(onClose) { Text("Close") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddDocDialog(uri: Uri, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("ID") }
    var expiry by remember { mutableStateOf<Long?>(null) }
    var guess by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(uri) { guess = withContext(Dispatchers.IO) { try { Vault.guessExpiry(ctx, uri) } catch (e: Exception) { null } } }
    AlertDialog(onDismissRequest = onDone, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn), title = { Text("Add to vault") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name (e.g. Passport)") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("ID", "Warranty", "Certificate", "Insurance", "Other").forEach { FilterChip(selected = type == it, onClick = { type = it }, label = { Text(it) }) } }
                OutlinedButton({ val n = LocalDate.now(); DatePickerDialog(ctx, { _, y, mo, d -> expiry = LocalDate.of(y, mo + 1, d).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }, n.year, n.monthValue - 1, n.dayOfMonth).show() }) {
                    Text(expiry?.let { fmtDT(it).substringBeforeLast(",") } ?: "Expiry date (optional)")
                }
                val g = guess
                if (g != null && expiry == null) MiniChip("Detected expiry: " + fmtDT(g).substringBeforeLast(",") + " (tap to use)") { expiry = g }
            }
        },
        confirmButton = {
            TextButton({
                if (name.isNotBlank()) scope.launch { val ok = withContext(Dispatchers.IO) { Vault.add(ctx, uri, name.trim(), type, expiry) }; Toast.makeText(ctx, if (ok) "Saved securely" else "Couldn't save (file too large?)", Toast.LENGTH_SHORT).show(); onDone() }
                else Toast.makeText(ctx, "Give it a name", Toast.LENGTH_SHORT).show()
            }) { Text("Save") }
        }, dismissButton = { TextButton(onDone) { Text("Cancel") } })
}
