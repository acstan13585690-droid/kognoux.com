package com.example.data.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Real Android WebRTC peer connection & media manager.
 *
 * Hardened for two-way audio and video on physical Android devices:
 * - Explicit [JavaAudioDeviceModule] with hardware AEC/NS and VOICE_COMMUNICATION attributes.
 * - Proper [AudioFocusRequest] / AudioFocus lifecycle (requested before mode/routing, abandoned on dispose).
 * - Main-thread dispatch for UI callbacks and renderer updates.
 * - Thread-safe ICE candidate buffering via [WebRtcSignalingGuard].
 * - Unified Plan `onTrack` + `onAddTrack` handling ensuring remote audio & video tracks are enabled.
 * - Safe [SurfaceViewRenderer] init/detach/release tracking to prevent EGL crashes on PiP toggles.
 * - Camera2 -> Camera1 automatic fallback for broad OEM hardware compatibility.
 */
class WebRtcCallManager(
    private val context: Context,
    private val isVideo: Boolean,
    private val remoteIceEntries: List<IceServerConfig.IceServerEntry> = emptyList(),
    private val onLocalIceCandidate: (IceCandidate) -> Unit,
    private val onConnectionStateChanged: (PeerConnection.PeerConnectionState) -> Unit,
    private val onRemoteVideoTrack: (VideoTrack) -> Unit,
    private val onError: (String) -> Unit,
) {
    var iceConfig: IceServerConfig.ResolvedIceConfig =
        IceServerConfig.resolve(remoteIceEntries = remoteIceEntries)
        private set
    val connectivityMode: IceServerConfig.ConnectivityMode get() = iceConfig.mode
    val isTurnConfigured: Boolean get() = iceConfig.isTurnConfigured

    fun updateRemoteIceEntries(entries: List<IceServerConfig.IceServerEntry>) {
        synchronized(stateLock) {
            if (isInitialized || isDisposed) return
            iceConfig = IceServerConfig.resolve(remoteIceEntries = entries)
        }
    }

    val eglBase: EglBase = EglBase.create()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()
    private val audioManager: AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerState: Boolean = false
    private var desiredSpeakerEnabled: Boolean = isVideo

    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var remoteAudioTrack: AudioTrack? = null
    private var currentIsFrontCamera = true
    private var lastRemoteVideoTrackId: String? = null

    private val initializedRenderers: MutableSet<SurfaceViewRenderer> =
        Collections.newSetFromMap(IdentityHashMap())
    private val releasedRenderers: MutableSet<SurfaceViewRenderer> =
        Collections.newSetFromMap(IdentityHashMap())

    @Volatile
    private var isInitialized = false

    @Volatile
    private var isDisposed = false

    private val signalingGuard = WebRtcSignalingGuard<IceCandidate>()

    val isReady: Boolean
        get() = isInitialized && !isDisposed && peerConnection != null

    fun initialize(
        enableMic: Boolean,
        enableCamera: Boolean,
        initialMuted: Boolean = false,
        initialSpeakerEnabled: Boolean = isVideo,
        initialCameraOn: Boolean = isVideo,
    ): Boolean {
        synchronized(stateLock) {
            if (isInitialized) return !isDisposed
            if (isDisposed) return false
            desiredSpeakerEnabled = initialSpeakerEnabled
        }
        try {
            previousAudioMode = audioManager.mode
            @Suppress("DEPRECATION")
            previousSpeakerState = audioManager.isSpeakerphoneOn

            requestCallAudioFocus()
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            applyAudioRouting(desiredSpeakerEnabled)

            val initOptions = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(initOptions)

            val adm = buildAudioDeviceModule()
            audioDeviceModule = adm

            val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
            val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)

            val pcFactory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(adm)
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()
            factory = pcFactory

            if (iceConfig.isTurnConfigured) {
                Log.i(TAG, "WebRTC ICE initialized with ${iceConfig.stunUrlCount} STUN and ${iceConfig.turnUrlCount} TURN URL(s).")
            } else {
                Log.w(TAG, "WebRTC ICE running in STUN-only fallback mode (${iceConfig.stunUrlCount} STUN URL(s)). Deploy Coturn (/coturn) for reliable relay across restrictive networks.")
            }

            val rtcConfig = PeerConnection.RTCConfiguration(iceConfig.toPeerConnectionIceServers()).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                iceTransportsType = PeerConnection.IceTransportsType.ALL
                bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            }

            val pc = pcFactory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) {
                    Log.d(TAG, "Signaling state: $state")
                }

                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    Log.d(TAG, "ICE state: $state")
                    if (state == PeerConnection.IceConnectionState.CONNECTED ||
                        state == PeerConnection.IceConnectionState.COMPLETED
                    ) {
                        runOnMain {
                            if (!isDisposed) {
                                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                                applyAudioRouting(desiredSpeakerEnabled)
                                ensureRemoteMediaEnabled()
                            }
                        }
                    }
                }

                override fun onIceConnectionReceivingChange(receiving: Boolean) {}

                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                    Log.d(TAG, "ICE gathering state: $state")
                }

                override fun onIceCandidate(candidate: IceCandidate) {
                    if (!isDisposed) {
                        onLocalIceCandidate(candidate)
                    }
                }

                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
                override fun onAddStream(stream: MediaStream?) {}
                override fun onRemoveStream(stream: MediaStream?) {}
                override fun onDataChannel(channel: DataChannel?) {}
                override fun onRenegotiationNeeded() {}

                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                    Log.d(TAG, "PeerConnection state: $newState")
                    if (newState == PeerConnection.PeerConnectionState.CONNECTED) {
                        runOnMain {
                            if (!isDisposed) {
                                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                                applyAudioRouting(desiredSpeakerEnabled)
                                ensureRemoteMediaEnabled()
                            }
                        }
                    }
                    runOnMain {
                        if (!isDisposed) onConnectionStateChanged(newState)
                    }
                }

                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    handleRemoteTrack(receiver?.track())
                }

                override fun onTrack(transceiver: RtpTransceiver?) {
                    handleRemoteTrack(transceiver?.receiver?.track())
                }
            }) ?: error("PeerConnection creation failed.")
            peerConnection = pc

            // Audio track (always sendrecv when mic enabled)
            if (enableMic) {
                val audioConstraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
                }
                val aSource = pcFactory.createAudioSource(audioConstraints)
                audioSource = aSource
                val aTrack = pcFactory.createAudioTrack("ARDAMSa0", aSource).apply {
                    setEnabled(!initialMuted)
                }
                localAudioTrack = aTrack
                pc.addTrack(aTrack, listOf("ARDAMS"))
                Log.i(TAG, "Local audio track added (enabled=${!initialMuted})")
            }

            // Video track with Camera2 -> Camera1 fallback
            if (isVideo && enableCamera) {
                val captureStarted = setupCameraAndLocalVideoTrack(pcFactory, pc, initialCameraOn)
                if (!captureStarted) {
                    postError("No camera available on this device.")
                }
            }

            synchronized(stateLock) {
                isInitialized = true
                signalingGuard.markEngineReady()
            }

            // Re-apply routing after audio device module & tracks are attached
            applyAudioRouting(desiredSpeakerEnabled)
            flushPendingCandidates()
            return true
        } catch (e: Exception) {
            Log.e(TAG, "WebRTC initialization error", e)
            postError(e.localizedMessage ?: "Failed to initialize WebRTC call engine.")
            return false
        }
    }

    private fun buildAudioDeviceModule(): JavaAudioDeviceModule {
        val voiceAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        return JavaAudioDeviceModule.builder(context.applicationContext)
            .setAudioAttributes(voiceAttrs)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                override fun onWebRtcAudioRecordInitError(errorMessage: String?) {
                    Log.e(TAG, "AudioRecord init error: $errorMessage")
                    postError("Microphone init failed: ${errorMessage ?: "unknown error"}")
                }

                override fun onWebRtcAudioRecordStartError(
                    errorCode: JavaAudioDeviceModule.AudioRecordStartErrorCode?,
                    errorMessage: String?,
                ) {
                    Log.e(TAG, "AudioRecord start error ($errorCode): $errorMessage")
                    postError("Microphone start failed: ${errorMessage ?: errorCode?.name.orEmpty()}")
                }

                override fun onWebRtcAudioRecordError(errorMessage: String?) {
                    Log.e(TAG, "AudioRecord runtime error: $errorMessage")
                }
            })
            .setAudioTrackErrorCallback(object : JavaAudioDeviceModule.AudioTrackErrorCallback {
                override fun onWebRtcAudioTrackInitError(errorMessage: String?) {
                    Log.e(TAG, "AudioTrack init error: $errorMessage")
                    postError("Speaker init failed: ${errorMessage ?: "unknown error"}")
                }

                override fun onWebRtcAudioTrackStartError(
                    errorCode: JavaAudioDeviceModule.AudioTrackStartErrorCode?,
                    errorMessage: String?,
                ) {
                    Log.e(TAG, "AudioTrack start error ($errorCode): $errorMessage")
                    postError("Speaker start failed: ${errorMessage ?: errorCode?.name.orEmpty()}")
                }

                override fun onWebRtcAudioTrackError(errorMessage: String?) {
                    Log.e(TAG, "AudioTrack runtime error: $errorMessage")
                }
            })
            .createAudioDeviceModule()
    }

    private fun setupCameraAndLocalVideoTrack(
        pcFactory: PeerConnectionFactory,
        pc: PeerConnection,
        initialCameraOn: Boolean,
    ): Boolean {
        val candidates = buildCapturerCandidates()
        if (candidates.isEmpty()) return false

        val textureHelper = SurfaceTextureHelper.create("WebRTCCaptureThread", eglBase.eglBaseContext)
        surfaceTextureHelper = textureHelper
        val vSource = pcFactory.createVideoSource(false)
        videoSource = vSource

        for ((label, capturer, isFront) in candidates) {
            try {
                capturer.initialize(textureHelper, context.applicationContext, vSource.capturerObserver)
                capturer.startCapture(640, 480, 24)
                videoCapturer = capturer
                currentIsFrontCamera = isFront
                val vTrack = pcFactory.createVideoTrack("ARDAMSv0", vSource).apply {
                    setEnabled(initialCameraOn)
                }
                localVideoTrack = vTrack
                pc.addTrack(vTrack, listOf("ARDAMS"))
                runOnMain {
                    val renderer = synchronized(stateLock) { localRenderer }
                    if (!isDisposed && renderer != null) {
                        runCatching {
                            renderer.setMirror(isFront)
                            vTrack.addSink(renderer)
                        }
                    }
                }
                Log.i(TAG, "Camera capture started via $label (front=$isFront, enabled=$initialCameraOn)")
                return true
            } catch (err: Exception) {
                Log.w(TAG, "Camera capturer $label failed; trying fallback", err)
                runCatching { capturer.stopCapture() }
                runCatching { capturer.dispose() }
            }
        }
        return false
    }

    private data class CapturerCandidate(
        val label: String,
        val capturer: CameraVideoCapturer,
        val isFront: Boolean,
    )

    private fun buildCapturerCandidates(): List<CapturerCandidate> {
        val result = mutableListOf<CapturerCandidate>()
        if (Camera2Enumerator.isSupported(context)) {
            val c2 = Camera2Enumerator(context)
            c2.deviceNames.firstOrNull { c2.isFrontFacing(it) }?.let { name ->
                c2.createCapturer(name, null)?.let { result.add(CapturerCandidate("Camera2-front", it, true)) }
            }
            c2.deviceNames.firstOrNull { !c2.isFrontFacing(it) }?.let { name ->
                c2.createCapturer(name, null)?.let { result.add(CapturerCandidate("Camera2-back", it, false)) }
            }
        }
        val c1 = Camera1Enumerator(true)
        c1.deviceNames.firstOrNull { c1.isFrontFacing(it) }?.let { name ->
            c1.createCapturer(name, null)?.let { result.add(CapturerCandidate("Camera1-front", it, true)) }
        }
        c1.deviceNames.firstOrNull { !c1.isFrontFacing(it) }?.let { name ->
            c1.createCapturer(name, null)?.let { result.add(CapturerCandidate("Camera1-back", it, false)) }
        }
        return result
    }

    private fun handleRemoteTrack(track: org.webrtc.MediaStreamTrack?) {
        if (track == null || isDisposed) return
        when (track) {
            is AudioTrack -> {
                synchronized(stateLock) { remoteAudioTrack = track }
                runCatching {
                    track.setEnabled(true)
                    track.setVolume(1.0)
                }
                Log.i(TAG, "Remote audio track received & enabled (id=${track.id()})")
            }

            is VideoTrack -> {
                val trackId = track.id()
                val shouldNotify = synchronized(stateLock) {
                    val isNew = lastRemoteVideoTrackId != trackId
                    lastRemoteVideoTrackId = trackId
                    remoteVideoTrack = track
                    isNew
                }
                runCatching { track.setEnabled(true) }
                runOnMain {
                    val renderer = synchronized(stateLock) { remoteRenderer }
                    if (!isDisposed && renderer != null && !releasedRenderers.contains(renderer)) {
                        runCatching {
                            track.removeSink(renderer)
                            track.addSink(renderer)
                        }
                    }
                    if (!isDisposed && shouldNotify) {
                        onRemoteVideoTrack(track)
                    }
                }
                Log.i(TAG, "Remote video track received & enabled (id=$trackId)")
            }
        }
    }

    private fun ensureRemoteMediaEnabled() {
        val (aTrack, vTrack) = synchronized(stateLock) { remoteAudioTrack to remoteVideoTrack }
        runCatching {
            aTrack?.setEnabled(true)
            aTrack?.setVolume(1.0)
            vTrack?.setEnabled(true)
        }
    }

    fun attachRenderers(local: SurfaceViewRenderer?, remote: SurfaceViewRenderer?) {
        if (local != null) attachLocalRenderer(local)
        if (remote != null) attachRemoteRenderer(remote)
    }

    fun attachLocalRenderer(local: SurfaceViewRenderer) {
        runOnMain {
            if (isDisposed || releasedRenderers.contains(local)) return@runOnMain
            val previous = synchronized(stateLock) {
                if (localRenderer === local) return@runOnMain
                val prev = localRenderer
                localRenderer = local
                prev
            }
            val vTrack = synchronized(stateLock) { localVideoTrack }
            if (previous != null) {
                runCatching { vTrack?.removeSink(previous) }
            }
            if (!initializedRenderers.contains(local)) {
                runCatching {
                    local.init(eglBase.eglBaseContext, null)
                    local.setEnableHardwareScaler(true)
                    local.setZOrderMediaOverlay(true)
                    initializedRenderers.add(local)
                }.onFailure { err ->
                    Log.w(TAG, "Local renderer init failed", err)
                    return@runOnMain
                }
            }
            runCatching {
                local.setMirror(currentIsFrontCamera)
                vTrack?.removeSink(local)
                vTrack?.addSink(local)
            }
        }
    }

    fun attachRemoteRenderer(remote: SurfaceViewRenderer) {
        runOnMain {
            if (isDisposed || releasedRenderers.contains(remote)) return@runOnMain
            val previous = synchronized(stateLock) {
                if (remoteRenderer === remote) return@runOnMain
                val prev = remoteRenderer
                remoteRenderer = remote
                prev
            }
            val vTrack = synchronized(stateLock) { remoteVideoTrack }
            if (previous != null) {
                runCatching { vTrack?.removeSink(previous) }
            }
            if (!initializedRenderers.contains(remote)) {
                runCatching {
                    remote.init(eglBase.eglBaseContext, null)
                    remote.setMirror(false)
                    remote.setEnableHardwareScaler(true)
                    initializedRenderers.add(remote)
                }.onFailure { err ->
                    Log.w(TAG, "Remote renderer init failed", err)
                    return@runOnMain
                }
            }
            runCatching {
                vTrack?.removeSink(remote)
                vTrack?.addSink(remote)
            }
        }
    }

    fun detachLocalRenderer(local: SurfaceViewRenderer) {
        runOnMain {
            val vTrack = synchronized(stateLock) {
                if (localRenderer === local) localRenderer = null
                localVideoTrack
            }
            runCatching { vTrack?.removeSink(local) }
            releaseRendererOnce(local)
        }
    }

    fun detachRemoteRenderer(remote: SurfaceViewRenderer) {
        runOnMain {
            val vTrack = synchronized(stateLock) {
                if (remoteRenderer === remote) remoteRenderer = null
                remoteVideoTrack
            }
            runCatching { vTrack?.removeSink(remote) }
            releaseRendererOnce(remote)
        }
    }

    private fun releaseRendererOnce(renderer: SurfaceViewRenderer) {
        val shouldRelease = synchronized(stateLock) {
            if (initializedRenderers.contains(renderer) && releasedRenderers.add(renderer)) {
                initializedRenderers.remove(renderer)
                true
            } else {
                false
            }
        }
        if (shouldRelease) {
            runCatching { renderer.release() }
        }
    }

    fun createOffer(
        onOfferCreated: (SessionDescription) -> Unit,
        onFailure: (String) -> Unit = {},
    ) {
        val pc = peerConnection
        if (pc == null || isDisposed) {
            val msg = "Call engine is not ready to create offer."
            runOnMain { onFailure(msg) }
            return
        }
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", isVideo.toString()))
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription) {
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        Log.i(TAG, "Local SDP offer set successfully.")
                        runOnMain { if (!isDisposed) onOfferCreated(desc) }
                    }

                    override fun onSetFailure(error: String?) {
                        val msg = "Offer setLocalDescription failed: $error"
                        postError(msg)
                        runOnMain { onFailure(msg) }
                    }
                }, desc)
            }

            override fun onCreateFailure(error: String?) {
                val msg = "createOffer failed: $error"
                postError(msg)
                runOnMain { onFailure(msg) }
            }
        }, constraints)
    }

    fun setRemoteOfferAndCreateAnswer(
        sdpOffer: String,
        onAnswerCreated: (SessionDescription) -> Unit,
        onFailure: (String) -> Unit = {},
    ) {
        val pc = peerConnection
        if (pc == null || isDisposed) {
            val msg = "Call engine is not ready to answer call."
            runOnMain { onFailure(msg) }
            return
        }
        val offer = SessionDescription(SessionDescription.Type.OFFER, sdpOffer)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                Log.i(TAG, "Remote SDP offer set successfully.")
                flushPendingCandidates(markRemoteSet = true)
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", isVideo.toString()))
                }
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(desc: SessionDescription) {
                        pc.setLocalDescription(object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                Log.i(TAG, "Local SDP answer set successfully.")
                                runOnMain { if (!isDisposed) onAnswerCreated(desc) }
                            }

                            override fun onSetFailure(error: String?) {
                                val msg = "Answer setLocalDescription failed: $error"
                                postError(msg)
                                runOnMain { onFailure(msg) }
                            }
                        }, desc)
                    }

                    override fun onCreateFailure(error: String?) {
                        val msg = "createAnswer failed: $error"
                        postError(msg)
                        runOnMain { onFailure(msg) }
                    }
                }, constraints)
            }

            override fun onSetFailure(error: String?) {
                val msg = "setRemoteOffer failed: $error"
                postError(msg)
                runOnMain { onFailure(msg) }
            }
        }, offer)
    }

    fun setRemoteAnswer(sdpAnswer: String) {
        val pc = peerConnection ?: return
        if (isDisposed || signalingGuard.hasRemoteDescription) return
        val answer = SessionDescription(SessionDescription.Type.ANSWER, sdpAnswer)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                Log.i(TAG, "Remote SDP answer set successfully.")
                flushPendingCandidates(markRemoteSet = true)
            }

            override fun onSetFailure(error: String?) {
                postError("setRemoteAnswer failed: $error")
            }
        }, answer)
    }

    fun addRemoteIceCandidate(candidate: IceCandidate) {
        if (isDisposed) return
        val applyNow = signalingGuard.shouldApplyCandidateImmediately(candidate)
        if (applyNow) {
            runCatching { peerConnection?.addIceCandidate(candidate) }
                .onFailure { Log.w(TAG, "addIceCandidate failed", it) }
        }
    }

    private fun flushPendingCandidates(markRemoteSet: Boolean = false) {
        val pc = peerConnection ?: return
        if (isDisposed) return
        val pending = if (markRemoteSet) {
            signalingGuard.markRemoteDescriptionSetAndDrain()
        } else {
            signalingGuard.drainPendingCandidates()
        }
        if (pending.isNotEmpty()) {
            Log.d(TAG, "Flushing ${pending.size} buffered remote ICE candidate(s).")
            pending.forEach { candidate ->
                runCatching { pc.addIceCandidate(candidate) }
                    .onFailure { Log.w(TAG, "Buffered addIceCandidate failed", it) }
            }
        }
    }

    fun setMicrophoneMuted(muted: Boolean) {
        runCatching { localAudioTrack?.setEnabled(!muted) }
    }

    fun setCameraEnabled(enabled: Boolean) {
        runCatching { localVideoTrack?.setEnabled(enabled) }
    }

    fun switchCamera(onSwitched: (Boolean) -> Unit = {}) {
        val capturer = videoCapturer ?: return
        capturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                currentIsFrontCamera = isFrontCamera
                runOnMain {
                    val renderer = synchronized(stateLock) { localRenderer }
                    if (!isDisposed && renderer != null && !releasedRenderers.contains(renderer)) {
                        runCatching { renderer.setMirror(isFrontCamera) }
                    }
                    onSwitched(isFrontCamera)
                }
            }

            override fun onCameraSwitchError(errorDescription: String?) {
                postError(errorDescription ?: "Unable to switch camera")
            }
        })
    }

    fun setSpeakerEnabled(enabled: Boolean) {
        synchronized(stateLock) { desiredSpeakerEnabled = enabled }
        applyAudioRouting(enabled)
    }

    private fun applyAudioRouting(speakerEnabled: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (speakerEnabled) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val devices = audioManager.availableCommunicationDevices
                val target = devices.firstOrNull { it.type == targetType }
                if (target != null) {
                    val ok = audioManager.setCommunicationDevice(target)
                    if (!ok) {
                        Log.w(TAG, "setCommunicationDevice returned false for type=$targetType; falling back")
                        @Suppress("DEPRECATION")
                        audioManager.isSpeakerphoneOn = speakerEnabled
                    }
                } else if (!speakerEnabled) {
                    audioManager.clearCommunicationDevice()
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = false
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = true
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = speakerEnabled
            }
        }.onFailure { err ->
            Log.w(TAG, "Audio routing update failed (speaker=$speakerEnabled)", err)
        }
    }

    private fun requestCallAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setOnAudioFocusChangeListener { change ->
                        Log.d(TAG, "AudioFocus changed: $change")
                    }
                    .build()
                audioFocusRequest = request
                val res = audioManager.requestAudioFocus(request)
                hasAudioFocus = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                val res = audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                )
                hasAudioFocus = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
            Log.i(TAG, "AudioFocus granted=$hasAudioFocus")
        }.onFailure { err ->
            Log.w(TAG, "Failed to request AudioFocus", err)
        }
    }

    private fun abandonCallAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
            hasAudioFocus = false
        }
    }

    private fun postError(message: String) {
        Log.w(TAG, message)
        runOnMain {
            if (!isDisposed) onError(message)
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun dispose() {
        val localR: SurfaceViewRenderer?
        val remoteR: SurfaceViewRenderer?
        synchronized(stateLock) {
            if (isDisposed) return
            isDisposed = true
            localR = localRenderer
            remoteR = remoteRenderer
            localRenderer = null
            remoteRenderer = null
        }

        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null

        if (localR != null) {
            runCatching { localVideoTrack?.removeSink(localR) }
            releaseRendererOnce(localR)
        }
        if (remoteR != null) {
            runCatching { remoteVideoTrack?.removeSink(remoteR) }
            releaseRendererOnce(remoteR)
        }

        runCatching { localVideoTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { localAudioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { surfaceTextureHelper?.dispose() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { audioDeviceModule?.release() }
        runCatching { eglBase.release() }
        signalingGuard.reset()

        abandonCallAudioFocus()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = previousSpeakerState
            }
            audioManager.mode = previousAudioMode
        }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }

    companion object {
        private const val TAG = "WebRtcCallManager"
    }
}
