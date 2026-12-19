package com.promptpix.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Storage- and data-conscious model installer.
 *
 * Models are never bundled or downloaded automatically. Call install() only after
 * the user explicitly selects a model and accepts its size/licence disclosure.
 * Downloads are restricted to an unmetered connection (normally Wi-Fi).
 */
data class LeanModelSpec(
    val id: String,
    val displayName: String,
    val downloadUrl: String,
    val expectedBytes: Long,
    val sha256: String,
    val licenceName: String,
    val licenceUrl: String,
    val fileName: String = "$id.tflite"
) {
    init {
        require(fileName.matches(Regex("[A-Za-z0-9._-]{1,96}")) && !fileName.startsWith("."))
        require(id.matches(Regex("[a-z0-9_-]{1,64}")))
        require(downloadUrl.startsWith("https://")) { "Model downloads must use HTTPS." }
        require(expectedBytes > 0)
        require(sha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "A pinned SHA-256 checksum is required before a model can be installed."
        }
        require(licenceName.isNotBlank() && licenceUrl.startsWith("https://"))
    }
}

data class LeanModelInstallResult(val file: File, val bytesWritten: Long, val sha256: String)

class LeanModelPackStore(context: Context) {
    private val appContext = context.applicationContext
    private val modelDirectory = File(appContext.filesDir, "model-packs")

    fun installedModel(spec: LeanModelSpec): File? {
        val target = File(modelDirectory, spec.fileName)
        if (!target.isFile || target.length() != spec.expectedBytes) return null
        // install() only creates the target after its checksum passes, so large files are not re-hashed here.
        return target
    }

    fun installedBytes(): Long = modelDirectory.listFiles()
        ?.filter { it.isFile }
        ?.sumOf { it.length() } ?: 0L

    fun availableBytes(): Long = StatFs(appContext.filesDir.absolutePath).availableBytes

    fun remove(spec: LeanModelSpec): Boolean {
        val target = File(modelDirectory, spec.fileName)
        val partial = File(modelDirectory, "${spec.id}.download")
        val removedTarget = !target.exists() || target.delete()
        val removedPartial = !partial.exists() || partial.delete()
        return removedTarget && removedPartial
    }

    /**
     * Explicit, single-model download. Wi-Fi/unmetered only; validates exact size
     * and SHA-256 before atomically making the model visible to inference.
     * An interrupted download keeps its partial file and resumes next time.
     */
    suspend fun install(
        spec: LeanModelSpec,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> }
    ): LeanModelInstallResult = withContext(Dispatchers.IO) {
        installedModel(spec)?.let {
            return@withContext LeanModelInstallResult(it, it.length(), spec.sha256.lowercase())
        }
        requireUnmeteredNetwork()
        if (!modelDirectory.exists() && !modelDirectory.mkdirs()) {
            error("Could not create private model storage.")
        }
        val partial = File(modelDirectory, "${spec.id}.download")
        val target = File(modelDirectory, spec.fileName)
        if (partial.length() > spec.expectedBytes) partial.delete()
        check(availableBytes() >= spec.expectedBytes - partial.length() + MIN_FREE_SPACE_BYTES) {
            "Not enough free storage for ${spec.displayName}."
        }

        if (partial.length() < spec.expectedBytes) download(spec, partial, onProgress)
        check(partial.length() == spec.expectedBytes) { "The download stopped early. Try again to continue it." }

        val actualHash = sha256(partial) { currentCoroutineContext().ensureActive() }
        if (!actualHash.equals(spec.sha256, ignoreCase = true)) {
            partial.delete()
            error("Model checksum mismatch. The downloaded file was rejected.")
        }
        if (target.exists() && !target.delete()) error("Could not replace the old model.")
        check(partial.renameTo(target)) { "Could not finalise model installation." }
        LeanModelInstallResult(target, target.length(), actualHash)
    }

    private suspend fun download(spec: LeanModelSpec, partial: File, onProgress: (Long, Long) -> Unit) {
        val start = partial.length()
        val connection = (URL(spec.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept-Encoding", "identity")
            if (start > 0) setRequestProperty("Range", "bytes=$start-")
        }
        try {
            connection.connect()
            val code = connection.responseCode
            check(code in 200..299) { "Model download failed (HTTP $code)." }
            val resumed = start > 0 && code == HttpURLConnection.HTTP_PARTIAL
            var written = if (resumed) start else 0L
            val length = connection.contentLengthLong
            check(length <= 0 || written + length == spec.expectedBytes) {
                "Model size does not match the published manifest."
            }
            connection.inputStream.use { input ->
                FileOutputStream(partial, resumed).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var reported = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        written += count
                        check(written <= spec.expectedBytes) { "Downloaded file exceeds expected size." }
                        output.write(buffer, 0, count)
                        if (written - reported >= 1024 * 1024 || written == spec.expectedBytes) {
                            reported = written
                            onProgress(written, spec.expectedBytes)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun requireUnmeteredNetwork() {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: error("Connect to Wi-Fi before downloading a model.")
        val capabilities = manager.getNetworkCapabilities(network)
            ?: error("Network status is unavailable.")
        check(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            "No internet connection is available."
        }
        check(
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        ) {
            "To save mobile data, model downloads require unmetered Wi-Fi."
        }
    }

    private inline fun sha256(file: File, checkActive: () -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                checkActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MIN_FREE_SPACE_BYTES = 16L * 1024L * 1024L
    }
}
