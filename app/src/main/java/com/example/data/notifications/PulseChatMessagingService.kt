package com.example.data.notifications

import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Handles high-priority FCM data messages for incoming calls and chat messages
 * (even when backgrounded or removed from Recent Apps) and keeps the signed-in
 * user's FCM token synced to Firestore users/{uid}.fcmToken.
 */
class PulseChatMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val uid = Firebase.auth.currentUser?.uid ?: return
        runCatching {
            val dbId = getString(R.string.firestore_database_id)
            FirebaseFirestore.getInstance(dbId)
                .collection("users")
                .document(uid)
                .update(
                    mapOf(
                        "fcmToken" to token.take(400),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
        }.onFailure { e ->
            Log.w(TAG, "Failed to save refreshed FCM token", e)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val currentUid = Firebase.auth.currentUser?.uid

        when (data["type"]) {
            "incoming_call" -> {
                val callId = data["callId"].orEmpty()
                val callerName = data["callerName"].orEmpty().ifBlank { "PulseChat Call" }
                val callerPhotoUrl = data["callerPhotoUrl"].orEmpty()
                val isVideo = data["callType"] == "VIDEO"
                val createdAtMillis = data["createdAtMillis"]?.toLongOrNull() ?: 0L
                val receiverId = data["calleeId"].orEmpty()
                val playRingtone = data["playRingtone"] != "false"
                if (receiverId.isNotBlank() && currentUid != null && receiverId != currentUid) {
                    return
                }
                NotificationHelper.showIncomingCallNotification(
                    context = applicationContext,
                    callId = callId,
                    callerName = callerName,
                    isVideo = isVideo,
                    createdAtMillis = createdAtMillis,
                    callerPhotoUrl = callerPhotoUrl,
                    playRingtone = playRingtone,
                )
            }
            "call_cancelled", "call_ended" -> {
                val callId = data["callId"].orEmpty()
                if (callId.isNotBlank()) {
                    // Prevent a delayed duplicate incoming_call push from ringing after cancellation
                    NotificationHelper.markCallSeen(applicationContext, callId)
                }
                NotificationHelper.cancelCallNotification(applicationContext, callId)
            }
            "new_message" -> {
                val senderId = data["senderId"].orEmpty()
                // Never notify the sender of their own message
                if (senderId.isNotBlank() && currentUid != null && senderId == currentUid) {
                    return
                }
                val conversationId = data["conversationId"].orEmpty().ifBlank { data["chatId"].orEmpty() }
                val messageId = data["messageId"].orEmpty()
                val conversationType = data["conversationType"].orEmpty().ifBlank { "DIRECT" }
                val conversationTitle = data["conversationTitle"].orEmpty()
                val senderName = data["senderName"].orEmpty()
                val senderPhotoUrl = data["senderPhotoUrl"].orEmpty()
                val title = data["title"].orEmpty()
                    .ifBlank { if (conversationType == "DIRECT") senderName else conversationTitle }
                    .ifBlank { getString(R.string.app_name) }
                val body = data["body"].orEmpty().ifBlank { "New message" }
                val silent = data["silent"] == "true"
                val id = if (conversationId.isNotBlank()) {
                    NotificationHelper.notificationIdForConversation(conversationId)
                } else {
                    message.hashCode()
                }
                NotificationHelper.showMessageNotification(
                    context = applicationContext,
                    id = id,
                    title = title,
                    body = body,
                    conversationId = conversationId,
                    messageId = messageId,
                    conversationType = conversationType,
                    senderName = senderName,
                    senderPhotoUrl = senderPhotoUrl,
                    silent = silent,
                )
            }
            else -> {
                message.notification?.let { n ->
                    NotificationHelper.showMessageNotification(
                        context = applicationContext,
                        id = message.hashCode(),
                        title = n.title.orEmpty().ifBlank { getString(R.string.app_name) },
                        body = n.body.orEmpty(),
                        conversationId = data["conversationId"].orEmpty(),
                        messageId = data["messageId"].orEmpty(),
                    )
                }
            }
        }
    }

    companion object {
        private const val TAG = "PulseChatFCM"
    }
}
