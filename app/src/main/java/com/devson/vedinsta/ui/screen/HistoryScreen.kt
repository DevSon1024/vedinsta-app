package com.devson.vedinsta.ui.screen

import android.R
import java.io.File
import androidx.compose.material.icons.filled.Warning
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.devson.vedinsta.ui.safeCombinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.CachePolicy
import coil.size.Precision
import com.devson.vedinsta.database.DownloadedPost
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.devson.vedinsta.ui.showPostOptions
import com.devson.vedinsta.ui.theme.appSurfaces
import com.devson.vedinsta.viewmodel.MainViewModel

@Composable
fun HistoryScreen(
    mainViewModel: MainViewModel,
    gridColumnCount: Int,
    onGridColumnsChanged: (Int) -> Unit,
    isListView: Boolean,
    onListViewChanged: (Boolean) -> Unit,
    isFavorite: (String) -> Boolean,
    onToggleFavorite: (String) -> Unit,
    onPostClick: (DownloadedPost) -> Unit,
    posts: List<DownloadedPost>? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val observedPosts by mainViewModel.allDownloadedPosts.observeAsState(emptyList())
    val basePosts = posts ?: observedPosts
    var selectedPlatformFilter by remember { mutableStateOf("ALL") }
    var selectedMediaFilter by remember { mutableStateOf("ALL") }
    val displayPosts = remember(basePosts, selectedPlatformFilter, selectedMediaFilter) {
        basePosts.filter { post ->
            val platformMatch = when (selectedPlatformFilter) {
                "INSTAGRAM" -> post.platform.equals("INSTAGRAM", ignoreCase = true)
                "FACEBOOK" -> post.platform.equals("FACEBOOK", ignoreCase = true)
                else -> true
            }
            val mediaMatch = when (selectedMediaFilter) {
                "VIDEO" -> post.hasVideo
                "IMAGE" -> !post.hasVideo
                else -> true
            }
            platformMatch && mediaMatch
        }
    }

    var visibleLimit by remember { mutableStateOf(20) }
    val paginatedPosts = remember(displayPosts, visibleLimit) {
        displayPosts.take(visibleLimit)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.appSurfaces.pageBackground)
    ) {
        if (basePosts.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(
                        start = 12.dp,
                        end = 12.dp,
                        top = contentPadding.calculateTopPadding() + 6.dp,
                        bottom = 4.dp
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    "ALL" to "All",
                    "INSTAGRAM" to "Instagram",
                    "FACEBOOK" to "Facebook"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = selectedPlatformFilter == key,
                        onClick = { selectedPlatformFilter = key },
                        shape = RoundedCornerShape(16.dp),
                        border = null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.appSurfaces.cardContainer,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        label = {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    )
                }

                listOf(
                    "VIDEO" to "Videos",
                    "IMAGE" to "Photos"
                ).forEach { (key, label) ->
                    val isSelected = selectedMediaFilter == key
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedMediaFilter = if (isSelected) "ALL" else key
                        },
                        shape = RoundedCornerShape(16.dp),
                        border = null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.appSurfaces.cardContainer,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        label = {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    )
                }
            }
        }

        if (displayPosts.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.appSurfaces.pageBackground),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (basePosts.isEmpty()) "No Downloads Yet" else "No Matching Downloads",
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (basePosts.isEmpty()) {
                            "Your downloaded posts will appear here."
                        } else {
                            "Try switching the platform filter above."
                        },
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        fontSize = 14.sp
                    )
                }
            }
        } else {
            val listTopPadding = if (basePosts.isNotEmpty()) 4.dp else contentPadding.calculateTopPadding() + 6.dp
            if (isListView) {
                // LIST VIEW LAYOUT
                val listState = rememberLazyListState()
                val shouldLoadMore = remember {
                    derivedStateOf {
                        val layoutInfo = listState.layoutInfo
                        val totalItemsNumber = layoutInfo.totalItemsCount
                        val firstVisibleItemIndex = listState.firstVisibleItemIndex
                        val visibleItemsCount = layoutInfo.visibleItemsInfo.size
                        totalItemsNumber > 0 && firstVisibleItemIndex + visibleItemsCount >= totalItemsNumber - 4
                    }
                }
                LaunchedEffect(shouldLoadMore.value) {
                    if (shouldLoadMore.value && visibleLimit < displayPosts.size) {
                        visibleLimit = (visibleLimit + 20).coerceAtMost(displayPosts.size)
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.appSurfaces.pageBackground),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = listTopPadding,
                        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 60.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = paginatedPosts,
                        key = { it.postId },
                        contentType = { "HistoryListCard" }
                    ) { post ->
                        val fav = isFavorite(post.postId)
                        val context = LocalContext.current
                        HistoryListCard(
                            post = post,
                            isFavorite = fav,
                            onClick = { onPostClick(post) },
                            onLongClick = {
                                showPostOptions(
                                    context = context,
                                    post = post,
                                    viewModel = mainViewModel,
                                    onToggleFavorite = onToggleFavorite,
                                    isFavorite = fav
                                )
                            },
                            onToggleFavorite = { onToggleFavorite(post.postId) }
                        )
                    }
                }
            } else {
                // GRID VIEW LAYOUT
                val gridState = rememberLazyGridState()
                val shouldLoadMore = remember {
                    derivedStateOf {
                        val layoutInfo = gridState.layoutInfo
                        val totalItemsNumber = layoutInfo.totalItemsCount
                        val firstVisibleItemIndex = gridState.firstVisibleItemIndex
                        val visibleItemsCount = layoutInfo.visibleItemsInfo.size
                        totalItemsNumber > 0 && firstVisibleItemIndex + visibleItemsCount >= totalItemsNumber - 6
                    }
                }
                LaunchedEffect(shouldLoadMore.value) {
                    if (shouldLoadMore.value && visibleLimit < displayPosts.size) {
                        visibleLimit = (visibleLimit + 20).coerceAtMost(displayPosts.size)
                    }
                }

                var accumulatedZoom by remember { mutableStateOf(1f) }
                val animatedColumns by animateIntAsState(
                    targetValue = gridColumnCount,
                    animationSpec = tween(300),
                    label = "columns_anim"
                )
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(animatedColumns.coerceIn(2, 4)),
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.appSurfaces.pageBackground)
                        .pointerInput(gridColumnCount) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var hasChangedInThisGesture = false
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.size >= 2) {
                                        val zoom = event.calculateZoom()
                                        accumulatedZoom *= zoom
                                        if (!hasChangedInThisGesture) {
                                            if (accumulatedZoom > 1.25f) {
                                                val newCols = (gridColumnCount - 1).coerceIn(2, 4)
                                                if (newCols != gridColumnCount) {
                                                    onGridColumnsChanged(newCols)
                                                }
                                                hasChangedInThisGesture = true
                                            } else if (accumulatedZoom < 0.75f) {
                                                val newCols = (gridColumnCount + 1).coerceIn(2, 4)
                                                if (newCols != gridColumnCount) {
                                                    onGridColumnsChanged(newCols)
                                                }
                                                hasChangedInThisGesture = true
                                            }
                                        }
                                        event.changes.forEach { if (it.pressed) it.consume() }
                                    } else {
                                        accumulatedZoom = 1f
                                        hasChangedInThisGesture = false
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                    contentPadding = PaddingValues(
                        start = 10.dp,
                        end = 10.dp,
                        top = listTopPadding,
                        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 60.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = paginatedPosts,
                        key = { it.postId },
                        contentType = { "HistoryGridCard" }
                    ) { post ->
                        val fav = isFavorite(post.postId)
                        val context = LocalContext.current
                        HistoryGridCard(
                            post = post,
                            isFavorite = fav,
                            gridColumnCount = gridColumnCount,
                            onClick = { onPostClick(post) },
                            onLongClick = {
                                showPostOptions(
                                    context = context,
                                    post = post,
                                    viewModel = mainViewModel,
                                    onToggleFavorite = onToggleFavorite,
                                    isFavorite = fav
                                )
                            },
                            onToggleFavorite = { onToggleFavorite(post.postId) }
                        )
                    }
                }
            }
        }
    }
}

