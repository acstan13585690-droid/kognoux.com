package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.example.ui.viewmodel.UploadProgressState
import com.example.ui.viewmodel.UploadScope
import com.example.R
import com.example.data.model.BlockedUser
import com.example.data.model.PrivacyOption
import com.example.data.model.UserAccount
import com.example.data.notifications.NotificationHelper
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ProfileAvatar
import com.example.ui.theme.DangerRed
import com.example.ui.theme.PremiumYellowBg
import com.example.ui.theme.PulseGreen
import com.example.ui.theme.PureWhite

/**
 * EXACT collage Screen 5 reproduction: Settings screen.
 */
@Composable
fun SettingsScreen(
    account: UserAccount?,
    onOpenAccount: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenBlocked: () -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onLanguageChange: (String) -> Unit,
    onLogOut: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showLangDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
        contentPadding = PaddingValues(bottom = 110.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Settings", style = MaterialTheme.typography.headlineMedium)
                IconButton(onClick = onOpenAccount) {
                    Icon(Icons.Filled.Search, stringResource(R.string.cd_search))
                }
            }

            // Profile header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAccount)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("settings_profile_row"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileAvatar(
                    name = account?.displayName.orEmpty().ifBlank { "PulseChat" },
                    photoUrl = account?.photoUrl.orEmpty(),
                    colorKey = account?.userId.orEmpty(),
                    colorHex = account?.avatarColorHex.orEmpty(),
                    size = 64.dp,
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account?.displayName.orEmpty().ifBlank { "PulseChat User" },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = account?.phone?.takeIf { it.isNotBlank() }
                            ?: account?.email.orEmpty().ifBlank { "Signed in with Google" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(thickness = 0.7.dp, color = MaterialTheme.colorScheme.outlineVariant)

            SettingsGreenRow(Icons.Filled.AccountCircle, "Account", onClick = onOpenAccount)
            SettingsGreenRow(Icons.Filled.Lock, "Privacy & Security", onClick = onOpenPrivacy)
            SettingsGreenRow(Icons.Filled.Notifications, "Notifications", onClick = onOpenNotifications)
            SettingsGreenRow(Icons.Filled.DataUsage, "Data & Storage", onClick = onOpenDownloads)
            SettingsGreenRow(Icons.Filled.ChatBubble, "Chat Settings", onClick = onOpenPrivacy)
            SettingsGreenRow(
                Icons.Filled.DarkMode,
                "Appearance",
                badgeText = "Premium",
                onClick = { onToggleDarkTheme(!(account?.darkThemeEnabled ?: false)) },
            )
            SettingsGreenRow(
                Icons.Filled.Language,
                "Language",
                trailingText = if (account?.languageCode == "bn") "বাংলা" else "English",
                onClick = { showLangDialog = true },
            )
            SettingsGreenRow(Icons.AutoMirrored.Filled.HelpOutline, "Help & Support", onClick = { onShowMessage("PulseChat v1.0 — End-to-end Firestore messaging") })
            SettingsGreenRow(Icons.Filled.Info, "About App", onClick = { onShowMessage("PulseChat • Powered by Firebase & Cloudinary signed uploads") })

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.action_log_out),
                color = DangerRed,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onLogOut)
                    .padding(vertical = 14.dp)
                    .testTag("settings_logout_button"),
            )
        }
    }

    if (showLangDialog) {
        AlertDialog(
            onDismissRequest = { showLangDialog = false },
            title = { Text("Select Language") },
            text = {
                Column {
                    TextButton(onClick = { onLanguageChange("en"); showLangDialog = false }) { Text("English") }
                    TextButton(onClick = { onLanguageChange("bn"); showLangDialog = false }) { Text("বাংলা (Bengali)") }
                }
            },
            confirmButton = { TextButton(onClick = { showLangDialog = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun SettingsGreenRow(
    icon: ImageVector,
    title: String,
    trailingText: String? = null,
    badgeText: String? = null,
    onClick: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(PulseGreen),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = PureWhite, modifier = Modifier.size(19.dp))
            }
            Spacer(modifier = Modifier.width(14.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (!badgeText.isNullOrBlank()) {
                Surface(shape = RoundedCornerShape(10.dp), color = PremiumYellowBg) {
                    Text(
                        badgeText,
                        color = Color(0xFF111827),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
            }
            if (!trailingText.isNullOrBlank()) {
                Text(trailingText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.width(4.dp))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp), thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
fun PrivacySecurityScreen(
    account: UserAccount?,
    blockedCount: Int,
    onBack: () -> Unit,
    onUpdateSetting: (String, Any) -> Unit,
    onOpenBlocked: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier.fillMaxSize().background(PureWhite).windowInsetsPadding(WindowInsets.statusBars),
    ) {
        SettingsSubHeader("Privacy & Security", onBack)
        PrivacyCycleRow("Last Seen", PrivacyOption.fromRaw(account?.privacyLastSeen)) { next ->
            onUpdateSetting("privacyLastSeen", next.name)
        }
        PrivacyCycleRow("Online Visibility", PrivacyOption.fromRaw(account?.privacyOnline)) { next ->
            onUpdateSetting("privacyOnline", next.name)
        }
        PrivacyCycleRow("Profile Photo", PrivacyOption.fromRaw(account?.privacyProfilePhoto)) { next ->
            onUpdateSetting("privacyProfilePhoto", next.name)
        }
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenBlocked).padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Block, null, tint = DangerRed)
            Spacer(Modifier.width(12.dp))
            Text("Blocked Users", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(blockedCount.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PrivacyCycleRow(label: String, current: PrivacyOption, onChange: (PrivacyOption) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val all = PrivacyOption.entries
                val next = all[(all.indexOf(current) + 1) % all.size]
                onChange(next)
            }
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text(current.label, color = PulseGreen, fontWeight = FontWeight.SemiBold)
    }
    HorizontalDivider(thickness = 0.6.dp)
}

@Composable
fun NotificationsSettingsScreen(
    account: UserAccount?,
    onBack: () -> Unit,
    onUpdateSetting: (String, Any) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var permGranted by remember { mutableStateOf(NotificationHelper.hasNotificationPermission(context)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permGranted = granted
    }

    Column(modifier = Modifier.fillMaxSize().background(PureWhite).windowInsetsPadding(WindowInsets.statusBars)) {
        SettingsSubHeader("Notifications", onBack)
        if (!permGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().padding(16.dp), shape = RoundedCornerShape(14.dp)) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Enable Android notifications for alerts", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Button(
                        onClick = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                    ) { Text("Allow") }
                }
            }
        }
        if (!NotificationHelper.canUseFullScreenIntent(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = RoundedCornerShape(14.dp)) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Allow full-screen incoming call alerts", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = {
                        runCatching {
                            val intent = android.content.Intent(
                                android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                android.net.Uri.parse("package:${context.packageName}"),
                            )
                            context.startActivity(intent)
                        }
                    }) { Text("Open", color = PulseGreen, fontWeight = FontWeight.Bold) }
                }
            }
        }
        ToggleSettingRow("Message Notifications", account?.notificationsEnabled ?: true) {
            onUpdateSetting("notificationsEnabled", it)
        }
        ToggleSettingRow("Message Previews", account?.messagePreviewEnabled ?: true) {
            onUpdateSetting("messagePreviewEnabled", it)
        }
        ToggleSettingRow("Call Ringtones", account?.callRingtoneEnabled ?: true) {
            onUpdateSetting("callRingtoneEnabled", it)
        }
        ToggleSettingRow("Channel Alerts", account?.channelAlertsEnabled ?: true) {
            onUpdateSetting("channelAlertsEnabled", it)
        }
    }
}

