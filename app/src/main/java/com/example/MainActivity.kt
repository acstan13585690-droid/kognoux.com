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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannels(this)
        handleCallIntent(intent)
        setContent {
            PulseChatRoot(
                incomingCallIntent = incomingCallIntent.value,
                onIncomingCallIntentConsumed = { incomingCallIntent.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCallIntent(intent)
    }

    private fun handleCallIntent(intent: Intent?) {
        val callId = intent?.getStringExtra(NotificationHelper.EXTRA_CALL_ID).orEmpty()
        if (callId.isBlank()) return
        val action = intent?.getStringExtra(NotificationHelper.EXTRA_CALL_ACTION).orEmpty()
        incomingCallIntent.value = IncomingCallIntent(
            callId = callId,
            autoAccept = action == NotificationHelper.ACTION_ACCEPT_CALL,
        )
        intent?.removeExtra(NotificationHelper.EXTRA_CALL_ID)
        intent?.removeExtra(NotificationHelper.EXTRA_CALL_ACTION)
    }
}
