package com.swiffle.app.ai.offline

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface OfflineModelState {
    data object NotDownloaded : OfflineModelState
    data object Checking : OfflineModelState
    data class Downloading(val progressPercent: Float, val bytesDownloaded: Long, val totalBytes: Long) : OfflineModelState
    data class Ready(val modelFile: File, val sizeBytes: Long) : OfflineModelState
    data class Error(val message: String) : OfflineModelState
}

/** Downloads the pinned official model and marks Ready only after native inference succeeds. */
class SwiffleOfflineModels(context: Context) {
    private val appContext = context.applicationContext

    companion object {
        private val downloadScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        private var activeDownloadJob: Job? = null
        private val sharedState = MutableStateFlow<OfflineModelState>(OfflineModelState.NotDownloaded)

        // Google's LiteRT Community release; Apache-2.0, text-only portable CPU model.
        const val EXPECTED_FILE_NAME = "embeddinggemma-2-text-270m.litertlm"
        const val EXPECTED_SIZE_BYTES = 164_626_432L
        const val EXPECTED_SHA256 = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb"
        const val GEMMA_DOWNLOAD_URL =
            "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/" +
                "9be6e8b90982095dc05c2bd162e4b954ee4dbac7/" + EXPECTED_FILE_NAME

        private val httpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    val modelState: StateFlow<OfflineModelState> = sharedState.asStateFlow()

    /** Called when the user opens Advanced AI, not on every cloud AI request. */
    fun checkExistingModel() {
        synchronized(downloadScope) {
            if (activeDownloadJob?.isActive == true) return
            val model = getModelFile()
            if (!model.isFile) {
                sharedState.value = OfflineModelState.NotDownloaded
                return
            }
            if (sharedState.value is OfflineModelState.Ready && model.length() == EXPECTED_SIZE_BYTES) return
            sharedState.value = OfflineModelState.Checking
            activeDownloadJob = downloadScope.launch {
                sharedState.value = try {
                    verifyModel(model)
                    OfflineModelState.Ready(model, model.length())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: LinkageError) {
                    OfflineModelState.Error("On-device encoding is not supported on this device.")
                } catch (_: Exception) {
                    OfflineModelState.Error("The local model could not be verified. Try downloading it again.")
                }
            }
        }
    }

    fun getModelFile(): File = modelFile(appContext)

    fun startBackgroundDownload() {
        synchronized(downloadScope) {
            if (activeDownloadJob?.isActive == true) return
            sharedState.value = OfflineModelState.Downloading(0f, 0L, EXPECTED_SIZE_BYTES)
            activeDownloadJob = downloadScope.launch { downloadModel() }
        }
    }

    fun cancelDownload() {
        synchronized(downloadScope) {
            activeDownloadJob?.cancel()
            // Keep the job until it releases the staging file.
            sharedState.value = OfflineModelState.NotDownloaded
        }
    }

    @OptIn(InternalCoroutinesApi::class)
    suspend fun downloadModel(): Result<File> = withContext(Dispatchers.IO) {
        val model = getModelFile()
        val directory = model.parentFile ?: throw IllegalStateException("No model directory")
        val part = File(directory, "embeddinggemma-2-text-270m.download.litertlm")
        try {
            if (!directory.isDirectory && !directory.mkdirs()) error("Unable to create model directory.")
            if (directory.usableSpace in 1L..(EXPECTED_SIZE_BYTES + 16L * 1024 * 1024)) {
                error("Free up at least 175 MiB before downloading the on-device model.")
            }
            val request = Request.Builder().url(GEMMA_DOWNLOAD_URL).build()
            val call = httpClient.newCall(request)
            val cancel = currentCoroutineContext().job.invokeOnCompletion(
                onCancelling = true, invokeImmediately = true
            ) { cause -> if (cause != null) call.cancel() }
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                var bytes = 0L
                var lastProgress = 0L
                call.execute().use { response ->
                    if (!response.isSuccessful) error("Model download failed (HTTP ${response.code}). Try again.")
                    val body = response.body ?: error("Empty response from the model host.")
                    if (body.contentLength() >= 0 && body.contentLength() != EXPECTED_SIZE_BYTES) {
                        error("Unexpected download size. Try again.")
                    }
                    body.byteStream().use { input ->
                        part.outputStream().buffered().use { output ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                bytes += count
                                if (bytes > EXPECTED_SIZE_BYTES) error("Downloaded model exceeds its expected size.")
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                                if (bytes - lastProgress >= 512 * 1024 || bytes == EXPECTED_SIZE_BYTES) {
                                    sharedState.value = OfflineModelState.Downloading(
                                        bytes.toFloat() / EXPECTED_SIZE_BYTES, bytes, EXPECTED_SIZE_BYTES
                                    )
                                    lastProgress = bytes
                                }
                            }
                        }
                    }
                }
                if (bytes != EXPECTED_SIZE_BYTES || digest.digest().toHex() != EXPECTED_SHA256) {
                    error("Downloaded model failed its integrity check. Try again.")
                }
            } finally {
                cancel.dispose()
            }

            currentCoroutineContext().ensureActive()
            sharedState.value = OfflineModelState.Checking
            Gemma2Runtime.probe(part)
            currentCoroutineContext().ensureActive()
            if (!part.renameTo(model)) error("Unable to install the verified model.")
            sharedState.value = OfflineModelState.Ready(model, model.length())
            Result.success(model)
        } catch (e: CancellationException) {
            sharedState.value = OfflineModelState.NotDownloaded
            throw e
        } catch (e: LinkageError) {
            sharedState.value = OfflineModelState.Error("On-device encoding is not supported on this device.")
            Result.failure(e)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val message = (e as? IllegalStateException)?.message
                ?.takeIf { it.startsWith("Free up") || it.startsWith("Model download") ||
                    it.startsWith("Downloaded model") || it.startsWith("Unexpected download") }
                ?: "The on-device model could not be downloaded or started. Try again."
            sharedState.value = OfflineModelState.Error(message)
            Result.failure(e)
        } finally {
            part.delete()
        }
    }

    fun deleteModel(): Boolean {
        synchronized(downloadScope) {
            if (activeDownloadJob?.isActive == true) return false
            val target = getModelFile()
            val deleted = !target.exists() || target.delete()
            if (deleted) sharedState.value = OfflineModelState.NotDownloaded
            return deleted
        }
    }

    internal fun reportEncoderFailure() {
        val status = sharedState.value
        if (status is OfflineModelState.Ready || status is OfflineModelState.NotDownloaded) {
            sharedState.value = OfflineModelState.Error("On-device encoding failed. Using keyword search.")
        }
    }

    private fun verifyModel(file: File) {
        check(file.length() == EXPECTED_SIZE_BYTES)
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        check(hash.digest().toHex() == EXPECTED_SHA256)
        Gemma2Runtime.probe(file)
    }
}

internal fun modelFile(context: Context): File =
    File(File(context.applicationContext.filesDir, "swiffle_models"), SwiffleOfflineModels.EXPECTED_FILE_NAME)

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
