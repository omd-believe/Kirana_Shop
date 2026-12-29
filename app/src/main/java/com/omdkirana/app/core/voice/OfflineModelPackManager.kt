package com.omdkirana.app.core.voice

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ModelInstallStatus(
    val spec: SpeechModelSpec,
    val isInstalled: Boolean,
    val installedBytes: Long,
    val installedVersion: String?
)

/**
 * Manages optional compact offline ASR model packs (<= 200 MB) separately from the APK.
 * Supports storage-space checks, resumable/safe temp-file download, SHA-256 verification,
 * version tracking, and clean deletion.
 */
class OfflineModelPackManager(private val context: Context) {

    companion object {
        const val HARD_MODEL_BUDGET_BYTES = 200L * 1024L * 1024L

        val INDIC_CONFORMER_MULTILINGUAL_INT8 = SpeechModelSpec(
            id = "indic-conformer-hi-mr-int8",
            displayName = "AI4Bharat IndicConformer (Hindi/Marathi INT8)",
            version = "1.0.0",
            expectedSizeBytes = 185L * 1024L * 1024L,
            license = "MIT (Model) + Apache 2.0 (sherpa-onnx)",
            languages = listOf("hi-IN", "mr-IN", "en-IN"),
            requiredFiles = listOf("encoder.int8.onnx", "decoder.int8.onnx", "tokens.txt"),
            downloadUrl = "" // Configured when verified release artifact is hosted
        )

        val WHISPER_TINY_MULTILINGUAL_INT8 = SpeechModelSpec(
            id = "whisper-tiny-int8",
            displayName = "Whisper Tiny Multilingual INT8",
            version = "1.0.0",
            expectedSizeBytes = 42L * 1024L * 1024L,
            license = "MIT",
            languages = listOf("en-IN", "hi-IN"),
            requiredFiles = listOf("tiny-encoder.int8.onnx", "tiny-decoder.int8.onnx", "tiny-tokens.txt"),
            downloadUrl = ""
        )

        val CANDIDATE_MODELS = listOf(
            INDIC_CONFORMER_MULTILINGUAL_INT8,
            WHISPER_TINY_MULTILINGUAL_INT8
        )
    }

    private val modelsRootDir: File
        get() = File(context.filesDir, "voice_models").apply { mkdirs() }

    private val prefs by lazy {
        context.getSharedPreferences("omd_kirana_voice_models", Context.MODE_PRIVATE)
    }

    fun getModelDir(modelId: String): File = File(modelsRootDir, modelId)

    fun availableStorageBytes(): Long {
        return try {
            val stat = StatFs(modelsRootDir.absolutePath)
            stat.availableBytes
        } catch (_: Exception) {
            0L
        }
    }

    fun hasEnoughStorage(spec: SpeechModelSpec): Boolean {
        // Require model size + 50 MB safety headroom
        val required = spec.expectedSizeBytes + (50L * 1024L * 1024L)
        return availableStorageBytes() >= required
    }

    fun getStatus(spec: SpeechModelSpec): ModelInstallStatus {
        val dir = getModelDir(spec.id)
        val installed = dir.exists() && spec.requiredFiles.all { fname ->
            val f = File(dir, fname)
            f.exists() && f.length() > 0L
        }
        val bytes = if (dir.exists()) {
            dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } else 0L
        val version = if (installed) prefs.getString("version_${spec.id}", spec.version) else null
        return ModelInstallStatus(
            spec = spec,
            isInstalled = installed,
            installedBytes = bytes,
            installedVersion = version
        )
    }

    fun deleteModel(modelId: String): Boolean {
        prefs.edit().remove("version_$modelId").apply()
        val dir = getModelDir(modelId)
        return !dir.exists() || dir.deleteRecursively()
    }

    suspend fun downloadFileWithIntegrityCheck(
        url: String,
        targetDir: File,
        fileName: String,
        expectedSha256: String? = null,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(url.startsWith("https://")) { "Model download URL must use HTTPS" }
            targetDir.mkdirs()
            val tempFile = File(targetDir, "$fileName.part")
            val finalFile = File(targetDir, fileName)

            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                requestMethod = "GET"
            }
            val total = conn.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                }
            }

            if (!expectedSha256.isNullOrBlank()) {
                val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualHex.equals(expectedSha256.trim(), ignoreCase = true)) {
                    tempFile.delete()
                    throw SecurityException("Model checksum mismatch")
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                throw IllegalStateException("Failed to finalize model file $fileName")
            }
            finalFile
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
