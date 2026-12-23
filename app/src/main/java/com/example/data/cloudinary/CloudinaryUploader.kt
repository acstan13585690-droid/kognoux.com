package com.example.data.cloudinary

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.BuildConfig
import com.example.data.config.BackendConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class CloudinaryUploadResult(
    val secureUrl: String,
    val publicId: String,
    val resourceType: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

/**
 * Signed Cloudinary upload client.
 *
 * SECURITY:
 * - CLOUDINARY_API_SECRET is NEVER stored or referenced in Android client code.
 * - Requests a short-lived upload signature from CLOUDINARY_SIGNATURE_ENDPOINT
 *   with the caller's Firebase ID token attached as a Bearer header.
 * - Streams file bytes directly from ContentResolver (no full-file readBytes OOM).
 */
class CloudinaryUploader(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build(),
) {
    val isConfigured: Boolean
        get() = readSignatureEndpoint().isNotBlank()

    fun missingConfigDescription(): String {
        return "Cloudinary upload backend is not deployed yet. Deploy the cardless Cloudflare Worker (/worker) and set BACKEND_BASE_URL (CLOUDINARY_API_SECRET stays on the backend only)."
    }

    private fun readCloudName(): String =
        BuildConfig.CLOUDINARY_CLOUD_NAME.trim().trim('"').takeUnless { it.startsWith("YOUR_") }.orEmpty()

    private fun readApiKey(): String =
        BuildConfig.CLOUDINARY_API_KEY.trim().trim('"').takeUnless { it.startsWith("YOUR_") }.orEmpty()

    private fun readSignatureEndpoint(): String = BackendConfig.cloudinarySignatureUrl()

    suspend fun uploadUri(
        uri: Uri,
        folder: String = "pulsechat",
        resourceType: String = "auto",
        onProgress: (Float) -> Unit = {},
    ): Result<CloudinaryUploadResult> = withContext(Dispatchers.IO) {
        try {
            val cloudName = readCloudName()
            val sigEndpoint = readSignatureEndpoint()
            if (sigEndpoint.isBlank()) {
                return@withContext Result.failure(IllegalStateException(missingConfigDescription()))
            }
            if (!sigEndpoint.startsWith("https://")) {
                return@withContext Result.failure(
                    IllegalStateException("CLOUDINARY_SIGNATURE_ENDPOINT must use HTTPS.")
                )
            }

            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri) ?: "application/octet-stream"
            val (fileName, queriedSize) = queryFileMeta(uri)

            // Verify the stream is readable before calling the signing endpoint
            val verifiedSize = if (queriedSize > 0L) {
                queriedSize
            } else {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it > 0L } ?: -1L
            }

            val idToken = runCatching {
                Firebase.auth.currentUser?.getIdToken(false)?.await()?.token
            }.getOrNull()

            // 1. Request short-lived signed upload parameters from secure backend
            val sigPayload = JSONObject().apply {
                put("folder", folder)
                put("resourceType", resourceType)
            }.toString()

            val sigRequestBuilder = Request.Builder()
                .url(sigEndpoint)
                .post(sigPayload.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
            if (!idToken.isNullOrBlank()) {
                sigRequestBuilder.header("Authorization", "Bearer $idToken")
            }

            val sigJson = httpClient.newCall(sigRequestBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string()?.take(200).orEmpty()
                    return@withContext Result.failure(
                        IOException("Signature server returned HTTP ${resp.code}${if (errText.isNotBlank()) ": $errText" else "."}")
                    )
                }
                JSONObject(resp.body?.string().orEmpty())
            }

            val signature = sigJson.optString("signature")
            val timestamp = sigJson.optString("timestamp")
            val apiKey = sigJson.optString("api_key").ifBlank { readApiKey() }
            val resolvedCloud = sigJson.optString("cloud_name").ifBlank { cloudName }
            if (signature.isBlank() || timestamp.isBlank() || apiKey.isBlank() || resolvedCloud.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Backend signature response is missing signature, timestamp, api_key, or cloud_name.")
                )
            }

            // 2. Stream directly to Cloudinary HTTPS API with real byte progress reporting
            val streamingBody = object : RequestBody() {
                override fun contentType() = mimeType.toMediaTypeOrNull()
                override fun contentLength(): Long = verifiedSize
                override fun writeTo(sink: BufferedSink) {
                    val input = resolver.openInputStream(uri)
                        ?: throw IOException("Could not open selected file for upload.")
                    input.use { stream ->
                        val buffer = ByteArray(16 * 1024)
                        var uploaded = 0L
                        while (true) {
                            val read = stream.read(buffer)
                            if (read == -1) break
                            sink.write(buffer, 0, read)
                            uploaded += read
                            if (verifiedSize > 0L) {
                                onProgress((uploaded.toFloat() / verifiedSize).coerceIn(0f, 0.99f))
                            } else {
                                onProgress(0.5f)
                            }
                        }
                    }
                }
            }

            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", fileName, streamingBody)
                .addFormDataPart("api_key", apiKey)
                .addFormDataPart("timestamp", timestamp)
                .addFormDataPart("signature", signature)
                .addFormDataPart("folder", folder)
                .build()

            val uploadUrl = "https://api.cloudinary.com/v1_1/$resolvedCloud/$resourceType/upload"
            val uploadRequest = Request.Builder()
                .url(uploadUrl)
                .post(multipart)
                .build()

            val resultJson = httpClient.newCall(uploadRequest).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string()?.take(240).orEmpty()
                    return@withContext Result.failure(
                        IOException("Cloudinary upload failed (HTTP ${resp.code})${if (errText.isNotBlank()) ": $errText" else "."}")
                    )
                }
                JSONObject(resp.body?.string().orEmpty())
            }

            val secureUrl = resultJson.optString("secure_url")
            if (secureUrl.isBlank() || !secureUrl.startsWith("https://")) {
                return@withContext Result.failure(
                    IOException("Cloudinary response missing a valid HTTPS secure_url.")
                )
            }

            val bytesReported = resultJson.optLong("bytes", verifiedSize.coerceAtLeast(0L))
            onProgress(1f)
            Result.success(
                CloudinaryUploadResult(
                    secureUrl = secureUrl,
                    publicId = resultJson.optString("public_id"),
                    resourceType = resultJson.optString("resource_type", resourceType),
                    fileName = fileName,
                    mimeType = mimeType,
                    sizeBytes = bytesReported,
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun queryFileMeta(uri: Uri): Pair<String, Long> {
        var name = "upload_${System.currentTimeMillis()}"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }
}
