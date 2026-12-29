package com.omdkirana.app.core.voice

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Lightweight local-only audio draft recorder stored in cacheDir/voice_drafts/.
 * Used for 1-tap Replay verification on noisy bills; never uploads audio anywhere
 * and deletes temporary clips on clear cart, checkout, or cancel.
 */
class AudioRecorderHelper(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    private fun draftsDir(): File = File(context.cacheDir, "voice_drafts").apply { mkdirs() }

    fun getLastRecordedFile(): File? = currentFile?.takeIf { it.exists() && it.length() > 0L }

    fun startRecording(): File? {
        stopRecording()
        val outFile = File(draftsDir(), "last_voice.m4a")
        if (outFile.exists()) outFile.delete()
        return runCatching {
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(48_000)
            mr.setAudioSamplingRate(16_000)
            mr.setMaxDuration(15_000)
            mr.setOutputFile(outFile.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            currentFile = outFile
            outFile
        }.getOrNull()
    }

    fun stopRecording(): File? {
        recorder?.let { mr ->
            runCatching { mr.stop() }
            runCatching { mr.release() }
        }
        recorder = null
        return getLastRecordedFile()
    }

    fun release() {
        stopRecording()
    }

    companion object {
        fun replay(file: File, onError: (String) -> Unit = {}) {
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

        fun clearDrafts(context: Context) {
            val dir = File(context.cacheDir, "voice_drafts")
            if (dir.exists()) dir.deleteRecursively()
        }
    }
}
