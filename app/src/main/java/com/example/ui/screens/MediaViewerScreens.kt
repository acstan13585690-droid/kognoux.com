package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.DownloadItem
import com.example.data.model.Message
import com.example.ui.components.EmptyStateView
import com.example.ui.theme.BadgeRed
import com.example.ui.theme.PulseGreen
import com.example.ui.theme.PureWhite

/**
 * EXACT collage Screen 7 reproduction: Dark Photo Viewer with bottom Share / Download / Delete bar.
 */
@Composable
fun PhotoViewerScreen(
    photos: List<Message>,
    initialIndex: Int,
    onBack: () -> Unit,
    onDownload: (Message) -> Unit,
    onDelete: (Message) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var index by remember { mutableIntStateOf(initialIndex.coerceIn(0, (photos.size - 1).coerceAtLeast(0))) }
    val current = photos.getOrNull(index)

    var scale by remember { mutableFloatStateOf(1f) }
    val transformState = rememberTransformableState { _, zoomChange, _, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 4f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A))
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        if (current != null && current.mediaUrl.isNotBlank()) {
            AsyncImage(
                model = current.mediaUrl,
                contentDescription = current.text.ifBlank { "Photo" },
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale)
                    .transformable(state = transformState),
            )
        } else {
            Text("Photo unavailable", color = PureWhite, modifier = Modifier.align(Alignment.Center))
        }

        // Top bar: Back | "1 of 1" | More
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.5f))
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back), tint = PureWhite)
            }
            Text(
                text = if (photos.isEmpty()) "0 of 0" else "${index + 1} of ${photos.size}",
                color = PureWhite,
                style = MaterialTheme.typography.titleMedium,
            )
            IconButton(onClick = { if (photos.size > 1) index = (index + 1) % photos.size }) {
                Icon(Icons.Filled.MoreVert, stringResource(R.string.cd_more), tint = PureWhite)
            }
        }

        // Bottom dark toolbar: Share | Download | Delete
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color(0xCC1C1C1E))
                .padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                current?.let {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, it.mediaUrl)
                    }
                    context.startActivity(Intent.createChooser(share, "Share photo"))
                }
            }) {
                Icon(Icons.Filled.Share, "Share", tint = PureWhite)
            }

            IconButton(onClick = { current?.let(onDownload) }) {
                Icon(Icons.Filled.Download, "Download", tint = PureWhite)
            }

            IconButton(onClick = { current?.let(onDelete) }) {
                Icon(Icons.Filled.Delete, "Delete", tint = BadgeRed)
            }
        }
    }
}

@Composable
fun VideoPlayerScreen(
    message: Message,
    onBack: () -> Unit,
    onDownload: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var playbackError by remember(message.mediaUrl) { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        if (message.mediaUrl.isNotBlank() && playbackError == null) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                        setVideoURI(Uri.parse(message.mediaUrl))
                        setOnPreparedListener { start() }
                        setOnErrorListener { _, what, extra ->
                            playbackError = "Unable to play video (code $what/$extra)"
                            true
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center),
            )
        } else {
            Text(
                text = playbackError ?: "Video URL unavailable",
                color = PureWhite,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back), tint = PureWhite)
            }
            Text(message.fileName.ifBlank { "Video" }, color = PureWhite, style = MaterialTheme.typography.titleMedium)
            Row {
                IconButton(onClick = onDownload) {
                    Icon(Icons.Filled.Download, "Download", tint = PureWhite)
                }
                IconButton(onClick = {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, message.mediaUrl)
                    }
                    context.startActivity(Intent.createChooser(share, "Share video"))
                }) {
                    Icon(Icons.Filled.Share, "Share", tint = PureWhite)
                }
            }
        }
    }
}

@Composable
fun FileDownloadsScreen(
    downloads: List<DownloadItem>,
    activeFile: Message?,
    onBack: () -> Unit,
    onRecordDownload: (Message) -> Unit,
    onDeleteDownload: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back)) }
            Text("Files & Downloads", style = MaterialTheme.typography.titleLarge)
        }

        if (activeFile != null) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Description, null, tint = PulseGreen, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(activeFile.fileName.ifBlank { "Attachment" }, style = MaterialTheme.typography.titleMedium)
                            Text("${activeFile.mimeType} • ${formatBytes(activeFile.fileSizeBytes)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconButton(onClick = {
                            if (activeFile.mediaUrl.isBlank()) {
                                android.widget.Toast.makeText(context, "File link unavailable", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeFile.mediaUrl)))
                                }.onFailure {
                                    android.widget.Toast.makeText(context, "No app found to open this file", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open", tint = PulseGreen) }
                        IconButton(onClick = { onRecordDownload(activeFile) }) {
                            Icon(Icons.Filled.Download, "Save", tint = PulseGreen)
                        }
                        IconButton(onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, activeFile.mediaUrl)
                            }
                            context.startActivity(Intent.createChooser(share, "Share file"))
                        }) { Icon(Icons.Filled.Share, "Share", tint = PulseGreen) }
                    }
                }
            }
        }

        if (downloads.isEmpty()) {
            EmptyStateView(Icons.Filled.Download, "No saved downloads", "Files you download from chats and channels will appear here.")
        } else {
            LazyColumn {
                items(downloads, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (item.fileUrl.isBlank()) {
                                    android.widget.Toast.makeText(context, "File link unavailable", android.widget.Toast.LENGTH_SHORT).show()
                                } else {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.fileUrl)))
                                    }.onFailure {
                                        android.widget.Toast.makeText(context, "No app found to open this file", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Description, null, tint = PulseGreen)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.fileName, style = MaterialTheme.typography.titleSmall)
                            Text(formatBytes(item.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onDeleteDownload(item.id) }) {
                            Icon(Icons.Filled.Delete, "Delete", tint = BadgeRed)
                        }
                    }
                    HorizontalDivider(thickness = 0.6.dp)
                }
            }
        }
    }
}
