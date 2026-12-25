package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddIcCall
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.model.CallRecord
import com.example.data.model.CallStatus
import com.example.data.model.CallType
import com.example.data.model.PublicProfile
import com.example.data.model.UiState
import com.example.data.repository.CallsAndNewsRepository
import com.example.data.webrtc.TurnCredentialsClient
import com.example.data.webrtc.WebRtcCallManager
import com.example.data.webrtc.WebRtcSignalingGuard
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ProfileAvatar
import com.example.ui.theme.DangerRed
import com.example.ui.theme.PillSurfaceLight
import com.example.ui.theme.PulseGreen
import com.example.ui.theme.PureWhite
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

private enum class CallsFilter(val label: String) {
    ALL("All"), MISSED("Missed"), OUTGOING("Outgoing"), INCOMING("Incoming")
}

@Composable
fun CallsScreen(
    currentUserId: String,
    callsState: UiState<List<CallRecord>>,
    contacts: List<PublicProfile>,
    onStartCall: (PublicProfile, CallType) -> Unit,
    onCallAgain: (CallRecord) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedFilter by remember { mutableStateOf(CallsFilter.ALL) }
    var showSearch by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var showNewCallDialog by remember { mutableStateOf(false) }

    val calls = (callsState as? UiState.Success)?.data.orEmpty()
    val filtered = remember(calls, selectedFilter, query, currentUserId) {
        calls.filter { call ->
            val isIncoming = call.calleeId == currentUserId
            val peerName = if (isIncoming) call.callerName else call.calleeName
            val matchesFilter = when (selectedFilter) {
                CallsFilter.ALL -> true
                CallsFilter.MISSED -> call.parsedStatus == CallStatus.MISSED || call.parsedStatus == CallStatus.REJECTED
                CallsFilter.OUTGOING -> !isIncoming
                CallsFilter.INCOMING -> isIncoming
            }
            matchesFilter && (query.isBlank() || peerName.contains(query, ignoreCase = true))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Calls",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Row {
                IconButton(onClick = { showSearch = !showSearch }, modifier = Modifier.testTag("calls_search_button")) {
                    Icon(Icons.Filled.Search, stringResource(R.string.cd_search))
                }
                IconButton(onClick = { showNewCallDialog = true }, modifier = Modifier.testTag("calls_new_button")) {
                    Icon(Icons.Filled.AddIcCall, "New call", tint = PulseGreen)
                }
            }
        }

        if (showSearch) {
            RoundedSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search call history...",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CallsFilter.entries.forEach { filter ->
                val selected = filter == selectedFilter
                Surface(
                    onClick = { selectedFilter = filter },
                    shape = RoundedCornerShape(22.dp),
                    color = if (selected) PulseGreen else PillSurfaceLight,
                    modifier = Modifier.height(40.dp),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) PureWhite else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        when (callsState) {
            is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = PulseGreen)
            }
            is UiState.Error -> EmptyStateView(Icons.Filled.Call, "Could not load calls", callsState.message)
            is UiState.Success -> {
                if (filtered.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Filled.Call,
                        title = stringResource(R.string.empty_calls_title),
                        subtitle = stringResource(R.string.empty_calls_subtitle),
                        actionLabel = "Start a Call",
                        onAction = { showNewCallDialog = true },
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 104.dp)) {
                        items(filtered, key = { it.id }) { call ->
                            val isIncoming = call.calleeId == currentUserId
                            val peerId = if (isIncoming) call.callerId else call.calleeId
                            val livePeer = contacts.firstOrNull { it.userId == peerId }
                            val peerName = livePeer?.displayName?.ifBlank { null } ?: if (isIncoming) call.callerName else call.calleeName
                            val peerPhoto = livePeer?.photoUrl?.ifBlank { null } ?: if (isIncoming) call.callerPhotoUrl else call.calleePhotoUrl
                            val isMissed = call.parsedStatus == CallStatus.MISSED || call.parsedStatus == CallStatus.REJECTED

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onCallAgain(call) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ProfileAvatar(peerName.ifBlank { "Caller" }, peerPhoto, call.id, size = 50.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = peerName.ifBlank { "Unknown" },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (isMissed) DangerRed else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = when {
                                                isMissed -> Icons.AutoMirrored.Filled.CallMissed
                                                isIncoming -> Icons.AutoMirrored.Filled.CallReceived
                                                else -> Icons.AutoMirrored.Filled.CallMade
                                            },
                                            contentDescription = null,
                                            tint = if (isMissed) DangerRed else PulseGreen,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "${if (isMissed) "Missed" else if (isIncoming) "Incoming" else "Outgoing"} • ${formatMessageTime(call.createdAt)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                IconButton(onClick = { onCallAgain(call) }) {
                                    Icon(
                                        imageVector = if (call.parsedType == CallType.VIDEO) Icons.Filled.Videocam else Icons.Filled.Call,
                                        contentDescription = "Call again",
                                        tint = PulseGreen,
                                    )
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(start = 78.dp, end = 16.dp), thickness = 0.6.dp)
                        }
                    }
                }
            }
        }
    }

    if (showNewCallDialog) {
        val others = contacts.filter { it.userId != currentUserId }
        AlertDialog(
            onDismissRequest = { showNewCallDialog = false },
            title = { Text("Start Call") },
            text = {
                if (others.isEmpty()) {
                    Text("No other users available yet. Ask a friend to sign in to place a live call.")
                } else {
                    LazyColumn(modifier = Modifier.height(260.dp)) {
                        items(others, key = { it.userId }) { p ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ProfileAvatar(p.displayName, p.photoUrl, p.userId, p.avatarColorHex, size = 40.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(p.displayName, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                IconButton(onClick = { showNewCallDialog = false; onStartCall(p, CallType.AUDIO) }) {
                                    Icon(Icons.Filled.Call, "Audio call", tint = PulseGreen)
                                }
                                IconButton(onClick = { showNewCallDialog = false; onStartCall(p, CallType.VIDEO) }) {
                                    Icon(Icons.Filled.Videocam, "Video call", tint = PulseGreen)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showNewCallDialog = false }) { Text("Close") }
            },
        )
    }
}

/**
 * Real 1:1 Android WebRTC audio/video calling screen with Firestore SDP/ICE signaling.
 */
@Composable
fun CallSessionScreen(
    call: CallRecord,
    currentUserId: String,
    isIncoming: Boolean,
    iceCandidatesFlow: Flow<List<CallsAndNewsRepository.IceCandidatePayload>>,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onEnd: (Long) -> Unit,
    onSaveSdpOffer: (String) -> Unit,
    onSaveSdpAnswer: (String) -> Unit,
    onSendIceCandidate: (sdpMid: String?, sdpMLineIndex: Int, candidate: String) -> Unit,
) {
    BackHandler { onEnd(0L) }

    val context = LocalContext.current
    val peerName = if (isIncoming) call.callerName else call.calleeName
    val peerPhoto = if (isIncoming) call.callerPhotoUrl else call.calleePhotoUrl
    val isVideo = call.parsedType == CallType.VIDEO
    val isAccepted = call.parsedStatus == CallStatus.ACCEPTED

    val requiredPermissions = remember(isVideo) {
        if (isVideo) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        else arrayOf(Manifest.permission.RECORD_AUDIO)
    }

    var permissionsGranted by remember {
        mutableStateOf(
            requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }
    var permissionDeniedMsg by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val allGranted = result.values.all { it }
        permissionsGranted = allGranted
        permissionDeniedMsg = if (allGranted) null else {
            if (isVideo) "Microphone and Camera permissions are required for video calls."
            else "Microphone permission is required for audio calls."
        }
    }

    LaunchedEffect(Unit) {
        if (!permissionsGranted) {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    var muted by remember { mutableStateOf(false) }
    var speaker by remember { mutableStateOf(isVideo) }
    var cameraOn by remember { mutableStateOf(isVideo) }
    var frontCamera by remember { mutableStateOf(true) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var rtcStatus by remember { mutableStateOf(if (isIncoming) "Incoming call" else "Connecting...") }
    var hasRemoteVideo by remember { mutableStateOf(false) }
    var rtcError by remember { mutableStateOf<String?>(null) }

    val latestMuted by rememberUpdatedState(muted)
    val latestSpeaker by rememberUpdatedState(speaker)
    val latestCameraOn by rememberUpdatedState(cameraOn)

    val appliedCandidateIds = remember(call.id) { mutableSetOf<String>() }
    val signalingGuard = remember(call.id) { WebRtcSignalingGuard<IceCandidate>() }
    var isEngineReady by remember(call.id) { mutableStateOf(false) }
    var remoteView by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    var localView by remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    var turnConfigured by remember(call.id) { mutableStateOf(false) }
    val rtcManager = remember(call.id, isVideo) {
        WebRtcCallManager(
            context = context,
            isVideo = isVideo,
            onLocalIceCandidate = { cand ->
                onSendIceCandidate(cand.sdpMid, cand.sdpMLineIndex, cand.sdp)
            },
            onConnectionStateChanged = { state ->
                rtcStatus = when (state) {
                    PeerConnection.PeerConnectionState.CONNECTED -> "Connected"
                    PeerConnection.PeerConnectionState.CONNECTING -> "Connecting media..."
                    PeerConnection.PeerConnectionState.DISCONNECTED -> "Reconnecting..."
                    PeerConnection.PeerConnectionState.FAILED -> "Connection failed"
                    PeerConnection.PeerConnectionState.CLOSED -> "Call ended"
                    else -> rtcStatus
                }
                if (state == PeerConnection.PeerConnectionState.CONNECTED) {
                    rtcError = null
                } else if (state == PeerConnection.PeerConnectionState.FAILED) {
                    rtcError = if (turnConfigured) {
                        "WebRTC media connection failed. Check network stability and try again."
                    } else {
                        "Direct connection failed (STUN-only mode). Restrictive networks require a deployed TURN relay."
                    }
                }
            },
            onRemoteVideoTrack = { hasRemoteVideo = true },
            onError = { msg -> rtcError = msg },
        )
    }

    // Initialize WebRTC engine once permissions are granted and call is active (or caller starts ringing).
    // All SDP offer/answer/remoteAnswer calls strictly wait for isEngineReady == true.
    val shouldInitEngine = permissionsGranted && (!isIncoming || isAccepted)
    LaunchedEffect(shouldInitEngine) {
        if (shouldInitEngine && !isEngineReady) {
            val remoteIce = withTimeoutOrNull(2_500L) {
                TurnCredentialsClient.fetchIceServerEntries()
            } ?: emptyList()
            rtcManager.updateRemoteIceEntries(remoteIce)
            turnConfigured = rtcManager.isTurnConfigured
            val ok = rtcManager.initialize(
                enableMic = true,
                enableCamera = isVideo,
                initialMuted = latestMuted,
                initialSpeakerEnabled = latestSpeaker,
                initialCameraOn = latestCameraOn,
            )
            if (ok) {
                localView?.let { rtcManager.attachLocalRenderer(it) }
                remoteView?.let { rtcManager.attachRemoteRenderer(it) }
                signalingGuard.markEngineReady()
                isEngineReady = true
            }
        }
    }

    // Caller creates and persists SDP Offer strictly after engine initialization completes.
    LaunchedEffect(isEngineReady, isIncoming) {
        if (!isIncoming && isEngineReady && signalingGuard.tryBeginOffer()) {
            rtcManager.createOffer(
                onOfferCreated = { offer ->
                    signalingGuard.markOfferSent()
                    onSaveSdpOffer(offer.description)
                },
                onFailure = {
                    signalingGuard.resetOfferOnError()
                },
            )
        }
    }

    // Caller consumes SDP Answer strictly after engine initialization completes.
    LaunchedEffect(call.sdpAnswer, isEngineReady, isIncoming) {
        if (!isIncoming && isEngineReady && signalingGuard.canApplyRemoteAnswer(call.sdpAnswer.isNotBlank())) {
            rtcManager.setRemoteAnswer(call.sdpAnswer)
        }
    }

    // Callee consumes SDP Offer and creates SDP Answer strictly after acceptance AND engine readiness.
    LaunchedEffect(call.sdpOffer, isAccepted, isEngineReady, isIncoming) {
        if (
            isIncoming &&
            isAccepted &&
            isEngineReady &&
            signalingGuard.tryBeginAnswer(call.sdpOffer.isNotBlank())
        ) {
            rtcManager.setRemoteOfferAndCreateAnswer(
                sdpOffer = call.sdpOffer,
                onAnswerCreated = { answer ->
                    signalingGuard.markAnswerSent()
                    onSaveSdpAnswer(answer.description)
                },
                onFailure = {
                    signalingGuard.resetAnswerOnError()
                },
            )
        }
    }

    // Both sides consume remote ICE candidates; WebRtcCallManager buffers safely until remote SDP is set.
    LaunchedEffect(call.id, shouldInitEngine) {
        if (shouldInitEngine) {
            iceCandidatesFlow.collect { list ->
                list.forEach { doc ->
                    if (doc.senderId != currentUserId && appliedCandidateIds.add(doc.id)) {
                        rtcManager.addRemoteIceCandidate(
                            IceCandidate(doc.sdpMid, doc.sdpMLineIndex, doc.candidate)
                        )
                    }
                }
            }
        }
    }

    // Ringing timeout: outgoing marks MISSED at 60s; incoming closes unanswered screen at 65s
    LaunchedEffect(call.id, isAccepted) {
        if (!isAccepted && call.parsedStatus == CallStatus.RINGING) {
            delay(if (isIncoming) 65_000L else 60_000L)
            if (call.parsedStatus == CallStatus.RINGING) {
                if (isIncoming) onReject() else onEnd(0L)
            }
        }
    }

    LaunchedEffect(isAccepted) {
        if (isAccepted) {
            while (true) {
                delay(1000L)
                elapsedSec++
            }
        }
    }

    DisposableEffect(rtcManager) {
        onDispose {
            rtcManager.dispose()
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "callPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseScale",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A2416), Color(0xFF0F3D24), Color(0xFF081A10))
                )
            )
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        // Full-screen remote video surface when video call is active
        if (isVideo && shouldInitEngine) {
            AndroidView(
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).apply {
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                        remoteView = this
                        rtcManager.attachRemoteRenderer(this)
                    }
                },
                onRelease = { view ->
                    if (remoteView === view) remoteView = null
                    rtcManager.detachRemoteRenderer(view)
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (!hasRemoteVideo) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                )
            }
        }

        // Local video PiP preview
        if (isVideo && shouldInitEngine && cameraOn) {
            AndroidView(
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).apply {
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                        localView = this
                        rtcManager.attachLocalRenderer(this)
                    }
                },
                onRelease = { view ->
                    if (localView === view) localView = null
                    rtcManager.detachLocalRenderer(view)
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 86.dp, end = 16.dp)
                    .size(width = 104.dp, height = 148.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.5.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = when {
                        isAccepted -> "${formatCallTimer(elapsedSec)} • $rtcStatus"
                        isIncoming -> if (isVideo) "Incoming Video Call" else "Incoming Audio Call"
                        else -> if (isVideo) "Video Calling..." else "Calling..."
                    },
                    color = PureWhite.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = peerName.ifBlank { "PulseChat User" },
                    color = PureWhite,
                    style = MaterialTheme.typography.displayLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isEngineReady) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            text = if (turnConfigured) "Relay (TURN)" else "Direct (STUN-only)",
                            color = PureWhite.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
                if (rtcError != null || permissionDeniedMsg != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(color = DangerRed.copy(alpha = 0.85f), shape = RoundedCornerShape(12.dp)) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = permissionDeniedMsg ?: rtcError.orEmpty(),
                                color = PureWhite,
                                fontSize = 12.sp,
                            )
                            if (permissionDeniedMsg != null) {
                                TextButton(
                                    onClick = { permissionLauncher.launch(requiredPermissions) },
                                    modifier = Modifier.testTag("call_retry_permissions_button"),
                                ) {
                                    Text("Allow permissions", color = PureWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            if (!isVideo || !hasRemoteVideo) {
                Box(contentAlignment = Alignment.Center) {
                    if (!isAccepted) {
                        Box(
                            modifier = Modifier
                                .size(164.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(PulseGreen.copy(alpha = 0.28f)),
                        )
                    }
                    ProfileAvatar(peerName.ifBlank { "U" }, peerPhoto, call.id, size = 128.dp)
                }
            } else {
                Spacer(modifier = Modifier.height(1.dp))
            }

            // Bottom call controls
            if (isIncoming && call.parsedStatus == CallStatus.RINGING) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    CallCircleControl(Icons.Filled.CallEnd, "Decline", DangerRed, onReject)
                    CallCircleControl(
                        if (isVideo) Icons.Filled.Videocam else Icons.Filled.Call,
                        "Accept",
                        PulseGreen,
                        {
                            if (!permissionsGranted) permissionLauncher.launch(requiredPermissions)
                            onAccept()
                        },
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        CallCircleControl(
                            if (muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            if (muted) "Unmute" else "Mute",
                            if (muted) PureWhite else Color.White.copy(alpha = 0.18f),
                            {
                                muted = !muted
                                rtcManager.setMicrophoneMuted(muted)
                            },
                            iconTint = if (muted) Color.Black else PureWhite,
                        )
                        CallCircleControl(
                            Icons.AutoMirrored.Filled.VolumeUp,
                            if (speaker) "Speaker" else "Earpiece",
                            if (speaker) PureWhite else Color.White.copy(alpha = 0.18f),
                            {
                                speaker = !speaker
                                rtcManager.setSpeakerEnabled(speaker)
                            },
                            iconTint = if (speaker) Color.Black else PureWhite,
                        )
                        if (isVideo) {
                            CallCircleControl(
                                if (cameraOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                "Camera",
                                if (cameraOn) Color.White.copy(alpha = 0.18f) else PureWhite,
                                {
                                    cameraOn = !cameraOn
                                    rtcManager.setCameraEnabled(cameraOn)
                                },
                                iconTint = if (cameraOn) PureWhite else Color.Black,
                            )
                            CallCircleControl(
                                Icons.Filled.Cameraswitch,
                                "Flip",
                                Color.White.copy(alpha = 0.18f),
                                {
                                    rtcManager.switchCamera { isFront -> frontCamera = isFront }
                                },
                            )
                        }
                    }
                    CallCircleControl(
                        Icons.Filled.CallEnd,
                        "End",
                        DangerRed,
                        { onEnd(elapsedSec.toLong()) },
                        size = 72.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun CallCircleControl(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    bgColor: Color,
    onClick: () -> Unit,
    iconTint: Color = PureWhite,
    size: androidx.compose.ui.unit.Dp = 62.dp,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = bgColor,
            modifier = Modifier.size(size),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, label, tint = iconTint, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(label, color = PureWhite, style = MaterialTheme.typography.labelMedium)
    }
}

private fun formatCallTimer(totalSec: Int): String =
    String.format(java.util.Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
