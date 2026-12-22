package com.xfnyty.lexiconvault

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var bubble: TextView
    private var recorder: MediaRecorder? = null
    private var audioFile: File? = null
    private var isRecording = false
    private var audioFocusRequest: AudioFocusRequest? = null
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val apiKey = BuildConfig.GEMINI_API_KEY
    private val model = "gemini-transcribe-1"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#1A73E8"))
            setStroke(4, Color.WHITE)
        }

        bubble = TextView(this).apply {
            text = "LV"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = bg
            width = 148
            height = 148
        }

        val params = WindowManager.LayoutParams(
            148, 148,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 400
        }

        var initX = 0; var initY = 0
        var touchX = 0f; var touchY = 0f
        var moved = false

        bubble.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y
                    touchX = e.rawX; touchY = e.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - touchX).toInt()
                    val dy = (e.rawY - touchY).toInt()
                    if (Math.abs(dx) > 12 || Math.abs(dy) > 12) moved = true
                    params.x = initX + dx
                    params.y = initY + dy
                    windowManager.updateViewLayout(bubble, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) toggleCapture(bg)
                    true
                }
                else -> false
            }
        }

        windowManager.addView(bubble, params)
    }

    private fun toggleCapture(bg: GradientDrawable) {
        if (!isRecording) {
            if (startRecording()) {
                bg.setColor(Color.parseColor("#D32F2F"))
                bubble.text = "■"
                Toast.makeText(this, "Listening...", Toast.LENGTH_SHORT).show()
            }
        } else {
            val file = stopRecording()
            bg.setColor(Color.parseColor("#1A73E8"))
            bubble.text = "LV"
            if (file != null && file.length() > 1000) {
                Toast.makeText(this, "Analyzing etymology...", Toast.LENGTH_SHORT).show()
                processWithGemini(file)
            } else {
                Toast.makeText(this, "No audio captured", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private var pausedByMic = false

    private fun sendMediaKey(keyCode: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun requestMicAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (am.isMusicActive) {
            pausedByMic = true
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                ).build()
            audioFocusRequest = req
            am.requestAudioFocus(req)
        }
    }

    private fun releaseMicAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (pausedByMic) {
            pausedByMic = false
            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        }
    }

    private fun startRecording(): Boolean {
        return try {
            requestMicAudioFocus()
            audioFile = File(cacheDir, "lex_${System.currentTimeMillis()}.m4a")
            recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            recorder?.apply {
                setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(64000)
                setOutputFile(audioFile?.absolutePath)
                prepare()
                start()
            }
            isRecording = true
            true
        } catch (e: Exception) {
            isRecording = false
            releaseMicAudioFocus()
            Toast.makeText(this, "Mic err: ${e.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun stopRecording(): File? {
        return try {
            recorder?.stop()
            recorder?.release()
            recorder = null
            isRecording = false
            releaseMicAudioFocus()
            audioFile
        } catch (e: Exception) {
            isRecording = false
            releaseMicAudioFocus()
            null
        }
    }

    private fun processWithGemini(file: File) {
        scope.launch(Dispatchers.IO) {
            try {
                val base64Audio = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())

                val prompt = """
                    Transcribe the attached audio note and format it as a concise Markdown entry for an etymology vault:
                    - Line 1: ### [$ts] Exact spoken phrase/word(s)
                    - Line 2: **Syllables & Phonetics:** breakdown
                    - Line 3: **Etymology / Roots / Homophones:** brief root analysis or wordplay note
                    Return ONLY the Markdown block.
                """.trimIndent()

                val payload = JSONObject().apply {
                    put("contents", JSONArray().apply {
                        put(JSONObject().apply {
                            put("parts", JSONArray().apply {
                                put(JSONObject().put("text", prompt))
                                put(JSONObject().apply {
                                    put("inline_data", JSONObject().apply {
                                        put("mime_type", "audio/mp4")
                                        put("data", base64Audio)
                                    })
                                })
                            })
                        })
                    })
                }

                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    outputStream.use { it.write(payload.toString().toByteArray()) }
                }

                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                val responseText = stream.bufferedReader().readText()
                if (conn.responseCode !in 200..299) throw RuntimeException("HTTP ${conn.responseCode}")

                val entry = JSONObject(responseText)
                    .getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts")
                    .getJSONObject(0).getString("text").trim()

                val vaultFile = File(getExternalFilesDir(null), "vault.md")
                vaultFile.appendText("\n$entry\n\n---\n")
                file.delete()

                withContext(Dispatchers.Main) {
                    Toast.makeText(this@FloatingBubbleService, "Saved to vault.md", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@FloatingBubbleService, "API err: ${e.message?.take(28)}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun startForegroundNotification() {
        val chId = "lexicon_vault_ch"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(chId, "Lexicon Vault Bubble", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, chId)
                .setContentTitle("Lexicon Vault Active")
                .setContentText("Tap floating LV bubble to capture")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Lexicon Vault Active")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build()
        }
        startForeground(1, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        recorder?.release()
        releaseMicAudioFocus()
        if (::bubble.isInitialized) windowManager.removeView(bubble)
    }
}
