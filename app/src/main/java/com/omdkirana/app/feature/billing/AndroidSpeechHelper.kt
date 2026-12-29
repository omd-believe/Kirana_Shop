package com.omdkirana.app.feature.billing

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.omdkirana.app.BuildConfig
import java.util.Locale

/**
 * Push-to-talk Android SpeechRecognizer helper.
 * Attempts offline recognition first when requested, then automatically retries
 * without EXTRA_PREFER_OFFLINE and with device/en-IN locale on Android 13
 * ERROR_LANGUAGE_UNAVAILABLE (13) / ERROR_LANGUAGE_NOT_SUPPORTED (12),
 * and can also trigger system RecognizerIntent activity fallback.
 */
class AndroidSpeechHelper(
    private val context: Context,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onPartialResult: (String) -> Unit,
    private val onFinalResult: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onLaunchSystemSpeechIntent: ((Intent) -> Unit)? = null
) {
    private var recognizer: SpeechRecognizer? = null

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(languageTag: String = "hi-IN", preferOffline: Boolean = true) {
        if (!isAvailable()) {
            val fallbackIntent = buildRecognizerIntent(languageTag, preferOffline = false)
            if (onLaunchSystemSpeechIntent != null) {
                onLaunchSystemSpeechIntent.invoke(fallbackIntent)
            } else {
                onError("Speech recognition unavailable on this device. Use search or barcode.")
            }
            return
        }
        startAttempt(
            languageTag = languageTag,
            preferOffline = preferOffline,
            fallbackAttempt = 0
        )
    }

    private fun startAttempt(
        languageTag: String,
        preferOffline: Boolean,
        fallbackAttempt: Int
    ) {
        destroyRecognizerOnly()
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                onListeningChanged(true)
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                onListeningChanged(false)
            }
            override fun onError(error: Int) {
                onListeningChanged(false)
                // Android 13+ ERROR_LANGUAGE_NOT_SUPPORTED = 12, ERROR_LANGUAGE_UNAVAILABLE = 13
                val isLangError = error == 12 || error == 13
                if (isLangError && preferOffline && fallbackAttempt == 0) {
                    // Retry with online/system recognition (offline language pack not installed)
                    startAttempt(languageTag = languageTag, preferOffline = false, fallbackAttempt = 1)
                    return
                }
                if (isLangError && fallbackAttempt == 1) {
                    val fallbackLocale = Locale.getDefault().toLanguageTag().ifBlank { "en-IN" }
                    val nextLang = if (fallbackLocale.equals(languageTag, ignoreCase = true)) "en-IN" else fallbackLocale
                    startAttempt(languageTag = nextLang, preferOffline = false, fallbackAttempt = 2)
                    return
                }
                if (isLangError && onLaunchSystemSpeechIntent != null) {
                    onLaunchSystemSpeechIntent.invoke(buildRecognizerIntent(languageTag, preferOffline = false))
                    return
                }

                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Audio capture error. Try again or type."
                    SpeechRecognizer.ERROR_NO_MATCH -> "Could not understand speech. Try again or search manually."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard. Tap mic to try again."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Offline speech pack unavailable. Connect internet or use manual search."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                    12, 13 -> "Speech language ($languageTag) unavailable offline/online on this phone. Use manual search or install Google Speech language pack."
                    else -> "Voice recognition unavailable (code $error). Use manual billing."
                }
                onError(msg)
            }
            override fun onResults(results: Bundle?) {
                onListeningChanged(false)
                val all = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (BuildConfig.DEBUG) Log.d("VoiceNBest", "$languageTag $all")
                val best = all
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (best.isNotEmpty()) {
                    onFinalResult(best)
                } else {
                    onError("No speech recognized. Use manual search.")
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    onPartialResult(partial)
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        sr.startListening(buildRecognizerIntent(languageTag, preferOffline))
    }

    private fun buildRecognizerIntent(languageTag: String, preferOffline: Boolean): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            if (preferOffline) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }
    }

    private fun destroyRecognizerOnly() {
        recognizer?.let {
            runCatching { it.stopListening() }
            runCatching { it.destroy() }
        }
        recognizer = null
    }

    /** "Tap to finish": keep the recognizer alive so onResults still arrives. */
    fun finishSpeaking() {
        recognizer?.stopListening()
    }

    fun stopListening() {
        destroyRecognizerOnly()
        onListeningChanged(false)
    }
}
