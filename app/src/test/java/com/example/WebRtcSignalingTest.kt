package com.example

import com.example.data.webrtc.WebRtcSignalingGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class WebRtcSignalingTest {

    @Test
    fun callee_defersAnswerUntilEngineReadyAndPreventsDuplicates() {
        val guard = WebRtcSignalingGuard<String>()

        // Simulate callee accepting while PeerConnection init is still pending
        assertFalse(guard.tryBeginAnswer(hasRemoteOffer = true))
        assertEquals(WebRtcSignalingGuard.SignalState.IDLE, guard.currentAnswerState)

        // Engine initializes, but SDP offer hasn't arrived yet
        guard.markEngineReady()
        assertFalse(guard.tryBeginAnswer(hasRemoteOffer = false))

        // SDP offer arrives while engine is ready -> answer creation begins exactly once
        assertTrue(guard.tryBeginAnswer(hasRemoteOffer = true))
        assertEquals(WebRtcSignalingGuard.SignalState.IN_FLIGHT, guard.currentAnswerState)
        assertFalse(guard.tryBeginAnswer(hasRemoteOffer = true))

        // If SDP creation fails, state resets so retry succeeds
        guard.resetAnswerOnError()
        assertEquals(WebRtcSignalingGuard.SignalState.IDLE, guard.currentAnswerState)
        assertTrue(guard.tryBeginAnswer(hasRemoteOffer = true))

        // Once sent, duplicate triggers are ignored
        guard.markAnswerSent()
        assertEquals(WebRtcSignalingGuard.SignalState.SENT, guard.currentAnswerState)
        assertFalse(guard.tryBeginAnswer(hasRemoteOffer = true))
    }

    @Test
    fun caller_defersOfferAndRemoteAnswerUntilEngineReady() {
        val guard = WebRtcSignalingGuard<String>()

        assertFalse(guard.tryBeginOffer())
        assertFalse(guard.canApplyRemoteAnswer(hasRemoteAnswer = true))

        guard.markEngineReady()
        assertTrue(guard.tryBeginOffer())
        guard.resetOfferOnError()
        assertTrue(guard.tryBeginOffer())
        guard.markOfferSent()
        assertFalse(guard.tryBeginOffer())

        assertFalse(guard.canApplyRemoteAnswer(hasRemoteAnswer = false))
        assertTrue(guard.canApplyRemoteAnswer(hasRemoteAnswer = true))

        // After remote answer is applied, subsequent duplicates are skipped
        guard.markRemoteDescriptionSetAndDrain()
        assertFalse(guard.canApplyRemoteAnswer(hasRemoteAnswer = true))
    }

    @Test
    fun iceCandidates_bufferBeforeRemoteDescriptionAndDrainInFifoOrder() {
        val guard = WebRtcSignalingGuard<String>()

        // Before engine ready & before remote description
        assertFalse(guard.shouldApplyCandidateImmediately("c1"))
        assertFalse(guard.shouldApplyCandidateImmediately("c2"))

        // Engine ready, still waiting for remote description
        guard.markEngineReady()
        assertFalse(guard.shouldApplyCandidateImmediately("c3"))
        assertEquals(3, guard.pendingCandidateCount())

        // Remote description set drains all buffered candidates in FIFO order
        val drained = guard.markRemoteDescriptionSetAndDrain()
        assertEquals(listOf("c1", "c2", "c3"), drained)
        assertEquals(0, guard.pendingCandidateCount())

        // New candidates now apply immediately
        assertTrue(guard.shouldApplyCandidateImmediately("c4"))
        assertEquals(0, guard.pendingCandidateCount())
    }

    @Test
    fun iceCandidates_threadSafeUnderConcurrentAdds() {
        val guard = WebRtcSignalingGuard<String>()
        val pool = Executors.newFixedThreadPool(4)
        val total = 200
        for (i in 0 until total) {
            pool.submit {
                guard.shouldApplyCandidateImmediately("cand_$i")
            }
        }
        pool.shutdown()
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS))

        guard.markEngineReady()
        val drained = guard.markRemoteDescriptionSetAndDrain()
        assertEquals(total, drained.size)
        assertEquals(total, drained.toSet().size)
    }
}