@Composable
private fun ToggleSettingRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(checkedTrackColor = PulseGreen, checkedThumbColor = PureWhite),
        )
    }
    HorizontalDivider(thickness = 0.6.dp)
}

@Composable
fun AccountSettingsScreen(
    account: UserAccount?,
    uploadState: UploadProgressState,
    onBack: () -> Unit,
    onSaveProfile: (String, String, String) -> Unit,
    onPickPhoto: (android.net.Uri) -> Unit,
    onRetryUpload: () -> Unit,
    onDismissUploadError: () -> Unit,
    onDeleteAccount: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var name by remember(account?.displayName) { mutableStateOf(account?.displayName.orEmpty()) }
    var bio by remember(account?.bio) { mutableStateOf(account?.bio.orEmpty()) }
    var phone by remember(account?.phone) { mutableStateOf(account?.phone.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pendingPreviewUri by remember { mutableStateOf<android.net.Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pendingPreviewUri = uri
    }

    val profileUploadActive = uploadState.scope == UploadScope.PROFILE && uploadState.active
    val profileUploadError = if (uploadState.scope == UploadScope.PROFILE) uploadState.error else null

    Column(
        modifier = Modifier.fillMaxSize().background(PureWhite).windowInsetsPadding(WindowInsets.statusBars),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SettingsSubHeader("Account Settings", onBack)
        Spacer(Modifier.height(14.dp))
        ProfileAvatar(
            name = name.ifBlank { "U" },
            photoUrl = account?.photoUrl.orEmpty(),
            colorKey = account?.userId.orEmpty(),
            size = 96.dp,
            modifier = Modifier.clickable {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
        )
        TextButton(onClick = {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }) {
            Text("Change Profile Photo", color = PulseGreen, fontWeight = FontWeight.SemiBold)
        }

        if (profileUploadActive || profileUploadError != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    if (profileUploadActive) {
                        Text(uploadState.label.ifBlank { "Uploading profile photo..." }, style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { uploadState.progress.coerceIn(0f, 1f) },
                            color = PulseGreen,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (profileUploadError != null) {
                        Text(profileUploadError, color = DangerRed, style = MaterialTheme.typography.bodySmall)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = onDismissUploadError) { Text("Dismiss") }
                            if (uploadState.pendingUri != null) {
                                TextButton(onClick = onRetryUpload) { Text("Retry", color = PulseGreen, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Display Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(bio, { bio = it }, label = { Text("Bio") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(phone, { phone = it }, label = { Text("Phone Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            Button(
                onClick = { if (name.isNotBlank()) onSaveProfile(name, bio, phone) },
                colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text("Save Changes", fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(18.dp))
            TextButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Delete Account Data", color = DangerRed, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    pendingPreviewUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingPreviewUri = null },
            title = { Text("Preview Profile Photo") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    AsyncImage(
                        model = uri,
                        contentDescription = "Profile photo preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(160.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingPreviewUri = null
                        onPickPhoto(uri)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                ) { Text("Upload Photo") }
            },
            dismissButton = {
                TextButton(onClick = { pendingPreviewUri = null }) { Text("Cancel") }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Account Data?") },
            text = { Text("This deletes your profile and settings documents from Firestore and signs you out.") },
            confirmButton = {
                Button(
                    onClick = { confirmDelete = false; onDeleteAccount() },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun BlockedUsersScreen(
    blocked: List<BlockedUser>,
    onBack: () -> Unit,
    onUnblock: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(modifier = Modifier.fillMaxSize().background(PureWhite).windowInsetsPadding(WindowInsets.statusBars)) {
        SettingsSubHeader("Blocked Users", onBack)
        if (blocked.isEmpty()) {
            EmptyStateView(Icons.Filled.Block, "No blocked users", "Accounts you block will appear here.")
        } else {
            LazyColumn {
                items(blocked, key = { it.blockedUserId }) { user ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProfileAvatar(user.displayName, user.photoUrl, user.blockedUserId, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(user.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onUnblock(user.blockedUserId) }) {
                            Text("Unblock", color = PulseGreen, fontWeight = FontWeight.Bold)
                        }
                    }
                    HorizontalDivider(thickness = 0.6.dp)
                }
            }
        }
    }
}

@Composable
private fun SettingsSubHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back))
        }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
    HorizontalDivider(thickness = 0.6.dp)
}
