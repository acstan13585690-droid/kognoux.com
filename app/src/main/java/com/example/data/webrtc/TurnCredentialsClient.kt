package com.example.data.webrtc

import android.util.Log
import com.example.data.config.BackendConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Automatically fetches short-lived HMAC-SHA1 TURN credentials from the project's
 * Firebase Cloud Function (`turnCredentials`) using the signed-in user's ID token.
 *
 * - Never ships TURN secrets or static credentials inside the Android app.
 * - Uses a short network timeout and silently falls back to an empty list (triggering
 *   automatic public Google STUN fallback) when the backend endpoint is not deployed yet
 *   or returns `stunOnly: true`.
 */
object TurnCredentialsClient {
    private const val TAG = "TurnCredentialsClient"
    private const val DEFAULT_REGION = "us-central1"
    private const val REFRESH_BUFFER_MILLIS = 5 * 60 * 1000L

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedEntries: List<IceServerConfig.IceServerEntry> = emptyList()

    @Volatile
    private var cacheExpiresAtMillis: Long = 0L

    suspend fun fetchIceServerEntries(): List<IceServerConfig.IceServerEntry> {
        val now = System.currentTimeMillis()
        if (cachedEntries.isNotEmpty() && now < cacheExpiresAtMillis) {
            return cachedEntries
        }

        val user = Firebase.auth.currentUser ?: return emptyList()
        val endpointUrl = BackendConfig.turnCredentialsUrl()
        if (endpointUrl.isBlank()) return emptyList()

        val idToken = runCatching { user.getIdToken(false).await().token }
            .getOrNull()
            .orEmpty()
        if (idToken.isEmpty()) return emptyList()

        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(endpointUrl)
                    .header("Authorization", "Bearer $idToken")
                    .get()
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.d(TAG, "TURN endpoint unavailable (HTTP ${response.code}); using public STUN fallback.")
                        return@withContext emptyList()
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) return@withContext emptyList()

                    val json = JSONObject(body)
                    val stunOnly = json.optBoolean("stunOnly", true)
                    val ttlSeconds = json.optLong("ttlSeconds", 0L)
                    val serversArray = json.optJSONArray("iceServers") ?: return@withContext emptyList()

                    val parsed = mutableListOf<IceServerConfig.IceServerEntry>()
                    for (i in 0 until serversArray.length()) {
                        val obj = serversArray.optJSONObject(i) ?: continue
                        val urlsArray = obj.optJSONArray("urls") ?: continue
                        val urls = mutableListOf<String>()
                        for (j in 0 until urlsArray.length()) {
                            val u = urlsArray.optString(j).trim()
                            if (u.isNotEmpty()) urls.add(u)
                        }
                        if (urls.isNotEmpty()) {
                            parsed.add(
                                IceServerConfig.IceServerEntry(
                                    urls = urls,
                                    username = obj.optString("username", ""),
                                    credential = obj.optString("credential", ""),
                                )
                            )
                        }
                    }

                    if (!stunOnly && ttlSeconds > 0L && parsed.any { it.username.isNotBlank() && it.credential.isNotBlank() }) {
                        cachedEntries = parsed
                        cacheExpiresAtMillis = System.currentTimeMillis() +
                            (ttlSeconds * 1000L - REFRESH_BUFFER_MILLIS).coerceAtLeast(60_000L)
                    }
                    parsed
                }
            }.getOrElse { err ->
                Log.d(TAG, "TURN credential fetch skipped (${err.javaClass.simpleName}); using public STUN fallback.")
                emptyList()
            }
        }
    }
}
