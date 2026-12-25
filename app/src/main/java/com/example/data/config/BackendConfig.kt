package com.example.data.config

import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.app
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Single source of truth for non-secret backend API routes.
 *
 * - Prefers the cardless Cloudflare Workers Free URL (`BuildConfig.BACKEND_BASE_URL`)
 *   so no Firebase Blaze billing or bank card is required.
 * - Strictly validates every URL with OkHttp `toHttpUrlOrNull()` and requires `https://`
 *   so malformed env entries (such as `CLOUDINARY_URL=cloudinary://...` or placeholders)
 *   can never be passed into OkHttp.
 * - Falls back to the standard Firebase Cloud Functions URL only when `BACKEND_BASE_URL`
 *   is unset/invalid.
 * - Never embeds API secrets, service account keys, or TURN credentials.
 */
object BackendConfig {
    private const val DEFAULT_FUNCTIONS_REGION = "us-central1"
    internal const val DEFAULT_BACKEND_BASE_URL = "https://kognoux-com.acstan13585690.workers.dev"

    /**
     * Enabled so Firebase Spark (no Blaze billing / no card) routes incoming-call FCM
     * pushes (`/call-notify`) and message pushes (`/message-notify`) through the
     * Cloudflare Worker `kognoux-com` backend once its keyless Google auth is configured.
     */
    const val LEGACY_WORKER_PUSH_ENABLED = true

    fun workerBaseUrl(): String =
        cleanHttpsBase(BuildConfig.BACKEND_BASE_URL).ifEmpty { DEFAULT_BACKEND_BASE_URL }

    fun cloudinarySignatureUrl(): String {
        val projectId = runCatching { Firebase.app.options.projectId }.getOrNull().orEmpty().trim()
        return resolveCloudinarySignatureUrl(
            backendBaseUrl = workerBaseUrl(),
            explicitEndpoint = BuildConfig.CLOUDINARY_SIGNATURE_ENDPOINT,
            fallbackProjectId = projectId,
        )
    }

    fun callNotifyUrl(): String = resolveWorkerRoute(workerBaseUrl(), "call-notify")

    fun messageNotifyUrl(): String = resolveWorkerRoute(workerBaseUrl(), "message-notify")

    fun turnCredentialsUrl(): String {
        val workerRoute = resolveWorkerRoute(workerBaseUrl(), "turn-credentials")
        if (workerRoute.isNotEmpty()) return workerRoute
        val projectId = runCatching { Firebase.app.options.projectId }.getOrNull().orEmpty().trim()
        return firebaseFunctionUrl("turnCredentials", projectId)
    }

    internal fun resolveCloudinarySignatureUrl(
        backendBaseUrl: String?,
        explicitEndpoint: String?,
        fallbackProjectId: String = "",
    ): String {
        // Always prefer the configured Cloudflare Worker URL so stale/malformed
        // CLOUDINARY_SIGNATURE_ENDPOINT overrides cannot break signed uploads.
        val workerRoute = resolveWorkerRoute(backendBaseUrl, "cloudinary-signature")
        if (workerRoute.isNotEmpty()) return workerRoute

        val explicit = cleanHttpsUrl(explicitEndpoint)
        if (explicit.isNotEmpty()) return explicit

        return firebaseFunctionUrl("cloudinarySignature", fallbackProjectId)
    }

    internal fun resolveWorkerRoute(backendBaseUrl: String?, pathSegment: String): String {
        val base = cleanHttpsBase(backendBaseUrl)
        if (base.isEmpty()) return ""
        val cleanPath = pathSegment.trim().trimStart('/')
        return cleanHttpsUrl("$base/$cleanPath")
    }

    private fun firebaseFunctionUrl(functionName: String, projectId: String): String {
        val cleanProject = projectId.trim()
        return if (cleanProject.isNotEmpty()) {
            cleanHttpsUrl("https://$DEFAULT_FUNCTIONS_REGION-$cleanProject.cloudfunctions.net/$functionName")
        } else ""
    }

    private val ONESIGNAL_UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    fun oneSignalAppId(): String = cleanOneSignalAppId(BuildConfig.ONESIGNAL_APP_ID)

    internal fun cleanOneSignalAppId(raw: String?): String {
        val cleaned = raw.orEmpty().trim().trim('"').trim('\'').trim()
        if (cleaned.isEmpty()) return ""
        val upper = cleaned.uppercase()
        if (upper.startsWith("YOUR_") || upper.startsWith("REPLACE_")) return ""
        return if (ONESIGNAL_UUID_REGEX.matches(cleaned)) cleaned else ""
    }

    internal fun cleanHttpsBase(raw: String?): String = cleanHttpsUrl(raw).trimEnd('/')

    internal fun cleanHttpsUrl(raw: String?): String {
        val cleaned = raw.orEmpty().trim().trim('"').trim('\'').trim()
        if (cleaned.isEmpty()) return ""
        val upper = cleaned.uppercase()
        if (upper.startsWith("YOUR_") || upper.startsWith("REPLACE_")) return ""
        // Reject env-assignment strings or non-HTTP schemes like "CLOUDINARY_URL=cloudinary://..."
        if (cleaned.contains(' ') || cleaned.contains('<') || cleaned.contains('>')) return ""
        if (!cleaned.startsWith("https://", ignoreCase = true)) return ""
        val parsed = cleaned.toHttpUrlOrNull() ?: return ""
        if (parsed.scheme != "https" || parsed.host.isBlank()) return ""
        return cleaned
    }
}
