package com.example.data.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.Collections

object NotificationHelper {
    const val CHANNEL_MESSAGES = "pulsechat_messages"
    const val CHANNEL_CALLS = "pulsechat_calls"
    const val CHANNEL_BROADCASTS = "pulsechat_broadcasts"

    const val EXTRA_CALL_ID = "extra_call_id"
    const val EXTRA_CALL_ACTION = "extra_call_action"
    const val ACTION_OPEN_CALL = "open_call"
    const val ACTION_ACCEPT_CALL = "accept_call"
    const val ACTION_REJECT_CALL = "reject_call"

    const val RECEIVER_ACTION_REJECT = "com.example.ACTION_REJECT_INCOMING_CALL"

    private const val CALL_TTL_MILLIS = 65_000L

    // Prevent duplicate ringing notifications for the same callId within a process session
    private val notifiedCallIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val messages = NotificationChannel(
            CHANNEL_MESSAGES,
            "Messages",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Personal and group chat message notifications"
            enableVibration(true)
        }

        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val calls = NotificationChannel(
            CHANNEL_CALLS,
            "Incoming Calls",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Audio and video incoming call alerts"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 700, 400, 700, 400, 700)
            setSound(ringtoneUri, audioAttrs)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }

        val broadcasts = NotificationChannel(
            CHANNEL_BROADCASTS,
            "Channels & Broadcasts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "New posts from subscribed channels"
        }

        manager.createNotificationChannels(listOf(messages, calls, broadcasts))
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() ?: true
        } else true
    }

    fun notificationIdForCall(callId: String): Int = 10_000 + (callId.hashCode() and 0x7FFF)

    fun isCallExpired(createdAtMillis: Long): Boolean {
        if (createdAtMillis <= 0L) return false
        return (System.currentTimeMillis() - createdAtMillis) > CALL_TTL_MILLIS
    }

    fun showMessageNotification(context: Context, id: Int, title: String, body: String) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    fun showIncomingCallNotification(
        context: Context,
        callId: String,
        callerName: String,
        isVideo: Boolean,
        createdAtMillis: Long = 0L,
    ) {
        if (callId.isBlank() || isCallExpired(createdAtMillis)) return
        if (!hasNotificationPermission(context)) return
        // Deduplicate notifications for the same callId
        if (!notifiedCallIds.add(callId)) return

        ensureChannels(context)
        val notifId = notificationIdForCall(callId)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CALL_ID, callId)
            putExtra(EXTRA_CALL_ACTION, ACTION_OPEN_CALL)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val acceptIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CALL_ID, callId)
            putExtra(EXTRA_CALL_ACTION, ACTION_ACCEPT_CALL)
        }
        val acceptPendingIntent = PendingIntent.getActivity(
            context,
            notifId + 1,
            acceptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val rejectIntent = Intent(context, CallActionReceiver::class.java).apply {
            action = RECEIVER_ACTION_REJECT
            putExtra(EXTRA_CALL_ID, callId)
        }
        val rejectPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            rejectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val label = if (isVideo) "Incoming video call" else "Incoming audio call"
        val builder = NotificationCompat.Builder(context, CHANNEL_CALLS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(callerName.ifBlank { "Incoming call" })
            .setContentText(label)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(true)
            .setTimeoutAfter(CALL_TTL_MILLIS)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Decline", rejectPendingIntent)
            .addAction(0, "Accept", acceptPendingIntent)

        if (canUseFullScreenIntent(context)) {
            builder.setFullScreenIntent(openPendingIntent, true)
        }

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    fun cancelCallNotification(context: Context, callId: String) {
        if (callId.isBlank()) return
        notifiedCallIds.remove(callId)
        NotificationManagerCompat.from(context).cancel(notificationIdForCall(callId))
    }
}
