package com.kanishk.ritual

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class RitualVIS : VoiceInteractionService()

class AssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistSession(this)
}

class AssistSession(c: Context) : VoiceInteractionSession(c) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        try { startAssistantActivity(Intent(context, AssistActivity::class.java)) } catch (e: Exception) {}
        hide()
    }
}

class StubRecognitionService : RecognitionService() {
    override fun onStartListening(i: Intent?, cb: Callback?) {}
    override fun onCancel(cb: Callback?) {}
    override fun onStopListening(cb: Callback?) {}
}

class AssistActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        enableEdgeToEdge(); DB.load(this)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        setContent { RitualTheme { AssistScreen { finish() } } }
    }
}

@Composable
fun Orb(phase: String, level: Float, modifier: Modifier, onTap: () -> Unit) {
    val pts = remember { (0 until 200).map { i -> val y = 1f - 2f * (i + 0.5f) / 200f; val r = sqrt(1f - y * y); val th = i * 2.39996f; floatArrayOf(cos(th) * r, y, sin(th) * r) } }
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { while (true) { withFrameNanos { t = it / 1_000_000_000f } } }
    val lv by animateFloatAsState(level, tween(120), label = "lv")
    Canvas(modifier.pointerInput(Unit) { detectTapGestures { onTap() } }) {
        val cx = size.width / 2; val cy = size.height / 2
        val col = when (phase) { "listening" -> Color(0xFF7FE9FF); "thinking" -> Color(0xFFFFD28A); "speaking" -> Color(0xFFBFF3FF); else -> Color(0xFF9FB4FF) }
        val spin = t * (if (phase == "thinking") 1.8f else 0.45f)
        val tilt = 0.45f + 0.12f * sin(t * 0.4f)
        val sc = min(size.width, size.height) * 0.30f * (1f + lv * 0.30f)
        val ct = cos(tilt); val st = sin(tilt); val cs = cos(spin); val ss = sin(spin)
        fun proj(x: Float, y: Float, z: Float, k: Float): Triple<Float, Float, Float> {
            val x1 = x * cs + z * ss; val z1 = -x * ss + z * cs
            val y2 = y * ct - z1 * st; val z2 = y * st + z1 * ct
            val p = 1f / (1f - z2 * 0.3f)
            return Triple(cx + x1 * sc * k * p, cy + y2 * sc * k * p, z2)
        }
        drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.30f + lv * 0.35f), Color.Transparent), center = Offset(cx, cy), radius = sc * 2.4f), radius = sc * 2.4f, center = Offset(cx, cy))
        val sw = 1.2.dp.toPx()
        for (k in -3..3) {
            val y = k / 4f; val rr = sqrt(1f - y * y); var prev: Triple<Float, Float, Float>? = null
            for (j in 0..48) {
                val a = j / 48f * 2f * PI.toFloat()
                val q = proj(cos(a) * rr, y, sin(a) * rr, 1f)
                prev?.let { drawLine(col.copy(alpha = 0.10f + 0.30f * (q.third + 1f) / 2f), Offset(it.first, it.second), Offset(q.first, q.second), sw) }
                prev = q
            }
        }
        for (m in 0 until 4) {
            val ph = m * PI.toFloat() / 4f; var prev: Triple<Float, Float, Float>? = null
            for (j in 0..60) {
                val a = j / 60f * 2f * PI.toFloat()
                val q = proj(cos(a) * cos(ph), sin(a), cos(a) * sin(ph), 1f)
                prev?.let { drawLine(col.copy(alpha = 0.08f + 0.28f * (q.third + 1f) / 2f), Offset(it.first, it.second), Offset(q.first, q.second), sw) }
                prev = q
            }
        }
        pts.forEachIndexed { i, p ->
            val k = 1f + 0.06f * sin(t * 7f + i) * lv
            val q = proj(p[0], p[1], p[2], k); val d = (q.third + 1f) / 2f
            drawCircle(col.copy(alpha = 0.25f + 0.75f * d), (1.0f + 2.2f * d).dp.toPx(), Offset(q.first, q.second))
        }
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), col.copy(alpha = 0.3f), Color.Transparent), center = Offset(cx, cy), radius = sc * 0.35f), radius = sc * 0.35f, center = Offset(cx, cy))
    }
}

@Composable
fun AssistScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf("idle") }
    var heard by remember { mutableStateOf("") }
    var said by remember { mutableStateOf("") }
    var amp by remember { mutableFloatStateOf(0f) }
    var beat by remember { mutableFloatStateOf(0f) }
    var noInput by remember { mutableIntStateOf(0) }
    var closed by remember { mutableStateOf(false) }
    val hist = remember { mutableListOf<Pair<String, String>>() }
    val speaker = remember { Speaker(ctx).also { it.onBeat = { beat = 1f } } }
    val rec = remember { SpeechRecognizer.createSpeechRecognizer(ctx) }
    val rIntent = remember { Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN") }
    LaunchedEffect(Unit) { while (true) { withFrameNanos { beat *= 0.93f } } }
    fun listen() { if (closed) return; heard = ""; phase = "listening"; try { rec.startListening(rIntent) } catch (e: Exception) { phase = "idle" } }
    fun ask(q: String) {
        phase = "thinking"; hist.add("user" to q)
        scope.launch {
            val r = withContext(Dispatchers.IO) { Ai.chat(ctx, hist.takeLast(12), chatContext(true)) }
            val ans = r?.first ?: ("Sorry, I couldn't reach my brain. " + (Ai.lastError ?: ""))
            hist.add("model" to ans); said = md(ans); phase = "speaking"
            speaker.speak(listOf(md(ans))) { listen() }
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) listen() else phase = "idle" }
    DisposableEffect(Unit) {
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(r: Float) { amp = ((r + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { amp = 0f }
            override fun onError(e: Int) {
                amp = 0f
                if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { noInput++; if (noInput >= 2) phase = "idle" else listen() } else phase = "idle"
            }
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""; noInput = 0
                if (t.isBlank()) listen()
                else if (Regex("(?i)^(stop|bye|goodbye|that's all|cancel|close)\\b").containsMatchIn(t.trim())) { closed = true; onClose() }
                else { heard = t; ask(t) }
            }
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { heard = it } }
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        onDispose { closed = true; try { rec.destroy() } catch (e: Exception) {}; speaker.shutdown() }
    }
    LaunchedEffect(Unit) { if (has(ctx, android.Manifest.permission.RECORD_AUDIO)) listen() else perm.launch(android.Manifest.permission.RECORD_AUDIO) }
    val level = when (phase) { "listening" -> amp; "speaking" -> beat.coerceIn(0f, 1f); "thinking" -> 0.35f; else -> 0.1f }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xF2050814), Color(0xF20A1230))))) {
        Orb(phase, level, Modifier.fillMaxSize()) {
            if (phase == "speaking") { speaker.stop(); listen() } else if (phase != "thinking") listen()
        }
        Text(when (phase) { "listening" -> "Listening"; "thinking" -> "Thinking"; "speaking" -> "Speaking"; else -> "Tap the orb to talk" }.uppercase(),
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 24.dp), fontSize = 12.sp, letterSpacing = 3.sp, color = Color(0xB3FFFFFF))
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (heard.isNotBlank()) Text(heard, color = Color(0xB3FFFFFF), fontSize = 14.sp)
            if (said.isNotBlank()) Text(said, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Light, maxLines = 5, lineHeight = 24.sp)
            Pill("Close") { closed = true; speaker.stop(); onClose() }
        }
    }
}
