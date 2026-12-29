package com.omdkirana.app.core.voice

enum class SpeechEngineState {
    READY,
    LISTENING,
    PROCESSING,
    MODEL_UNAVAILABLE,
    ERROR
}

data class SpeechModelSpec(
    val id: String,
    val displayName: String,
    val version: String,
    val expectedSizeBytes: Long,
    val license: String,
    val languages: List<String>,
    val requiredFiles: List<String>,
    val downloadUrl: String = ""
)

sealed class SpeechEngineResult {
    data class Partial(val transcript: String) : SpeechEngineResult()
    data class Final(
        val transcript: String,
        val confidence: Float,
        val engineId: String
    ) : SpeechEngineResult()
    data class Error(
        val message: String,
        val isOfflinePackMissing: Boolean = false
    ) : SpeechEngineResult()
}

/**
 * Replaceable speech-recognition engine abstraction.
 * Allows swapping between on-device sherpa-onnx (IndicConformer / Whisper INT8)
 * and Android's built-in SpeechRecognizer fallback without touching billing logic.
 */
interface SpeechEngine {
    val engineId: String
    val isOfflineCapable: Boolean
    fun isAvailable(): Boolean
    fun startListening(
        languageTag: String,
        onState: (SpeechEngineState) -> Unit,
        onResult: (SpeechEngineResult) -> Unit
    )
    /** Stop capturing but still deliver the result. */
    fun finishSpeaking() { stopListening() }

    fun stopListening()
    fun release()
}
