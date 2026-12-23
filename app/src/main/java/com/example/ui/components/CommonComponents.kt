package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.AvatarPalette
import com.example.ui.theme.ChatWallpaperBg
import com.example.ui.theme.DarkBg
import com.example.ui.theme.PremiumDarkBg
import com.example.ui.theme.PremiumGold
import com.example.ui.theme.PulseGreen
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.VerifiedBlue
import kotlin.math.abs

fun parseHexColor(hex: String, fallback: Color = PulseGreen): Color {
    return try {
        val cleaned = hex.removePrefix("#")
        if (cleaned.length == 6) {
            Color(android.graphics.Color.parseColor("#$cleaned"))
        } else fallback
    } catch (_: Exception) {
        fallback
    }
}

fun avatarInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase()
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
    }
}

fun avatarColorForKey(key: String, overrideHex: String = ""): Color {
    if (overrideHex.isNotBlank()) return parseHexColor(overrideHex, PulseGreen)
    val index = abs(key.hashCode()) % AvatarPalette.size
    return AvatarPalette[index]
}

@Composable
fun ProfileAvatar(
    name: String,
    photoUrl: String,
    colorKey: String = name,
    colorHex: String = "",
    size: Dp = 52.dp,
    online: Boolean = false,
    showOnlineDot: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val bgColor = avatarColorForKey(colorKey, colorHex)
    Box(modifier = modifier.size(size)) {
        if (photoUrl.isNotBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = stringResource(R.string.cd_avatar),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(bgColor),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(bgColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = avatarInitials(name),
                    color = PureWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.36f).sp,
                )
            }
        }

        if (showOnlineDot && online) {
            Box(
                modifier = Modifier
                    .size(size * 0.27f)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(PureWhite)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(PulseGreen),
            )
        }
    }
}

@Composable
fun VerifiedBadge(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(VerifiedBlue),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Check,
            contentDescription = stringResource(R.string.cd_verified),
            tint = PureWhite,
            modifier = Modifier.size(size * 0.65f),
        )
    }
}

/**
 * Rounded floating white pill button matching "Edit" in Screenshots 1 & 2.
 */
@Composable
fun SoftPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "",
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        modifier = modifier
            .height(48.dp)
            .shadow(4.dp, RoundedCornerShape(24.dp), spotColor = Color.Black.copy(alpha = 0.08f))
            .border(1.dp, SubtleBorder.copy(alpha = 0.7f), RoundedCornerShape(24.dp))
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                color = contentColor,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * Circular floating icon button matching top header back/status/compose buttons in Screenshots 1, 2 & 3.
 */
@Composable
fun SoftCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    hasBorder: Boolean = true,
    testTag: String = "",
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        modifier = modifier
            .size(48.dp)
            .shadow(4.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.1f))
            .then(
                if (hasBorder) Modifier.border(1.dp, SubtleBorder.copy(alpha = 0.7f), CircleShape)
                else Modifier
            )
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
fun FloatingBackButton(
    onClick: () -> Unit,
    badgeCount: Int? = null,
    modifier: Modifier = Modifier,
) {
    if (badgeCount != null && badgeCount > 0) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = modifier
                .height(48.dp)
                .shadow(4.dp, RoundedCornerShape(24.dp), spotColor = Color.Black.copy(alpha = 0.08f))
                .border(1.dp, SubtleBorder.copy(alpha = 0.7f), RoundedCornerShape(24.dp))
                .testTag("back_button"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = formatBadgeCount(badgeCount),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    } else {
        SoftCircleIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.cd_back),
            onClick = onClick,
            modifier = modifier,
            testTag = "back_button",
        )
    }
}

/**
 * Stylized PREMIUM VIP pill badge matching Screenshot 1 filter bar.
 */
@Composable
fun PremiumFilterChip(
    selected: Boolean,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp)
            .testTag("filter_premium"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) PulseGreen else PremiumDarkBg)
                .border(1.5.dp, PulseGreen, RoundedCornerShape(6.dp))
                .padding(horizontal = 7.dp, vertical = 3.dp),
        ) {
            Text(
                text = "PREMIUM",
                color = PureWhite,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp,
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Filled.WorkspacePremium,
            contentDescription = null,
            tint = PremiumGold,
            modifier = Modifier.size(16.dp),
        )
        if (count > 0) {
            Spacer(modifier = Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(PulseGreen),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = count.toString(),
                    color = PureWhite,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
fun UnreadGreenBadge(
    count: Int,
    modifier: Modifier = Modifier,
) {
    if (count <= 0) return
    Box(
        modifier = modifier
            .height(22.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(PulseGreen)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = formatBadgeCount(count),
            color = PureWhite,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * Subtle doodle chat wallpaper reproducing Screenshot 3 aesthetic.
 */
@Composable
fun DoodleChatWallpaper(
    isDark: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val bg = if (isDark) DarkBg else ChatWallpaperBg
    val lineColor = if (isDark) Color.White.copy(alpha = 0.04f) else Color(0xFF9EB5A7).copy(alpha = 0.22f)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 120f
            var y = 40f
            var row = 0
            while (y < size.height + step) {
                var x = if (row % 2 == 0) 30f else 85f
                while (x < size.width + step) {
                    val idx = ((row * 3) + (x / step).toInt()) % 4
                    when (idx) {
                        0 -> drawCircle(lineColor, radius = 14f, center = Offset(x, y), style = Stroke(2.2f))
                        1 -> drawRect(
                            lineColor,
                            topLeft = Offset(x - 10f, y - 10f),
                            size = androidx.compose.ui.geometry.Size(20f, 16f),
                            style = Stroke(2.2f),
                        )
                        2 -> drawLine(lineColor, Offset(x - 12f, y + 8f), Offset(x + 12f, y - 8f), strokeWidth = 2.2f)
                        else -> {
                            drawCircle(lineColor, radius = 6f, center = Offset(x - 8f, y), style = Stroke(2f))
                            drawCircle(lineColor, radius = 6f, center = Offset(x + 8f, y), style = Stroke(2f))
                        }
                    }
                    x += step
                }
                y += step * 0.85f
                row++
            }
        }
        content()
    }
}

@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                modifier = Modifier.height(48.dp),
            ) {
                Text(
                    text = actionLabel,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
