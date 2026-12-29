package com.omdkirana.app.feature.billing

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Base64
import com.omdkirana.app.BuildConfig
import com.omdkirana.app.core.voice.SpeechEngine
import com.omdkirana.app.core.voice.SpeechEngineResult
import com.omdkirana.app.core.voice.SpeechEngineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Hybrid SpeechEngine:
 *  - When internet + BuildConfig.GEMINI_API_KEY are available, records a short push-to-talk
 *    M4A clip into cacheDir, sends it to Gemini with a compact local catalog hint (6s timeout),
 *    and returns the transcribed Hindi/Marathi/English/mixed billing text.
 *  - On missing key, offline state, timeout, or API error, automatically falls back to
 *    AndroidSystemSpeechEngine (preserving the Error 13 fallback chain).
 *  - Never commits sales or invents prices; temporary audio is deleted on clear/checkout.
 */
class GeminiSpeechEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val fallbackEngine: SpeechEngine = AndroidSystemSpeechEngine(context),
    private val catalogHintsProvider: () -> List<String> = { emptyList() },
    private val onAudioClipSaved: (File?) -> Unit = {}
) : SpeechEngine {

    override val engineId: String = "gemini_hybrid_stt"
    override val isOfflineCapable: Boolean = false

    private var recorder: MediaRecorder? = null
    private var currentClipFile: File? = null
    private var activeStateCallback: ((SpeechEngineState) -> Unit)? = null
    private var activeResultCallback: ((SpeechEngineResult) -> Unit)? = null
    private var activeLanguageTag: String = "hi-IN"
    private var uploadJob: Job? = null
    private var usingFallback = false

    override fun isAvailable(): Boolean {
        return BuildConfig.GEMINI_API_KEY.isNotBlank() && isOnline()
    }

    override fun startListening(
        languageTag: String,
        onState: (SpeechEngineState) -> Unit,
        onResult: (SpeechEngineResult) -> Unit
    ) {
        activeLanguageTag = languageTag
        activeStateCallback = onState
        activeResultCallback = onResult

        if (!isAvailable()) {
            usingFallback = true
            fallbackEngine.startListening(languageTag, onState, onResult)
            return
        }

        usingFallback = false
        val clipsDir = File(context.cacheDir, "voice_clips").apply { mkdirs() }
        val clipFile = File(clipsDir, "last_utterance.m4a")
        if (clipFile.exists()) clipFile.delete()
        currentClipFile = clipFile

        val started = runCatching {
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(64_000)
            mr.setAudioSamplingRate(16_000)
            mr.setMaxDuration(12_000)
            mr.setOutputFile(clipFile.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            onAudioClipSaved(clipFile)
            onState(SpeechEngineState.LISTENING)
        }.isSuccess

        if (!started) {
            releaseRecorder()
            usingFallback = true
            fallbackEngine.startListening(languageTag, onState, onResult)
        }
    }

    override fun stopListening() {
        if (usingFallback) {
            fallbackEngine.stopListening()
            return
        }
        val mr = recorder ?: return
        val file = currentClipFile
        val onState = activeStateCallback ?: {}
        val onResult = activeResultCallback ?: {}

        runCatching { mr.stop() }
        releaseRecorder()

        if (file == null || !file.exists() || file.length() < 512L) {
            onState(SpeechEngineState.READY)
            fallbackEngine.startListening(activeLanguageTag, onState, onResult)
            return
        }

        onState(SpeechEngineState.PROCESSING)
        uploadJob?.cancel()
        uploadJob = scope.launch {
            val transcriptRes = transcribeWithGemini(file, catalogHintsProvider())
            if (transcriptRes.isSuccess) {
                val text = transcriptRes.getOrThrow().trim()
                if (text.isNotEmpty()) {
                    onState(SpeechEngineState.READY)
                    onResult(SpeechEngineResult.Final(text, confidence = 0.90f, engineId = engineId))
                } else {
                    onState(SpeechEngineState.ERROR)
                    onResult(SpeechEngineResult.Error("No speech detected. Try again or use manual search."))
                }
            } else {
                // Automatic safe fallback to AndroidSpeechHelper on timeout/offline/API failure
                onState(SpeechEngineState.READY)
                usingFallback = true
                fallbackEngine.startListening(activeLanguageTag, onState, onResult)
            }
        }
    }

    override fun release() {
        uploadJob?.cancel()
        releaseRecorder()
        fallbackEngine.release()
    }

    private fun releaseRecorder() {
        recorder?.let { runCatching { it.release() } }
        recorder = null
    }

    private fun isOnline(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun transcribeWithGemini(
        audioFile: File,
        hints: List<String>
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = BuildConfig.GEMINI_API_KEY
            require(apiKey.isNotBlank()) { "GEMINI_API_KEY missing" }
            val audioBase64 = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
            val hintText = if (hints.isNotEmpty()) {
                "Shop product hints: ${hints.take(60).joinToString(", ")}."
            } else ""

            val prompt = "Transcribe this Indian Kirana shopkeeper's billing speech verbatim in Hindi, Marathi, or English (or mixed). " +
                "Preserve numbers, units (kg, g, litre, ml, packet, piece), and rupees cleanly. Output ONLY the transcript text. $hintText"

            val payload = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", prompt) })
                            put(JSONObject().apply {
                                put("inline_data", JSONObject().apply {
                                    put("mime_type", "audio/mp4")
                                    put("data", audioBase64)
                                })
                            })
                        })
                    })
                })
            }.toString()

            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6_000
                readTimeout = 6_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Gemini HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            val json = JSONObject(body)
            json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                .orEmpty()
        }
    }

    companion object {
        fun replayAudioFile(file: File, onError: (String) -> Unit = {}) {
            if (!file.exists()) {
                onError("Audio clip unavailable.")
                return
            }
            runCatching {
                val player = MediaPlayer()
                player.setDataSource(file.absolutePath)
                player.setOnCompletionListener { mp -> runCatching { mp.release() } }
                player.setOnErrorListener { mp, _, _ ->
                    runCatching { mp.release() }
                    true
                }
                player.prepare()
                player.start()
            }.onFailure {
                onError("Unable to replay audio.")
            }
        }

        fun clearAudioCache(context: Context) {
            val dir = File(context.cacheDir, "voice_clips")
            if (dir.exists()) dir.deleteRecursively()
        }
    }
}
