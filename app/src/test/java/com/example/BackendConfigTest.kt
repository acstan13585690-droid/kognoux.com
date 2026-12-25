package com.example

import com.example.data.cloudinary.CloudinaryUploader
import com.example.data.config.BackendConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackendConfigTest {

    @Test
    fun resolveCloudinarySignatureUrl_prefersValidWorkerAndIgnoresMalformedCloudinaryUrl() {
        val resolved = BackendConfig.resolveCloudinarySignatureUrl(
            backendBaseUrl = "https://kognoux-com.acstan13585690.workers.dev",
            explicitEndpoint = "CLOUDINARY_URL=cloudinary://<your_api_key>:<your_api_secret>@lizu2kk0",
            fallbackProjectId = "loveflew",
        )
        assertEquals(
            "https://kognoux-com.acstan13585690.workers.dev/cloudinary-signature",
            resolved,
        )
    }

    @Test
    fun resolveCloudinarySignatureUrl_stripsTrailingSlashAndRejectsInvalidSchemes() {
        assertEquals(
            "https://kognoux-com.acstan13585690.workers.dev/cloudinary-signature",
            BackendConfig.resolveCloudinarySignatureUrl(
                backendBaseUrl = " https://kognoux-com.acstan13585690.workers.dev/ ",
                explicitEndpoint = "CLOUDINARY_URL=cloudinary://bad",
            ),
        )
        assertEquals(
            "",
            BackendConfig.resolveCloudinarySignatureUrl(
                backendBaseUrl = "http://insecure.example.com",
                explicitEndpoint = "CLOUDINARY_URL=cloudinary://key:secret@cloud",
                fallbackProjectId = "",
            ),
        )
        assertEquals(
            "https://us-central1-loveflew.cloudfunctions.net/cloudinarySignature",
            BackendConfig.resolveCloudinarySignatureUrl(
                backendBaseUrl = "YOUR_BACKEND_BASE_URL",
                explicitEndpoint = "CLOUDINARY_URL=cloudinary://key:secret@cloud",
                fallbackProjectId = "loveflew",
            ),
        )
    }

    @Test
    fun resolveWorkerRoute_buildsExpectedWorkerEndpoints() {
        assertEquals(
            "https://kognoux-com.acstan13585690.workers.dev/call-notify",
            BackendConfig.resolveWorkerRoute("https://kognoux-com.acstan13585690.workers.dev/", "call-notify"),
        )
        assertEquals(
            "https://kognoux-com.acstan13585690.workers.dev/turn-credentials",
            BackendConfig.resolveWorkerRoute("https://kognoux-com.acstan13585690.workers.dev", "/turn-credentials"),
        )
        assertEquals("", BackendConfig.resolveWorkerRoute("CLOUDINARY_URL=cloudinary://x", "call-notify"))
    }

    @Test
    fun runtimeGetters_resolveToDeployedWorkerHost() {
        assertEquals(
            "https://kognoux-com.acstan13585690.workers.dev",
            BackendConfig.workerBaseUrl(),
        )
        assertEquals(
            "https://kognoux-com.acstan13585690.workers.dev/cloudinary-signature",
            BackendConfig.cloudinarySignatureUrl(),
        )
        assertEquals(
            "https://kognoux-com.acstan13585690.workers.dev/call-notify",
            BackendConfig.callNotifyUrl(),
        )
        assertEquals(
            "https://kognoux-com.acstan13585690.workers.dev/message-notify",
            BackendConfig.messageNotifyUrl(),
        )
        assertEquals(
            "https://kognoux-com.acstan13585690.workers.dev/turn-credentials",
            BackendConfig.turnCredentialsUrl(),
        )
    }

    @Test
    fun buildUploadUrl_validatesCloudNameAndResourceType() {
        assertEquals(
            "https://api.cloudinary.com/v1_1/gbdw2mzo/image/upload",
            CloudinaryUploader.buildUploadUrl("gbdw2mzo", "image")?.toString(),
        )
        assertEquals(
            "https://api.cloudinary.com/v1_1/gbdw2mzo/video/upload",
            CloudinaryUploader.buildUploadUrl("gbdw2mzo", "video")?.toString(),
        )
        assertEquals(
            "https://api.cloudinary.com/v1_1/gbdw2mzo/raw/upload",
            CloudinaryUploader.buildUploadUrl("gbdw2mzo", "raw")?.toString(),
        )
        assertNull(CloudinaryUploader.buildUploadUrl("CLOUDINARY_URL=cloudinary://x", "image"))
        assertNull(CloudinaryUploader.buildUploadUrl("gbdw2mzo", "invalid"))
        assertNull(CloudinaryUploader.buildUploadUrl("", "image"))
    }

    @Test
    fun cleanOneSignalAppId_acceptsValidUuidAndRejectsPlaceholders() {
        assertEquals(
            "11111111-2222-3333-4444-555555555555",
            BackendConfig.cleanOneSignalAppId(" 11111111-2222-3333-4444-555555555555 "),
        )
        assertEquals(
            "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
            BackendConfig.cleanOneSignalAppId("\"a1b2c3d4-e5f6-7890-abcd-ef1234567890\""),
        )
        assertEquals("", BackendConfig.cleanOneSignalAppId("YOUR_ONESIGNAL_APP_ID"))
        assertEquals("", BackendConfig.cleanOneSignalAppId("REPLACE_ME"))
        assertEquals("", BackendConfig.cleanOneSignalAppId("not-a-uuid"))
        assertEquals("", BackendConfig.cleanOneSignalAppId(""))
        assertEquals("", BackendConfig.cleanOneSignalAppId(null))
    }
}
