package com.example.data.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.R
import com.example.data.model.CallStatus
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Handles background notification actions (e.g., Decline incoming call without opening the app).
 */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != NotificationHelper.RECEIVER_ACTION_REJECT) return
        val callId = intent.getStringExtra(NotificationHelper.EXTRA_CALL_ID).orEmpty()
        if (callId.isBlank()) return

        NotificationHelper.cancelCallNotification(context, callId)
        val pendingResult = goAsync()
        val uid = Firebase.auth.currentUser?.uid
        if (uid == null) {
            pendingResult.finish()
            return
        }

        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dbId = appContext.getString(R.string.firestore_database_id)
                FirebaseFirestore.getInstance(dbId)
                    .collection("calls")
                    .document(callId)
                    .update(
                        mapOf(
                            "status" to CallStatus.REJECTED.name,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                    .await()
                CallPushNotifier.notifyCallCancelled(callId, CallStatus.REJECTED.name)
            } catch (e: Exception) {
                Log.w("CallActionReceiver", "Could not reject call $callId", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
