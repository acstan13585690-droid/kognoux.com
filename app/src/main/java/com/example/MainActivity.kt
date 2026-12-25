package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.example.data.notifications.NotificationHelper
import com.example.ui.IncomingCallIntent
import com.example.ui.PulseChatRoot

class MainActivity : ComponentActivity() {

    private val incomingCallIntent = mutableStateOf<IncomingCallIntent?>(null)
    private val openConversationId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannels(this)
        handleNotificationIntent(intent)
        setContent {
            PulseChatRoot(
                incomingCallIntent = incomingCallIntent.value,
                onIncomingCallIntentConsumed = { incomingCallIntent.value = null },
                openConversationId = openConversationId.value,
                onOpenConversationConsumed = { openConversationId.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val callId = intent?.getStringExtra(NotificationHelper.EXTRA_CALL_ID).orEmpty()
        if (callId.isNotBlank()) {
            val action = intent?.getStringExtra(NotificationHelper.EXTRA_CALL_ACTION).orEmpty()
            incomingCallIntent.value = IncomingCallIntent(
                callId = callId,
                autoAccept = action == NotificationHelper.ACTION_ACCEPT_CALL,
            )
            intent?.removeExtra(NotificationHelper.EXTRA_CALL_ID)
            intent?.removeExtra(NotificationHelper.EXTRA_CALL_ACTION)
            return
        }

        val conversationId = intent?.getStringExtra(NotificationHelper.EXTRA_CONVERSATION_ID).orEmpty()
        if (conversationId.isNotBlank()) {
            openConversationId.value = conversationId
            intent?.removeExtra(NotificationHelper.EXTRA_CONVERSATION_ID)
        }
    }
}
