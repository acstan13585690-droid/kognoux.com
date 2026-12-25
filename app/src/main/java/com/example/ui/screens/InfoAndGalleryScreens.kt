package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.WorkspacePremium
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.Conversation
import com.example.data.model.ConversationType
import com.example.data.model.Message
import com.example.data.model.MessageType
import com.example.ui.components.FloatingBackButton
import com.example.ui.components.ProfileAvatar
import com.example.ui.components.SoftCircleIconButton
import com.example.ui.components.SoftPillButton
import com.example.ui.components.parseHexColor
import com.example.ui.theme.AdminGreen
import com.example.ui.theme.ChannelActionBlue
import com.example.ui.theme.ChatThemeSwatches
import com.example.ui.theme.DangerRed
import com.example.ui.theme.GroupedBgLight
import com.example.ui.theme.PillSurfaceLight
import com.example.ui.theme.PulseGreen
import com.example.ui.theme.PureWhite
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.LinearProgressIndicator
import com.example.ui.viewmodel.UploadProgressState
import com.example.ui.viewmodel.UploadScope
import com.example.ui.theme.SettingsOrange
import com.example.ui.theme.SubscribersBlue

/**
 * EXACT Screenshot 2 reproduction: Channel Information screen.
 */
@Composable
fun ChannelInfoScreen(
    conversation: Conversation,
    messages: List<Message>,
    muted: Boolean,
    isAdmin: Boolean,
    uploadState: UploadProgressState,
    onBack: () -> Unit,
    onToggleMute: () -> Unit,
    onUpdateChannel: (String, String) -> Unit,
    onUploadPhoto: (Uri) -> Unit,
    onRetryUpload: () -> Unit,
    onDismissUploadError: () -> Unit,
    onOpenMediaGallery: () -> Unit,
    onOpenPhotoViewer: (List<Message>, Int) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    BackHandler(onBack = onBack)

    var selectedMediaTab by remember { mutableIntStateOf(0) } // 0=Media, 1=GIFs, 2=Links
    var showEditDialog by remember { mutableStateOf(false) }
    var editTitle by remember { mutableStateOf(conversation.title) }
    var editDesc by remember { mutableStateOf(conversation.description) }
    var previewPhotoUri by remember { mutableStateOf<Uri?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) previewPhotoUri = uri
    }
    val uploadActive = uploadState.scope == UploadScope.GROUP_PHOTO && uploadState.active && uploadState.pendingConversationId == conversation.id
    val uploadError = if (uploadState.scope == UploadScope.GROUP_PHOTO && uploadState.pendingConversationId == conversation.id) uploadState.error else null

    val mediaItems = remember(messages) {
        messages.filter { it.parsedType == MessageType.IMAGE && it.mediaUrl.isNotBlank() }
    }
    val gifItems = remember(messages) {
        messages.filter { it.parsedType == MessageType.GIF && it.mediaUrl.isNotBlank() }
    }
    val linkItems = remember(messages) {
        messages.filter { it.parsedType == MessageType.LINK }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(GroupedBgLight)
            .windowInsetsPadding(WindowInsets.statusBars),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        item {
            // Top bar: Back circle | spacer | (+) circle | Edit pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FloatingBackButton(onClick = onBack)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftCircleIconButton(
                        icon = Icons.Filled.Add,
                        contentDescription = "Add",
                        onClick = { onShowMessage("Share channel invite link") },
                    )
                    if (isAdmin) {
                        SoftPillButton(
                            text = stringResource(R.string.action_edit),
                            onClick = { showEditDialog = true },
                            testTag = "channel_edit_button",
                        )
                    }
                }
            }

            // Centered avatar + title + subscribers
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    ProfileAvatar(
                        name = conversation.title,
                        photoUrl = conversation.photoUrl,
                        colorKey = conversation.id,
                        colorHex = conversation.avatarColorHex,
                        size = 108.dp,
                        modifier = if (isAdmin) {
                            Modifier.clickable {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        } else Modifier,
                    )
                    if (isAdmin) {
                        Surface(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            shape = CircleShape,
                            color = PulseGreen,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.CameraAlt, "Change channel photo", tint = PureWhite, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (uploadActive || uploadError != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    GroupPhotoUploadBanner(
                        active = uploadActive,
                        progress = uploadState.progress,
                        error = uploadError,
                        canRetry = uploadState.pendingUri != null,
                        onRetry = onRetryUpload,
                        onDismiss = onDismissUploadError,
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = conversation.title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "${conversation.subscriberCount.coerceAtLeast(1)} subscribers",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 4 white shadowed action tiles with BLUE icons/labels (exact Screenshot 2!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ChannelActionTile(Icons.Filled.Waves, "live stream", { onShowMessage("Live stream requires RTMP/WebRTC server setup") }, Modifier.weight(1f))
                ChannelActionTile(
                    if (muted) Icons.Filled.NotificationsOff else Icons.Filled.Notifications,
                    if (muted) "unmute" else "mute",
                    onToggleMute,
                    Modifier.weight(1f),
                )
                ChannelActionTile(Icons.Filled.Search, "search", onOpenMediaGallery, Modifier.weight(1f))
                ChannelActionTile(Icons.Filled.MoreHoriz, "more", onOpenMediaGallery, Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(16.dp))

            // White description card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = PureWhite,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text("description", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = conversation.description.ifBlank { "No channel description yet." },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Grouped settings card with Green/Blue/Orange square rounded icons!
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = PureWhite,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Column {
                    ChannelSettingRow(Icons.Filled.WorkspacePremium, AdminGreen, "Administrators", conversation.adminUids.size.toString()) {
                        onShowMessage("${conversation.adminUids.size} administrator(s)")
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 62.dp), thickness = 0.6.dp)
                    ChannelSettingRow(Icons.Filled.Group, SubscribersBlue, "Subscribers", conversation.subscriberCount.coerceAtLeast(1).toString()) {
                        onShowMessage("${conversation.subscriberCount} subscriber(s)")
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 62.dp), thickness = 0.6.dp)
                    ChannelSettingRow(Icons.Filled.Tune, SettingsOrange, "Channel Settings", "") {
                        if (isAdmin) showEditDialog = true else onShowMessage("Admin permissions required")
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Centered segmented pill toggle: Media | GIFs | Links
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFFE6E8EC),
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        listOf("Media", "GIFs", "Links").forEachIndexed { idx, label ->
                            val selected = selectedMediaTab == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(if (selected) PureWhite else Color.Transparent)
                                    .clickable { selectedMediaTab = idx }
                                    .padding(horizontal = 18.dp, vertical = 9.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }

        val activeItems = when (selectedMediaTab) {
            0 -> mediaItems
            1 -> gifItems
            else -> linkItems
        }

        if (activeItems.isEmpty()) {
            item {
                Text(
                    text = "No shared items in this tab yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                )
            }
        } else if (selectedMediaTab == 2) {
            items(activeItems.size) { i ->
                val link = activeItems[i]
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = PureWhite,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Link, null, tint = ChannelActionBlue)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(link.text, color = ChannelActionBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            item {
                val rows = activeItems.chunked(3)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    rows.forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            row.forEach { msg ->
                                AsyncImage(
                                    model = msg.mediaUrl,
                                    contentDescription = msg.text,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clickable {
                                            val idx = activeItems.indexOfFirst { it.id == msg.id }.coerceAtLeast(0)
                                            onOpenPhotoViewer(activeItems, idx)
                                        },
                                )
                            }
                            repeat(3 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text("Edit Channel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(editTitle, { editTitle = it }, label = { Text("Channel name") }, singleLine = true)
                    OutlinedTextField(editDesc, { editDesc = it }, label = { Text("Description") })
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editTitle.isNotBlank()) {
                            onUpdateChannel(editTitle.trim(), editDesc.trim())
                            showEditDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    previewPhotoUri?.let { uri ->
        GroupPhotoPreviewDialog(
            title = "Update Channel Photo",
            uri = uri,
            onConfirm = { previewPhotoUri = null; onUploadPhoto(uri) },
            onDismiss = { previewPhotoUri = null },
        )
    }
}

@Composable
private fun ChannelActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = PureWhite,
        modifier = modifier
            .height(68.dp)
            .shadow(2.dp, RoundedCornerShape(16.dp), spotColor = Color.Black.copy(alpha = 0.06f)),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, label, tint = ChannelActionBlue, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.height(4.dp))
            Text(label, fontSize = 11.sp, color = ChannelActionBlue, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun ChannelSettingRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(badgeColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = PureWhite, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (value.isNotBlank()) {
            Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.width(4.dp))
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * EXACT collage Screen 2 reproduction: Chat Info / Group Info.
 */
@Composable
fun ChatOrGroupInfoScreen(
    conversation: Conversation,
    messages: List<Message>,
    muted: Boolean,
    isAdmin: Boolean,
    uploadState: UploadProgressState,
    onBack: () -> Unit,
    onAudioCall: () -> Unit,
    onVideoCall: () -> Unit,
    onToggleMute: () -> Unit,
    onUpdateGroupName: (String) -> Unit,
    onUpdateDescription: (String) -> Unit,
    onUpdateTheme: (String) -> Unit,
    onUploadGroupPhoto: (Uri) -> Unit,
    onRetryUpload: () -> Unit,
    onDismissUploadError: () -> Unit,
    onOpenMediaGallery: () -> Unit,
    onBlock: () -> Unit,
    onReport: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val isGroup = conversation.parsedType == ConversationType.GROUP
    val canEditGroup = isGroup && isAdmin
    val canEditPhoto = canEditGroup
    var showNameDialog by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf(conversation.title) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var showDescDialog by remember { mutableStateOf(false) }
    var descInput by remember { mutableStateOf(conversation.description) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var reportReason by remember { mutableStateOf("") }
    var previewPhotoUri by remember { mutableStateOf<Uri?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) previewPhotoUri = uri
    }
    val uploadActive = uploadState.scope == UploadScope.GROUP_PHOTO && uploadState.active && uploadState.pendingConversationId == conversation.id
    val uploadError = if (uploadState.scope == UploadScope.GROUP_PHOTO && uploadState.pendingConversationId == conversation.id) uploadState.error else null

    val mediaCount = remember(messages) {
        messages.count { it.parsedType in listOf(MessageType.IMAGE, MessageType.VIDEO, MessageType.FILE, MessageType.LINK) }
    }
    val starredCount = remember(messages) { messages.count { it.starredByUids.isNotEmpty() } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
            .windowInsetsPadding(WindowInsets.statusBars),
        contentPadding = PaddingValues(bottom = 104.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back))
                }
                Text(if (isGroup) "Group Info" else "Chat Info", style = MaterialTheme.typography.titleLarge)
                if (!isGroup || canEditGroup) {
                    IconButton(
                        onClick = {
                            if (canEditGroup) {
                                nameInput = conversation.title
                                nameError = null
                                showNameDialog = true
                            } else {
                                descInput = conversation.description
                                showDescDialog = true
                            }
                        },
                        modifier = Modifier.testTag("edit_group_header_button"),
                    ) {
                        Icon(if (canEditGroup) Icons.Filled.Edit else Icons.Filled.MoreVert, if (canEditGroup) "Edit group name" else stringResource(R.string.cd_more))
                    }
                } else {
                    Spacer(modifier = Modifier.width(48.dp))
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    ProfileAvatar(
                        name = conversation.title,
                        photoUrl = conversation.photoUrl,
                        colorKey = conversation.id,
                        colorHex = conversation.avatarColorHex,
                        size = 108.dp,
                        modifier = if (canEditPhoto) {
                            Modifier.clickable {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        } else Modifier,
                    )
                    if (canEditPhoto) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                                .testTag("change_group_photo_button"),
                            contentAlignment = Alignment.BottomEnd,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(PulseGreen),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.CameraAlt, "Change group photo", tint = PureWhite, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (uploadActive || uploadError != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    GroupPhotoUploadBanner(
                        active = uploadActive,
                        progress = uploadState.progress,
                        error = uploadError,
                        canRetry = uploadState.pendingUri != null,
                        onRetry = onRetryUpload,
                        onDismiss = onDismissUploadError,
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    Text(
                        text = conversation.title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (canEditGroup) {
                        IconButton(
                            onClick = {
                                nameInput = conversation.title
                                nameError = null
                                showNameDialog = true
                            },
                            modifier = Modifier.testTag("edit_group_name_icon_button"),
                        ) {
                            Icon(Icons.Filled.Edit, "Edit group name", tint = PulseGreen, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isGroup) "Group • ${conversation.memberUids.size} members" else "Direct chat",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 4 soft rounded green-icon buttons (Audio, Video, Add, Search)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                InfoGreenTile(Icons.Filled.Call, "Audio", onAudioCall, Modifier.weight(1f))
                InfoGreenTile(Icons.Filled.Videocam, "Video", onVideoCall, Modifier.weight(1f))
                InfoGreenTile(Icons.Filled.PersonAdd, "Add", { showDescDialog = true }, Modifier.weight(1f))
                InfoGreenTile(Icons.Filled.Search, "Search", onOpenMediaGallery, Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (canEditGroup) {
                InfoListRow(
                    icon = Icons.Filled.Edit,
                    title = "Edit Group Name",
                    subtitle = conversation.title,
                    onClick = {
                        nameInput = conversation.title
                        nameError = null
                        showNameDialog = true
                    },
                )
                HorizontalDivider(thickness = 0.6.dp, modifier = Modifier.padding(horizontal = 16.dp))
            }

            InfoListRow(
                icon = Icons.Filled.Edit,
                title = if (isGroup) "Group Description" else "About",
                subtitle = conversation.description.ifBlank { if (!isGroup || canEditGroup) "Tap to add a description" else "No description" },
                onClick = {
                    if (!isGroup || canEditGroup) {
                        descInput = conversation.description
                        showDescDialog = true
                    }
                },
            )
            HorizontalDivider(thickness = 0.6.dp, modifier = Modifier.padding(horizontal = 16.dp))

            // Notifications green Switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Notifications, null, tint = MaterialTheme.colorScheme.onSurface)
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Notifications", style = MaterialTheme.typography.titleSmall)
                    Text(if (muted) "Muted" else "All Messages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = !muted,
                    onCheckedChange = { onToggleMute() },
                    colors = SwitchDefaults.colors(checkedTrackColor = PulseGreen, checkedThumbColor = PureWhite),
                )
            }
            HorizontalDivider(thickness = 0.6.dp, modifier = Modifier.padding(horizontal = 16.dp))

            InfoListRow(Icons.Filled.PermMedia, "Media, Links & Docs", trailing = mediaCount.toString(), onClick = onOpenMediaGallery)
            HorizontalDivider(thickness = 0.6.dp, modifier = Modifier.padding(horizontal = 16.dp))
            InfoListRow(Icons.Filled.Star, "Starred Messages", trailing = starredCount.toString(), onClick = onOpenMediaGallery)
            HorizontalDivider(thickness = 0.6.dp, modifier = Modifier.padding(horizontal = 16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showThemeDialog = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.ColorLens, null, tint = MaterialTheme.colorScheme.onSurface)
                Spacer(modifier = Modifier.width(14.dp))
                Text("Chat Theme", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(parseHexColor(conversation.chatThemeHex, PulseGreen)),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(thickness = 0.6.dp, modifier = Modifier.padding(horizontal = 16.dp))
            InfoListRow(Icons.AutoMirrored.Filled.VolumeMute, if (isGroup) "Mute Group" else "Mute Chat", trailing = if (muted) "On" else "Off", onClick = onToggleMute)
            HorizontalDivider(thickness = 0.6.dp, modifier = Modifier.padding(horizontal = 16.dp))
            InfoListRow(Icons.Filled.Block, if (isGroup) "Block Group" else "Block User", tint = DangerRed, onClick = onBlock)
            HorizontalDivider(thickness = 0.6.dp, modifier = Modifier.padding(horizontal = 16.dp))
            InfoListRow(Icons.Filled.Report, if (isGroup) "Report Group" else "Report User", tint = DangerRed, onClick = { showReportDialog = true })
        }
    }

    if (showNameDialog && canEditGroup) {
        AlertDialog(
            onDismissRequest = { showNameDialog = false; nameError = null },
            title = { Text("Edit Group Name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { if (it.length <= 80) { nameInput = it; nameError = null } },
                        label = { Text("Group name") },
                        singleLine = true,
                        isError = nameError != null,
                        supportingText = {
                            Text(nameError ?: "${nameInput.length}/80")
                        },
                        modifier = Modifier.fillMaxWidth().testTag("edit_group_name_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = nameInput.trim()
                        if (trimmed.isEmpty()) {
                            nameError = "Group name cannot be empty"
                        } else {
                            onUpdateGroupName(trimmed)
                            showNameDialog = false
                            nameError = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                    modifier = Modifier.testTag("save_group_name_button"),
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showNameDialog = false; nameError = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (showDescDialog) {
        AlertDialog(
            onDismissRequest = { showDescDialog = false },
            title = { Text("Update Description") },
            text = { OutlinedTextField(descInput, { descInput = it }, label = { Text("Description") }) },
            confirmButton = {
                Button(
                    onClick = { onUpdateDescription(descInput.trim()); showDescDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDescDialog = false }) { Text("Cancel") } },
        )
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Choose Chat Theme") },
            text = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ChatThemeSwatches.take(6).forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(hex))
                                .border(2.dp, if (conversation.chatThemeHex == hex) Color.Black else Color.Transparent, CircleShape)
                                .clickable { onUpdateTheme(hex); showThemeDialog = false },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeDialog = false }) { Text("Close") } },
        )
    }

    if (showReportDialog) {
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("Report ${conversation.title}") },
            text = { OutlinedTextField(reportReason, { reportReason = it }, label = { Text("Reason") }) },
            confirmButton = {
                Button(
                    onClick = { if (reportReason.isNotBlank()) { onReport(reportReason); showReportDialog = false; reportReason = "" } },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                ) { Text("Submit") }
            },
            dismissButton = { TextButton(onClick = { showReportDialog = false }) { Text("Cancel") } },
        )
    }

    previewPhotoUri?.let { uri ->
        GroupPhotoPreviewDialog(
            title = "Update Group Photo",
            uri = uri,
            onConfirm = { previewPhotoUri = null; onUploadGroupPhoto(uri) },
            onDismiss = { previewPhotoUri = null },
        )
    }
}

@Composable
private fun GroupPhotoUploadBanner(
    active: Boolean,
    progress: Float,
    error: String?,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = PureWhite,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (active) {
                Text("Uploading photo...", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, color = PulseGreen, modifier = Modifier.fillMaxWidth())
            } else if (error != null) {
                Text(error, color = DangerRed, style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                    if (canRetry) {
                        TextButton(onClick = onRetry) { Text("Retry", color = PulseGreen, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupPhotoPreviewDialog(
    title: String,
    uri: Uri,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                AsyncImage(
                    model = uri,
                    contentDescription = "Selected photo preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(160.dp)
                        .clip(CircleShape)
                        .background(GroupedBgLight),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
            ) { Text("Upload") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun InfoGreenTile(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = PillSurfaceLight,
        modifier = modifier.height(68.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, label, tint = PulseGreen, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.height(4.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun InfoListRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailing: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint)
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = tint)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!trailing.isNullOrBlank()) {
            Text(trailing, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.width(4.dp))
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Media Gallery screen (Media | Docs | Links tabs).
 */
@Composable
fun MediaGalleryScreen(
    title: String,
    messages: List<Message>,
    onBack: () -> Unit,
    onOpenPhoto: (List<Message>, Int) -> Unit,
    onOpenFile: (Message) -> Unit,
) {
    BackHandler(onBack = onBack)
    var tab by remember { mutableIntStateOf(0) }
    val photos = remember(messages) { messages.filter { it.parsedType in listOf(MessageType.IMAGE, MessageType.GIF) && it.mediaUrl.isNotBlank() } }
    val docs = remember(messages) { messages.filter { it.parsedType == MessageType.FILE } }
    val links = remember(messages) { messages.filter { it.parsedType == MessageType.LINK } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back)) }
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Media", "Docs", "Links").forEachIndexed { idx, label ->
                Surface(
                    onClick = { tab = idx },
                    shape = RoundedCornerShape(20.dp),
                    color = if (tab == idx) PulseGreen else PillSurfaceLight,
                    modifier = Modifier.height(40.dp),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = if (tab == idx) PureWhite else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        when (tab) {
            0 -> {
                if (photos.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No media shared yet") }
                else LazyVerticalGrid(columns = GridCells.Fixed(3), contentPadding = PaddingValues(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(photos) { msg ->
                        AsyncImage(
                            model = msg.mediaUrl,
                            contentDescription = msg.text,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.aspectRatio(1f).clickable {
                                val idx = photos.indexOfFirst { it.id == msg.id }.coerceAtLeast(0)
                                onOpenPhoto(photos, idx)
                            },
                        )
                    }
                }
            }
            1 -> {
                if (docs.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No documents shared yet") }
                else LazyColumn {
                    items(docs.size) { i ->
                        val doc = docs[i]
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onOpenFile(doc) }.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Description, null, tint = PulseGreen)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(doc.fileName.ifBlank { "Document" }, style = MaterialTheme.typography.titleSmall)
                                Text(formatBytes(doc.fileSizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            else -> {
                if (links.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No links shared yet") }
                else LazyColumn {
                    items(links.size) { i ->
                        Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Link, null, tint = ChannelActionBlue)
                            Spacer(Modifier.width(12.dp))
                            Text(links[i].text, color = ChannelActionBlue)
                        }
                    }
                }
            }
        }
    }
}
