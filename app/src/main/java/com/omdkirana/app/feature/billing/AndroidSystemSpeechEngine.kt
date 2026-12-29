package com.omdkirana.app.feature.billing

import android.content.Context
import com.omdkirana.app.core.voice.OfflineModelPackManager
import com.omdkirana.app.core.voice.SpeechEngine
import com.omdkirana.app.core.voice.SpeechEngineResult
import com.omdkirana.app.core.voice.SpeechEngineState

/**
 * SpeechEngine implementation backed by Android's built-in SpeechRecognizer.
 * Used as the active system fallback when a dedicated sherpa-onnx model pack is not installed.
 */
class AndroidSystemSpeechEngine(
    private val context: Context
) : SpeechEngine {

    override val engineId: String = "android_speech_recognizer"
    override val isOfflineCapable: Boolean = false

    private var activeHelper: AndroidSpeechHelper? = null

    override fun isAvailable(): Boolean {
        return android.speech.SpeechRecognizer.isRecognitionAvailable(context)
    }

    override fun startListening(
        languageTag: String,
        onState: (SpeechEngineState) -> Unit,
        onResult: (SpeechEngineResult) -> Unit
    ) {
        stopListening()
        val helper = AndroidSpeechHelper(
            context = context,
            onListeningChanged = { listening ->
                onState(if (listening) SpeechEngineState.LISTENING else SpeechEngineState.READY)
            },
            onPartialResult = { partial ->
                onResult(SpeechEngineResult.Partial(partial))
            },
            onFinalResult = { finalText ->
                onState(SpeechEngineState.READY)
                onResult(SpeechEngineResult.Final(finalText, confidence = 0.80f, engineId = engineId))
            },
            onError = { err ->
                onState(SpeechEngineState.ERROR)
                val offlineMissing = err.contains("Offline speech pack", ignoreCase = true)
                onResult(SpeechEngineResult.Error(err, isOfflinePackMissing = offlineMissing))
            }
        )
        activeHelper = helper
        helper.startListening(languageTag = languageTag, preferOffline = true)
    }

    override fun stopListening() {
        activeHelper?.stopListening()
        activeHelper = null
    }

    override fun release() {
        stopListening()
    }
}

/**
 * Adapter prepared for sherpa-onnx INT8 ONNX offline inference (IndicConformer / Whisper).
 * Safely reports MODEL_UNAVAILABLE until the sherpa-onnx AAR & verified model pack are installed.
 */
class SherpaOnnxSpeechEngine(
    private val modelPackManager: OfflineModelPackManager
) : SpeechEngine {

    override val engineId: String = "sherpa_onnx_indic_conformer"
    override val isOfflineCapable: Boolean = true

    override fun isAvailable(): Boolean {
        return modelPackManager.getStatus(OfflineModelPackManager.INDIC_CONFORMER_MULTILINGUAL_INT8).isInstalled
    }

    override fun startListening(
        languageTag: String,
        onState: (SpeechEngineState) -> Unit,
        onResult: (SpeechEngineResult) -> Unit
    ) {
        onState(SpeechEngineState.MODEL_UNAVAILABLE)
        onResult(
            SpeechEngineResult.Error(
                message = "Offline sherpa-onnx model pack is not installed yet. Using manual/system fallback.",
                isOfflinePackMissing = true
            )
        )
    }

    override fun stopListening() {}
    override fun release() {}
}
