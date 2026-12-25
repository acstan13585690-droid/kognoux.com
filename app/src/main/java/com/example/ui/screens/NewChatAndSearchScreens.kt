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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.Conversation
import com.example.data.model.ConversationType
import com.example.data.model.PublicProfile
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ProfileAvatar
import com.example.ui.components.VerifiedBadge
import com.example.ui.viewmodel.UploadProgressState
import com.example.ui.viewmodel.UploadScope
import com.example.ui.theme.DangerRed
import com.example.ui.theme.GroupedBgLight
import com.example.ui.theme.PillSurfaceLight
import com.example.ui.theme.PulseGreen
import com.example.ui.theme.PulseGreenSoft
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SubtleBorder

/**
 * Exact collage Screen 6: New Chat
 */
@Composable
fun NewChatScreen(
    currentUserId: String,
    contacts: List<PublicProfile>,
    uploadState: UploadProgressState = UploadProgressState(),
    onDismissUploadError: () -> Unit = {},
    onBack: () -> Unit,
    onStartDirectChat: (PublicProfile) -> Unit,
    onCreateGroupOrChannel: (ConversationType, String, String, List<String>, Uri?, () -> Unit, (String) -> Unit) -> Unit,
    onOpenProfile: (PublicProfile) -> Unit,
) {
    BackHandler(onBack = onBack)

    var query by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<String>() }
    var createDialogType by remember { mutableStateOf<ConversationType?>(null) }
    var titleInput by remember { mutableStateOf("") }
    var descInput by remember { mutableStateOf("") }
    var selectedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var isCreating by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }

    val groupPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            selectedPhotoUri = uri
            createError = null
        }
    }

    val otherContacts = remember(contacts, currentUserId, query) {
        contacts.filter {
            it.userId != currentUserId &&
                (query.isBlank() || it.displayName.contains(query, ignoreCase = true))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back))
            }
            Text(
                text = "New Chat",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            if (selectedIds.isNotEmpty()) {
                TextButton(onClick = { createDialogType = ConversationType.GROUP }) {
                    Text("Create (${selectedIds.size})", color = PulseGreen, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Rounded gray search bar
        RoundedSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = "Search contacts...",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        Spacer(modifier = Modifier.height(6.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 104.dp),
        ) {
            item {
                NewChatActionRow(Icons.Filled.Group, "New Group") {
                    createDialogType = ConversationType.GROUP
                }
                NewChatActionRow(Icons.Filled.Campaign, "New Channel") {
                    createDialogType = ConversationType.CHANNEL
                }
                NewChatActionRow(Icons.AutoMirrored.Filled.Send, "New Broadcast") {
                    createDialogType = ConversationType.CHANNEL
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Contacts",
                    style = MaterialTheme.typography.titleSmall,
                    color = PulseGreen,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }

            if (otherContacts.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Filled.PersonSearch,
                        title = stringResource(R.string.empty_contacts_title),
                        subtitle = stringResource(R.string.empty_contacts_subtitle),
                    )
                }
            } else {
                items(otherContacts, key = { it.userId }) { contact ->
                    val isSelected = contact.userId in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onStartDirectChat(contact) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProfileAvatar(
                            name = contact.displayName,
                            photoUrl = contact.photoUrl,
                            colorKey = contact.userId,
                            colorHex = contact.avatarColorHex,
                            size = 48.dp,
                            online = contact.online,
                            showOnlineDot = true,
                            modifier = Modifier.clickable { onOpenProfile(contact) },
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(contact.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = if (contact.online) "online" else "last seen recently",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (contact.online) PulseGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clickable {
                                    if (isSelected) selectedIds.remove(contact.userId)
                                    else selectedIds.add(contact.userId)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) PulseGreen else Color.Transparent)
                                    .border(1.8.dp, if (isSelected) PulseGreen else SubtleBorder, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Icon(Icons.Filled.Check, null, tint = PureWhite, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 76.dp, end = 16.dp), thickness = 0.6.dp)
                }
            }
        }
    }

    createDialogType?.let { type ->
        val isChan = type == ConversationType.CHANNEL
        val uploadingPhoto = uploadState.scope == UploadScope.GROUP_PHOTO && uploadState.active && uploadState.pendingConversationId == null
        val displayError = createError ?: if (uploadState.scope == UploadScope.GROUP_PHOTO && uploadState.pendingConversationId == null) uploadState.error else null
        AlertDialog(
            onDismissRequest = {
                if (!isCreating && !uploadingPhoto) {
                    onDismissUploadError()
                    createDialogType = null
                    titleInput = ""
                    descInput = ""
                    selectedPhotoUri = null
                    createError = null
                }
            },
            title = { Text(if (isChan) "Create Channel" else "Create Group") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(PulseGreenSoft)
                            .clickable(enabled = !isCreating && !uploadingPhoto) {
                                groupPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selectedPhotoUri != null) {
                            AsyncImage(
                                model = selectedPhotoUri,
                                contentDescription = "Selected group photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        } else {
                            Icon(Icons.Filled.CameraAlt, "Add photo", tint = PulseGreen, modifier = Modifier.size(28.dp))
                        }
                    }
                    TextButton(
                        enabled = !isCreating && !uploadingPhoto,
                        onClick = {
                            groupPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                    ) {
                        Text(if (selectedPhotoUri != null) "Change Photo" else "Add Photo (optional)", color = PulseGreen, fontSize = 12.sp)
                    }
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { if (it.length <= 80) { titleInput = it; createError = null } },
                        label = { Text(if (isChan) "Channel name" else "Group name") },
                        singleLine = true,
                        enabled = !isCreating && !uploadingPhoto,
                        modifier = Modifier.fillMaxWidth().testTag("create_group_name_input"),
                    )
                    OutlinedTextField(
                        value = descInput,
                        onValueChange = { descInput = it },
                        label = { Text("Description (optional)") },
                        enabled = !isCreating && !uploadingPhoto,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!isChan) {
                        Text(
                            text = if (selectedIds.isEmpty()) "Tip: check contacts before tapping Create to add members."
                            else "Members selected: ${selectedIds.size} (plus you as admin)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (uploadingPhoto || isCreating) {
                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (uploadingPhoto) "Uploading photo..." else "Creating...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LinearProgressIndicator(
                                progress = { if (uploadingPhoto) uploadState.progress.coerceIn(0f, 1f) else 0.7f },
                                color = PulseGreen,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (!displayError.isNullOrBlank()) {
                        Text(
                            text = displayError,
                            color = DangerRed,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isCreating && !uploadingPhoto && titleInput.isNotBlank(),
                    onClick = {
                        createError = null
                        onDismissUploadError()
                        isCreating = true
                        onCreateGroupOrChannel(
                            type,
                            titleInput,
                            descInput,
                            selectedIds.toList(),
                            selectedPhotoUri,
                            {
                                isCreating = false
                                createDialogType = null
                                titleInput = ""
                                descInput = ""
                                selectedPhotoUri = null
                                createError = null
                                selectedIds.clear()
                            },
                            { err ->
                                isCreating = false
                                createError = err
                            },
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                    modifier = Modifier.testTag("create_group_confirm_button"),
                ) {
                    Text(if (displayError != null) "Retry" else "Create")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isCreating && !uploadingPhoto,
                    onClick = {
                        onDismissUploadError()
                        createDialogType = null
                        selectedPhotoUri = null
                        createError = null
                    },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun NewChatActionRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(PulseGreen),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = PureWhite, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Exact collage Screen 8: New Message
 */
@Composable
fun NewMessageScreen(
    currentUserId: String,
    contacts: List<PublicProfile>,
    onBack: () -> Unit,
    onSendToContact: (PublicProfile, String) -> Unit,
    onOpenNewChat: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<PublicProfile?>(null) }
    var draft by remember { mutableStateOf("") }

    val filtered = remember(contacts, currentUserId, query) {
        contacts.filter {
            it.userId != currentUserId &&
                (query.isBlank() || it.displayName.contains(query, ignoreCase = true))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back))
            }
            Text("New Message", style = MaterialTheme.typography.titleLarge)
        }

        // To: Search contacts... (+) green circle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("To:", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier.weight(1f),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(PulseGreen),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text("Search contacts...", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    inner()
                },
            )
            Surface(
                onClick = onOpenNewChat,
                shape = CircleShape,
                color = PulseGreen,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, "Add recipients", tint = PureWhite, modifier = Modifier.size(22.dp))
                }
            }
        }
        HorizontalDivider(thickness = 0.7.dp, color = MaterialTheme.colorScheme.outlineVariant)

        if (selected != null) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Surface(shape = RoundedCornerShape(18.dp), color = PulseGreenSoft) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(selected!!.displayName, color = PulseGreen, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                Icons.Filled.Close,
                                "Remove",
                                tint = PulseGreen,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { selected = null },
                            )
                        }
                    }
                }
            }
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            if (filtered.isEmpty()) {
                item {
                    EmptyStateView(
                        icon = Icons.Filled.PersonSearch,
                        title = stringResource(R.string.empty_contacts_title),
                        subtitle = stringResource(R.string.empty_contacts_subtitle),
                    )
                }
            } else {
                items(filtered, key = { it.userId }) { person ->
                    val active = selected?.userId == person.userId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (active) PulseGreenSoft.copy(alpha = 0.5f) else Color.Transparent)
                            .clickable { selected = person }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProfileAvatar(person.displayName, person.photoUrl, person.userId, person.avatarColorHex, size = 44.dp, online = person.online, showOnlineDot = true)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(person.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(if (person.online) "online" else person.bio.ifBlank { "Available" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }

        // Composer matching collage Screen 8
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(PulseGreen),
                    decorationBox = { inner ->
                        if (draft.isEmpty()) Text("Type a message...", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        inner()
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(onClick = { selected?.let { onSendToContact(it, draft) } }) {
                            Icon(Icons.Filled.Image, "Gallery", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { selected?.let { onSendToContact(it, draft) } }) {
                            Icon(Icons.Filled.CameraAlt, "Camera", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { selected?.let { onSendToContact(it, draft) } }) {
                            Icon(Icons.Filled.Description, "Document", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { draft += "😊" }) {
                            Icon(Icons.Filled.Mood, "Emoji", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { selected?.let { onSendToContact(it, draft) } }) {
                            Icon(Icons.Filled.Mic, "Voice", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Surface(
                        onClick = {
                            val target = selected ?: filtered.firstOrNull()
                            if (target != null && draft.isNotBlank()) {
                                onSendToContact(target, draft.trim())
                            }
                        },
                        shape = CircleShape,
                        color = PulseGreen,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.cd_send_message), tint = PureWhite, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ContactSearchScreen(
    currentUserId: String,
    contacts: List<PublicProfile>,
    conversations: List<Conversation>,
    onBack: () -> Unit,
    onOpenContact: (PublicProfile) -> Unit,
    onOpenConversation: (Conversation) -> Unit,
) {
    BackHandler(onBack = onBack)

    var query by remember { mutableStateOf("") }
    val matchingContacts = remember(contacts, query, currentUserId) {
        contacts.filter { it.userId != currentUserId && (query.isBlank() || it.displayName.contains(query, true)) }
    }
    val matchingConvs = remember(conversations, query) {
        conversations.filter { query.isBlank() || it.title.contains(query, true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back))
            }
            RoundedSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search people, groups, channels...",
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
            )
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 100.dp)) {
            if (matchingConvs.isNotEmpty()) {
                item {
                    Text("Chats & Channels", style = MaterialTheme.typography.titleSmall, color = PulseGreen, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                items(matchingConvs, key = { "c_${it.id}" }) { c ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenConversation(c) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProfileAvatar(c.title, c.photoUrl, c.id, c.avatarColorHex, size = 46.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.title, style = MaterialTheme.typography.titleMedium)
                            Text(c.type.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item {
                Text("People", style = MaterialTheme.typography.titleSmall, color = PulseGreen, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            if (matchingContacts.isEmpty()) {
                item {
                    EmptyStateView(Icons.Filled.PersonSearch, "No contacts found", "Try another name or invite friends to sign in.")
                }
            } else {
                items(matchingContacts, key = { "u_${it.userId}" }) { p ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenContact(p) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProfileAvatar(p.displayName, p.photoUrl, p.userId, p.avatarColorHex, size = 46.dp, online = p.online, showOnlineDot = true)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(p.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(p.bio.ifBlank { if (p.online) "online" else "offline" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UserProfileScreen(
    profile: PublicProfile,
    onBack: () -> Unit,
    onMessage: () -> Unit,
    onAudioCall: () -> Unit,
    onVideoCall: () -> Unit,
    onBlock: () -> Unit,
    onReport: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    var showReport by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GroupedBgLight)
            .windowInsetsPadding(WindowInsets.statusBars),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back))
            }
            Text("Profile", style = MaterialTheme.typography.titleLarge)
        }
        Spacer(modifier = Modifier.height(12.dp))
        ProfileAvatar(profile.displayName, profile.photoUrl, profile.userId, profile.avatarColorHex, size = 104.dp, online = profile.online, showOnlineDot = true)
        Spacer(modifier = Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(profile.displayName, style = MaterialTheme.typography.headlineMedium)
            if (profile.verified) {
                Spacer(modifier = Modifier.width(6.dp))
                VerifiedBadge(size = 20.dp)
            }
        }
        Text(
            text = if (profile.online) "online" else "last seen recently",
            color = if (profile.online) PulseGreen else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ProfileQuickAction(Icons.Filled.ChatBubble, "Message", onMessage, Modifier.weight(1f))
            ProfileQuickAction(Icons.Filled.Call, "Audio", onAudioCall, Modifier.weight(1f))
            ProfileQuickAction(Icons.Filled.Videocam, "Video", onVideoCall, Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(18.dp))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = PureWhite,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Bio", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(4.dp))
                Text(profile.bio.ifBlank { "Hey there! I'm using PulseChat." }, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = PureWhite,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Column {
                Text(
                    "Block ${profile.displayName}",
                    color = DangerRed,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onBlock)
                        .padding(16.dp),
                )
                HorizontalDivider(thickness = 0.7.dp)
                Text(
                    "Report User",
                    color = DangerRed,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showReport = true }
                        .padding(16.dp),
                )
            }
        }
    }

    if (showReport) {
        AlertDialog(
            onDismissRequest = { showReport = false },
            title = { Text("Report ${profile.displayName}") },
            text = {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = { if (reason.isNotBlank()) { onReport(reason); showReport = false; reason = "" } },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                ) { Text("Report") }
            },
            dismissButton = {
                TextButton(onClick = { showReport = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ProfileQuickAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = PureWhite,
        modifier = modifier.height(74.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, label, tint = PulseGreen, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = PulseGreen)
        }
    }
}

@Composable
fun RoundedSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = PillSurfaceLight,
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                modifier = Modifier.weight(1f),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(PulseGreen),
                decorationBox = { inner ->
                    if (value.isEmpty()) Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    inner()
                },
            )
            if (value.isNotEmpty()) {
                Icon(
                    Icons.Filled.Close,
                    "Clear",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onValueChange("") },
                )
            }
        }
    }
}
