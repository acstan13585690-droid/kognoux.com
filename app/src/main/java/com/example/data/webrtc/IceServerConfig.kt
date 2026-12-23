package com.example.data.webrtc

import org.webrtc.PeerConnection

/**
 * Pure, zero-secret WebRTC STUN/TURN ICE server configuration resolver.
 *
 * - Automatically configures public Google STUN servers for immediate connectivity
 *   with zero manual environment variables required.
 * - Accepts optional short-lived TURN/TURNS relay entries issued server-side by the
 *   authenticated `turnCredentials` Cloud Function.
 * - Never embeds TURN credentials in Android source code or BuildConfig, and never
 *   invents fake TURN servers.
 */
object IceServerConfig {

    val DEFAULT_STUN_URLS: List<String> = listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302",
    )

    enum class ConnectivityMode {
        /** Automatic public STUN servers only — works on standard networks; restrictive NATs require TURN. */
        STUN_ONLY_FALLBACK,
        /** Public STUN plus server-issued ephemeral TURN/TURNS relay servers. */
        STUN_AND_TURN,
    }

    data class IceServerEntry(
        val urls: List<String>,
        val username: String = "",
        val credential: String = "",
    )

    data class ResolvedIceConfig(
        val entries: List<IceServerEntry>,
        val mode: ConnectivityMode,
        val stunUrlCount: Int,
        val turnUrlCount: Int,
    ) {
        val isTurnConfigured: Boolean get() = mode == ConnectivityMode.STUN_AND_TURN

        fun toPeerConnectionIceServers(): List<PeerConnection.IceServer> =
            entries.mapNotNull { entry ->
                if (entry.urls.isEmpty()) return@mapNotNull null
                val builder = PeerConnection.IceServer.builder(entry.urls)
                if (entry.username.isNotBlank() && entry.credential.isNotBlank()) {
                    builder.setUsername(entry.username).setPassword(entry.credential)
                }
                builder.createIceServer()
            }
    }

    /** Automatic zero-config fallback using public Google STUN servers. */
    fun defaultStunOnly(): ResolvedIceConfig = resolve()

    /**
     * Merges optional server-provided STUN/TURN entries on top of the automatic STUN defaults.
     * Invalid URLs, placeholders, and incomplete TURN credentials are silently rejected.
     */
    fun resolve(
        remoteIceEntries: List<IceServerEntry> = emptyList(),
    ): ResolvedIceConfig {
        val stunUrls = LinkedHashSet<String>()
        val validTurnEntries = mutableListOf<IceServerEntry>()

        remoteIceEntries.forEach { entry ->
            val cleanedUrls = entry.urls.map(::cleanValue).filter { it.isNotEmpty() }
            val entryStunUrls = cleanedUrls.filter(::isValidStunUrl)
            val entryTurnUrls = cleanedUrls.filter(::isValidTurnUrl)
            stunUrls.addAll(entryStunUrls)

            val user = cleanValue(entry.username)
            val cred = cleanValue(entry.credential)
            if (entryTurnUrls.isNotEmpty() && user.isNotEmpty() && cred.isNotEmpty()) {
                validTurnEntries.add(
                    IceServerEntry(
                        urls = entryTurnUrls.distinct(),
                        username = user,
                        credential = cred,
                    )
                )
            }
        }

        if (stunUrls.isEmpty()) {
            stunUrls.addAll(DEFAULT_STUN_URLS)
        }

        val entries = mutableListOf<IceServerEntry>()
        stunUrls.forEach { url ->
            entries.add(IceServerEntry(urls = listOf(url)))
        }
        entries.addAll(validTurnEntries)

        val turnUrlCount = validTurnEntries.sumOf { it.urls.size }
        val mode = if (turnUrlCount > 0) {
            ConnectivityMode.STUN_AND_TURN
        } else {
            ConnectivityMode.STUN_ONLY_FALLBACK
        }

        return ResolvedIceConfig(
            entries = entries,
            mode = mode,
            stunUrlCount = stunUrls.size,
            turnUrlCount = turnUrlCount,
        )
    }

    private fun cleanValue(raw: String?): String {
        val cleaned = raw.orEmpty().trim().trim('"').trim('\'').trim()
        if (cleaned.isEmpty()) return ""
        val upper = cleaned.uppercase()
        if (upper.startsWith("YOUR_") ||
            upper.startsWith("REPLACE_") ||
            upper.startsWith("CHANGE_ME") ||
            (cleaned.startsWith("<") && cleaned.endsWith(">"))
        ) {
            return ""
        }
        return cleaned
    }

    private fun isValidStunUrl(url: String): Boolean =
        url.startsWith("stun:", ignoreCase = true) || url.startsWith("stuns:", ignoreCase = true)

    private fun isValidTurnUrl(url: String): Boolean =
        url.startsWith("turn:", ignoreCase = true) || url.startsWith("turns:", ignoreCase = true)
}
