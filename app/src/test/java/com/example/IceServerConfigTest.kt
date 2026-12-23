package com.example

import com.example.data.webrtc.IceServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IceServerConfigTest {

    @Test
    fun defaultConfig_usesPublicStunServersAutomatically() {
        val resolved = IceServerConfig.defaultStunOnly()

        assertEquals(IceServerConfig.ConnectivityMode.STUN_ONLY_FALLBACK, resolved.mode)
        assertFalse(resolved.isTurnConfigured)
        assertEquals(IceServerConfig.DEFAULT_STUN_URLS.size, resolved.stunUrlCount)
        assertEquals(0, resolved.turnUrlCount)
        assertEquals(
            IceServerConfig.DEFAULT_STUN_URLS,
            resolved.entries.flatMap { it.urls },
        )
    }

    @Test
    fun placeholderAndPartialTurnEntries_areRejectedSafely() {
        val resolved = IceServerConfig.resolve(
            remoteIceEntries = listOf(
                IceServerConfig.IceServerEntry(
                    urls = listOf("turn:turn.example.com:3478?transport=udp"),
                    username = "YOUR_USER",
                    credential = "valid-pass",
                ),
                IceServerConfig.IceServerEntry(
                    urls = listOf("turn:turn.example.com:3478?transport=tcp"),
                    username = "alice",
                    credential = "   ",
                ),
                IceServerConfig.IceServerEntry(
                    urls = listOf("https://not-a-turn-server.example.com"),
                    username = "alice",
                    credential = "secret",
                ),
            )
        )

        assertEquals(IceServerConfig.ConnectivityMode.STUN_ONLY_FALLBACK, resolved.mode)
        assertEquals(0, resolved.turnUrlCount)
        assertEquals(IceServerConfig.DEFAULT_STUN_URLS.size, resolved.stunUrlCount)
    }

    @Test
    fun serverIssuedEphemeralTurnEntries_enableRelayMode() {
        val resolved = IceServerConfig.resolve(
            remoteIceEntries = listOf(
                IceServerConfig.IceServerEntry(
                    urls = listOf("stun:stun.example.com:3478"),
                ),
                IceServerConfig.IceServerEntry(
                    urls = listOf(
                        "turn:relay.example.com:3478?transport=udp",
                        "turn:relay.example.com:3478?transport=tcp",
                        "turns:relay.example.com:5349?transport=tcp",
                    ),
                    username = "1800000000:uid",
                    credential = "hmac-credential",
                ),
            ),
        )

        assertEquals(IceServerConfig.ConnectivityMode.STUN_AND_TURN, resolved.mode)
        assertTrue(resolved.isTurnConfigured)
        assertEquals(1, resolved.stunUrlCount)
        assertEquals(3, resolved.turnUrlCount)
        val turnEntry = resolved.entries.last()
        assertEquals("1800000000:uid", turnEntry.username)
        assertEquals("hmac-credential", turnEntry.credential)
    }
}
