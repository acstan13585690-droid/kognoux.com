package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.auth.performSignOut
import com.example.data.cloudinary.CloudinaryUploader
import com.example.data.model.CallStatus
import com.example.data.model.CallType
import com.example.data.model.Conversation
import com.example.data.model.ConversationType
import com.example.data.model.Message
import com.example.data.model.PublicProfile
import com.example.data.model.UiState
import com.example.data.notifications.NotificationHelper
import com.example.data.notifications.OneSignalBridge
import com.example.data.repository.CallsAndNewsRepository
import com.example.data.repository.PulseChatRepository
import com.example.ui.components.FloatingBottomNavBar
import com.example.ui.components.MainTab
import com.example.ui.screens.AccountSettingsScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BlockedUsersScreen
import com.example.ui.screens.CallSessionScreen
import com.example.ui.screens.CallsScreen
import com.example.ui.screens.ChannelInfoScreen
import com.example.ui.screens.ChatOrGroupInfoScreen
import com.example.ui.screens.ChatsHomeScreen
import com.example.ui.screens.ContactSearchScreen
import com.example.ui.screens.ConversationScreen
import com.example.ui.screens.FileDownloadsScreen
import com.example.ui.screens.MediaGalleryScreen
import com.example.ui.screens.NewChatScreen
import com.example.ui.screens.NewMessageScreen
import com.example.ui.screens.NewsFeedScreen
import com.example.ui.screens.NotificationsSettingsScreen
import com.example.ui.screens.PhotoViewerScreen
import com.example.ui.screens.PrivacySecurityScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.UserProfileScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.PulseChatViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

data class IncomingCallIntent(
    val callId: String,
    val autoAccept: Boolean = false,
)

private sealed interface AppDestination {
    data object MainTabs : AppDestination
    data class ConversationView(val conversationId: String) : AppDestination
    data class ConversationInfo(val conversationId: String) : AppDestination
    data class MediaGallery(val conversationId: String) : AppDestination
    data object NewChat : AppDestination
    data object NewMessage : AppDestination
    data object ContactSearch : AppDestination
    data class UserProfile(val profile: PublicProfile) : AppDestination
    data class PhotoViewer(val photos: List<Message>, val initialIndex: Int, val conversationId: String) : AppDestination
    data class VideoPlayer(val message: Message) : AppDestination
    data class FileDownloads(val activeFile: Message? = null) : AppDestination
    data class CallSession(val callId: String) : AppDestination
    data object PrivacySecurity : AppDestination
    data object NotificationsSettings : AppDestination
    data object AccountSettings : AppDestination
    data object BlockedUsers : AppDestination
}

@Composable
fun PulseChatRoot(
    incomingCallIntent: IncomingCallIntent? = null,
    onIncomingCallIntentConsumed: () -> Unit = {},
    openConversationId: String? = null,
    onOpenConversationConsumed: () -> Unit = {},
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        MyApplicationTheme(darkTheme = false) {
            AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
        }
    } else {
        androidx.compose.runtime.key(user.uid) {
            AuthenticatedPulseChatApp(
                currentUserId = user.uid,
                incomingCallIntent = incomingCallIntent,
                onIncomingCallIntentConsumed = onIncomingCallIntentConsumed,
                openConversationId = openConversationId,
                onOpenConversationConsumed = onOpenConversationConsumed,
            )
        }
    }
}

