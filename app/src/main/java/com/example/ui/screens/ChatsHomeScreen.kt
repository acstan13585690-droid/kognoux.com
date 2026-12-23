package com.example.ui.screens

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
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.ChatPref
import com.example.data.model.Conversation
import com.example.data.model.ConversationType
import com.example.data.model.UiState
import com.example.ui.components.EmptyStateView
import com.example.ui.components.PremiumFilterChip
import com.example.ui.components.ProfileAvatar
import com.example.ui.components.SoftCircleIconButton
import com.example.ui.components.SoftPillButton
import com.example.ui.components.UnreadGreenBadge
import com.example.ui.components.VerifiedBadge
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DividerLight
import com.example.ui.theme.PillSurfaceLight
import com.example.ui.theme.PulseGreen
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SubtleBorder
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

private enum class ChatsFilter { ALL, PREMIUM, UNREAD }

@Composable
fun ChatsHomeScreen(
    currentUserId: String,
    conversationsState: UiState<List<Conversation>>,
    chatPrefs: Map<String, ChatPref>,
    onOpenConversation: (Conversation) -> Unit,
    onOpenNewChat: () -> Unit,
    onOpenNewMessage: () -> Unit,
    onOpenSearch: () -> Unit,
    onDeleteConversation: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedFilter by remember { mutableStateOf(ChatsFilter.ALL) }
    var editMode by remember { mutableStateOf(false) }

    val conversations = (conversationsState as? UiState.Success)?.data.orEmpty()
    val premiumCount = remember(conversations) { conversations.count { it.premium || it.parsedType == ConversationType.CHANNEL } }
    val totalUnread = remember(conversations, chatPrefs) {
        conversations.sumOf { (chatPrefs[it.id]?.unreadCount ?: 0L).toInt() }
    }

    val filtered = remember(conversations, chatPrefs, selectedFilter) {
        when (selectedFilter) {
            ChatsFilter.ALL -> conversations
            ChatsFilter.PREMIUM -> conversations.filter { it.premium || it.parsedType == ConversationType.CHANNEL }
            ChatsFilter.UNREAD -> conversations.filter { (chatPrefs[it.id]?.unreadCount ?: 0L) > 0L }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        // Exact Screenshot 1 top header: Edit pill | Chats ✓ | (+) circle | Green compose circle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SoftPillButton(
                text = if (editMode) stringResource(R.string.action_done) else stringResource(R.string.action_edit),
                onClick = { editMode = !editMode },
                testTag = "chats_edit_button",
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(onClick = onOpenSearch),
            ) {
                Text(
                    text = stringResource(R.string.tab_chats),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.width(6.dp))
                VerifiedBadge(size = 18.dp)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SoftCircleIconButton(
                    icon = Icons.Filled.Search,
                    contentDescription = stringResource(R.string.cd_search),
                    onClick = onOpenSearch,
                    testTag = "chats_search_button",
                )
                SoftCircleIconButton(
                    icon = Icons.Outlined.DriveFileRenameOutline,
                    contentDescription = stringResource(R.string.cd_new_chat),
                    onClick = onOpenNewChat,
                    containerColor = PulseGreen,
                    iconTint = PureWhite,
                    hasBorder = false,
                    testTag = "chats_compose_button",
                )
            }
        }

        // Exact Screenshot 1 filter capsule: All | PREMIUM 👑 N | Unread N
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .shadow(2.dp, RoundedCornerShape(30.dp), spotColor = Color.Black.copy(alpha = 0.05f))
                .border(0.8.dp, SubtleBorder.copy(alpha = 0.6f), RoundedCornerShape(30.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // All
                Box(
                    modifier = Modifier
                        .weight(0.7f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (selectedFilter == ChatsFilter.ALL) MaterialTheme.colorScheme.surface else Color.Transparent)
                        .clickable { selectedFilter = ChatsFilter.ALL }
                        .testTag("filter_all"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "All",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selectedFilter == ChatsFilter.ALL) FontWeight.Bold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }

                // PREMIUM badge
                PremiumFilterChip(
                    selected = selectedFilter == ChatsFilter.PREMIUM,
                    count = premiumCount,
                    onClick = { selectedFilter = ChatsFilter.PREMIUM },
                    modifier = Modifier.weight(1.3f),
                )

                // Unread pill
                Row(
                    modifier = Modifier
                        .weight(1.1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (selectedFilter == ChatsFilter.UNREAD) MaterialTheme.colorScheme.surface else Color.Transparent)
                        .clickable { selectedFilter = ChatsFilter.UNREAD }
                        .padding(horizontal = 8.dp)
                        .testTag("filter_unread"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Unread",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selectedFilter == ChatsFilter.UNREAD) FontWeight.Bold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    if (totalUnread > 0) {
                        Spacer(modifier = Modifier.width(5.dp))
                        UnreadGreenBadge(count = totalUnread)
                    }
                }
            }
        }

        when (conversationsState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = PulseGreen)
                }
            }
            is UiState.Error -> {
                EmptyStateView(
                    icon = Icons.Filled.ChatBubbleOutline,
                    title = "Could not load chats",
                    subtitle = conversationsState.message,
                )
            }
            is UiState.Success -> {
                if (filtered.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Filled.ChatBubbleOutline,
                        title = stringResource(R.string.empty_chats_title),
                        subtitle = stringResource(R.string.empty_chats_subtitle),
                        actionLabel = "Start a Chat",
                        onAction = onOpenNewMessage,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
                    ) {
                        items(filtered, key = { it.id }) { conversation ->
                            val pref = chatPrefs[conversation.id]
                            val unread = (pref?.unreadCount ?: 0L).toInt()
                            val muted = pref?.muted == true
                            val isTyping = conversation.typingUids.any { it != currentUserId }

                            ConversationRow(
                                conversation = conversation,
                                unreadCount = unread,
                                muted = muted,
                                typing = isTyping,
                                editMode = editMode,
                                canDelete = conversation.ownerId == currentUserId,
                                onClick = { onOpenConversation(conversation) },
                                onDelete = { onDeleteConversation(conversation.id) },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 82.dp, end = 16.dp),
                                thickness = 0.7.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: Conversation,
    unreadCount: Int,
    muted: Boolean,
    typing: Boolean,
    editMode: Boolean,
    canDelete: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp)
            .testTag("chat_row_${conversation.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (editMode && canDelete) {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = DangerRed,
                )
            }
        }

        ProfileAvatar(
            name = conversation.title,
            photoUrl = conversation.photoUrl,
            colorKey = conversation.id,
            colorHex = conversation.avatarColorHex,
            size = 54.dp,
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    if (conversation.parsedType == ConversationType.GROUP) {
                        Icon(
                            imageVector = Icons.Filled.Group,
                            contentDescription = null,
                            tint = PulseGreen,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    } else if (conversation.parsedType == ConversationType.CHANNEL) {
                        Icon(
                            imageVector = Icons.Filled.Campaign,
                            contentDescription = null,
                            tint = PulseGreen,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = conversation.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (conversation.verified) {
                        Spacer(modifier = Modifier.width(4.dp))
                        VerifiedBadge(size = 15.dp)
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatConversationTime(conversation.lastMessageAt ?: conversation.updatedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }

            Spacer(modifier = Modifier.height(3.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (typing) {
                        "typing..."
                    } else {
                        conversation.lastMessageText.ifBlank {
                            when (conversation.parsedType) {
                                ConversationType.CHANNEL -> "${conversation.subscriberCount} subscribers"
                                ConversationType.GROUP -> "${conversation.memberUids.size} members"
                                ConversationType.DIRECT -> "Tap to start messaging"
                            }
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (typing) PulseGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (muted) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsOff,
                            contentDescription = "Muted",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    UnreadGreenBadge(count = unreadCount)
                }
            }
        }
    }
}

fun formatConversationTime(timestamp: Timestamp?): String {
    if (timestamp == null) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(timestamp.toDate())
}

fun formatMessageTime(timestamp: Timestamp?): String {
    if (timestamp == null) return ""
    return SimpleDateFormat("h:mm a", Locale.getDefault()).format(timestamp.toDate())
}
