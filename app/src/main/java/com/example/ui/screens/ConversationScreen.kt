package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.R
import com.example.data.media.AudioPlayerController
import com.example.data.media.VoiceNoteRecorder
import com.example.data.model.Conversation
import com.example.data.model.ConversationType
import com.example.data.model.Message
import com.example.data.model.MessageStatus
import com.example.data.model.MessageType
import com.example.data.model.UiState
import com.example.ui.components.DoodleChatWallpaper
import com.example.ui.components.FloatingBackButton
import com.example.ui.components.ProfileAvatar
import com.example.ui.components.SoftCircleIconButton
import com.example.ui.components.parseHexColor
import com.example.ui.theme.DangerRed
import com.example.ui.theme.IncomingBubbleLight
import com.example.ui.theme.OutgoingBubbleLight
import com.example.ui.theme.PillSurfaceLight
import com.example.ui.theme.PulseGreen
import com.example.ui.theme.PulseGreenSoft
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.VerifiedBlue
import com.example.ui.viewmodel.UploadProgressState
import com.example.ui.viewmodel.UploadScope

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ConversationScreen(
    conversation: Conversation,
    currentUserId: String,
    messagesState: UiState<List<Message>>,
    allConversations: List<Conversation>,
    uploadState: UploadProgressState,
    isDark: Boolean,
    onBack: () -> Unit,
    onOpenInfo: () -> Unit,
    onStartAudioCall: () -> Unit,
    onStartVideoCall: () -> Unit,
    onJoinChannel: () -> Unit,
    onSendText: (String, Message?, Boolean, Long) -> Unit,
    onUploadMedia: (Uri, MessageType, String, Long) -> Unit,
    onRetryUpload: () -> Unit,
    onDismissUploadError: () -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onEditMessage: (String, String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onReactMessage: (Message, String) -> Unit,
    onStarMessage: (Message) -> Unit,
    onForwardMessage: (Conversation, Message) -> Unit,
    onMarkMessageRead: (Message) -> Unit,
    onOpenPhotoViewer: (List<Message>, Int) -> Unit,
    onOpenVideoPlayer: (Message) -> Unit,
    onOpenFileViewer: (Message) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val isChannel = conversation.parsedType == ConversationType.CHANNEL
    val isMember = currentUserId in conversation.memberUids
    val isAdmin = currentUserId in conversation.adminUids
    val canPost = !isChannel || isAdmin
    val accentColor = parseHexColor(conversation.chatThemeHex, PulseGreen)

    var draft by remember { mutableStateOf("") }
    var silentMode by remember { mutableStateOf(false) }
    var scheduledMillis by remember { mutableStateOf(0L) }
    var replyTarget by remember { mutableStateOf<Message?>(null) }
    var editingMessage by remember { mutableStateOf<Message?>(null) }
    var selectedMessage by remember { mutableStateOf<Message?>(null) }
    var forwardTarget by remember { mutableStateOf<Message?>(null) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }

    val voiceRecorder = remember(context) { VoiceNoteRecorder(context) }
    val audioPlayer = remember { AudioPlayerController() }
    var playingMessageId by remember { mutableStateOf<String?>(null) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }

    DisposableEffect(Unit) {
        onDispose {
            voiceRecorder.cancel()
            audioPlayer.release()
            onTypingChanged(false)
        }
    }

    var pendingAttachment by remember { mutableStateOf<Pair<Uri, MessageType>?>(null) }
    var pendingCaption by remember { mutableStateOf("") }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingCaption = ""
            pendingAttachment = uri to MessageType.IMAGE
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingCaption = ""
            pendingAttachment = uri to MessageType.VIDEO
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingCaption = ""
            pendingAttachment = uri to MessageType.FILE
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            pendingCaption = ""
            pendingAttachment = uri to MessageType.AUDIO
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceRecorder.start()
                .onSuccess { isRecording = true }
                .onFailure { onShowMessage("Could not start voice recording") }
        } else {
            onShowMessage("Microphone permission is required for voice messages")
        }
    }

    val messages = (messagesState as? UiState.Success)?.data.orEmpty()
    val displayed = remember(messages, searchQuery) {
        if (searchQuery.isBlank()) messages
        else messages.filter {
            it.text.contains(searchQuery, ignoreCase = true) ||
                it.fileName.contains(searchQuery, ignoreCase = true) ||
                it.senderName.contains(searchQuery, ignoreCase = true)
        }
    }
    val mediaImages = remember(messages) {
        messages.filter {
            (it.parsedType == MessageType.IMAGE || it.parsedType == MessageType.GIF) &&
                it.mediaUrl.isNotBlank()
        }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(displayed.size, displayed.lastOrNull()?.id) {
        if (displayed.isNotEmpty()) {
            listState.animateScrollToItem(displayed.lastIndex)
            displayed
                .asReversed()
                .asSequence()
                .filter { it.senderId != currentUserId && currentUserId !in it.readByUids }
                .take(25)
                .forEach { onMarkMessageRead(it) }
        }
    }

    DoodleChatWallpaper(isDark = isDark) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .imePadding(),
        ) {
            // Exact floating pill top bar reproducing Screenshot 3!
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FloatingBackButton(
                    onClick = onBack,
                    badgeCount = if (isChannel) messages.size.takeIf { it > 0 } else null,
                )

                Spacer(modifier = Modifier.width(8.dp))

                // Center floating pill title
                Surface(
                    onClick = onOpenInfo,
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .shadow(4.dp, RoundedCornerShape(28.dp), spotColor = Color.Black.copy(alpha = 0.08f))
                        .border(0.8.dp, SubtleBorder.copy(alpha = 0.8f), RoundedCornerShape(28.dp))
                        .testTag("conversation_header_pill"),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = conversation.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val typingOthers = conversation.typingUids.any { it != currentUserId }
                        val subtitle = when {
                            typingOthers -> "typing..."
                            isChannel -> "${conversation.subscriberCount} subscribers"
                            conversation.parsedType == ConversationType.GROUP -> "${conversation.memberUids.size} members"
                            else -> "Tap for info"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.sp,
                            color = if (typingOthers) PulseGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (isChannel) {
                    ProfileAvatar(
                        name = conversation.title,
                        photoUrl = conversation.photoUrl,
                        colorKey = conversation.id,
                        colorHex = conversation.avatarColorHex,
                        size = 48.dp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenInfo),
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (conversation.parsedType == ConversationType.DIRECT) {
                            SoftCircleIconButton(
                                icon = Icons.Filled.Call,
                                contentDescription = stringResource(R.string.cd_call_audio),
                                onClick = onStartAudioCall,
                                iconTint = accentColor,
                                testTag = "chat_audio_call_button",
                            )
                            SoftCircleIconButton(
                                icon = Icons.Filled.Videocam,
                                contentDescription = stringResource(R.string.cd_call_video),
                                onClick = onStartVideoCall,
                                iconTint = accentColor,
                                testTag = "chat_video_call_button",
                            )
                        } else {
                            SoftCircleIconButton(
                                icon = Icons.Filled.Search,
                                contentDescription = stringResource(R.string.cd_search),
                                onClick = { showSearchBar = !showSearchBar },
                            )
                            ProfileAvatar(
                                name = conversation.title,
                                photoUrl = conversation.photoUrl,
                                colorKey = conversation.id,
                                colorHex = conversation.avatarColorHex,
                                size = 48.dp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = onOpenInfo),
                            )
                        }
                    }
                }
            }

            if (showSearchBar) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            decorationBox = { inner ->
                                if (searchQuery.isEmpty()) Text("Search in chat...", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                inner()
                            },
                        )
                        IconButton(onClick = { searchQuery = ""; showSearchBar = false }) {
                            Icon(Icons.Filled.Close, stringResource(R.string.action_cancel), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Upload progress banner with retry (scoped to media uploads in this conversation)
            val showMediaBanner = uploadState.scope == UploadScope.MEDIA &&
                (uploadState.pendingConversationId == null || uploadState.pendingConversationId == conversation.id) &&
                (uploadState.active || uploadState.error != null)
            if (showMediaBanner) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .shadow(3.dp, RoundedCornerShape(16.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        if (uploadState.active) {
                            Text(uploadState.label, style = MaterialTheme.typography.labelMedium)
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { uploadState.progress.coerceIn(0f, 1f) },
                                color = PulseGreen,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (uploadState.error != null) {
                            Text(uploadState.error, color = DangerRed, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = onDismissUploadError) { Text("Dismiss") }
                                if (uploadState.pendingUri != null) {
                                    TextButton(onClick = onRetryUpload) { Text("Retry", color = PulseGreen, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                    }
                }
            }

            // Messages list
            Box(modifier = Modifier.weight(1f)) {
                when (messagesState) {
                    is UiState.Loading -> CircularProgressIndicator(color = PulseGreen, modifier = Modifier.align(Alignment.Center))
                    is UiState.Error -> Text(
                        text = messagesState.message,
                        color = DangerRed,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    )
                    is UiState.Success -> {
                        if (displayed.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                            ) {
                                Text(
                                    text = if (isChannel) "No broadcasts posted yet" else "No messages yet — say hello!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(displayed, key = { it.id }) { msg ->
                                    if (isChannel) {
                                        BroadcastPostCard(
                                            message = msg,
                                            isPlaying = playingMessageId == msg.id,
                                            playbackSpeed = playbackSpeed,
                                            onPlayToggle = {
                                                if (playingMessageId == msg.id) {
                                                    audioPlayer.pause(); playingMessageId = null
                                                } else {
                                                    playingMessageId = msg.id
                                                    audioPlayer.playUrl(
                                                        url = msg.mediaUrl,
                                                        speed = playbackSpeed,
                                                        onComplete = { playingMessageId = null },
                                                        onError = { playingMessageId = null; onShowMessage(it) },
                                                    )
                                                }
                                            },
                                            onSpeedToggle = {
                                                playbackSpeed = when (playbackSpeed) {
                                                    1f -> 1.5f
                                                    1.5f -> 2f
                                                    else -> 1f
                                                }
                                            },
                                            onImageClick = {
                                                val idx = mediaImages.indexOfFirst { it.id == msg.id }.coerceAtLeast(0)
                                                if (mediaImages.isNotEmpty()) onOpenPhotoViewer(mediaImages, idx)
                                            },
                                            onVideoClick = { onOpenVideoPlayer(msg) },
                                            onFileClick = { onOpenFileViewer(msg) },
                                            onForward = { forwardTarget = msg },
                                            onLongPress = { selectedMessage = msg },
                                        )
                                    } else {
                                        MessageBubble(
                                            message = msg,
                                            isMine = msg.senderId == currentUserId,
                                            isGroup = conversation.parsedType == ConversationType.GROUP,
                                            isPlaying = playingMessageId == msg.id,
                                            playbackSpeed = playbackSpeed,
                                            onPlayToggle = {
                                                if (playingMessageId == msg.id) {
                                                    audioPlayer.pause(); playingMessageId = null
                                                } else {
                                                    playingMessageId = msg.id
                                                    audioPlayer.playUrl(
                                                        url = msg.mediaUrl,
                                                        speed = playbackSpeed,
                                                        onComplete = { playingMessageId = null },
                                                        onError = { playingMessageId = null; onShowMessage(it) },
                                                    )
                                                }
                                            },
                                            onSpeedToggle = {
                                                playbackSpeed = when (playbackSpeed) {
                                                    1f -> 1.5f
                                                    1.5f -> 2f
                                                    else -> 1f
                                                }
                                            },
                                            onImageClick = {
                                                val idx = mediaImages.indexOfFirst { it.id == msg.id }.coerceAtLeast(0)
                                                if (mediaImages.isNotEmpty()) onOpenPhotoViewer(mediaImages, idx)
                                            },
                                            onVideoClick = { onOpenVideoPlayer(msg) },
                                            onFileClick = { onOpenFileViewer(msg) },
                                            onLongPress = { selectedMessage = msg },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Reply / Edit preview strip
            if (replyTarget != null || editingMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(32.dp)
                                .background(PulseGreen, RoundedCornerShape(2.dp)),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (editingMessage != null) "Editing message" else "Replying to ${replyTarget?.senderName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = PulseGreen,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = (editingMessage ?: replyTarget)?.text.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { replyTarget = null; editingMessage = null; draft = "" }) {
                            Icon(Icons.Filled.Close, stringResource(R.string.action_cancel))
                        }
                    }
                }
            }

            // Exact Screenshot 3 Composer Bar OR Subscribe button for non-admin channel viewers
            if (!canPost) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(12.dp),
                    shape = RoundedCornerShape(26.dp),
                ) {
                    Button(
                        onClick = {
                            if (isMember) onShowMessage("Muted/Unmuted notifications from Channel Info")
                            else onJoinChannel()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                        shape = RoundedCornerShape(26.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                    ) {
                        Text(
                            text = if (isMember) "SUBSCRIBED" else "SUBSCRIBE",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Paperclip attachment button
                    SoftCircleIconButton(
                        icon = Icons.Filled.AttachFile,
                        contentDescription = stringResource(R.string.cd_attach),
                        onClick = { showAttachSheet = true },
                        testTag = "composer_attach_button",
                    )

                    // Rounded white pill input with Notification Bell & Schedule Clock inside
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .weight(1f)
                            .shadow(3.dp, RoundedCornerShape(28.dp), spotColor = Color.Black.copy(alpha = 0.08f))
                            .border(0.8.dp, SubtleBorder, RoundedCornerShape(28.dp)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicTextField(
                                value = draft,
                                onValueChange = {
                                    draft = it
                                    onTypingChanged(it.isNotBlank())
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 12.dp)
                                    .testTag("composer_input"),
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(PulseGreen),
                                decorationBox = { inner ->
                                    if (draft.isEmpty()) {
                                        Text(
                                            text = if (isRecording) "Recording voice..." else if (isChannel) "Broadcast" else "Message",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                    }
                                    inner()
                                },
                            )

                            IconButton(
                                onClick = {
                                    silentMode = !silentMode
                                    onShowMessage(if (silentMode) "Silent send enabled" else "Notification sound enabled")
                                },
                                modifier = Modifier.testTag("composer_bell_button"),
                            ) {
                                Icon(
                                    imageVector = if (silentMode) Icons.Filled.NotificationsOff else Icons.Filled.NotificationsActive,
                                    contentDescription = stringResource(R.string.cd_toggle_silent),
                                    tint = if (silentMode) PulseGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                            IconButton(
                                onClick = { showScheduleDialog = true },
                                modifier = Modifier.testTag("composer_schedule_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Schedule,
                                    contentDescription = stringResource(R.string.cd_schedule_message),
                                    tint = if (scheduledMillis > 0L) PulseGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    // Microphone button <-> Green Send button
                    if (draft.isNotBlank()) {
                        SoftCircleIconButton(
                            icon = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.cd_send_message),
                            onClick = {
                                val text = draft.trim()
                                val edit = editingMessage
                                if (edit != null) {
                                    onEditMessage(edit.id, text)
                                    editingMessage = null
                                } else {
                                    onSendText(text, replyTarget, silentMode, scheduledMillis)
                                    replyTarget = null
                                    scheduledMillis = 0L
                                }
                                draft = ""
                                onTypingChanged(false)
                            },
                            containerColor = PulseGreen,
                            iconTint = PureWhite,
                            hasBorder = false,
                            testTag = "composer_send_button",
                        )
                    } else if (isRecording) {
                        SoftCircleIconButton(
                            icon = Icons.Filled.Stop,
                            contentDescription = "Stop recording",
                            onClick = {
                                val note = voiceRecorder.stop()
                                isRecording = false
                                if (note != null) {
                                    onUploadMedia(note.uri, MessageType.VOICE, "", note.durationMs)
                                }
                            },
                            containerColor = DangerRed,
                            iconTint = PureWhite,
                            hasBorder = false,
                            testTag = "composer_stop_voice_button",
                        )
                    } else {
                        SoftCircleIconButton(
                            icon = Icons.Filled.Mic,
                            contentDescription = stringResource(R.string.cd_voice_record),
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    voiceRecorder.start()
                                        .onSuccess { isRecording = true }
                                        .onFailure { onShowMessage("Could not start voice recording") }
                                } else {
                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            testTag = "composer_mic_button",
                        )
                    }
                }
            }
        }
    }

    // Attachment bottom sheet (uses zero-permission Android Photo Picker!)
    if (showAttachSheet) {
        ModalBottomSheet(onDismissRequest = { showAttachSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Share attachment", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                AttachRow(Icons.Filled.Image, "Photo", PulseGreen) {
                    showAttachSheet = false
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                AttachRow(Icons.Filled.Videocam, "Video", VerifiedBlue) {
                    showAttachSheet = false
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }
                AttachRow(Icons.Filled.Description, "Document / PDF", Color(0xFFF59E0B)) {
                    showAttachSheet = false
                    filePicker.launch(arrayOf("*/*"))
                }
                AttachRow(Icons.Filled.Audiotrack, "Audio file", Color(0xFFC46BE8)) {
                    showAttachSheet = false
                    audioPicker.launch("audio/*")
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // Message action sheet (Reply, Edit, React, Star, Forward, Delete)
    selectedMessage?.let { msg ->
        ModalBottomSheet(onDismissRequest = { selectedMessage = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    listOf("❤️", "👍", "🔥", "😂", "👏", "🙏").forEach { emoji ->
                        Text(
                            text = emoji,
                            fontSize = 26.sp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    onReactMessage(msg, emoji)
                                    selectedMessage = null
                                }
                                .padding(8.dp),
                        )
                    }
                }
                TextButton(onClick = { replyTarget = msg; selectedMessage = null }) { Text("Reply") }
                TextButton(onClick = { forwardTarget = msg; selectedMessage = null }) { Text("Forward") }
                TextButton(onClick = { onStarMessage(msg); selectedMessage = null }) {
                    Text(if (currentUserId in msg.starredByUids) "Unstar" else "Star Message")
                }
                if (msg.senderId == currentUserId && !msg.deleted && msg.parsedType == MessageType.TEXT) {
                    TextButton(onClick = { editingMessage = msg; draft = msg.text; selectedMessage = null }) {
                        Text("Edit")
                    }
                }
                if (msg.senderId == currentUserId && !msg.deleted) {
                    TextButton(onClick = { onDeleteMessage(msg.id); selectedMessage = null }) {
                        Text("Delete", color = DangerRed)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    // Forward target dialog
    forwardTarget?.let { msg ->
        AlertDialog(
            onDismissRequest = { forwardTarget = null },
            title = { Text("Forward message") },
            text = {
                LazyColumn(modifier = Modifier.height(240.dp)) {
                    items(allConversations, key = { it.id }) { target ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onForwardMessage(target, msg)
                                    forwardTarget = null
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProfileAvatar(target.title, target.photoUrl, target.id, target.avatarColorHex, size = 38.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(target.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { forwardTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (showScheduleDialog) {
        AlertDialog(
            onDismissRequest = { showScheduleDialog = false },
            title = { Text("Schedule message") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose a send time tag for your next message:", style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { scheduledMillis = System.currentTimeMillis() + 30 * 60 * 1000L; showScheduleDialog = false }) {
                        Text("In 30 minutes")
                    }
                    TextButton(onClick = { scheduledMillis = System.currentTimeMillis() + 60 * 60 * 1000L; showScheduleDialog = false }) {
                        Text("In 1 hour")
                    }
                    TextButton(onClick = { scheduledMillis = 0L; showScheduleDialog = false }) {
                        Text("Send immediately")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showScheduleDialog = false }) { Text("Close") }
            },
        )
    }

    pendingAttachment?.let { (uri, type) ->
        val attachmentLabel = when (type) {
            MessageType.IMAGE -> "Send photo"
            MessageType.VIDEO -> "Send video"
            MessageType.AUDIO -> "Send audio"
            MessageType.FILE -> "Send file"
            else -> "Send attachment"
        }
        val fileSummary = remember(uri) {
            runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val formattedSize = if (size > 0L) " • ${formatBytes(size)}" else ""
                        name.ifBlank { uri.lastPathSegment.orEmpty().ifBlank { "Selected file" } } + formattedSize
                    } else null
                }
            }.getOrNull() ?: (uri.lastPathSegment.orEmpty().ifBlank { "Selected attachment" })
        }

        AlertDialog(
            onDismissRequest = {
                pendingAttachment = null
                pendingCaption = ""
            },
            title = { Text(attachmentLabel) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (type == MessageType.IMAGE) {
                        AsyncImage(
                            model = uri,
                            contentDescription = "Selected photo preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, SubtleBorder, RoundedCornerShape(14.dp)),
                        )
                    } else {
                        val icon = when (type) {
                            MessageType.VIDEO -> Icons.Filled.Videocam
                            MessageType.AUDIO -> Icons.Filled.Audiotrack
                            else -> Icons.Filled.Description
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = PillSurfaceLight,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(PulseGreenSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(icon, null, tint = PulseGreen, modifier = Modifier.size(24.dp))
                                }
                                Text(
                                    text = fileSummary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFF111827),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = pendingCaption,
                        onValueChange = { pendingCaption = it },
                        label = { Text("Add a caption (optional)") },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("attachment_caption_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val caption = pendingCaption.trim()
                        pendingAttachment = null
                        pendingCaption = ""
                        onUploadMedia(uri, type, caption, 0L)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                    modifier = Modifier.testTag("send_attachment_button"),
                ) {
                    Text("Send")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingAttachment = null
                        pendingCaption = ""
                    },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun AttachRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BroadcastPostCard(
    message: Message,
    isPlaying: Boolean,
    playbackSpeed: Float,
    onPlayToggle: () -> Unit,
    onSpeedToggle: () -> Unit,
    onImageClick: () -> Unit,
    onVideoClick: () -> Unit,
    onFileClick: () -> Unit,
    onForward: () -> Unit,
    onLongPress: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = PureWhite,
            modifier = Modifier
                .weight(1f)
                .shadow(3.dp, RoundedCornerShape(18.dp), spotColor = Color.Black.copy(alpha = 0.08f))
                .combinedClickable(onClick = {}, onLongClick = onLongPress),
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                MessageContentBody(
                    message = message,
                    isPlaying = isPlaying,
                    playbackSpeed = playbackSpeed,
                    onPlayToggle = onPlayToggle,
                    onSpeedToggle = onSpeedToggle,
                    onImageClick = onImageClick,
                    onVideoClick = onVideoClick,
                    onFileClick = onFileClick,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.RemoveRedEye,
                        contentDescription = "Views",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "${message.viewCount.coerceAtLeast(1)}  ${formatMessageTime(message.createdAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Floating circular gray forward arrow button reproducing Screenshot 3!
        Surface(
            onClick = onForward,
            shape = CircleShape,
            color = Color(0xCC9CA3AF),
            modifier = Modifier.size(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Forward,
                    contentDescription = "Forward post",
                    tint = PureWhite,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: Message,
    isMine: Boolean,
    isGroup: Boolean,
    isPlaying: Boolean,
    playbackSpeed: Float,
    onPlayToggle: () -> Unit,
    onSpeedToggle: () -> Unit,
    onImageClick: () -> Unit,
    onVideoClick: () -> Unit,
    onFileClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val bubbleColor = if (isMine) OutgoingBubbleLight else IncomingBubbleLight
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isMine) 18.dp else 4.dp,
                bottomEnd = if (isMine) 4.dp else 18.dp,
            ),
            color = bubbleColor,
            modifier = Modifier
                .widthIn(max = 290.dp)
                .shadow(2.dp, RoundedCornerShape(18.dp), spotColor = Color.Black.copy(alpha = 0.06f))
                .combinedClickable(onClick = {}, onLongClick = onLongPress),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (isGroup && !isMine && message.senderName.isNotBlank()) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelMedium,
                        color = PulseGreen,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (message.forwardedFromName.isNotBlank()) {
                    Text(
                        text = "Forwarded from ${message.forwardedFromName}",
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = PulseGreen,
                    )
                }
                if (message.replyToText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.05f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Column {
                            Text(
                                text = message.replyToSenderName,
                                style = MaterialTheme.typography.labelSmall,
                                color = PulseGreen,
                            )
                            Text(
                                text = message.replyToText,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                MessageContentBody(
                    message = message,
                    isPlaying = isPlaying,
                    playbackSpeed = playbackSpeed,
                    onPlayToggle = onPlayToggle,
                    onSpeedToggle = onSpeedToggle,
                    onImageClick = onImageClick,
                    onVideoClick = onVideoClick,
                    onFileClick = onFileClick,
                )

                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    if (message.starredByUids.isNotEmpty()) {
                        Icon(Icons.Filled.Star, null, tint = Color(0xFFF5B400), modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                    }
                    if (message.edited) {
                        Text("edited ", fontSize = 10.sp, color = Color(0xFF6B7280))
                    }
                    Text(
                        text = formatMessageTime(message.createdAt),
                        fontSize = 10.sp,
                        color = Color(0xFF6B7280),
                    )
                    if (isMine) {
                        Spacer(modifier = Modifier.width(3.dp))
                        val tickIcon = if (message.parsedStatus == MessageStatus.SENT) Icons.Filled.Done else Icons.Filled.DoneAll
                        val tickColor = if (message.parsedStatus == MessageStatus.READ) VerifiedBlue else Color(0xFF6B7280)
                        Icon(tickIcon, null, tint = tickColor, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        if (message.reactions.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = PureWhite,
                modifier = Modifier
                    .padding(top = 2.dp, start = 6.dp, end = 6.dp)
                    .shadow(2.dp, RoundedCornerShape(12.dp)),
            ) {
                Text(
                    text = message.reactions.values.distinct().joinToString(" "),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun MessageContentBody(
    message: Message,
    isPlaying: Boolean,
    playbackSpeed: Float,
    onPlayToggle: () -> Unit,
    onSpeedToggle: () -> Unit,
    onImageClick: () -> Unit,
    onVideoClick: () -> Unit,
    onFileClick: () -> Unit,
) {
    if (message.deleted) {
        Text(
            text = "This message was deleted",
            style = MaterialTheme.typography.bodyMedium,
            fontStyle = FontStyle.Italic,
            color = Color(0xFF6B7280),
        )
        return
    }
    when (message.parsedType) {
        MessageType.IMAGE, MessageType.GIF -> {
            if (message.mediaUrl.isNotBlank()) {
                AsyncImage(
                    model = message.mediaUrl,
                    contentDescription = message.text.ifBlank { "Image" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onImageClick),
                )
            }
            if (message.text.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(message.text, style = MaterialTheme.typography.bodyLarge, color = Color(0xFF111827))
            }
        }
        MessageType.VIDEO -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF111827))
                    .clickable(onClick = onVideoClick),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.9f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.PlayArrow, "Play video", tint = Color(0xFF111827), modifier = Modifier.size(30.dp))
                }
            }
            if (message.text.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(message.text, style = MaterialTheme.typography.bodyLarge, color = Color(0xFF111827))
            }
        }
        MessageType.VOICE, MessageType.AUDIO -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(onClick = onPlayToggle) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = PulseGreen,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (message.parsedType == MessageType.VOICE) "Voice message" else message.fileName.ifBlank { "Audio" },
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF111827),
                    )
                    Text(
                        text = formatDurationMs(message.durationMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF6B7280),
                    )
                }
                TextButton(onClick = onSpeedToggle) {
                    Text("${playbackSpeed}x", color = PulseGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        MessageType.FILE -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PillSurfaceLight)
                    .clickable(onClick = onFileClick)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PulseGreenSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Description, null, tint = PulseGreen)
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(message.fileName.ifBlank { "Document" }, style = MaterialTheme.typography.labelLarge, color = Color(0xFF111827), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(formatBytes(message.fileSizeBytes), style = MaterialTheme.typography.bodySmall, color = Color(0xFF6B7280))
                }
            }
        }
        else -> {
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyLarge,
                color = if (message.parsedType == MessageType.LINK) VerifiedBlue else Color(0xFF111827),
            )
        }
    }
}

private fun formatDurationMs(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(java.util.Locale.US, "%d:%02d", sec / 60, sec % 60)
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576f)
    bytes >= 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024f)
    bytes > 0 -> "$bytes B"
    else -> "File"
}
