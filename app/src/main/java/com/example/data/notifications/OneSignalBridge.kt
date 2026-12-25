package com.example.data.notifications

import android.content.Context
import android.util.Log
import com.example.data.config.BackendConfig
import com.onesignal.OneSignal
import com.onesignal.notifications.INotificationClickEvent
import com.onesignal.notifications.INotificationClickListener
import com.onesignal.notifications.INotificationLifecycleListener
import com.onesignal.notifications.INotificationWillDisplayEvent

/**
 * Integrates OneSignal Android SDK v5.x strictly for normal chat/group/channel
 * message notifications while keeping incoming audio/video calls on high-priority
 * FCM HTTP v1 data pushes.
 *
 * Gracefully no-ops when `BuildConfig.ONESIGNAL_APP_ID` is unset or a placeholder
 * so the app never crashes or sends invalid registration calls before setup.
 */
object OneSignalBridge {
    private const val TAG = "PulseChatOneSignal"

    /**
     * Disabled when Firebase Cloud Functions Gen 2 (ADC) delivers both messages and calls
     * over FCM directly — avoids duplicate notifications and requires no Firebase service
     * account JSON upload to OneSignal.
     */
    const val DELIVERY_ENABLED = false

    @Volatile
    private var initialized = false

    fun isConfigured(): Boolean = DELIVERY_ENABLED && BackendConfig.oneSignalAppId().isNotEmpty()

    internal fun shouldInitialize(deliveryEnabled: Boolean, appId: String): Boolean =
        deliveryEnabled && appId.isNotBlank()

    fun initialize(context: Context) {
        if (initialized) return
        val appId = BackendConfig.oneSignalAppId()
        if (!shouldInitialize(DELIVERY_ENABLED, appId)) {
            Log.i(TAG, "OneSignal delivery disabled; FCM (Cloud Functions Gen 2 ADC) is the single push provider.")
            return
        }
        val appContext = context.applicationContext
        runCatching {
            OneSignal.initWithContext(appContext, appId)
            OneSignal.Notifications.addClickListener(object : INotificationClickListener {
                override fun onClick(event: INotificationClickEvent) {
                    val conversationId = event.notification.additionalData
                        ?.optString("conversationId")
                        .orEmpty()
                        .trim()
                    if (conversationId.isNotEmpty()) {
                        val intent = NotificationHelper.buildOpenConversationIntent(appContext, conversationId)
                        appContext.startActivity(intent)
                    }
                }
            })
            OneSignal.Notifications.addForegroundLifecycleListener(object : INotificationLifecycleListener {
                override fun onWillDisplay(event: INotificationWillDisplayEvent) {
                    val data = event.notification.additionalData
                    val conversationId = data?.optString("conversationId").orEmpty().trim()
                    val messageId = data?.optString("messageId").orEmpty().trim()
                    val alreadySeen = messageId.isNotEmpty() && NotificationHelper.hasSeenMessage(appContext, messageId)
                    if (
                        shouldSuppressForegroundNotification(
                            activeConversationId = NotificationHelper.activeConversationId,
                            messageConversationId = conversationId,
                            messageId = messageId,
                            alreadySeen = alreadySeen,
                        )
                    ) {
                        event.preventDefault()
                        return
                    }
                    if (messageId.isNotEmpty()) {
                        NotificationHelper.markMessageSeen(appContext, messageId)
                    }
                }
            })
            initialized = true
        }.onFailure { err ->
            Log.w(TAG, "Failed to initialize OneSignal SDK", err)
        }
    }

    fun login(uid: String) {
        if (!initialized || uid.isBlank()) return
        runCatching { OneSignal.login(uid) }
            .onFailure { Log.w(TAG, "OneSignal login failed", it) }
    }

    fun logout() {
        if (!initialized) return
        runCatching { OneSignal.logout() }
            .onFailure { Log.w(TAG, "OneSignal logout failed", it) }
    }

    internal fun shouldSuppressForegroundNotification(
        activeConversationId: String?,
        messageConversationId: String,
        messageId: String,
        alreadySeen: Boolean,
    ): Boolean {
        if (messageId.isNotBlank() && alreadySeen) return true
        if (!activeConversationId.isNullOrBlank() && activeConversationId == messageConversationId) return true
        return false
    }
}
