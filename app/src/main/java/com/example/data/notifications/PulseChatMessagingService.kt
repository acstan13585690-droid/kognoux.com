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
 * Handles high-priority FCM data messages for incoming calls (even when backgrounded or killed)
 * and keeps the signed-in user's FCM token synced to Firestore users/{uid}.fcmToken.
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
        when (data["type"]) {
            "incoming_call" -> {
                val callId = data["callId"].orEmpty()
                val callerName = data["callerName"].orEmpty().ifBlank { "PulseChat Call" }
                val isVideo = data["callType"] == "VIDEO"
                val createdAtMillis = data["createdAtMillis"]?.toLongOrNull() ?: 0L
                val receiverId = data["calleeId"].orEmpty()
                val currentUid = Firebase.auth.currentUser?.uid
                if (receiverId.isNotBlank() && currentUid != null && receiverId != currentUid) {
                    return
                }
                NotificationHelper.showIncomingCallNotification(
                    context = applicationContext,
                    callId = callId,
                    callerName = callerName,
                    isVideo = isVideo,
                    createdAtMillis = createdAtMillis,
                )
            }
            "call_cancelled", "call_ended" -> {
                val callId = data["callId"].orEmpty()
                NotificationHelper.cancelCallNotification(applicationContext, callId)
            }
            "new_message" -> {
                val title = data["title"].orEmpty().ifBlank { "New message" }
                val body = data["body"].orEmpty()
                val id = data["conversationId"]?.hashCode() ?: message.hashCode()
                NotificationHelper.showMessageNotification(applicationContext, id, title, body)
            }
            else -> {
                message.notification?.let { n ->
                    NotificationHelper.showMessageNotification(
                        applicationContext,
                        message.hashCode(),
                        n.title.orEmpty().ifBlank { getString(R.string.app_name) },
                        n.body.orEmpty(),
                    )
                }
            }
        }
    }

    companion object {
        private const val TAG = "PulseChatFCM"
    }
}