// VIEW SETTING BOTTOM SHEET COMPONENT
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewSettingBottomSheet(
    sheetState: SheetState,
    isListView: Boolean,
    onListViewChanged: (Boolean) -> Unit,
    gridColumnCount: Int,
    onGridColumnsChanged: (Int) -> Unit,
    onDismissRequest: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Layout & View Settings",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Layout Toggles
            Text(
                text = "Layout Mode",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = { onListViewChanged(false) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (!isListView) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (!isListView) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(imageVector = Icons.Default.GridView, contentDescription = "Grid View", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Grid View", fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = { onListViewChanged(true) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isListView) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (isListView) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(imageVector = Icons.AutoMirrored.Filled.ViewList, contentDescription = "List View", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("List View", fontWeight = FontWeight.Bold)
                }
            }

            if (!isListView) {
                Spacer(modifier = Modifier.height(24.dp))

                // Column Count Slider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Grid Column Count",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                    Text(
                        text = "$gridColumnCount Columns",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Slider(
                    value = gridColumnCount.toFloat(),
                    onValueChange = { onGridColumnsChanged(it.toInt()) },
                    valueRange = 2f..4f,
                    steps = 1,
                    colors = SliderDefaults.colors(
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        thumbColor = MaterialTheme.colorScheme.primary
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "💡 Tip: You can also pinch-to-zoom directly on the grid to change layout columns dynamically.",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun HistoryListCard(
    post: DownloadedPost,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .safeCombinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.appSurfaces.cardContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Thumbnail Container
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.appSurfaces.nestedContainer),
                contentAlignment = Alignment.Center
            ) {
                val context = LocalContext.current
                if (post.thumbnailPath.isNotBlank()) {
                    val imageRequest = remember(post.thumbnailPath) {
                        ImageRequest.Builder(context)
                            .data(post.thumbnailPath)
                            .size(250, 250)
                            .precision(Precision.INEXACT)
                            .crossfade(false)
                            .allowHardware(true)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .memoryCacheKey(post.thumbnailPath)
                            .diskCacheKey(post.thumbnailPath)
                            .error(R.drawable.ic_menu_report_image)
                            .fallback(R.drawable.ic_menu_report_image)
                            .build()
                    }
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = "Post Thumbnail",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Media not found",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Badge Overlay - Type at top-left corner
                if (post.hasVideo) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .size(20.dp)
                            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Video",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                } else if (post.totalImages > 1) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .size(20.dp)
                            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(4.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Collections,
                            contentDescription = "Carousel",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Text Content Column
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "@${post.username}",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    PlatformBadge(platform = post.platform)
                }
                
                Spacer(modifier = Modifier.height(4.dp))
                
                Text(
                    text = post.caption?.ifEmpty { "No description" } ?: "No description",
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Action heart icon button
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (isFavorite) Color.Red else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun HistoryGridCard(
    post: DownloadedPost,
    isFavorite: Boolean,
    gridColumnCount: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val cardCorner = if (gridColumnCount >= 3) 16.dp else 20.dp
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(cardCorner))
            .safeCombinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(cardCorner),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.appSurfaces.cardContainer)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Thumbnail
            val context = LocalContext.current
            if (post.thumbnailPath.isNotBlank()) {
                val imageRequest = remember(post.thumbnailPath) {
                    ImageRequest.Builder(context)
                        .data(post.thumbnailPath)
                        .size(250, 250)
                        .precision(Precision.INEXACT)
                        .crossfade(false)
                        .allowHardware(true)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .memoryCacheKey(post.thumbnailPath)
                        .diskCacheKey(post.thumbnailPath)
                        .error(R.drawable.ic_menu_report_image)
                        .fallback(R.drawable.ic_menu_report_image)
                        .build()
                }
                AsyncImage(
                    model = imageRequest,
                    contentDescription = "Post Thumbnail",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.appSurfaces.nestedContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Media not found",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            // Hide all overlays & favorite heart when grid column count is 4
            if (gridColumnCount < 4) {
                if (post.hasVideo) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .size(28.dp)
                            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Video",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else if (post.totalImages > 1) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .size(28.dp)
                            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Collections,
                            contentDescription = "Carousel",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Favorite Button
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .background(Color.Black.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFavorite) Color.Red else Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }

                // Subtle platform badge at bottom-start
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                ) {
                    PlatformBadge(platform = post.platform, compact = true)
                }
            }
        }
    }
}

@Composable
private fun PlatformBadge(
    platform: String,
    compact: Boolean = false
) {
    val isFacebook = platform.equals("FACEBOOK", ignoreCase = true)
    val badgeColor = if (isFacebook) Color(0xFF1877F2) else MaterialTheme.colorScheme.primary
    val label = if (compact) {
        if (isFacebook) "FB" else "IG"
    } else {
        if (isFacebook) "Facebook" else "Instagram"
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (compact) Color.Black.copy(alpha = 0.6f) else badgeColor.copy(alpha = 0.14f)
    ) {
        Text(
            text = label,
            color = if (compact) Color.White else badgeColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

