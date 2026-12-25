package com.example.ui.viewmodel

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloudinary.CloudinaryUploader
import com.example.data.notifications.CallPushNotifier
import com.example.data.notifications.MessagePushNotifier
import com.example.data.model.BlockedUser
import com.example.data.model.CallRecord
import com.example.data.model.CallStatus
import com.example.data.model.CallType
import com.example.data.model.ChatPref
import com.example.data.model.Conversation
import com.example.data.model.ConversationType
import com.example.data.model.DownloadItem
import com.example.data.model.Message
import com.example.data.model.MessageType
import com.example.data.model.NewsBucket
import com.example.data.model.NewsPost
import com.example.data.model.PublicProfile
import com.example.data.model.UiState
import com.example.data.model.UserAccount
import com.example.data.repository.CallsAndNewsRepository
import com.example.data.repository.PulseChatRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

enum class UploadScope { NONE, PROFILE, GROUP_PHOTO, MEDIA }

data class UploadProgressState(
    val active: Boolean = false,
    val scope: UploadScope = UploadScope.NONE,
    val progress: Float = 0f,
    val label: String = "",
    val error: String? = null,
    val pendingUri: Uri? = null,
    val pendingType: MessageType = MessageType.IMAGE,
    val pendingConversationId: String? = null,
    val pendingCaption: String = "",
    val pendingDurationMs: Long = 0L,
)

