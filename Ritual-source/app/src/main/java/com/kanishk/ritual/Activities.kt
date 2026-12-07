package com.kanishk.ritual

import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.*
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        enableEdgeToEdge()
        DB.load(this)
        handle(intent)
        val log = getSharedPreferences("crash", 0).getString("log", null)
        setContent { RitualTheme { var l by remember { mutableStateOf(log) }; val cur = l; if (cur != null) CrashScreen(cur) { getSharedPreferences("crash", 0).edit().clear().commit(); l = null } else App() } }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }
    private fun handle(i: Intent?) {
        if (i == null) return
        if (i.getBooleanExtra("focus", false)) { i.removeExtra("focus"); Pending.focus = true }
        val p = i.getStringExtra("play") ?: return
        i.removeExtra("play")
        Music.play(this, if (p == "commute") "commute" else "morning")
    }
}

class WakeActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        enableEdgeToEdge()
        DB.load(this)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try { getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, null) } catch (e: Exception) {}
        val id = intent.getStringExtra("id") ?: ""
        setContent { RitualTheme { WakeScreen(id) { finish() } } }
    }
}

class ShareActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        DB.load(this)
        if (intent.action == Intent.ACTION_SEND && (intent.type ?: "").startsWith("image/")) {
            val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            if (uri == null) { done("Nothing to read"); return }
            Toast.makeText(this, "Reading screenshot...", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val k = Capture.fromImage(this@ShareActivity, uri)
                done(if (k != null) "Added: " + k.title + (k.due?.let { " · " + fmtDT(it) } ?: "") + Capture.warn() else "Couldn't read the image")
            }
        } else {
            val t = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
            if (t.isBlank()) { done("Nothing to add"); return }
            lifecycleScope.launch { val k = Capture.make(this@ShareActivity, t); done("Added: " + k.title + (k.due?.let { " · " + fmtDT(it) } ?: "")) }
        }
    }
    private fun done(m: String) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); finish() }
}
