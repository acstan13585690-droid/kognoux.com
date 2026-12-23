package com.example.data.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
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
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

/**
 * Real Android WebRTC peer connection & media manager.
 *
 * Uses configurable STUN/TURN servers via [IceServerConfig].
 * Falls back cleanly to public Google STUN servers when no TURN relay is deployed.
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
        if (isInitialized || isDisposed) return
        iceConfig = IceServerConfig.resolve(remoteIceEntries = entries)
    }

    val eglBase: EglBase = EglBase.create()

    private val audioManager: AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerState: Boolean = false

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

    private var isInitialized = false
    private var isDisposed = false
    private var hasRemoteDescription = false
    private val pendingRemoteCandidates = mutableListOf<IceCandidate>()

    fun initialize(enableMic: Boolean, enableCamera: Boolean) {
        if (isInitialized || isDisposed) return
        try {
            previousAudioMode = audioManager.mode
            @Suppress("DEPRECATION")
            previousSpeakerState = audioManager.isSpeakerphoneOn
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            setSpeakerEnabled(isVideo)

            val initOptions = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(initOptions)

            val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
            val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)

            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()

            val pcFactory = factory ?: error("PeerConnectionFactory failed to initialize.")
            if (iceConfig.isTurnConfigured) {
                Log.i(TAG, "WebRTC ICE initialized with ${iceConfig.stunUrlCount} STUN and ${iceConfig.turnUrlCount} TURN URL(s).")
            } else {
                Log.w(TAG, "WebRTC ICE running in STUN-only fallback mode (${iceConfig.stunUrlCount} STUN URL(s)). Deploy Coturn (/coturn) for reliable relay across restrictive networks.")
            }
            val rtcConfig = PeerConnection.RTCConfiguration(iceConfig.toPeerConnectionIceServers()).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                iceTransportsType = PeerConnection.IceTransportsType.ALL
            }

            peerConnection = pcFactory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    Log.d(TAG, "ICE state: $state")
                }
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidate(candidate: IceCandidate) {
                    if (!isDisposed) onLocalIceCandidate(candidate)
                }
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
                override fun onAddStream(stream: MediaStream?) {}
                override fun onRemoveStream(stream: MediaStream?) {}
                override fun onDataChannel(channel: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                    if (!isDisposed) onConnectionStateChanged(newState)
                }
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    val track = receiver?.track()
                    if (track is VideoTrack && !isDisposed) {
                        remoteVideoTrack = track
                        remoteRenderer?.let { track.addSink(it) }
                        onRemoteVideoTrack(track)
                    }
                }
            }) ?: error("PeerConnection creation failed.")

            // Audio track
            if (enableMic) {
                val audioConstraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                }
                audioSource = pcFactory.createAudioSource(audioConstraints)
                localAudioTrack = pcFactory.createAudioTrack("ARDAMSa0", audioSource).apply {
                    setEnabled(true)
                }
                localAudioTrack?.let { peerConnection?.addTrack(it, listOf("ARDAMS")) }
            }

            // Video track
            if (isVideo && enableCamera) {
                val capturer = createCameraCapturer()
                if (capturer != null) {
                    videoCapturer = capturer
                    surfaceTextureHelper = SurfaceTextureHelper.create("WebRTCCaptureThread", eglBase.eglBaseContext)
                    videoSource = pcFactory.createVideoSource(capturer.isScreencast)
                    capturer.initialize(surfaceTextureHelper, context.applicationContext, videoSource?.capturerObserver)
                    runCatching { capturer.startCapture(640, 480, 24) }
                        .onFailure { onError("Camera failed to start: ${it.localizedMessage}") }
                    localVideoTrack = pcFactory.createVideoTrack("ARDAMSv0", videoSource).apply {
                        setEnabled(true)
                    }
                    localRenderer?.let { localVideoTrack?.addSink(it) }
                    localVideoTrack?.let { peerConnection?.addTrack(it, listOf("ARDAMS")) }
                } else {
                    onError("No camera available on this device.")
                }
            }

            isInitialized = true
        } catch (e: Exception) {
            Log.e(TAG, "WebRTC initialization error", e)
            onError(e.localizedMessage ?: "Failed to initialize WebRTC call engine.")
        }
    }

    fun attachRenderers(local: SurfaceViewRenderer?, remote: SurfaceViewRenderer?) {
        if (local != null && localRenderer !== local) {
            localRenderer = local
            runCatching {
                local.init(eglBase.eglBaseContext, null)
                local.setMirror(true)
                local.setEnableHardwareScaler(true)
                local.setZOrderMediaOverlay(true)
            }
            localVideoTrack?.addSink(local)
        }
        if (remote != null && remoteRenderer !== remote) {
            remoteRenderer = remote
            runCatching {
                remote.init(eglBase.eglBaseContext, null)
                remote.setMirror(false)
                remote.setEnableHardwareScaler(true)
            }
            remoteVideoTrack?.addSink(remote)
        }
    }

    fun createOffer(onOfferCreated: (SessionDescription) -> Unit) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", isVideo.toString()))
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription) {
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        if (!isDisposed) onOfferCreated(desc)
                    }
                    override fun onSetFailure(error: String?) {
                        if (!isDisposed) onError("Offer setLocalDescription failed: $error")
                    }
                }, desc)
            }
            override fun onCreateFailure(error: String?) {
                if (!isDisposed) onError("createOffer failed: $error")
            }
        }, constraints)
    }

    fun setRemoteOfferAndCreateAnswer(sdpOffer: String, onAnswerCreated: (SessionDescription) -> Unit) {
        val pc = peerConnection ?: return
        val offer = SessionDescription(SessionDescription.Type.OFFER, sdpOffer)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                hasRemoteDescription = true
                flushPendingCandidates()
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", isVideo.toString()))
                }
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(desc: SessionDescription) {
                        pc.setLocalDescription(object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                if (!isDisposed) onAnswerCreated(desc)
                            }
                            override fun onSetFailure(error: String?) {
                                if (!isDisposed) onError("Answer setLocalDescription failed: $error")
                            }
                        }, desc)
                    }
                    override fun onCreateFailure(error: String?) {
                        if (!isDisposed) onError("createAnswer failed: $error")
                    }
                }, constraints)
            }
            override fun onSetFailure(error: String?) {
                if (!isDisposed) onError("setRemoteOffer failed: $error")
            }
        }, offer)
    }

    fun setRemoteAnswer(sdpAnswer: String) {
        val pc = peerConnection ?: return
        if (hasRemoteDescription) return
        val answer = SessionDescription(SessionDescription.Type.ANSWER, sdpAnswer)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                hasRemoteDescription = true
                flushPendingCandidates()
            }
            override fun onSetFailure(error: String?) {
                if (!isDisposed) onError("setRemoteAnswer failed: $error")
            }
        }, answer)
    }

    fun addRemoteIceCandidate(candidate: IceCandidate) {
        if (isDisposed) return
        if (!hasRemoteDescription) {
            pendingRemoteCandidates.add(candidate)
            return
        }
        peerConnection?.addIceCandidate(candidate)
    }

    private fun flushPendingCandidates() {
        val pc = peerConnection ?: return
        pendingRemoteCandidates.forEach { pc.addIceCandidate(it) }
        pendingRemoteCandidates.clear()
    }

    fun setMicrophoneMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun setCameraEnabled(enabled: Boolean) {
        localVideoTrack?.setEnabled(enabled)
    }

    fun switchCamera(onSwitched: (Boolean) -> Unit = {}) {
        val capturer = videoCapturer ?: return
        capturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                localRenderer?.setMirror(isFrontCamera)
                onSwitched(isFrontCamera)
            }
            override fun onCameraSwitchError(errorDescription: String?) {
                onError(errorDescription ?: "Unable to switch camera")
            }
        })
    }

    fun setSpeakerEnabled(enabled: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (enabled) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val device = audioManager.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (device != null) {
                    audioManager.setCommunicationDevice(device)
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = enabled
            }
        }
    }

    fun dispose() {
        if (isDisposed) return
        isDisposed = true
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { localVideoTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { localAudioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { surfaceTextureHelper?.dispose() }
        runCatching { localRenderer?.release() }
        runCatching { remoteRenderer?.release() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { eglBase.release() }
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

    private fun createCameraCapturer(): CameraVideoCapturer? {
        val enumerator = if (Camera2Enumerator.isSupported(context)) {
            Camera2Enumerator(context)
        } else {
            Camera1Enumerator(true)
        }
        val front = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
        if (front != null) {
            return enumerator.createCapturer(front, null)
        }
        val other = enumerator.deviceNames.firstOrNull { !enumerator.isFrontFacing(it) }
        return other?.let { enumerator.createCapturer(it, null) }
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
