package com.swiffle.app.ui.chat

import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.swiffle.app.ai.SwifflePilotConfig
import com.swiffle.app.ui.canvas.SwiffleChatMessage
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val CHAT_IMAGE_PROMPT_LIMIT = 1000
private const val MAX_CHAT_IMAGE_BYTES = 8 * 1024 * 1024
private const val MAX_SIDE = 4096
private val imageClient = OkHttpClient.Builder()
    .callTimeout(120, TimeUnit.SECONDS)
    .readTimeout(120, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

private fun imageDir(context: Context) = File(context.noBackupFilesDir, "chat-images")

private fun safeImageFile(context: Context, name: String): File? {
    val id = name.substringBeforeLast('.')
    if (name.substringAfterLast('.') !in setOf("jpg", "png")) return null
    if (runCatching { UUID.fromString(id).toString() }.getOrNull() != id) return null
    return File(imageDir(context), name)
}

internal fun deleteChatImage(context: Context, name: String?) {
    name?.let { safeImageFile(context, it)?.delete() }
}

internal class ChatImageFailure(message: String, val canRetry: Boolean = true) : IOException(message)

internal suspend fun generateChatImage(context: Context, prompt: String, requestId: String): String {
    val baseUrl = SwifflePilotConfig.endpoint(context).trim().toHttpUrlOrNull()
    val token = SwifflePilotConfig.token(context).trim()
    if (baseUrl == null || !baseUrl.isHttps || baseUrl.query != null || baseUrl.fragment != null ||
        baseUrl.username.isNotEmpty() || baseUrl.password.isNotEmpty() ||
        baseUrl.encodedPath != "/" || token.isEmpty()
    ) {
        throw ChatImageFailure("Set up the Swiffle AI pilot URL and invite token in Settings, then retry.")
    }
    require(prompt.isNotBlank() && prompt.length <= CHAT_IMAGE_PROMPT_LIMIT)
    val url = baseUrl.newBuilder().addPathSegments("v1/images").build()
    val body = JSONObject().put("prompt", prompt).put("requestId", requestId)
    val request = Request.Builder().url(url)
        .header("Authorization", "Bearer $token")
        .header("Accept", "image/jpeg, image/png")
        .post(body.toString().toRequestBody("application/json".toMediaType()))
        .build()
    val (extension, bytes) = suspendCancellableCoroutine<Pair<String, ByteArray>> { continuation ->
        val call = imageClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (!it.isSuccessful) throw when (it.code) {
                            401, 403 -> ChatImageFailure("The pilot invite was rejected. Check your invite token and retry.")
                            409 -> ChatImageFailure("This image request was already submitted. A retry uses a new pilot request.")
                            429 -> ChatImageFailure("Image generation limit reached. Try again when your allowance resets.")
                            else -> ChatImageFailure("Image generation is currently unavailable. Try again later.")
                        }
                        val ext = when (it.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()) {
                            "image/jpeg" -> "jpg"
                            "image/png" -> "png"
                            else -> throw ChatImageFailure("The image service did not return a supported image.")
                        }
                        val responseBody = it.body ?: throw ChatImageFailure("No image was returned.")
                        if (responseBody.contentLength() > MAX_CHAT_IMAGE_BYTES) {
                            throw ChatImageFailure("The image exceeds Swiffle's download limit.", canRetry = false)
                        }
                        val source = responseBody.source()
                        if (source.request(MAX_CHAT_IMAGE_BYTES.toLong() + 1L)) {
                            throw ChatImageFailure("The image exceeds Swiffle's download limit.", canRetry = false)
                        }
                        val data = source.readByteArray()
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                        val expectedMime = if (ext == "png") "image/png" else "image/jpeg"
                        if (bounds.outMimeType != expectedMime ||
                            bounds.outWidth !in 1..MAX_SIDE || bounds.outHeight !in 1..MAX_SIDE
                        ) {
                            throw ChatImageFailure("The service returned an invalid or oversized image.", canRetry = false)
                        }
                        if (continuation.isActive) continuation.resume(ext to data)
                    }
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }

    return withContext(Dispatchers.IO) {
        val fileName = "$requestId.$extension"
        val file = safeImageFile(context, fileName) ?: throw ChatImageFailure("Could not save this image.", false)
        val dir = imageDir(context)
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("Image directory unavailable")
        val temporary = File.createTempFile("swiffle-image-", ".tmp", dir)
        try {
            temporary.writeBytes(bytes)
            if (!temporary.renameTo(file)) throw IOException("Image could not be moved")
            fileName
        } finally {
            temporary.delete()
        }
    }
}

@Composable
internal fun ChatGeneratedImageCard(
    message: SwiffleChatMessage,
    canRetry: Boolean,
    previousReply: String?,
    onRetry: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = message.generatedImageFile?.let { safeImageFile(context, it) }?.takeIf { it.isFile }
    val mimeType = if (file?.extension == "png") "image/png" else "image/jpeg"
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { uri ->
        if (uri == null || file == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        file.inputStream().use { it.copyTo(output) }
                        true
                    } ?: false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            }
            Toast.makeText(context, if (saved) "Image saved." else "Could not save the image.", Toast.LENGTH_SHORT).show()
        }
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null || file == null || previousReply.isNullOrBlank()) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = try {
                withContext(Dispatchers.IO) {
                    val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: throw IOException("Image unreadable")
                    try {
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                            writeChatPdf(previousReply, it, bitmap)
                        }
                        true
                    } finally {
                        bitmap.recycle()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            Toast.makeText(context, if (saved) "Illustrated reply saved." else "Could not save the PDF.", Toast.LENGTH_SHORT).show()
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp).testTag("chat_image_result"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when {
            message.isImagePending -> {
                CircularProgressIndicator(strokeWidth = 2.dp)
                Text("Creating image…", color = MaterialTheme.colorScheme.onSurface)
            }
            file != null -> {
                AsyncImage(
                    model = file,
                    contentDescription = "Generated image: ${message.generatedImagePrompt}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(16.dp))
                )
                TextButton(onClick = { save.launch("Swiffle-${message.id.take(8)}.${file.extension}") }) {
                    Text("Save image")
                }
                if (!previousReply.isNullOrBlank()) {
                    TextButton(onClick = { savePdf.launch("Swiffle-reply-with-image-${message.id.take(8)}.pdf") }) {
                        Text("Save previous reply + image as PDF")
                    }
                }
            }
            else -> {
                Text(
                    if (message.generatedImageFile != null) "The local image is no longer available." else message.text,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (canRetry && !message.disableImageRetry) {
                    TextButton(onClick = onRetry) { Text("Retry image") }
                }
            }
        }
    }
}
