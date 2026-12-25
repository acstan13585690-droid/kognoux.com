package com.example.data.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

object NotificationHelper {
    const val CHANNEL_MESSAGES = "pulsechat_messages"
    const val CHANNEL_CALLS = "pulsechat_calls"
    const val CHANNEL_CALLS_SILENT = "pulsechat_calls_silent"
    const val CHANNEL_BROADCASTS = "pulsechat_broadcasts"

    const val EXTRA_CALL_ID = "extra_call_id"
    const val EXTRA_CALL_ACTION = "extra_call_action"
    const val EXTRA_CONVERSATION_ID = "extra_conversation_id"
    const val ACTION_OPEN_CALL = "open_call"
    const val ACTION_ACCEPT_CALL = "accept_call"
    const val ACTION_REJECT_CALL = "reject_call"

    const val RECEIVER_ACTION_REJECT = "com.example.ACTION_REJECT_INCOMING_CALL"

    private const val CALL_TTL_MILLIS = 65_000L
    private const val PREFS_DEDUP = "pulsechat_notif_dedup"
    private const val KEY_CALL_IDS = "recent_call_ids"
    private const val KEY_MSG_IDS = "recent_message_ids"
    private const val MAX_DEDUP_CALLS = 50
    private const val MAX_DEDUP_MESSAGES = 100
    private const val AVATAR_TIMEOUT_MS = 2_500
    private const val MAX_AVATAR_BYTES = 256 * 1024

    @Volatile
    var activeConversationId: String? = null

    // In-memory fast paths paired with SharedPreferences so duplicates are suppressed across restarts
    private val notifiedCallIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val notifiedMessageIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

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

