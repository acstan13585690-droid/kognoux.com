package com.example.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.NewsBucket
import com.example.data.model.NewsPost
import com.example.data.model.UiState
import com.example.ui.components.EmptyStateView
import com.example.ui.theme.PillSurfaceLight
import com.example.ui.theme.PulseGreen
import com.example.ui.theme.PulseGreenSoft
import com.example.ui.theme.PureWhite

/**
 * EXACT collage Screen 4 reproduction: News Feed.
 * Zero hardcoded sample articles — backed purely by live Firestore /news_posts.
 */
@Composable
fun NewsFeedScreen(
    newsState: UiState<List<NewsPost>>,
    onPublishPost: (String, String, String, NewsBucket, String, String) -> Unit,
    onPostViewed: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var selectedBucket by remember { mutableStateOf(NewsBucket.FOR_YOU) }
    var showSearch by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showPublishDialog by remember { mutableStateOf(false) }
    var selectedPost by remember { mutableStateOf<NewsPost?>(null) }

    val posts = (newsState as? UiState.Success)?.data.orEmpty()
    val filtered = remember(posts, selectedBucket, query) {
        posts.filter { p ->
            (selectedBucket == NewsBucket.FOR_YOU || p.feedBucket == selectedBucket.name) &&
                (query.isBlank() || p.title.contains(query, true) || p.category.contains(query, true))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("News", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
            Row {
                IconButton(onClick = { showSearch = !showSearch }, modifier = Modifier.testTag("news_search_button")) {
                    Icon(Icons.Filled.Search, stringResource(R.string.cd_search))
                }
                Box {
                    IconButton(onClick = { showMenu = true }, modifier = Modifier.testTag("news_more_button")) {
                        Icon(Icons.Filled.MoreVert, stringResource(R.string.cd_more))
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Publish News Post") },
                            leadingIcon = { Icon(Icons.Filled.Add, null) },
                            onClick = { showMenu = false; showPublishDialog = true },
                        )
                    }
                }
            }
        }

        if (showSearch) {
            RoundedSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search news...",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        // Exact filter chips: For You (solid green) | Trending | Following
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NewsBucket.entries.forEach { bucket ->
                val selected = bucket == selectedBucket
                Surface(
                    onClick = { selectedBucket = bucket },
                    shape = RoundedCornerShape(22.dp),
                    color = if (selected) PulseGreen else PillSurfaceLight,
                    modifier = Modifier.height(40.dp),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = bucket.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) PureWhite else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        when (newsState) {
            is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = PulseGreen)
            }
            is UiState.Error -> EmptyStateView(Icons.Filled.Newspaper, "Could not load news", newsState.message)
            is UiState.Success -> {
                if (filtered.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Filled.Newspaper,
                        title = stringResource(R.string.empty_news_title),
                        subtitle = stringResource(R.string.empty_news_subtitle),
                        actionLabel = "Publish Update",
                        onAction = { showPublishDialog = true },
                    )
                } else {
                    val hero = filtered.first()
                    val rest = filtered.drop(1)
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Hero featured news card matching collage Screen 4
                        item(key = "hero_${hero.id}") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(
                                        Brush.linearGradient(listOf(Color(0xFF0E7C3A), Color(0xFF14A44D)))
                                    )
                                    .clickable {
                                        onPostViewed(hero.id)
                                        selectedPost = hero
                                    },
                            ) {
                                if (hero.imageUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = hero.imageUrl,
                                        contentDescription = hero.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                            )
                                        ),
                                )
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(16.dp),
                                ) {
                                    Text(
                                        text = hero.title,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = PureWhite,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${hero.category} • ${formatMessageTime(hero.createdAt)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = PureWhite.copy(alpha = 0.85f),
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Filled.RemoveRedEye, null, tint = PureWhite.copy(alpha = 0.85f), modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(hero.viewCount.toString(), style = MaterialTheme.typography.bodySmall, color = PureWhite)
                                        }
                                    }
                                }
                            }
                        }

                        // Horizontal thumbnail rows
                        items(rest, key = { it.id }) { post ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onPostViewed(post.id)
                                        selectedPost = post
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(84.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(PulseGreenSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (post.imageUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = post.imageUrl,
                                            contentDescription = post.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(Icons.Filled.Newspaper, null, tint = PulseGreen, modifier = Modifier.size(30.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(post.category, color = PulseGreen, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(post.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(formatMessageTime(post.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Filled.RemoveRedEye, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(post.viewCount.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }

    if (showPublishDialog) {
        var title by remember { mutableStateOf("") }
        var summary by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Technology") }
        var imageUrl by remember { mutableStateOf("") }
        var linkUrl by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPublishDialog = false },
            title = { Text("Publish News Update") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Headline") }, singleLine = true)
                    OutlinedTextField(summary, { summary = it }, label = { Text("Summary") })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Technology", "Sports", "Lifestyle").forEach { cat ->
                            Surface(
                                onClick = { category = cat },
                                shape = RoundedCornerShape(14.dp),
                                color = if (category == cat) PulseGreen else PillSurfaceLight,
                            ) {
                                Text(cat, fontSize = 11.sp, color = if (category == cat) PureWhite else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                        }
                    }
                    OutlinedTextField(imageUrl, { imageUrl = it }, label = { Text("Image URL (optional)") }, singleLine = true)
                    OutlinedTextField(linkUrl, { linkUrl = it }, label = { Text("Article URL (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            onPublishPost(title, summary, category, selectedBucket, imageUrl, linkUrl)
                            showPublishDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                ) { Text("Publish") }
            },
            dismissButton = { TextButton(onClick = { showPublishDialog = false }) { Text("Cancel") } },
        )
    }

    selectedPost?.let { post ->
        AlertDialog(
            onDismissRequest = { selectedPost = null },
            title = { Text(post.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${post.category} • By ${post.authorName}", style = MaterialTheme.typography.labelMedium, color = PulseGreen)
                    Text(post.summary.ifBlank { "No additional details." }, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                if (post.articleUrl.startsWith("http")) {
                    Button(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(post.articleUrl)))
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PulseGreen),
                    ) { Text("Open Article") }
                } else {
                    TextButton(onClick = { selectedPost = null }) { Text("Close") }
                }
            },
            dismissButton = { TextButton(onClick = { selectedPost = null }) { Text("Close") } },
        )
    }
}
