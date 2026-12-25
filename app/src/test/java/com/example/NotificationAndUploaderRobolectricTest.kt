package com.example

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.cloudinary.CloudinaryUploader
import com.example.data.notifications.NotificationHelper
import com.example.data.notifications.OneSignalBridge
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationAndUploaderRobolectricTest {

    @Test
    fun notificationHelper_createsChannelsAndChecksCallExpiration() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NotificationHelper.ensureChannels(context)

        val nm = context.getSystemService(NotificationManager::class.java)
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_MESSAGES))
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_CALLS))
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_CALLS_SILENT))
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_BROADCASTS))

        val idA = NotificationHelper.notificationIdForCall("call_abc_123")
        val idA2 = NotificationHelper.notificationIdForCall("call_abc_123")
        val idB = NotificationHelper.notificationIdForCall("call_xyz_789")
        assertEquals(idA, idA2)
        assertNotEquals(idA, idB)

        val now = System.currentTimeMillis()
        assertFalse(NotificationHelper.isCallExpired(now - 5_000L))
        assertFalse(NotificationHelper.isCallExpired(0L))
        assertTrue(NotificationHelper.isCallExpired(now - 120_000L))
    }

    @Test
    fun notificationHelper_dedupAndConversationDeepLinkIntentWork() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NotificationHelper.clearDedupForTests(context)

        assertTrue(NotificationHelper.markMessageSeen(context, "msg_1"))
        assertFalse(NotificationHelper.markMessageSeen(context, "msg_1"))
        assertTrue(NotificationHelper.markMessageSeen(context, "msg_2"))

        assertTrue(NotificationHelper.markCallSeen(context, "call_1"))
        assertFalse(NotificationHelper.markCallSeen(context, "call_1"))
        assertTrue(NotificationHelper.markCallSeen(context, "call_2"))

        val intent = NotificationHelper.buildOpenConversationIntent(context, "grp_42")
        assertEquals("grp_42", intent.getStringExtra(NotificationHelper.EXTRA_CONVERSATION_ID))
        assertEquals(
            NotificationHelper.notificationIdForConversation("grp_42"),
            NotificationHelper.notificationIdForConversation("grp_42"),
        )
        assertNotEquals(
            NotificationHelper.notificationIdForConversation("grp_42"),
            NotificationHelper.notificationIdForConversation("grp_43"),
        )
    }

    @Test
    fun cloudinaryUploader_failsSafelyWithoutFakeSuccessWhenUnconfigured() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uploader = CloudinaryUploader(context)

        val desc = uploader.missingConfigDescription()
        assertTrue(desc.contains("Cloudflare Worker"))
        assertTrue(desc.contains("BACKEND_BASE_URL"))

        val result = uploader.uploadUri(Uri.parse("content://example/photo.jpg"))
        assertTrue("Unconfigured upload must fail rather than fake success", result.isFailure)
    }

    @Test
    fun oneSignalBridge_suppressesDuplicatesAndActiveConversation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NotificationHelper.clearDedupForTests(context)

        assertFalse(NotificationHelper.hasSeenMessage(context, "os_msg_1"))
        assertTrue(NotificationHelper.markMessageSeen(context, "os_msg_1"))
        assertTrue(NotificationHelper.hasSeenMessage(context, "os_msg_1"))

        assertTrue(
            OneSignalBridge.shouldSuppressForegroundNotification(
                activeConversationId = null,
                messageConversationId = "grp_1",
                messageId = "os_msg_1",
                alreadySeen = true,
            )
        )
        assertTrue(
            OneSignalBridge.shouldSuppressForegroundNotification(
                activeConversationId = "grp_1",
                messageConversationId = "grp_1",
                messageId = "os_msg_2",
                alreadySeen = false,
            )
        )
        assertFalse(
            OneSignalBridge.shouldSuppressForegroundNotification(
                activeConversationId = "grp_2",
                messageConversationId = "grp_1",
                messageId = "os_msg_2",
                alreadySeen = false,
            )
        )
        assertFalse(OneSignalBridge.DELIVERY_ENABLED)
        assertFalse(OneSignalBridge.shouldInitialize(false, "11111111-2222-3333-4444-555555555555"))
        assertTrue(OneSignalBridge.shouldInitialize(true, "11111111-2222-3333-4444-555555555555"))
        assertFalse(OneSignalBridge.shouldInitialize(true, ""))
        assertTrue(com.example.data.config.BackendConfig.LEGACY_WORKER_PUSH_ENABLED)

        // Simulating call_cancelled arriving before delayed incoming_call suppresses ringing
        assertTrue(NotificationHelper.markCallSeen(context, "call_race_1"))
        assertFalse(NotificationHelper.markCallSeen(context, "call_race_1"))
    }
}