        val silentCalls = NotificationChannel(
            CHANNEL_CALLS_SILENT,
            "Incoming Calls (Silent)",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Incoming call alerts without ringtone"
            setSound(null, null)
            enableVibration(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }

        val broadcasts = NotificationChannel(
            CHANNEL_BROADCASTS,
            "Channels & Broadcasts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "New posts from subscribed channels"
        }

        manager.createNotificationChannels(listOf(messages, calls, silentCalls, broadcasts))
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

    fun notificationIdForConversation(conversationId: String): Int =
        20_000 + (conversationId.hashCode() and 0x7FFF)

    fun isCallExpired(createdAtMillis: Long): Boolean {
        if (createdAtMillis <= 0L) return false
        return (System.currentTimeMillis() - createdAtMillis) > CALL_TTL_MILLIS
    }

    private fun markSeen(
        context: Context,
        memorySet: MutableSet<String>,
        prefKey: String,
        id: String,
        maxItems: Int,
    ): Boolean {
        if (id.isBlank()) return true
        if (memorySet.contains(id)) return false
        val prefs = context.getSharedPreferences(PREFS_DEDUP, Context.MODE_PRIVATE)
        val raw = prefs.getString(prefKey, "").orEmpty()
        val list = raw.split(',').filter { it.isNotBlank() }.toMutableList()
        if (list.contains(id)) {
            memorySet.add(id)
            return false
        }
        list.add(id)
        while (list.size > maxItems) list.removeAt(0)
        prefs.edit().putString(prefKey, list.joinToString(",")).apply()
        memorySet.add(id)
        return true
    }

    internal fun hasSeenMessage(context: Context, messageId: String): Boolean {
        if (messageId.isBlank()) return false
        if (notifiedMessageIds.contains(messageId)) return true
        val prefs = context.getSharedPreferences(PREFS_DEDUP, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_MSG_IDS, "").orEmpty()
        val found = raw.split(',').any { it == messageId }
        if (found) notifiedMessageIds.add(messageId)
        return found
    }

    internal fun markMessageSeen(context: Context, messageId: String): Boolean =
        markSeen(context, notifiedMessageIds, KEY_MSG_IDS, messageId, MAX_DEDUP_MESSAGES)

    internal fun markCallSeen(context: Context, callId: String): Boolean =
        markSeen(context, notifiedCallIds, KEY_CALL_IDS, callId, MAX_DEDUP_CALLS)

    internal fun clearDedupForTests(context: Context) {
        activeConversationId = null
        notifiedCallIds.clear()
        notifiedMessageIds.clear()
        context.getSharedPreferences(PREFS_DEDUP, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun buildOpenConversationIntent(context: Context, conversationId: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (conversationId.isNotBlank()) {
                putExtra(EXTRA_CONVERSATION_ID, conversationId)
            }
        }

    fun showMessageNotification(
        context: Context,
        id: Int,
        title: String,
        body: String,
        conversationId: String = "",
        messageId: String = "",
        conversationType: String = "DIRECT",
        senderName: String = "",
        senderPhotoUrl: String = "",
        silent: Boolean = false,
    ) {
        if (!hasNotificationPermission(context)) return
        if (conversationId.isNotBlank() && conversationId == activeConversationId) return
        if (messageId.isNotBlank() && !markMessageSeen(context, messageId)) return

        ensureChannels(context)
        val isChannel = conversationType.equals("CHANNEL", ignoreCase = true)
        val channelId = if (isChannel) CHANNEL_BROADCASTS else CHANNEL_MESSAGES
        val notifId = if (conversationId.isNotBlank()) notificationIdForConversation(conversationId) else id

        val displayTitle = title.ifBlank { senderName.ifBlank { context.getString(R.string.app_name) } }
        val displayBody = when {
            !isChannel && conversationType.equals("GROUP", ignoreCase = true) && senderName.isNotBlank() ->
                "$senderName: $body"
            else -> body
        }

        val intent = buildOpenConversationIntent(context, conversationId)
        val pi = PendingIntent.getActivity(
            context,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(displayTitle)
            .setContentText(displayBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(displayBody))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (isChannel) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .setSilent(silent)
            .setAutoCancel(true)
            .setContentIntent(pi)

        if (conversationId.isNotBlank()) {
            builder.setGroup(conversationId)
        }

        loadCircularAvatar(senderPhotoUrl)?.let { builder.setLargeIcon(it) }

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    fun showIncomingCallNotification(
        context: Context,
        callId: String,
        callerName: String,
        isVideo: Boolean,
        createdAtMillis: Long = 0L,
        callerPhotoUrl: String = "",
        playRingtone: Boolean = true,
    ) {
        if (callId.isBlank() || isCallExpired(createdAtMillis)) return
        if (!hasNotificationPermission(context)) return
        if (!markCallSeen(context, callId)) return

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

        val channelId = if (playRingtone) CHANNEL_CALLS else CHANNEL_CALLS_SILENT
        val label = if (isVideo) "Incoming video call" else "Incoming audio call"
        val builder = NotificationCompat.Builder(context, channelId)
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

        loadCircularAvatar(callerPhotoUrl)?.let { builder.setLargeIcon(it) }

        if (canUseFullScreenIntent(context)) {
            builder.setFullScreenIntent(openPendingIntent, true)
        }

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    fun cancelCallNotification(context: Context, callId: String) {
        if (callId.isBlank()) return
        NotificationManagerCompat.from(context).cancel(notificationIdForCall(callId))
    }

    /**
     * Safely downloads and circle-crops a remote HTTPS avatar for notification large icons.
     * Never runs on the main thread and fails cleanly to null so notifications are never dropped.
     */
    private fun loadCircularAvatar(rawUrl: String): Bitmap? {
        val url = rawUrl.trim()
        if (url.isBlank() || !url.startsWith("https://", ignoreCase = true)) return null
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = AVATAR_TIMEOUT_MS
                readTimeout = AVATAR_TIMEOUT_MS
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val bytes = conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_AVATAR_BYTES) return@runCatching null
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                val rawBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
                cropCircleBitmap(rawBitmap, 128)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun cropCircleBitmap(source: Bitmap, targetSize: Int): Bitmap {
        val minEdge = minOf(source.width, source.height)
        val left = (source.width - minEdge) / 2
        val top = (source.height - minEdge) / 2
        val squared = Bitmap.createBitmap(source, left, top, minEdge, minEdge)
        val scaled = Bitmap.createScaledBitmap(squared, targetSize, targetSize, true)
        val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = Rect(0, 0, targetSize, targetSize)
        canvas.drawCircle(targetSize / 2f, targetSize / 2f, targetSize / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(scaled, rect, rect, paint)
        if (squared !== source) squared.recycle()
        if (scaled !== squared && scaled !== source) scaled.recycle()
        source.recycle()
        return output
    }
}
