package com.example.data.notifications

import android.util.Log
import com.example.data.config.BackendConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Triggers server-side FCM HTTP v1 message notifications via the Cloudflare Worker
 * (`/message-notify`) after a message document is written to Firestore.
 *
 * Security:
 * - Sends only `{ conversationId, messageId }` plus the sender's Firebase ID token.
 * - The Worker independently reads Firestore to verify sender identity, membership,
 *   recipient mute/block/preview/channel preferences, and dispatches FCM.
 * - No service account keys ever touch the Android app.
 */
object MessagePushNotifier {
    private const val TAG = "MessagePushNotifier"

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    suspend fun notifyNewMessage(conversationId: String, messageId: String) {
        if (!BackendConfig.LEGACY_WORKER_PUSH_ENABLED) return
        val endpoint = BackendConfig.messageNotifyUrl()
        if (endpoint.isBlank() || conversationId.isBlank() || messageId.isBlank()) return

        val user = Firebase.auth.currentUser ?: return
        val idToken = runCatching { user.getIdToken(false).await().token }
            .getOrNull()
            .orEmpty()
        if (idToken.isBlank()) return

        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("conversationId", conversationId)
                    put("messageId", messageId)
                }.toString()

                val request = Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $idToken")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.d(TAG, "Message push returned HTTP ${response.code}.")
                    }
                }
            }.onFailure { err ->
                Log.d(TAG, "Message push skipped: ${err.javaClass.simpleName}")
            }
        }
    }
}