class PulseChatViewModel(
    private val chatRepo: PulseChatRepository,
    private val callsNewsRepo: CallsAndNewsRepository,
    private val uploader: CloudinaryUploader,
    val currentUserId: String,
) : ViewModel() {

    private companion object {
        const val TAG = "PulseChatVM"
        const val STOP_TIMEOUT = 5000L
    }

    val isCloudinaryConfigured: Boolean get() = uploader.isConfigured
    fun missingCloudinaryConfig(): String = uploader.missingConfigDescription()

    private fun <T> Flow<T>.asUiState(tag: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Stream error [$tag]", root)
                emit(UiState.Error(root.message ?: "Failed to load data"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT),
                initialValue = UiState.Loading,
            )

    val accountState: StateFlow<UiState<UserAccount?>> =
        chatRepo.observeMyAccount(currentUserId).asUiState("account")

    val contactsState: StateFlow<UiState<List<PublicProfile>>> =
        chatRepo.observePublicProfiles(currentUserId).asUiState("contacts")

    val conversationsState: StateFlow<UiState<List<Conversation>>> =
        chatRepo.observeConversations(currentUserId).asUiState("conversations")

    val chatPrefsState: StateFlow<UiState<Map<String, ChatPref>>> =
        chatRepo.observeChatPrefs(currentUserId).asUiState("chat_prefs")

    val callsState: StateFlow<UiState<List<CallRecord>>> =
        callsNewsRepo.observeCalls(currentUserId).asUiState("calls")

    val newsState: StateFlow<UiState<List<NewsPost>>> =
        callsNewsRepo.observeNewsPosts(currentUserId).asUiState("news")

    val blockedState: StateFlow<UiState<List<BlockedUser>>> =
        callsNewsRepo.observeBlockedUsers(currentUserId).asUiState("blocked")

    val downloadsState: StateFlow<UiState<List<DownloadItem>>> =
        callsNewsRepo.observeDownloads(currentUserId).asUiState("downloads")

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _uploadState = MutableStateFlow(UploadProgressState())
    val uploadState: StateFlow<UploadProgressState> = _uploadState.asStateFlow()

    init {
        viewModelScope.launch {
            chatRepo.ensureUserProfileInitialized()
                .onSuccess {
                    syncFcmToken()
                    callsNewsRepo.cleanupStaleRingingCalls(currentUserId)
                }
                .onFailure { e ->
                    _toastMessage.value = e.localizedMessage ?: "Failed to initialize profile."
                }
        }
    }

    private fun syncFcmToken() {
        viewModelScope.launch {
            runCatching {
                val token = FirebaseMessaging.getInstance().token.await()
                if (token.isNotBlank()) chatRepo.updateFcmToken(token)
            }.onFailure { e ->
                Log.w(TAG, "FCM token sync skipped", e)
            }
        }
    }

    suspend fun clearFcmTokenForSignOut() {
        runCatching { chatRepo.clearFcmToken() }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showMessage(msg: String) {
        _toastMessage.value = msg
    }

    fun currentAccount(): UserAccount? = (accountState.value as? UiState.Success)?.data
    fun currentName(): String = currentAccount()?.displayName?.ifBlank { "PulseChat User" } ?: "PulseChat User"
    fun currentPhoto(): String = currentAccount()?.photoUrl.orEmpty()

    fun observeMessages(conversationId: String): Flow<UiState<List<Message>>> =
        chatRepo.observeMessages(conversationId, currentUserId)
            .map<List<Message>, UiState<List<Message>>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Messages stream error [$conversationId]", root)
                emit(UiState.Error(root.message ?: "Unable to load messages"))
            }

    fun setPresence(online: Boolean) {
        viewModelScope.launch { chatRepo.updatePresence(online) }
    }

    fun openDirectChat(other: PublicProfile, onOpened: (String) -> Unit) {
        viewModelScope.launch {
            chatRepo.createOrGetDirectChat(other)
                .onSuccess(onOpened)
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Could not open chat" }
        }
    }

    fun createGroupOrChannel(
        type: ConversationType,
        title: String,
        description: String,
        memberUids: List<String>,
        photoUri: Uri? = null,
        onCreated: (String) -> Unit,
        onFailed: (String) -> Unit = {},
    ) {
        val cleanTitle = title.trim().take(80)
        if (cleanTitle.isEmpty()) {
            val msg = "Please enter a name."
            _toastMessage.value = msg
            onFailed(msg)
            return
        }
        viewModelScope.launch {
            var uploadedUrl = ""
            if (photoUri != null) {
                _uploadState.value = UploadProgressState(
                    active = true,
                    scope = UploadScope.GROUP_PHOTO,
                    progress = 0.05f,
                    label = "Uploading ${type.name.lowercase()} photo...",
                    pendingUri = photoUri,
                )
                val uploadResult = uploader.uploadUri(
                    uri = photoUri,
                    folder = "pulsechat/groups",
                    resourceType = "image",
                    onProgress = { p -> _uploadState.value = _uploadState.value.copy(progress = p) },
                )
                if (uploadResult.isFailure) {
                    val err = uploadResult.exceptionOrNull()?.localizedMessage ?: "Group photo upload failed"
                    _uploadState.value = _uploadState.value.copy(active = false, error = err)
                    _toastMessage.value = err
                    onFailed(err)
                    return@launch
                }
                uploadedUrl = uploadResult.getOrThrow().secureUrl
                _uploadState.value = UploadProgressState()
            }
            chatRepo.createGroupOrChannel(type, cleanTitle, description, memberUids, uploadedUrl)
                .onSuccess { cid ->
                    _uploadState.value = UploadProgressState()
                    onCreated(cid)
                }
                .onFailure {
                    val err = it.localizedMessage ?: "Could not create"
                    _toastMessage.value = err
                    onFailed(err)
                }
        }
    }

    fun uploadGroupOrChannelPhoto(conversationId: String, uri: Uri) {
        viewModelScope.launch {
            _uploadState.value = UploadProgressState(
                active = true,
                scope = UploadScope.GROUP_PHOTO,
                progress = 0.05f,
                label = "Uploading photo...",
                pendingUri = uri,
                pendingConversationId = conversationId,
            )
            uploader.uploadUri(
                uri = uri,
                folder = "pulsechat/groups/$conversationId",
                resourceType = "image",
                onProgress = { p -> _uploadState.value = _uploadState.value.copy(progress = p) },
            ).onSuccess { res ->
                chatRepo.updateConversation(conversationId, mapOf("photoUrl" to res.secureUrl))
                    .onSuccess {
                        _uploadState.value = UploadProgressState()
                        _toastMessage.value = "Photo updated"
                    }
                    .onFailure { e ->
                        val msg = e.localizedMessage ?: "Could not save photo URL to database"
                        _uploadState.value = _uploadState.value.copy(active = false, error = msg)
                        _toastMessage.value = msg
                    }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Group photo upload failed"
                _uploadState.value = _uploadState.value.copy(active = false, error = msg)
                _toastMessage.value = msg
            }
        }
    }

    fun joinChannel(conversation: Conversation) {
        viewModelScope.launch {
            chatRepo.joinChannel(conversation)
                .onSuccess { _toastMessage.value = "Subscribed to ${conversation.title}" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to subscribe" }
        }
    }

    fun updateConversation(conversationId: String, updates: Map<String, Any>, successMsg: String? = null) {
        viewModelScope.launch {
            chatRepo.updateConversation(conversationId, updates)
                .onSuccess { if (successMsg != null) _toastMessage.value = successMsg }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Update failed" }
        }
    }

    fun renameGroup(conversationId: String, newTitle: String) {
        val cleanName = newTitle.trim().take(80)
        if (cleanName.isEmpty()) {
            _toastMessage.value = "Group name cannot be empty."
            return
        }
        viewModelScope.launch {
            chatRepo.updateConversation(conversationId, mapOf("title" to cleanName))
                .onSuccess { _toastMessage.value = "Group name updated" }
                .onFailure { e ->
                    _toastMessage.value = e.localizedMessage ?: "Could not update group name"
                }
        }
    }

    fun deleteConversation(conversationId: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            chatRepo.deleteConversation(conversationId)
                .onSuccess { onDone() }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Delete failed" }
        }
    }

    fun setChatMuted(conversationId: String, muted: Boolean) {
        viewModelScope.launch {
            chatRepo.setChatMuted(conversationId, muted)
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Could not update mute setting" }
        }
    }

    fun markConversationRead(conversationId: String) {
        viewModelScope.launch { chatRepo.markConversationRead(conversationId) }
    }

    fun setTyping(conversationId: String, typing: Boolean) {
        viewModelScope.launch { chatRepo.setTyping(conversationId, typing) }
    }

    fun sendTextMessage(
        conversation: Conversation,
        text: String,
        replyTo: Message? = null,
        silent: Boolean = false,
        scheduledAtMillis: Long = 0L,
        onSent: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val type = if (text.trim().startsWith("http://") || text.trim().startsWith("https://")) {
                MessageType.LINK
            } else MessageType.TEXT
            chatRepo.sendMessage(
                conversation = conversation,
                senderName = currentName(),
                senderPhotoUrl = currentPhoto(),
                text = text,
                type = type,
                replyTo = replyTo,
                silent = silent,
                scheduledAtMillis = scheduledAtMillis,
            ).onSuccess { msgId ->
                onSent()
                if (scheduledAtMillis == 0L) {
                    launch { MessagePushNotifier.notifyNewMessage(conversation.id, msgId) }
                }
            }.onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to send message" }
        }
    }

    fun forwardMessage(target: Conversation, original: Message) {
        viewModelScope.launch {
            chatRepo.sendMessage(
                conversation = target,
                senderName = currentName(),
                senderPhotoUrl = currentPhoto(),
                text = original.text,
                type = original.parsedType,
                mediaUrl = original.mediaUrl,
                fileName = original.fileName,
                mimeType = original.mimeType,
                fileSizeBytes = original.fileSizeBytes,
                durationMs = original.durationMs,
                forwardedFromName = original.senderName.ifBlank { "PulseChat" },
            ).onSuccess { msgId ->
                _toastMessage.value = "Forwarded to ${target.title}"
                launch { MessagePushNotifier.notifyNewMessage(target.id, msgId) }
            }.onFailure { _toastMessage.value = it.localizedMessage ?: "Forward failed" }
        }
    }

    fun uploadAndSendMedia(
        conversation: Conversation,
        uri: Uri,
        messageType: MessageType,
        caption: String = "",
        durationMs: Long = 0L,
    ) {
        viewModelScope.launch {
            val resourceType = when (messageType) {
                MessageType.IMAGE, MessageType.GIF -> "image"
                MessageType.VIDEO, MessageType.VOICE, MessageType.AUDIO -> "video"
                else -> "raw"
            }
            _uploadState.value = UploadProgressState(
                active = true,
                scope = UploadScope.MEDIA,
                progress = 0.05f,
                label = "Uploading ${messageType.name.lowercase()}...",
                pendingUri = uri,
                pendingType = messageType,
                pendingConversationId = conversation.id,
                pendingCaption = caption,
                pendingDurationMs = durationMs,
            )
            uploader.uploadUri(
                uri = uri,
                folder = "pulsechat/${conversation.id}",
                resourceType = resourceType,
                onProgress = { p ->
                    _uploadState.value = _uploadState.value.copy(progress = p)
                },
            ).onSuccess { res ->
                chatRepo.sendMessage(
                    conversation = conversation,
                    senderName = currentName(),
                    senderPhotoUrl = currentPhoto(),
                    text = caption,
                    type = messageType,
                    mediaUrl = res.secureUrl,
                    fileName = res.fileName,
                    mimeType = res.mimeType,
                    fileSizeBytes = res.sizeBytes,
                    durationMs = durationMs,
                ).onSuccess { msgId ->
                    _uploadState.value = UploadProgressState()
                    launch { MessagePushNotifier.notifyNewMessage(conversation.id, msgId) }
                }.onFailure { e ->
                    val msg = e.localizedMessage ?: "Failed to save media message"
                    _uploadState.value = _uploadState.value.copy(active = false, error = msg)
                    _toastMessage.value = msg
                }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Upload failed"
                _uploadState.value = _uploadState.value.copy(active = false, error = msg)
                _toastMessage.value = msg
            }
        }
    }

    fun dismissUploadError() {
        _uploadState.value = UploadProgressState()
    }

    fun editMessage(conversationId: String, messageId: String, newText: String) {
        viewModelScope.launch {
            chatRepo.editMessage(conversationId, messageId, newText)
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to edit message" }
        }
    }

    fun deleteMessage(conversationId: String, messageId: String) {
        viewModelScope.launch {
            chatRepo.deleteMessage(conversationId, messageId)
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to delete message" }
        }
    }

    fun toggleReaction(conversationId: String, message: Message, emoji: String) {
        viewModelScope.launch { chatRepo.toggleReaction(conversationId, message, emoji) }
    }

    fun toggleStar(conversationId: String, message: Message) {
        viewModelScope.launch { chatRepo.toggleStar(conversationId, message) }
    }

    fun markMessageRead(conversationId: String, message: Message) {
        viewModelScope.launch { chatRepo.markMessageRead(conversationId, message) }
    }

    // --- Profile & Settings ---

    fun updateProfile(displayName: String, bio: String, phone: String, photoUrl: String? = null) {
        viewModelScope.launch {
            chatRepo.updateProfile(displayName, bio, phone, photoUrl)
                .onSuccess { _toastMessage.value = "Profile updated" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Profile update failed" }
        }
    }

    fun uploadProfilePhoto(uri: Uri) {
        viewModelScope.launch {
            _uploadState.value = UploadProgressState(
                active = true,
                scope = UploadScope.PROFILE,
                progress = 0.05f,
                label = "Uploading profile photo...",
                pendingUri = uri,
            )
            uploader.uploadUri(
                uri = uri,
                folder = "pulsechat/avatars/$currentUserId",
                resourceType = "image",
                onProgress = { p -> _uploadState.value = _uploadState.value.copy(progress = p) },
            ).onSuccess { res ->
                val acc = currentAccount()
                chatRepo.updateProfile(
                    displayName = acc?.displayName ?: currentName(),
                    bio = acc?.bio.orEmpty(),
                    phone = acc?.phone.orEmpty(),
                    photoUrl = res.secureUrl,
                ).onSuccess {
                    _uploadState.value = UploadProgressState()
                    _toastMessage.value = "Profile photo updated"
                }.onFailure { e ->
                    val msg = e.localizedMessage ?: "Failed to save profile photo URL"
                    _uploadState.value = _uploadState.value.copy(active = false, error = msg)
                    _toastMessage.value = msg
                }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Photo upload failed"
                _uploadState.value = _uploadState.value.copy(active = false, error = msg)
                _toastMessage.value = msg
            }
        }
    }

    fun updateSetting(key: String, value: Any) {
        viewModelScope.launch {
            chatRepo.updateAccountSettings(mapOf(key to value))
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Could not save setting" }
        }
    }

    fun deleteAccountData(onDeleted: () -> Unit) {
        viewModelScope.launch {
            chatRepo.deleteAccountData()
                .onSuccess { onDeleted() }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Could not delete account data" }
        }
    }

    // --- Calls & WebRTC Signaling ---

    fun startCall(
        calleeId: String,
        calleeName: String,
        calleePhotoUrl: String,
        type: CallType,
        onStarted: (String) -> Unit,
    ) {
        viewModelScope.launch {
            callsNewsRepo.startCall(
                callerName = currentName(),
                callerPhotoUrl = currentPhoto(),
                calleeId = calleeId,
                calleeName = calleeName,
                calleePhotoUrl = calleePhotoUrl,
                type = type,
            ).onSuccess { callId ->
                onStarted(callId)
                launch { CallPushNotifier.notifyIncomingCall(callId) }
            }.onFailure { _toastMessage.value = it.localizedMessage ?: "Unable to start call" }
        }
    }

    fun updateCallStatus(callId: String, status: CallStatus, durationSeconds: Long = 0L) {
        viewModelScope.launch {
            callsNewsRepo.updateCallStatus(callId, status, durationSeconds)
                .onSuccess {
                    if (status != CallStatus.RINGING) {
                        CallPushNotifier.notifyCallCancelled(callId, status.name)
                    }
                }
        }
    }

    fun saveSdpOffer(callId: String, sdpOffer: String) {
        viewModelScope.launch {
            callsNewsRepo.saveSdpOffer(callId, sdpOffer)
                .onFailure { Log.w(TAG, "saveSdpOffer failed", it) }
        }
    }

    fun saveSdpAnswer(callId: String, sdpAnswer: String) {
        viewModelScope.launch {
            callsNewsRepo.saveSdpAnswer(callId, sdpAnswer)
                .onFailure { Log.w(TAG, "saveSdpAnswer failed", it) }
        }
    }

    fun addIceCandidate(
        callId: String,
        participantUids: List<String>,
        sdpMid: String?,
        sdpMLineIndex: Int,
        candidate: String,
    ) {
        viewModelScope.launch {
            callsNewsRepo.addIceCandidate(callId, participantUids, sdpMid, sdpMLineIndex, candidate)
        }
    }

    fun observeIceCandidates(callId: String): Flow<List<CallsAndNewsRepository.IceCandidatePayload>> =
        callsNewsRepo.observeIceCandidates(callId, currentUserId)

    // --- News ---

    fun publishNews(
        title: String,
        summary: String,
        category: String,
        bucket: NewsBucket,
        imageUrl: String = "",
        articleUrl: String = "",
        onDone: () -> Unit = {},
    ) {
        viewModelScope.launch {
            callsNewsRepo.publishNewsPost(
                authorName = currentName(),
                title = title,
                summary = summary,
                category = category,
                bucket = bucket,
                imageUrl = imageUrl,
                articleUrl = articleUrl,
            ).onSuccess {
                _toastMessage.value = "News post published"
                onDone()
            }.onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to publish post" }
        }
    }

    fun incrementNewsView(postId: String) {
        viewModelScope.launch { callsNewsRepo.incrementNewsView(postId) }
    }

    // --- Block / Report / Downloads ---

    fun blockUser(targetId: String, displayName: String, photoUrl: String) {
        viewModelScope.launch {
            callsNewsRepo.blockUser(targetId, displayName, photoUrl)
                .onSuccess { _toastMessage.value = "$displayName blocked" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to block user" }
        }
    }

    fun unblockUser(targetId: String) {
        viewModelScope.launch {
            callsNewsRepo.unblockUser(targetId)
                .onSuccess { _toastMessage.value = "User unblocked" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to unblock" }
        }
    }

    fun submitReport(targetId: String, targetType: String, reason: String) {
        viewModelScope.launch {
            callsNewsRepo.submitReport(targetId, targetType, reason)
                .onSuccess { _toastMessage.value = "Report submitted" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Report failed" }
        }
    }

    fun recordDownload(fileName: String, fileUrl: String, mimeType: String, sizeBytes: Long) {
        viewModelScope.launch {
            callsNewsRepo.recordDownload(fileName, fileUrl, mimeType, sizeBytes)
                .onSuccess { _toastMessage.value = "Saved to Downloads" }
        }
    }

    fun deleteDownload(downloadId: String) {
        viewModelScope.launch { callsNewsRepo.deleteDownloadRecord(downloadId) }
    }
}
