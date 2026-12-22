package com.king.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import kotlin.math.*

val Blue = Color(0xFF1EA7FF)

class MainActivity : ComponentActivity() {
    private var micOk by mutableStateOf(false)
    private var wakeRequested = false
    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private val ask = registerForActivityResult(RequestMultiplePermissions()) {
        micOk = hasMic()
        if (!micOk) King.reply = "Mic permission denied. App settings mein allow karo."
    }
    private fun permissions() = ask.launch(
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        else arrayOf(Manifest.permission.RECORD_AUDIO))
    private fun mic() { if (hasMic()) King.listen() else permissions() }
    private fun wake(on: Boolean) {
        val service = Intent(this, WakeService::class.java)
        if (on) ContextCompat.startForegroundService(this, service) else stopService(service)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        King.init(this)
        wakeRequested = intent.getBooleanExtra("listen", false)
        setContent { MaterialTheme(darkColorScheme(primary = Blue, background = Color.Black)) { Surface(Modifier.fillMaxSize()) { Screen() } } }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); if (i.getBooleanExtra("listen", false)) wakeRequested = true }
    override fun onResume() {
        super.onResume()
        King.visible = true; micOk = hasMic()
        if (micOk && King.prefs.getBoolean("wake", false)) wake(true)
        if (wakeRequested) { wakeRequested = false; window.decorView.postDelayed({ mic() }, 500) }
    }
    override fun onStop() {
        super.onStop()
        King.visible = false
        if (King.state == King.State.LISTENING) King.stop()
    }

    @Composable
    fun Screen() {
        var settings by remember { mutableStateOf(false) }
        BackHandler(settings) { settings = false }
        LaunchedEffect(King.heard) { if (King.heard.contains(Regex("go back|wapas|वापस", RegexOption.IGNORE_CASE))) settings = false }
        Column(Modifier.systemBarsPadding().padding(20.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton({ settings = !settings }, Modifier.align(Alignment.End)) { Text(if (settings) "Back" else "Settings") }
            if (settings) SettingsPanel() else {
                Orb()
                Text(King.state.name.lowercase().replaceFirstChar { it.uppercase() }, color = Blue)
                if (King.heard.isNotEmpty()) Text("You: ${King.heard}", color = Color.Gray)
                Text(King.reply)
                Button({ mic() }, Modifier.size(96.dp).border(4.dp, Blue.copy(alpha = .4f), shape = androidx.compose.foundation.shape.CircleShape)) { Text("🎤", fontSize = 32.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton({ King.stop() }) { Text("Stop") }
                    OutlinedButton({ King.muted = !King.muted; if (King.muted) King.stop() }) { Text(if (King.muted) "Unmute" else "Mute") }
                }
            }
        }
    }

    @Composable
    fun Orb() {
        val t by rememberInfiniteTransition(label = "orb").animateFloat(0f, 2 * PI.toFloat(),
            infiniteRepeatable(tween(2000, easing = LinearEasing)), label = "t")
        val s = King.state
        val amp = when (s) { King.State.LISTENING -> .2f + King.level; King.State.SPEAKING -> .7f; else -> .1f }
        Canvas(Modifier.fillMaxWidth().height(300.dp)) {
            val c = Offset(size.width / 2, 110.dp.toPx())
            val r = 70.dp.toPx() * (1 + .06f * sin(t) + if (s == King.State.LISTENING) King.level * .2f else 0f)
            drawCircle(Brush.radialGradient(listOf(Color.White, Blue, Color.Transparent), c, r), r, c)
            if (s == King.State.LISTENING) {
                val p = t / (2 * PI.toFloat())
                drawCircle(Blue.copy(alpha = 1 - p), r + p * 40.dp.toPx(), c, style = Stroke(3.dp.toPx()))
            }
            if (s == King.State.THINKING) drawArc(Blue, t * 57.3f, 100f, false, c - Offset(r, r),
                androidx.compose.ui.geometry.Size(r * 2, r * 2), style = Stroke(5.dp.toPx()))
            repeat(32) { i ->
                val x = size.width * (i + .5f) / 32
                val h = 4.dp.toPx() + 30.dp.toPx() * amp * abs(sin(t * 3 + i * .6f))
                drawLine(Blue, Offset(x, 260.dp.toPx() - h), Offset(x, 260.dp.toPx() + h), 5.dp.toPx(), StrokeCap.Round)
            }
        }
    }

    @Composable
    fun SettingsPanel() {
        val p = King.prefs
        var lang by remember { mutableStateOf(King.lang) }
        var voice by remember { mutableStateOf(p.getString("voice", "")!!) }
        var rate by remember { mutableStateOf(p.getFloat("rate", 1f)) }
        var pitch by remember { mutableStateOf(p.getFloat("pitch", .85f)) }
        var auto by remember { mutableStateOf(p.getBoolean("auto", false)) }
        var wakeOn by remember { mutableStateOf(p.getBoolean("wake", false)) }
        Text("Language")
        Row { listOf("hi-IN" to "Hindi", "en-IN" to "Hinglish", "en-US" to "English").forEach { (code, name) ->
            FilterChip(lang == code, { lang = code; p.edit().putString("lang", code).apply() }, { Text(name) }, Modifier.padding(4.dp))
        } }
        OutlinedButton({
            val v = King.voices()
            if (v.isNotEmpty()) { voice = v[(v.indexOf(voice) + 1) % v.size]; p.edit().putString("voice", voice).apply(); King.say("Main KING hoon. Ye awaaz kaisi hai?") }
        }) { Text("Next voice: ${voice.ifEmpty { "default" }}") }
        Text("Speed %.1f".format(rate))
        Slider(rate, { rate = it; p.edit().putFloat("rate", it).apply() }, valueRange = .5f..2f)
        Text("Pitch %.2f".format(pitch))
        Slider(pitch, { pitch = it; p.edit().putFloat("pitch", it).apply() }, valueRange = .5f..1.5f)
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Auto-listen  ")
            Switch(auto, { auto = it; p.edit().putBoolean("auto", it).apply() }) }
        Row(verticalAlignment = Alignment.CenterVertically) { Text("\"Hey King\" wake word  ")
            Switch(wakeOn, { on ->
                if (on && !hasMic()) permissions()
                else { wakeOn = on; p.edit().putBoolean("wake", on).apply(); wake(on) }
            }) }
        TextButton({ startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }) { Text("Let King open over other apps") }
        Text("Microphone: " + if (micOk) "allowed" else "not allowed")
        if (!micOk) Button({ startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }) { Text("Open app settings") }
        Button({ King.say("Hello bhai, KING ready hai. Batao kya karna hai?") }) { Text("Test voice") }
    }
}
