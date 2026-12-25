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
 * Triggers server-side FCM HTTP v1 incoming-call and call-cancellation pushes via
 * the cardless Cloudflare Worker (`/call-notify`) instead of Firebase Blaze triggers.
 *
 * Security:
 * - Sends only `{ callId, type, status }` plus the caller's Firebase ID token.
 * - The Worker independently reads `calls/{callId}` from Firestore and verifies
 *   participant authorization before dispatching FCM to the real recipient.
 * - No FCM service account keys ever touch the Android app.
 */
object CallPushNotifier {
    private const val TAG = "CallPushNotifier"

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    suspend fun notifyIncomingCall(callId: String) {
        dispatch(callId = callId, type = "incoming_call", status = "RINGING")
    }

    suspend fun notifyCallCancelled(callId: String, status: String) {
        dispatch(callId = callId, type = "call_cancelled", status = status)
    }

    private suspend fun dispatch(callId: String, type: String, status: String) {
        if (!BackendConfig.LEGACY_WORKER_PUSH_ENABLED) return
        val endpoint = BackendConfig.callNotifyUrl()
        if (endpoint.isBlank() || callId.isBlank()) return

        val user = Firebase.auth.currentUser ?: return
        val idToken = runCatching { user.getIdToken(false).await().token }
            .getOrNull()
            .orEmpty()
        if (idToken.isBlank()) return

        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("callId", callId)
                    put("type", type)
                    put("status", status)
                }.toString()

                val request = Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $idToken")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.d(TAG, "Call push ($type) returned HTTP ${response.code}.")
                    }
                }
            }.onFailure { err ->
                Log.d(TAG, "Call push ($type) skipped: ${err.javaClass.simpleName}")
            }
        }
    }
}
