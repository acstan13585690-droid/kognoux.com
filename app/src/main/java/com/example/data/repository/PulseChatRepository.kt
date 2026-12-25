package com.example.data.repository

import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.model.ChatPref
import com.example.data.model.Conversation
import com.example.data.model.ConversationType
import com.example.data.model.Message
import com.example.data.model.MessageStatus
import com.example.data.model.MessageType
import com.example.data.model.PublicProfile
import com.example.data.model.UserAccount
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.math.abs

class PulseChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    private val avatarColors = listOf("#FFA74F", "#C46BE8", "#5D78FF", "#FF5C5C", "#14A44D", "#14B8A6", "#F59E0B")

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun pickColor(key: String): String = avatarColors[abs(key.hashCode()) % avatarColors.size]

    private suspend fun <T> safeCall(
        op: OperationType,
        path: String,
        block: suspend () -> T,
    ): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, op, path)
        Result.failure(e)
    }

    private fun <T> Flow<T>.logAndRethrow(uid: String, op: OperationType, path: String): Flow<T> =
        this.catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val toLog = fsError ?: (error as? Exception)
            if (toLog != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(toLog, op, path)
            }
            throw error
        }

    suspend fun ensureUserProfileInitialized(): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not authenticated"))
        val uid = user.uid
        return safeCall(OperationType.WRITE, "users/$uid") {
            val userRef = db.collection("users").document(uid)
            val snap = userRef.get().await()
            val displayName = (user.displayName?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")
                ?: "PulseChat User").take(60)
            val photoUrl = user.photoUrl?.toString().orEmpty().take(600)
            val colorHex = pickColor(uid)

            if (!snap.exists()) {
                val accountPayload = mapOf(
                    "userId" to uid,
                    "displayName" to displayName,
                    "email" to user.email.orEmpty().take(120),
                    "phone" to user.phoneNumber.orEmpty().take(30),
                    "bio" to "Available on PulseChat",
                    "photoUrl" to photoUrl,
                    "avatarColorHex" to colorHex,
                    "online" to true,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "privacyLastSeen" to "EVERYBODY",
                    "privacyOnline" to "EVERYBODY",
                    "privacyProfilePhoto" to "EVERYBODY",
                    "notificationsEnabled" to true,
                    "messagePreviewEnabled" to true,
                    "callRingtoneEnabled" to true,
                    "channelAlertsEnabled" to true,
                    "darkThemeEnabled" to false,
                    "languageCode" to "en",
                    "premium" to false,
                    "verified" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                userRef.set(accountPayload).await()
            } else {
                userRef.update(
                    mapOf(
                        "online" to true,
                        "lastSeenAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }

            val pubRef = db.collection("public_profiles").document(uid)
            val pubSnap = pubRef.get().await()
            if (!pubSnap.exists()) {
                val pubPayload = mapOf(
                    "userId" to uid,
                    "displayName" to displayName,
                    "bio" to "Available on PulseChat",
                    "photoUrl" to photoUrl,
                    "avatarColorHex" to colorHex,
                    "online" to true,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "verified" to false,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                pubRef.set(pubPayload).await()
            } else {
                pubRef.update(
                    mapOf(
                        "online" to true,
                        "lastSeenAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
        }
    }

    fun observeMyAccount(uid: String): Flow<UserAccount?> = flow {
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap -> snap.toObject(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .logAndRethrow(uid, OperationType.GET, path)
        )
    }

    fun observePublicProfiles(uid: String): Flow<List<PublicProfile>> = flow {
        val path = "public_profiles"
        emitAll(
            db.collection(path)
                .limit(100)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PublicProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.displayName.lowercase() }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun updatePresence(online: Boolean): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        return safeCall(OperationType.UPDATE, "public_profiles/$uid") {
            val updates = mapOf(
                "online" to online,
                "lastSeenAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            db.collection("users").document(uid).update(updates).await()
            db.collection("public_profiles").document(uid).update(updates).await()
        }
    }

    suspend fun updateProfile(
        displayName: String,
        bio: String,
        phone: String,
        photoUrl: String?,
    ): Result<Unit> {
        val uid = requireUserId()
        val safeName = displayName.trim().take(60)
        require(safeName.isNotEmpty()) { "Display name cannot be empty." }
        return safeCall(OperationType.UPDATE, "users/$uid") {
            val privateMap = mutableMapOf<String, Any>(
                "displayName" to safeName,
                "bio" to bio.trim().take(200),
                "phone" to phone.trim().take(30),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            val publicMap = mutableMapOf<String, Any>(
                "displayName" to safeName,
                "bio" to bio.trim().take(200),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (photoUrl != null) {
                privateMap["photoUrl"] = photoUrl.take(600)
                publicMap["photoUrl"] = photoUrl.take(600)
            }
            db.collection("users").document(uid).update(privateMap).await()
            db.collection("public_profiles").document(uid).update(publicMap).await()
        }
    }

    suspend fun updateAccountSettings(fields: Map<String, Any>): Result<Unit> {
        val uid = requireUserId()
        return safeCall(OperationType.UPDATE, "users/$uid") {
            val payload = fields.toMutableMap().apply {
                put("updatedAt", FieldValue.serverTimestamp())
            }
            db.collection("users").document(uid).update(payload).await()
        }
    }

    suspend fun updateFcmToken(token: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        if (token.isBlank()) return Result.success(Unit)
        return safeCall(OperationType.UPDATE, "users/$uid") {
            db.collection("users").document(uid).update(
                mapOf(
                    "fcmToken" to token.take(400),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun clearFcmToken(): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        return safeCall(OperationType.UPDATE, "users/$uid") {
            db.collection("users").document(uid).update(
                mapOf(
                    "fcmToken" to "",
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun deleteAccountData(): Result<Unit> {
        val uid = requireUserId()
        return safeCall(OperationType.DELETE, "users/$uid") {
            db.collection("public_profiles").document(uid).delete().await()
            db.collection("users").document(uid).delete().await()
        }
    }

    fun observeConversations(uid: String): Flow<List<Conversation>> = flow {
        val memberFlow = db.collection("conversations")
            .whereArrayContains("memberUids", uid)
            .snapshots()
            .map { snap -> snap.toObjects(Conversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .logAndRethrow(uid, OperationType.LIST, "conversations")

        val channelFlow = db.collection("conversations")
            .whereEqualTo("type", ConversationType.CHANNEL.name)
            .snapshots()
            .map { snap -> snap.toObjects(Conversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .logAndRethrow(uid, OperationType.LIST, "conversations")

        emitAll(
            combine(memberFlow, channelFlow) { mine, channels ->
                (mine + channels)
                    .distinctBy { it.id }
                    .sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
            }
        )
    }

    fun observeChatPrefs(uid: String): Flow<Map<String, ChatPref>> = flow {
        val path = "users/$uid/chat_prefs"
        emitAll(
            db.collection("users").document(uid).collection("chat_prefs")
                .snapshots()
                .map { snap ->
                    snap.toObjects(ChatPref::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .associateBy { it.conversationId.ifBlank { it.id } }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun setChatMuted(conversationId: String, muted: Boolean): Result<Unit> {
        val uid = requireUserId()
        val path = "users/$uid/chat_prefs/$conversationId"
        return safeCall(OperationType.WRITE, path) {
            val ref = db.collection("users").document(uid).collection("chat_prefs").document(conversationId)
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(mapOf("muted" to muted, "updatedAt" to FieldValue.serverTimestamp())).await()
            } else {
                ref.set(
                    mapOf(
                        "conversationId" to conversationId,
                        "muted" to muted,
                        "unreadCount" to 0L,
                        "pinned" to false,
                        "archived" to false,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
        }
    }

    suspend fun markConversationRead(conversationId: String): Result<Unit> {
        val uid = requireUserId()
        val path = "users/$uid/chat_prefs/$conversationId"
        return safeCall(OperationType.WRITE, path) {
            val ref = db.collection("users").document(uid).collection("chat_prefs").document(conversationId)
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(
                    mapOf(
                        "unreadCount" to 0L,
                        "lastReadAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "conversationId" to conversationId,
                        "muted" to false,
                        "unreadCount" to 0L,
                        "pinned" to false,
                        "archived" to false,
                        "lastReadAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
        }
    }

    suspend fun createOrGetDirectChat(other: PublicProfile): Result<String> {
        val uid = requireUserId()
        val sortedIds = listOf(uid, other.userId).sorted()
        val convId = "direct_${sortedIds[0].take(16)}_${sortedIds[1].take(16)}"
        return safeCall(OperationType.WRITE, "conversations/$convId") {
            val ref = db.collection("conversations").document(convId)
            val snap = ref.get().await()
            if (!snap.exists()) {
                val payload = mapOf(
                    "ownerId" to uid,
                    "type" to ConversationType.DIRECT.name,
                    "title" to other.displayName.take(80).ifBlank { "Chat" },
                    "description" to other.bio.take(500),
                    "photoUrl" to other.photoUrl.take(600),
                    "avatarColorHex" to other.avatarColorHex.ifBlank { pickColor(other.userId) },
                    "verified" to false,
                    "premium" to false,
                    "memberUids" to sortedIds,
                    "adminUids" to listOf(uid),
                    "typingUids" to emptyList<String>(),
                    "subscriberCount" to 2L,
                    "lastMessageText" to "",
                    "lastMessageType" to "TEXT",
                    "lastMessageSenderId" to uid,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "chatThemeHex" to "#14A44D",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                ref.set(payload).await()
            }
            convId
        }
    }

    suspend fun createGroupOrChannel(
        type: ConversationType,
        title: String,
        description: String,
        memberUids: List<String>,
        photoUrl: String = "",
    ): Result<String> {
        val uid = requireUserId()
        val safeTitle = title.trim().take(80)
        require(safeTitle.isNotEmpty()) { "Title cannot be empty." }
        val docRef = db.collection("conversations").document()
        val allMembers = (memberUids + uid).distinct().take(100)
        return safeCall(OperationType.CREATE, docRef.path) {
            val payload = mapOf(
                "ownerId" to uid,
                "type" to type.name,
                "title" to safeTitle,
                "description" to description.trim().take(500),
                "photoUrl" to photoUrl.take(600),
                "avatarColorHex" to pickColor(safeTitle),
                "verified" to false,
                "premium" to false,
                "memberUids" to allMembers,
                "adminUids" to listOf(uid),
                "typingUids" to emptyList<String>(),
                "subscriberCount" to allMembers.size.toLong(),
                "lastMessageText" to if (type == ConversationType.CHANNEL) "Channel created" else "Group created",
                "lastMessageType" to "TEXT",
                "lastMessageSenderId" to uid,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "chatThemeHex" to "#14A44D",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            docRef.id
        }
    }

    suspend fun updateConversation(
        conversationId: String,
        updates: Map<String, Any>,
    ): Result<Unit> {
        requireUserId()
        val path = "conversations/$conversationId"
        return safeCall(OperationType.UPDATE, path) {
            val payload = updates.toMutableMap().apply {
                put("updatedAt", FieldValue.serverTimestamp())
            }
            db.collection("conversations").document(conversationId).update(payload).await()
        }
    }

    suspend fun deleteConversation(conversationId: String): Result<Unit> {
        requireUserId()
        return safeCall(OperationType.DELETE, "conversations/$conversationId") {
            db.collection("conversations").document(conversationId).delete().await()
        }
    }

    suspend fun joinChannel(conversation: Conversation): Result<Unit> {
        val uid = requireUserId()
        val updatedMembers = (conversation.memberUids + uid).distinct().take(100)
        return updateConversation(
            conversation.id,
            mapOf(
                "memberUids" to updatedMembers,
                "subscriberCount" to updatedMembers.size.toLong(),
            )
        )
    }

    suspend fun setTyping(conversationId: String, typing: Boolean): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        return safeCall(OperationType.UPDATE, "conversations/$conversationId") {
            val op = if (typing) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid)
            db.collection("conversations").document(conversationId).update(
                mapOf(
                    "typingUids" to op,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    fun observeMessages(conversationId: String, uid: String): Flow<List<Message>> = flow {
        val path = "conversations/$conversationId/messages"
        emitAll(
            db.collection("conversations").document(conversationId).collection("messages")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Message::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun sendMessage(
        conversation: Conversation,
        senderName: String,
        senderPhotoUrl: String,
        text: String,
        type: MessageType = MessageType.TEXT,
        mediaUrl: String = "",
        fileName: String = "",
        mimeType: String = "",
        fileSizeBytes: Long = 0L,
        durationMs: Long = 0L,
        replyTo: Message? = null,
        forwardedFromName: String = "",
        silent: Boolean = false,
        scheduledAtMillis: Long = 0L,
    ): Result<String> {
        val uid = requireUserId()
        val cleanText = text.trim().take(4000)
        if (cleanText.isEmpty() && mediaUrl.isBlank()) {
            return Result.failure(IllegalArgumentException("Message cannot be empty."))
        }
        val members = (conversation.memberUids + uid).distinct().take(100)
        val msgRef = db.collection("conversations").document(conversation.id).collection("messages").document()
        return safeCall(OperationType.CREATE, msgRef.path) {
            val payload = mapOf(
                "conversationId" to conversation.id,
                "senderId" to uid,
                "senderName" to senderName.take(80),
                "senderPhotoUrl" to senderPhotoUrl.take(600),
                "memberUids" to members,
                "text" to cleanText,
                "type" to type.name,
                "mediaUrl" to mediaUrl.take(600),
                "thumbnailUrl" to "",
                "fileName" to fileName.take(180),
                "mimeType" to mimeType.take(100),
                "fileSizeBytes" to fileSizeBytes.coerceAtLeast(0L),
                "durationMs" to durationMs.coerceAtLeast(0L),
                "replyToMessageId" to (replyTo?.id.orEmpty().take(128)),
                "replyToText" to (replyTo?.text.orEmpty().take(300)),
                "replyToSenderName" to (replyTo?.senderName.orEmpty().take(80)),
                "forwardedFromName" to forwardedFromName.take(80),
                "reactions" to emptyMap<String, String>(),
                "readByUids" to listOf(uid),
                "deliveredToUids" to listOf(uid),
                "starredByUids" to emptyList<String>(),
                "viewCount" to 1L,
                "silent" to silent,
                "edited" to false,
                "deleted" to false,
                "status" to MessageStatus.SENT.name,
                "scheduledAtMillis" to scheduledAtMillis.coerceAtLeast(0L),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            msgRef.set(payload).await()

            val preview = when (type) {
                MessageType.IMAGE -> if (cleanText.isNotEmpty()) "Photo: $cleanText" else "Photo"
                MessageType.VIDEO -> if (cleanText.isNotEmpty()) "Video: $cleanText" else "Video"
                MessageType.VOICE -> "Voice message"
                MessageType.AUDIO -> "Audio file"
                MessageType.FILE -> fileName.ifBlank { "Document" }
                MessageType.GIF -> "GIF"
                MessageType.LINK -> cleanText.ifBlank { "Link" }
                MessageType.TEXT -> cleanText
            }.take(500)

            db.collection("conversations").document(conversation.id).update(
                mapOf(
                    "lastMessageText" to preview,
                    "lastMessageType" to type.name,
                    "lastMessageSenderId" to uid,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "typingUids" to FieldValue.arrayRemove(uid),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            msgRef.id
        }
    }

    suspend fun editMessage(conversationId: String, messageId: String, newText: String): Result<Unit> {
        requireUserId()
        val safe = newText.trim().take(4000)
        require(safe.isNotEmpty()) { "Edited message cannot be empty." }
        val path = "conversations/$conversationId/messages/$messageId"
        return safeCall(OperationType.UPDATE, path) {
            db.document(path).update(
                mapOf(
                    "text" to safe,
                    "edited" to true,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        requireUserId()
        val path = "conversations/$conversationId/messages/$messageId"
        return safeCall(OperationType.UPDATE, path) {
            db.document(path).update(
                mapOf(
                    "text" to "This message was deleted",
                    "deleted" to true,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun toggleReaction(conversationId: String, message: Message, emoji: String): Result<Unit> {
        val uid = requireUserId()
        val path = "conversations/$conversationId/messages/${message.id}"
        return safeCall(OperationType.UPDATE, path) {
            val next = message.reactions.toMutableMap()
            if (next[uid] == emoji) next.remove(uid) else next[uid] = emoji
            db.document(path).update(
                mapOf(
                    "reactions" to next,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun toggleStar(conversationId: String, message: Message): Result<Unit> {
        val uid = requireUserId()
        val path = "conversations/$conversationId/messages/${message.id}"
        return safeCall(OperationType.UPDATE, path) {
            val op = if (uid in message.starredByUids) FieldValue.arrayRemove(uid) else FieldValue.arrayUnion(uid)
            db.document(path).update(
                mapOf(
                    "starredByUids" to op,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun markMessageRead(conversationId: String, message: Message): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        if (uid in message.readByUids || message.senderId == uid) return Result.success(Unit)
        val path = "conversations/$conversationId/messages/${message.id}"
        return safeCall(OperationType.UPDATE, path) {
            db.document(path).update(
                mapOf(
                    "readByUids" to FieldValue.arrayUnion(uid),
                    "deliveredToUids" to FieldValue.arrayUnion(uid),
                    "status" to MessageStatus.READ.name,
                    "viewCount" to FieldValue.increment(1),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }
}
