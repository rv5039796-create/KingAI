package com.king.ai

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import android.provider.Settings
import android.speech.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

class WakeService : Service() {
    private var rec: SpeechRecognizer? = null
    private var busy = false
    private val h = Handler(Looper.getMainLooper())
    private val nm get() = getSystemService(NotificationManager::class.java)
    private val tick = object : Runnable {
        override fun run() {
            if (King.visible) { rec?.cancel(); busy = false }
            else if (!busy) { busy = true; rec?.startListening(speechIntent(King.lang)) }
            h.postDelayed(this, 1500)
        }
    }

    private fun note(text: String, channel: String) = NotificationCompat.Builder(this, channel)
        .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("KING").setContentText(text)
        .setContentIntent(PendingIntent.getActivity(this, 0, wakeIntent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .setAutoCancel(true).build()

    private fun wakeIntent() = Intent(this, MainActivity::class.java).putExtra("listen", true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        King.init(this)
        nm.createNotificationChannel(NotificationChannel("wake", "Wake word", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("heard", "King heard you", NotificationManager.IMPORTANCE_HIGH))
        ServiceCompat.startForeground(this, 1, note("\"Hey King\" sun raha hoon", "wake"),
            if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        if (rec == null && SpeechRecognizer.isRecognitionAvailable(this)) {
            rec = SpeechRecognizer.createSpeechRecognizer(this).apply { setRecognitionListener(listener) }
            h.post(tick)
        }
        return START_NOT_STICKY
    }

    private val listener = object : RecognitionListener {
        override fun onResults(b: Bundle) {
            busy = false
            val all = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            if (all.none { Regex("(hey|हे) ?(king|किंग)", RegexOption.IGNORE_CASE).containsMatchIn(it) }) return
            if (Settings.canDrawOverlays(this@WakeService)) startActivity(wakeIntent())
            else nm.notify(2, note("Haan bhai? Tap karke bolo.", "heard"))
        }
        override fun onError(e: Int) {
            busy = false
            if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) stopSelf()
        }
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(b: Bundle?) {}
        override fun onEvent(t: Int, b: Bundle?) {}
    }

    override fun onDestroy() { h.removeCallbacks(tick); rec?.destroy() }
    override fun onBind(i: Intent?): IBinder? = null
}
