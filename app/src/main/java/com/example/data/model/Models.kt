package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class PrivacyOption(val label: String) {
    EVERYBODY("Everybody"),
    CONTACTS("My Contacts"),
    NOBODY("Nobody");

    companion object {
        fun fromRaw(raw: String?): PrivacyOption =
            entries.firstOrNull { it.name == raw } ?: EVERYBODY
    }
}

enum class ConversationType {
    DIRECT, GROUP, CHANNEL;

    companion object {
        fun fromRaw(raw: String?): ConversationType =
            entries.firstOrNull { it.name == raw } ?: DIRECT
    }
}

enum class MessageType {
    TEXT, IMAGE, VIDEO, AUDIO, VOICE, FILE, GIF, LINK;

    companion object {
        fun fromRaw(raw: String?): MessageType =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class MessageStatus {
    SENT, DELIVERED, READ;

    companion object {
        fun fromRaw(raw: String?): MessageStatus =
            entries.firstOrNull { it.name == raw } ?: SENT
    }
}

enum class CallType {
    AUDIO, VIDEO;

    companion object {
        fun fromRaw(raw: String?): CallType =
            entries.firstOrNull { it.name == raw } ?: AUDIO
    }
}

enum class CallStatus {
    RINGING, OUTGOING, ACCEPTED, REJECTED, ENDED, MISSED;

    companion object {
        fun fromRaw(raw: String?): CallStatus =
            entries.firstOrNull { it.name == raw } ?: ENDED
    }
}

enum class NewsBucket(val label: String) {
    FOR_YOU("For You"),
    TRENDING("Trending"),
    FOLLOWING("Following");

    companion object {
        fun fromRaw(raw: String?): NewsBucket =
            entries.firstOrNull { it.name == raw } ?: FOR_YOU
    }
}

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val phone: String = "",
    val bio: String = "",
    val photoUrl: String = "",
    val avatarColorHex: String = "#14A44D",
    val online: Boolean = false,
    val lastSeenAt: Timestamp? = null,
    val privacyLastSeen: String = PrivacyOption.EVERYBODY.name,
    val privacyOnline: String = PrivacyOption.EVERYBODY.name,
    val privacyProfilePhoto: String = PrivacyOption.EVERYBODY.name,
    val notificationsEnabled: Boolean = true,
    val messagePreviewEnabled: Boolean = true,
    val callRingtoneEnabled: Boolean = true,
    val channelAlertsEnabled: Boolean = true,
    val darkThemeEnabled: Boolean = false,
    val languageCode: String = "en",
    val fcmToken: String = "",
    val premium: Boolean = false,
    val verified: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class PublicProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val bio: String = "",
    val photoUrl: String = "",
    val avatarColorHex: String = "#14A44D",
    val online: Boolean = false,
    val lastSeenAt: Timestamp? = null,
    val verified: Boolean = false,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class BlockedUser(
    @DocumentId val id: String = "",
    val blockedUserId: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class DownloadItem(
    @DocumentId val id: String = "",
    val fileName: String = "",
    val fileUrl: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class ChatPref(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val muted: Boolean = false,
    val unreadCount: Long = 0L,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val lastReadAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val type: String = ConversationType.DIRECT.name,
    val title: String = "",
    val description: String = "",
    val photoUrl: String = "",
    val avatarColorHex: String = "#14A44D",
    val verified: Boolean = false,
    val premium: Boolean = false,
    val memberUids: List<String> = emptyList(),
    val adminUids: List<String> = emptyList(),
    val typingUids: List<String> = emptyList(),
    val subscriberCount: Long = 0L,
    val lastMessageText: String = "",
    val lastMessageType: String = "TEXT",
    val lastMessageSenderId: String = "",
    val lastMessageAt: Timestamp? = null,
    val chatThemeHex: String = "#14A44D",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedType: ConversationType get() = ConversationType.fromRaw(type)
}

@Keep
@IgnoreExtraProperties
data class Message(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderPhotoUrl: String = "",
    val memberUids: List<String> = emptyList(),
    val text: String = "",
    val type: String = MessageType.TEXT.name,
    val mediaUrl: String = "",
    val thumbnailUrl: String = "",
    val fileName: String = "",
    val mimeType: String = "",
    val fileSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val replyToMessageId: String = "",
    val replyToText: String = "",
    val replyToSenderName: String = "",
    val forwardedFromName: String = "",
    val reactions: Map<String, String> = emptyMap(),
    val readByUids: List<String> = emptyList(),
    val deliveredToUids: List<String> = emptyList(),
    val starredByUids: List<String> = emptyList(),
    val viewCount: Long = 0L,
    val silent: Boolean = false,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val status: String = MessageStatus.SENT.name,
    val scheduledAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedType: MessageType get() = MessageType.fromRaw(type)
    val parsedStatus: MessageStatus get() = MessageStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class CallRecord(
    @DocumentId val id: String = "",
    val callerId: String = "",
    val callerName: String = "",
    val callerPhotoUrl: String = "",
    val calleeId: String = "",
    val calleeName: String = "",
    val calleePhotoUrl: String = "",
    val participantUids: List<String> = emptyList(),
    val type: String = CallType.AUDIO.name,
    val status: String = CallStatus.RINGING.name,
    val sdpOffer: String = "",
    val sdpAnswer: String = "",
    val durationSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedType: CallType get() = CallType.fromRaw(type)
    val parsedStatus: CallStatus get() = CallStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class NewsPost(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val category: String = "General",
    val feedBucket: String = NewsBucket.FOR_YOU.name,
    val title: String = "",
    val summary: String = "",
    val imageUrl: String = "",
    val articleUrl: String = "",
    val viewCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