@Composable
private fun AuthenticatedPulseChatApp(
    currentUserId: String,
    incomingCallIntent: IncomingCallIntent?,
    onIncomingCallIntentConsumed: () -> Unit,
    openConversationId: String?,
    onOpenConversationConsumed: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: PulseChatViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                PulseChatViewModel(
                    chatRepo = PulseChatRepository(db),
                    callsNewsRepo = CallsAndNewsRepository(db),
                    uploader = CloudinaryUploader(app),
                    currentUserId = currentUserId,
                )
            }
        }
    )

    val accountState by viewModel.accountState.collectAsStateWithLifecycle()
    val contactsState by viewModel.contactsState.collectAsStateWithLifecycle()
    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val chatPrefsState by viewModel.chatPrefsState.collectAsStateWithLifecycle()
    val callsState by viewModel.callsState.collectAsStateWithLifecycle()
    val newsState by viewModel.newsState.collectAsStateWithLifecycle()
    val blockedState by viewModel.blockedState.collectAsStateWithLifecycle()
    val downloadsState by viewModel.downloadsState.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val uploadState by viewModel.uploadState.collectAsStateWithLifecycle()

    val account = (accountState as? UiState.Success)?.data
    val contacts = (contactsState as? UiState.Success)?.data.orEmpty()
    val rawConversations = (conversationsState as? UiState.Success)?.data.orEmpty()
    val contactsById = remember(contacts) { contacts.associateBy { it.userId } }

    // Keep direct chat avatars & names synced with live public_profiles so updated profile photos appear everywhere
    val conversations = remember(rawConversations, contactsById, currentUserId) {
        rawConversations.map { conv ->
            if (conv.parsedType == ConversationType.DIRECT) {
                val peerId = conv.memberUids.firstOrNull { it != currentUserId }
                val livePeer = peerId?.let { contactsById[it] }
                if (livePeer != null) {
                    conv.copy(
                        title = livePeer.displayName.ifBlank { conv.title },
                        photoUrl = livePeer.photoUrl.ifBlank { conv.photoUrl },
                        avatarColorHex = livePeer.avatarColorHex.ifBlank { conv.avatarColorHex },
                    )
                } else conv
            } else conv
        }
    }
    val resolvedConversationsState = remember(conversationsState, conversations) {
        when (conversationsState) {
            is UiState.Success -> UiState.Success(conversations)
            else -> conversationsState
        }
    }

    val chatPrefs = (chatPrefsState as? UiState.Success)?.data.orEmpty()
    val calls = (callsState as? UiState.Success)?.data.orEmpty()
    val blocked = (blockedState as? UiState.Success)?.data.orEmpty()
    val downloads = (downloadsState as? UiState.Success)?.data.orEmpty()

    val isDark = account?.darkThemeEnabled ?: false
    val totalUnread = remember(conversations, chatPrefs) {
        conversations.sumOf { (chatPrefs[it.id]?.unreadCount ?: 0L).toInt() }
    }

    var currentTab by remember { mutableStateOf(MainTab.CHATS) }
    var destination by remember { mutableStateOf<AppDestination>(AppDestination.MainTabs) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Track lifecycle presence
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setPresence(true)
                Lifecycle.Event.ON_PAUSE -> viewModel.setPresence(false)
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Show toast messages cleanly
    LaunchedEffect(toastMessage) {
        toastMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearToast()
        }
    }

    // Request POST_NOTIFICATIONS runtime permission politely once on Android 13+
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }
    var askedNotifPermission by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !askedNotifPermission &&
            !NotificationHelper.hasNotificationPermission(context)
        ) {
            askedNotifPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(currentUserId) {
        OneSignalBridge.login(currentUserId)
    }

    // Route incoming call notification tap / Accept action directly to that exact callId
    LaunchedEffect(incomingCallIntent) {
        val intentCall = incomingCallIntent ?: return@LaunchedEffect
        NotificationHelper.cancelCallNotification(context, intentCall.callId)
        destination = AppDestination.CallSession(intentCall.callId)
        if (intentCall.autoAccept) {
            viewModel.updateCallStatus(intentCall.callId, CallStatus.ACCEPTED)
        }
        onIncomingCallIntentConsumed()
    }

    // Route message notification tap directly to that exact conversationId
    LaunchedEffect(openConversationId) {
        val convId = openConversationId ?: return@LaunchedEffect
        viewModel.markConversationRead(convId)
        destination = AppDestination.ConversationView(convId)
        onOpenConversationConsumed()
    }

    // Surface incoming ringing call automatically while app is open & ignore expired calls
    val incomingRingingCall = remember(calls, currentUserId) {
        calls.firstOrNull { call ->
            val createdMs = call.createdAt?.toDate()?.time ?: 0L
            call.calleeId == currentUserId &&
                call.parsedStatus == CallStatus.RINGING &&
                !NotificationHelper.isCallExpired(createdMs)
        }
    }
    LaunchedEffect(incomingRingingCall?.id) {
        if (incomingRingingCall != null && destination !is AppDestination.CallSession) {
            if (account?.notificationsEnabled != false) {
                val createdMs = incomingRingingCall.createdAt?.toDate()?.time ?: 0L
                NotificationHelper.showIncomingCallNotification(
                    context = context,
                    callId = incomingRingingCall.id,
                    callerName = incomingRingingCall.callerName.ifBlank { "PulseChat Call" },
                    isVideo = incomingRingingCall.parsedType == CallType.VIDEO,
                    createdAtMillis = createdMs,
                    callerPhotoUrl = incomingRingingCall.callerPhotoUrl,
                    playRingtone = account?.callRingtoneEnabled ?: true,
                )
            }
            destination = AppDestination.CallSession(incomingRingingCall.id)
        }
    }

    MyApplicationTheme(darkTheme = isDark) {
        Scaffold(
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = if (destination == AppDestination.MainTabs) 78.dp else 12.dp),
                )
            },
        ) { _ ->
            Box(modifier = Modifier.fillMaxSize()) {
                when (val dest = destination) {
                    is AppDestination.MainTabs -> {
                        Crossfade(targetState = currentTab, label = "tabSwitch") { tab ->
                            when (tab) {
                                MainTab.CHATS -> ChatsHomeScreen(
                                    currentUserId = currentUserId,
                                    conversationsState = resolvedConversationsState,
                                    chatPrefs = chatPrefs,
                                    onOpenConversation = { c ->
                                        viewModel.markConversationRead(c.id)
                                        destination = AppDestination.ConversationView(c.id)
                                    },
                                    onOpenNewChat = { destination = AppDestination.NewChat },
                                    onOpenNewMessage = { destination = AppDestination.NewMessage },
                                    onOpenSearch = { destination = AppDestination.ContactSearch },
                                    onDeleteConversation = { viewModel.deleteConversation(it) },
                                )
                                MainTab.CALLS -> CallsScreen(
                                    currentUserId = currentUserId,
                                    callsState = callsState,
                                    contacts = contacts,
                                    onStartCall = { p, type ->
                                        viewModel.startCall(p.userId, p.displayName, p.photoUrl, type) { callId ->
                                            destination = AppDestination.CallSession(callId)
                                        }
                                    },
                                    onCallAgain = { record ->
                                        val isIncoming = record.calleeId == currentUserId
                                        val peerId = if (isIncoming) record.callerId else record.calleeId
                                        val livePeer = contactsById[peerId]
                                        val peerName = livePeer?.displayName ?: if (isIncoming) record.callerName else record.calleeName
                                        val peerPhoto = livePeer?.photoUrl ?: if (isIncoming) record.callerPhotoUrl else record.calleePhotoUrl
                                        viewModel.startCall(peerId, peerName, peerPhoto, record.parsedType) { callId ->
                                            destination = AppDestination.CallSession(callId)
                                        }
                                    },
                                )
                                MainTab.NEWS -> NewsFeedScreen(
                                    newsState = newsState,
                                    onPublishPost = { title, summary, cat, bucket, img, link ->
                                        viewModel.publishNews(title, summary, cat, bucket, img, link)
                                    },
                                    onPostViewed = { viewModel.incrementNewsView(it) },
                                )
                                MainTab.SETTINGS -> SettingsScreen(
                                    account = account,
                                    onOpenAccount = { destination = AppDestination.AccountSettings },
                                    onOpenPrivacy = { destination = AppDestination.PrivacySecurity },
                                    onOpenNotifications = { destination = AppDestination.NotificationsSettings },
                                    onOpenDownloads = { destination = AppDestination.FileDownloads() },
                                    onOpenBlocked = { destination = AppDestination.BlockedUsers },
                                    onToggleDarkTheme = { viewModel.updateSetting("darkThemeEnabled", it) },
                                    onLanguageChange = { viewModel.updateSetting("languageCode", it) },
                                    onLogOut = {
                                        viewModel.setPresence(false)
                                        OneSignalBridge.logout()
                                        scope.launch {
                                            viewModel.clearFcmTokenForSignOut()
                                            performSignOut(credentialManager, scope)
                                        }
                                    },
                                    onShowMessage = { viewModel.showMessage(it) },
                                )
                            }
                        }

                        FloatingBottomNavBar(
                            currentTab = currentTab,
                            unreadChatsCount = totalUnread,
                            userPhotoUrl = account?.photoUrl.orEmpty(),
                            isDark = isDark,
                            onTabSelected = { currentTab = it },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }

                    is AppDestination.ConversationView -> {
                        val conv = conversations.firstOrNull { it.id == dest.conversationId }
                        if (conv == null && conversationsState is UiState.Loading) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        } else if (conv == null) {
                            LaunchedEffect(conversationsState, dest.conversationId) {
                                destination = AppDestination.MainTabs
                            }
                        } else {
                            val messagesState by remember(conv.id) {
                                viewModel.observeMessages(conv.id)
                            }.collectAsState(initial = UiState.Loading)

                            DisposableEffect(conv.id) {
                                NotificationHelper.activeConversationId = conv.id
                                onDispose {
                                    if (NotificationHelper.activeConversationId == conv.id) {
                                        NotificationHelper.activeConversationId = null
                                    }
                                }
                            }

                            ConversationScreen(
                                conversation = conv,
                                currentUserId = currentUserId,
                                messagesState = messagesState,
                                allConversations = conversations,
                                uploadState = uploadState,
                                isDark = isDark,
                                onBack = { destination = AppDestination.MainTabs },
                                onOpenInfo = { destination = AppDestination.ConversationInfo(conv.id) },
                                onStartAudioCall = {
                                    val peerId = conv.memberUids.firstOrNull { it != currentUserId } ?: return@ConversationScreen
                                    viewModel.startCall(peerId, conv.title, conv.photoUrl, CallType.AUDIO) { id ->
                                        destination = AppDestination.CallSession(id)
                                    }
                                },
                                onStartVideoCall = {
                                    val peerId = conv.memberUids.firstOrNull { it != currentUserId } ?: return@ConversationScreen
                                    viewModel.startCall(peerId, conv.title, conv.photoUrl, CallType.VIDEO) { id ->
                                        destination = AppDestination.CallSession(id)
                                    }
                                },
                                onJoinChannel = { viewModel.joinChannel(conv) },
                                onSendText = { text, reply, silent, sched ->
                                    viewModel.sendTextMessage(conv, text, reply, silent, sched)
                                },
                                onUploadMedia = { uri, type, cap, dur ->
                                    viewModel.uploadAndSendMedia(conv, uri, type, cap, dur)
                                },
                                onRetryUpload = {
                                    uploadState.pendingUri?.let { uri ->
                                        viewModel.uploadAndSendMedia(
                                            conversation = conv,
                                            uri = uri,
                                            messageType = uploadState.pendingType,
                                            caption = uploadState.pendingCaption,
                                            durationMs = uploadState.pendingDurationMs,
                                        )
                                    }
                                },
                                onDismissUploadError = { viewModel.dismissUploadError() },
                                onTypingChanged = { typing -> viewModel.setTyping(conv.id, typing) },
                                onEditMessage = { mid, text -> viewModel.editMessage(conv.id, mid, text) },
                                onDeleteMessage = { mid -> viewModel.deleteMessage(conv.id, mid) },
                                onReactMessage = { msg, emoji -> viewModel.toggleReaction(conv.id, msg, emoji) },
                                onStarMessage = { msg -> viewModel.toggleStar(conv.id, msg) },
                                onForwardMessage = { target, msg -> viewModel.forwardMessage(target, msg) },
                                onMarkMessageRead = { msg -> viewModel.markMessageRead(conv.id, msg) },
                                onOpenPhotoViewer = { photos, idx ->
                                    destination = AppDestination.PhotoViewer(photos, idx, conv.id)
                                },
                                onOpenVideoPlayer = { msg -> destination = AppDestination.VideoPlayer(msg) },
                                onOpenFileViewer = { msg -> destination = AppDestination.FileDownloads(msg) },
                                onShowMessage = { viewModel.showMessage(it) },
                            )
                        }
                    }

                    is AppDestination.ConversationInfo -> {
                        val conv = conversations.firstOrNull { it.id == dest.conversationId }
                        if (conv == null) {
                            LaunchedEffect(Unit) { destination = AppDestination.MainTabs }
                        } else {
                            val messagesState by remember(conv.id) {
                                viewModel.observeMessages(conv.id)
                            }.collectAsState(initial = UiState.Loading)
                            val messages = (messagesState as? UiState.Success)?.data.orEmpty()
                            val muted = chatPrefs[conv.id]?.muted == true
                            val isAdmin = currentUserId in conv.adminUids

                            if (conv.parsedType == ConversationType.CHANNEL) {
                                ChannelInfoScreen(
                                    conversation = conv,
                                    messages = messages,
                                    muted = muted,
                                    isAdmin = isAdmin,
                                    uploadState = uploadState,
                                    onBack = { destination = AppDestination.ConversationView(conv.id) },
                                    onToggleMute = { viewModel.setChatMuted(conv.id, !muted) },
                                    onUpdateChannel = { title, desc ->
                                        viewModel.updateConversation(conv.id, mapOf("title" to title, "description" to desc), "Channel updated")
                                    },
                                    onUploadPhoto = { uri -> viewModel.uploadGroupOrChannelPhoto(conv.id, uri) },
                                    onRetryUpload = {
                                        uploadState.pendingUri?.let { viewModel.uploadGroupOrChannelPhoto(conv.id, it) }
                                    },
                                    onDismissUploadError = { viewModel.dismissUploadError() },
                                    onOpenMediaGallery = { destination = AppDestination.MediaGallery(conv.id) },
                                    onOpenPhotoViewer = { photos, idx ->
                                        destination = AppDestination.PhotoViewer(photos, idx, conv.id)
                                    },
                                    onShowMessage = { viewModel.showMessage(it) },
                                )
                            } else {
                                ChatOrGroupInfoScreen(
                                    conversation = conv,
                                    messages = messages,
                                    muted = muted,
                                    isAdmin = isAdmin,
                                    uploadState = uploadState,
                                    onBack = { destination = AppDestination.ConversationView(conv.id) },
                                    onAudioCall = {
                                        val peerId = conv.memberUids.firstOrNull { it != currentUserId } ?: return@ChatOrGroupInfoScreen
                                        viewModel.startCall(peerId, conv.title, conv.photoUrl, CallType.AUDIO) { id ->
                                            destination = AppDestination.CallSession(id)
                                        }
                                    },
                                    onVideoCall = {
                                        val peerId = conv.memberUids.firstOrNull { it != currentUserId } ?: return@ChatOrGroupInfoScreen
                                        viewModel.startCall(peerId, conv.title, conv.photoUrl, CallType.VIDEO) { id ->
                                            destination = AppDestination.CallSession(id)
                                        }
                                    },
                                    onToggleMute = { viewModel.setChatMuted(conv.id, !muted) },
                                    onUpdateGroupName = { name ->
                                        viewModel.renameGroup(conv.id, name)
                                    },
                                    onUpdateDescription = { desc ->
                                        viewModel.updateConversation(conv.id, mapOf("description" to desc), "Description updated")
                                    },
                                    onUpdateTheme = { hex ->
                                        viewModel.updateConversation(conv.id, mapOf("chatThemeHex" to hex), "Theme updated")
                                    },
                                    onUploadGroupPhoto = { uri -> viewModel.uploadGroupOrChannelPhoto(conv.id, uri) },
                                    onRetryUpload = {
                                        uploadState.pendingUri?.let { viewModel.uploadGroupOrChannelPhoto(conv.id, it) }
                                    },
                                    onDismissUploadError = { viewModel.dismissUploadError() },
                                    onOpenMediaGallery = { destination = AppDestination.MediaGallery(conv.id) },
                                    onBlock = {
                                        val targetId = conv.memberUids.firstOrNull { it != currentUserId } ?: conv.id
                                        viewModel.blockUser(targetId, conv.title, conv.photoUrl)
                                    },
                                    onReport = { reason ->
                                        viewModel.submitReport(conv.id, conv.type, reason)
                                    },
                                )
                            }
                        }
                    }

                    is AppDestination.MediaGallery -> {
                        val conv = conversations.firstOrNull { it.id == dest.conversationId }
                        val messagesState by remember(dest.conversationId) {
                            viewModel.observeMessages(dest.conversationId)
                        }.collectAsState(initial = UiState.Loading)
                        MediaGalleryScreen(
                            title = conv?.title.orEmpty().ifBlank { "Shared Media" },
                            messages = (messagesState as? UiState.Success)?.data.orEmpty(),
                            onBack = { destination = AppDestination.ConversationInfo(dest.conversationId) },
                            onOpenPhoto = { photos, idx ->
                                destination = AppDestination.PhotoViewer(photos, idx, dest.conversationId)
                            },
                            onOpenFile = { msg -> destination = AppDestination.FileDownloads(msg) },
                        )
                    }

                    is AppDestination.NewChat -> NewChatScreen(
                        currentUserId = currentUserId,
                        contacts = contacts,
                        uploadState = uploadState,
                        onDismissUploadError = { viewModel.dismissUploadError() },
                        onBack = { destination = AppDestination.MainTabs },
                        onStartDirectChat = { p ->
                            viewModel.openDirectChat(p) { cid ->
                                destination = AppDestination.ConversationView(cid)
                            }
                        },
                        onCreateGroupOrChannel = { type, title, desc, members, photoUri, onDone, onFailed ->
                            viewModel.createGroupOrChannel(
                                type = type,
                                title = title,
                                description = desc,
                                memberUids = members,
                                photoUri = photoUri,
                                onCreated = { cid ->
                                    onDone()
                                    destination = AppDestination.ConversationView(cid)
                                },
                                onFailed = onFailed,
                            )
                        },
                        onOpenProfile = { p -> destination = AppDestination.UserProfile(p) },
                    )

                    is AppDestination.NewMessage -> NewMessageScreen(
                        currentUserId = currentUserId,
                        contacts = contacts,
                        onBack = { destination = AppDestination.MainTabs },
                        onSendToContact = { person, text ->
                            viewModel.openDirectChat(person) { cid ->
                                val target = conversations.firstOrNull { it.id == cid }
                                    ?: Conversation(
                                        id = cid,
                                        ownerId = currentUserId,
                                        type = ConversationType.DIRECT.name,
                                        title = person.displayName,
                                        memberUids = listOf(currentUserId, person.userId).sorted(),
                                        adminUids = listOf(currentUserId),
                                    )
                                if (text.isNotBlank()) viewModel.sendTextMessage(target, text)
                                destination = AppDestination.ConversationView(cid)
                            }
                        },
                        onOpenNewChat = { destination = AppDestination.NewChat },
                    )

                    is AppDestination.ContactSearch -> ContactSearchScreen(
                        currentUserId = currentUserId,
                        contacts = contacts,
                        conversations = conversations,
                        onBack = { destination = AppDestination.MainTabs },
                        onOpenContact = { p -> destination = AppDestination.UserProfile(p) },
                        onOpenConversation = { c -> destination = AppDestination.ConversationView(c.id) },
                    )

                    is AppDestination.UserProfile -> UserProfileScreen(
                        profile = dest.profile,
                        onBack = { destination = AppDestination.MainTabs },
                        onMessage = {
                            viewModel.openDirectChat(dest.profile) { cid ->
                                destination = AppDestination.ConversationView(cid)
                            }
                        },
                        onAudioCall = {
                            viewModel.startCall(dest.profile.userId, dest.profile.displayName, dest.profile.photoUrl, CallType.AUDIO) { id ->
                                destination = AppDestination.CallSession(id)
                            }
                        },
                        onVideoCall = {
                            viewModel.startCall(dest.profile.userId, dest.profile.displayName, dest.profile.photoUrl, CallType.VIDEO) { id ->
                                destination = AppDestination.CallSession(id)
                            }
                        },
                        onBlock = { viewModel.blockUser(dest.profile.userId, dest.profile.displayName, dest.profile.photoUrl) },
                        onReport = { reason -> viewModel.submitReport(dest.profile.userId, "USER", reason) },
                    )

                    is AppDestination.PhotoViewer -> PhotoViewerScreen(
                        photos = dest.photos,
                        initialIndex = dest.initialIndex,
                        onBack = { destination = AppDestination.ConversationView(dest.conversationId) },
                        onDownload = { msg ->
                            viewModel.recordDownload(msg.fileName.ifBlank { "photo_${msg.id}.jpg" }, msg.mediaUrl, msg.mimeType.ifBlank { "image/jpeg" }, msg.fileSizeBytes)
                        },
                        onDelete = { msg ->
                            viewModel.deleteMessage(dest.conversationId, msg.id)
                            destination = AppDestination.ConversationView(dest.conversationId)
                        },
                    )

                    is AppDestination.VideoPlayer -> VideoPlayerScreen(
                        message = dest.message,
                        onBack = { destination = AppDestination.ConversationView(dest.message.conversationId) },
                        onDownload = {
                            viewModel.recordDownload(dest.message.fileName.ifBlank { "video_${dest.message.id}.mp4" }, dest.message.mediaUrl, dest.message.mimeType.ifBlank { "video/mp4" }, dest.message.fileSizeBytes)
                        },
                    )

                    is AppDestination.FileDownloads -> FileDownloadsScreen(
                        downloads = downloads,
                        activeFile = dest.activeFile,
                        onBack = { destination = AppDestination.MainTabs },
                        onRecordDownload = { msg ->
                            viewModel.recordDownload(msg.fileName.ifBlank { "file_${msg.id}" }, msg.mediaUrl, msg.mimeType.ifBlank { "application/octet-stream" }, msg.fileSizeBytes)
                        },
                        onDeleteDownload = { id -> viewModel.deleteDownload(id) },
                    )

                    is AppDestination.CallSession -> {
                        val call = calls.firstOrNull { it.id == dest.callId }
                        when {
                            callsState is UiState.Loading -> {
                                androidx.compose.foundation.layout.Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    androidx.compose.material3.CircularProgressIndicator()
                                }
                            }
                            call == null || call.parsedStatus in listOf(CallStatus.ENDED, CallStatus.REJECTED, CallStatus.MISSED) -> {
                                LaunchedEffect(call?.status, callsState) {
                                    NotificationHelper.cancelCallNotification(context, dest.callId)
                                    destination = AppDestination.MainTabs
                                }
                            }
                            else -> {
                                val iceFlow = remember(call.id) { viewModel.observeIceCandidates(call.id) }
                            CallSessionScreen(
                                call = call,
                                currentUserId = currentUserId,
                                isIncoming = call.calleeId == currentUserId,
                                iceCandidatesFlow = iceFlow,
                                onAccept = {
                                    NotificationHelper.cancelCallNotification(context, call.id)
                                    viewModel.updateCallStatus(call.id, CallStatus.ACCEPTED)
                                },
                                onReject = {
                                    NotificationHelper.cancelCallNotification(context, call.id)
                                    viewModel.updateCallStatus(call.id, CallStatus.REJECTED)
                                    destination = AppDestination.MainTabs
                                },
                                onEnd = { sec ->
                                    NotificationHelper.cancelCallNotification(context, call.id)
                                    val nextStatus = if (call.parsedStatus == CallStatus.RINGING && call.callerId == currentUserId) {
                                        CallStatus.MISSED
                                    } else CallStatus.ENDED
                                    viewModel.updateCallStatus(call.id, nextStatus, sec)
                                    destination = AppDestination.MainTabs
                                },
                                onSaveSdpOffer = { sdp -> viewModel.saveSdpOffer(call.id, sdp) },
                                onSaveSdpAnswer = { sdp -> viewModel.saveSdpAnswer(call.id, sdp) },
                                onSendIceCandidate = { mid, idx, cand ->
                                    viewModel.addIceCandidate(call.id, call.participantUids, mid, idx, cand)
                                },
                            )
                            }
                        }
                    }

                    is AppDestination.PrivacySecurity -> PrivacySecurityScreen(
                        account = account,
                        blockedCount = blocked.size,
                        onBack = { destination = AppDestination.MainTabs },
                        onUpdateSetting = { k, v -> viewModel.updateSetting(k, v) },
                        onOpenBlocked = { destination = AppDestination.BlockedUsers },
                    )

                    is AppDestination.NotificationsSettings -> NotificationsSettingsScreen(
                        account = account,
                        onBack = { destination = AppDestination.MainTabs },
                        onUpdateSetting = { k, v -> viewModel.updateSetting(k, v) },
                    )

                    is AppDestination.AccountSettings -> AccountSettingsScreen(
                        account = account,
                        uploadState = uploadState,
                        onBack = { destination = AppDestination.MainTabs },
                        onSaveProfile = { n, b, p -> viewModel.updateProfile(n, b, p) },
                        onPickPhoto = { uri -> viewModel.uploadProfilePhoto(uri) },
                        onRetryUpload = {
                            uploadState.pendingUri?.let { viewModel.uploadProfilePhoto(it) }
                        },
                        onDismissUploadError = { viewModel.dismissUploadError() },
                        onDeleteAccount = {
                            viewModel.deleteAccountData {
                                OneSignalBridge.logout()
                                scope.launch {
                                    viewModel.clearFcmTokenForSignOut()
                                    performSignOut(credentialManager, scope)
                                }
                            }
                        },
                    )

                    is AppDestination.BlockedUsers -> BlockedUsersScreen(
                        blocked = blocked,
                        onBack = { destination = AppDestination.PrivacySecurity },
                        onUnblock = { viewModel.unblockUser(it) },
                    )
                }
            }
        }
    }
}
