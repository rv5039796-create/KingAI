package com.king.ai

import android.annotation.SuppressLint
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.speech.*
import android.speech.tts.*
import androidx.compose.runtime.*
import org.json.*
import java.io.IOException
import java.net.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread

fun speechIntent(lang: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)

@SuppressLint("StaticFieldLeak")
object King {
    enum class State { IDLE, LISTENING, THINKING, SPEAKING }
    var state by mutableStateOf(State.IDLE)
    var heard by mutableStateOf("")
    var reply by mutableStateOf("Namaste bhai, main KING hoon.")
    var level by mutableStateOf(0f)
    var muted by mutableStateOf(false)
    var visible = false

    lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private var request = 0
    private val history = mutableListOf<Pair<String, String>>()
    val prefs get() = app.getSharedPreferences("king", 0)
    val lang get() = prefs.getString("lang", "hi-IN")!!

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        tts = TextToSpeech(app) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) reply = "Voice engine start nahi hua. Install/enable a TTS engine."
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) {}
                override fun onDone(id: String) { main.post {
                    if (id == "last" && state == State.SPEAKING) {
                        state = State.IDLE
                        if (visible && prefs.getBoolean("auto", false)) listen()
                    }
                } }
                @Deprecated("") override fun onError(id: String) { main.post { state = State.IDLE } }
            })
        }
    }

    fun voices() = runCatching {
        tts?.voices.orEmpty().filter { it.locale.language == lang.take(2) }.map { it.name }.sorted()
    }.getOrDefault(emptyList())

    fun say(text: String) {
        reply = text
        val t = tts
        if (muted || !ready || t == null) { state = State.IDLE; return }
        if (t.setLanguage(Locale.forLanguageTag(lang)) < 0) {
            reply = "$text\n\n(Is language ka voice data install karo.)"; state = State.IDLE; return
        }
        t.voices?.firstOrNull { it.name == prefs.getString("voice", "") && it.locale.language == lang.take(2) }
            ?.let { t.voice = it }
        t.setSpeechRate(prefs.getFloat("rate", 1f))
        t.setPitch(prefs.getFloat("pitch", 0.85f))
        val spoken = text.replace(Regex("```[\\s\\S]*?```"), " Code screen par hai. ").replace(Regex("[*#`_]"), "")
        state = State.SPEAKING
        val parts = spoken.chunked(3500)
        parts.forEachIndexed { i, p ->
            t.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null,
                if (i == parts.lastIndex) "last" else "part$i")
        }
    }

    fun stop() {
        request++
        tts?.stop()
        rec?.cancel()
        state = State.IDLE
    }

    fun listen() {
        stop()
        if (!SpeechRecognizer.isRecognitionAvailable(app)) { reply = "Speech recognition is not available. Enable Google's speech service."; return }
        rec?.destroy()
        rec = SpeechRecognizer.createSpeechRecognizer(app).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(b: Bundle) {
                    val text = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (text == null) state = State.IDLE else handle(text)
                }
                override fun onError(e: Int) {
                    state = State.IDLE
                    reply = when (e) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mic permission chahiye."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Internet check karo, bhai."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Sunai nahi diya. Mic dabao."
                        SpeechRecognizer.ERROR_AUDIO -> "Microphone busy or not working."
                        else -> "Speech error $e. Try again."
                    }
                }
                override fun onRmsChanged(db: Float) { level = (db / 10f).coerceIn(0f, 1f) }
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() { level = 0f }
                override fun onPartialResults(b: Bundle?) {}
                override fun onEvent(t: Int, b: Bundle?) {}
            })
            startListening(speechIntent(lang))
        }
        state = State.LISTENING
    }

    private fun open(i: Intent, ok: String) = say(try {
        app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); ok
    } catch (e: ActivityNotFoundException) { "Ye app phone par nahi mila." })

    private fun web(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))

    fun handle(raw: String) {
        heard = raw
        val c = raw.lowercase().replace(Regex("^(hey |ok )?(king|किंग)[, ]*"), "").trim()
        fun has(r: String) = Regex(r).containsMatchIn(c)
        val opening = has("open|launch|kholo|khol do|खोलो|खोल दो")
        val search = Regex("^(?:search(?: for)?|google) (.+)|^(.+) (?:search karo|सर्च करो)$").find(c)
        when {
            has("^(stop|stop speaking|chup|bas|ruko|चुप|रुको)") -> stop()
            opening && has("youtube|यूट्यूब") ->
                open(app.packageManager.getLaunchIntentForPackage("com.google.android.youtube") ?: web("https://youtube.com"), "YouTube khol raha hoon.")
            opening && has("chrome|क्रोम") ->
                app.packageManager.getLaunchIntentForPackage("com.android.chrome")?.let { open(it, "Chrome khol raha hoon.") } ?: say("Chrome nahi mila.")
            opening && has("setting|सेटिंग") -> open(Intent(Settings.ACTION_SETTINGS), "Settings khol raha hoon.")
            search != null -> open(web("https://www.google.com/search?q=" + Uri.encode(search.groupValues[1] + search.groupValues[2])), "Search kar raha hoon.")
            has("create .*gem|new gem|gem banao") -> open(web("https://gemini.google.com/gems/create"), "Gem editor khol raha hoon.")
            has("(tell|what).*time|time (batao|kya)|kitne baje|कितने बजे|समय") ->
                say("Abhi " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()) + " hua hai.")
            has("go back|wapas|वापस") -> say("Main sirf apni screens mein wapas ja sakta hoon. Phone ka Back button use karo.")
            has("explain this code|ye code samjhao") -> {
                val code = app.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(app)
                if (code.isNullOrBlank()) say("Pehle code copy karo, phir bolo.") else ask("Explain this code simply:\n$code")
            }
            else -> ask(raw)
        }
    }

    private fun ask(q: String) {
        if (BuildConfig.GEMINI_API_KEY.isBlank()) return say("Gemini API key set nahi hai.")
        state = State.THINKING
        val id = ++request
        val turns = history.takeLast(10).toList()
        thread {
            var answer: String? = null
            val error = try {
                fun msg(role: String, t: String) = JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", t)))
                val contents = JSONArray()
                turns.forEach { contents.put(msg("user", it.first)).put(msg("model", it.second)) }
                contents.put(msg("user", q))
                val system = "You are KING, a confident, friendly, brother-like assistant. Reply in the user's language (Hindi, Hinglish or English). Be brief unless asked for detail or code."
                val body = JSONObject().put("contents", contents)
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                val con = URL("https://generativelanguage.googleapis.com/v1beta/models/${BuildConfig.GEMINI_MODEL}:generateContent").openConnection() as HttpURLConnection
                con.connectTimeout = 15000; con.readTimeout = 60000; con.doOutput = true
                con.setRequestProperty("x-goog-api-key", BuildConfig.GEMINI_API_KEY)
                con.setRequestProperty("Content-Type", "application/json")
                con.outputStream.use { it.write(body.toString().toByteArray()) }
                when (val code = con.responseCode) {
                    200 -> {
                        val p = JSONObject(con.inputStream.bufferedReader().readText()).getJSONArray("candidates")
                            .getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                        answer = (0 until p.length()).joinToString("") { p.getJSONObject(it).optString("text") }
                        null
                    }
                    400, 401, 403 -> "API key ya request galat hai ($code)."
                    404 -> "Model nahi mila. GEMINI_MODEL check karo."
                    429 -> "API limit khatam. Thodi der baad try karo."
                    else -> "Gemini server error ($code)."
                }
            } catch (e: IOException) { "Internet connection problem, bhai." }
            catch (e: JSONException) { "Gemini se jawab nahi mila." }
            main.post {
                if (id != request) return@post
                val a = answer
                if (!a.isNullOrBlank()) { history.add(q to a); say(a) } else say(error ?: "Khali jawab aaya.")
            }
        }
    }
}
