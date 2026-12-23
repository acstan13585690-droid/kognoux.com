package com.example.data.config

import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.app

/**
 * Single source of truth for non-secret backend API routes.
 *
 * - Prefers the cardless Cloudflare Workers Free URL (`BuildConfig.BACKEND_BASE_URL`)
 *   so no Firebase Blaze billing or bank card is required.
 * - Falls back to the standard Firebase Cloud Functions URL only when `BACKEND_BASE_URL`
 *   is unset/placeholder.
 * - Never embeds API secrets, service account keys, or TURN credentials.
 */
object BackendConfig {
    private const val DEFAULT_FUNCTIONS_REGION = "us-central1"

    fun workerBaseUrl(): String = cleanHttpsBase(BuildConfig.BACKEND_BASE_URL)

    fun cloudinarySignatureUrl(): String {
        val explicit = cleanUrl(BuildConfig.CLOUDINARY_SIGNATURE_ENDPOINT)
        if (explicit.startsWith("https://")) return explicit
        val base = workerBaseUrl()
        if (base.isNotEmpty()) return "$base/cloudinary-signature"
        return firebaseFunctionUrl("cloudinarySignature")
    }

    fun callNotifyUrl(): String {
        val base = workerBaseUrl()
        return if (base.isNotEmpty()) "$base/call-notify" else ""
    }

    fun turnCredentialsUrl(): String {
        val base = workerBaseUrl()
        if (base.isNotEmpty()) return "$base/turn-credentials"
        return firebaseFunctionUrl("turnCredentials")
    }

    private fun firebaseFunctionUrl(functionName: String): String {
        val projectId = runCatching { Firebase.app.options.projectId }.getOrNull().orEmpty().trim()
        return if (projectId.isNotEmpty()) {
            "https://$DEFAULT_FUNCTIONS_REGION-$projectId.cloudfunctions.net/$functionName"
        } else ""
    }

    private fun cleanHttpsBase(raw: String?): String {
        val cleaned = cleanUrl(raw).trimEnd('/')
        return if (cleaned.startsWith("https://")) cleaned else ""
    }

    private fun cleanUrl(raw: String?): String {
        val cleaned = raw.orEmpty().trim().trim('"').trim('\'').trim()
        if (cleaned.isEmpty()) return ""
        val upper = cleaned.uppercase()
        if (upper.startsWith("YOUR_") || upper.startsWith("REPLACE_")) return ""
        return cleaned
    }
}
