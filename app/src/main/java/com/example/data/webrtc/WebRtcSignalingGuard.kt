package com.example.data.webrtc

/**
 * Thread-safe state machine preventing WebRTC SDP offer/answer and ICE candidate
 * race conditions between asynchronous engine initialization and Firestore signaling.
 */
class WebRtcSignalingGuard<T> {
    enum class SignalState { IDLE, IN_FLIGHT, SENT }

    private val lock = Any()
    private var engineReady = false
    private var offerState = SignalState.IDLE
    private var answerState = SignalState.IDLE
    private var remoteDescriptionSet = false
    private val pendingRemoteCandidates = mutableListOf<T>()

    val isEngineReady: Boolean
        get() = synchronized(lock) { engineReady }

    val hasRemoteDescription: Boolean
        get() = synchronized(lock) { remoteDescriptionSet }

    val currentOfferState: SignalState
        get() = synchronized(lock) { offerState }

    val currentAnswerState: SignalState
        get() = synchronized(lock) { answerState }

    fun markEngineReady() {
        synchronized(lock) { engineReady = true }
    }

    fun tryBeginOffer(): Boolean = synchronized(lock) {
        if (!engineReady || offerState != SignalState.IDLE) return@synchronized false
        offerState = SignalState.IN_FLIGHT
        true
    }

    fun markOfferSent() {
        synchronized(lock) { offerState = SignalState.SENT }
    }

    fun resetOfferOnError() {
        synchronized(lock) {
            if (offerState == SignalState.IN_FLIGHT) offerState = SignalState.IDLE
        }
    }

    fun tryBeginAnswer(hasRemoteOffer: Boolean): Boolean = synchronized(lock) {
        if (!engineReady || !hasRemoteOffer || answerState != SignalState.IDLE) {
            return@synchronized false
        }
        answerState = SignalState.IN_FLIGHT
        true
    }

    fun markAnswerSent() {
        synchronized(lock) { answerState = SignalState.SENT }
    }

    fun resetAnswerOnError() {
        synchronized(lock) {
            if (answerState == SignalState.IN_FLIGHT) answerState = SignalState.IDLE
        }
    }

    fun canApplyRemoteAnswer(hasRemoteAnswer: Boolean): Boolean = synchronized(lock) {
        engineReady && hasRemoteAnswer && !remoteDescriptionSet
    }

    /**
     * Returns true if the caller can apply the candidate immediately to PeerConnection,
     * or false if the candidate was safely buffered until remote description is set.
     */
    fun shouldApplyCandidateImmediately(candidate: T): Boolean = synchronized(lock) {
        if (engineReady && remoteDescriptionSet) {
            true
        } else {
            pendingRemoteCandidates.add(candidate)
            false
        }
    }

    /**
     * Marks remote description as set and returns all buffered candidates in FIFO order.
     */
    fun markRemoteDescriptionSetAndDrain(): List<T> = synchronized(lock) {
        remoteDescriptionSet = true
        if (pendingRemoteCandidates.isEmpty()) {
            emptyList()
        } else {
            val drained = pendingRemoteCandidates.toList()
            pendingRemoteCandidates.clear()
            drained
        }
    }

    fun drainPendingCandidates(): List<T> = synchronized(lock) {
        if (!engineReady || !remoteDescriptionSet || pendingRemoteCandidates.isEmpty()) {
            emptyList()
        } else {
            val drained = pendingRemoteCandidates.toList()
            pendingRemoteCandidates.clear()
            drained
        }
    }

    fun pendingCandidateCount(): Int = synchronized(lock) { pendingRemoteCandidates.size }

    fun reset() {
        synchronized(lock) {
            engineReady = false
            offerState = SignalState.IDLE
            answerState = SignalState.IDLE
            remoteDescriptionSet = false
            pendingRemoteCandidates.clear()
        }
    }
}
