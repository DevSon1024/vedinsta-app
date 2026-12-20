package com.devson.vedinsta.ui.screen.postview

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.devson.vedinsta.database.DownloadedPost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PostViewScreen(
    post: DownloadedPost,
    isFavorite: (String) -> Boolean,
    onToggleFavorite: (String) -> Unit,
    onBackClick: () -> Unit,
    onDeletePost: (DownloadedPost) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val window = (view.context as? Activity)?.window
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousLight = insetsController?.isAppearanceLightStatusBars ?: true

        insetsController?.isAppearanceLightStatusBars = false
        insetsController?.hide(WindowInsetsCompat.Type.statusBars())

        onDispose {
            insetsController?.show(WindowInsetsCompat.Type.statusBars())
            insetsController?.isAppearanceLightStatusBars = previousLight
        }
    }

    val mediaFiles = remember(post.mediaPaths) {
        post.mediaPaths.map { File(it) }.filter { it.exists() && it.canRead() && it.length() > 0 }
    }

    var mediaAspectRatio by remember(mediaFiles) { mutableStateOf(1f) }
    LaunchedEffect(mediaFiles) {
        withContext(Dispatchers.IO) {
            val firstFile = mediaFiles.firstOrNull()
            val ratio = if (firstFile != null) {
                val ext = firstFile.extension.lowercase()
                if (ext in listOf("mp4", "mov", "avi", "mkv", "webm")) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(firstFile.absolutePath)
                        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toFloatOrNull() ?: 1f
                        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toFloatOrNull() ?: 1f
                        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        val actualWidth = if (rotation == 90 || rotation == 270) height else width
                        val actualHeight = if (rotation == 90 || rotation == 270) width else height
                        if (actualWidth > 0 && actualHeight > 0) {
                            (actualWidth / actualHeight).coerceIn(0.5f, 2f)
                        } else {
                            9f / 16f
                        }
                    } catch (_: Exception) {
                        9f / 16f
                    } finally {
                        try {
                            retriever.release()
                        } catch (_: Exception) {
                        }
                    }
                } else {
                    try {
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(firstFile.absolutePath, options)
                        if (options.outWidth > 0 && options.outHeight > 0) {
                            (options.outWidth.toFloat() / options.outHeight.toFloat()).coerceIn(0.5f, 2f)
                        } else {
                            1f
                        }
                    } catch (_: Exception) {
                        1f
                    }
                }
            } else {
                1f
            }
            mediaAspectRatio = ratio
        }
    }

    val pagerState = rememberPagerState(pageCount = { if (mediaFiles.isEmpty()) 1 else mediaFiles.size })
    val activePage by remember { derivedStateOf { pagerState.currentPage } }
    val fav = isFavorite(post.postId)

    var showChrome by remember { mutableStateOf(true) }
    var isZoomActive by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showCaptionSheet by remember { mutableStateOf(false) }
    var selectedSpanForDialog by remember { mutableStateOf<CaptionClickableSpan?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showMoreOptionsSheet by remember { mutableStateOf(false) }
    val moreOptionsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val systemStatusBarHeight = remember(context) {
        val resourceId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (resourceId > 0) {
            val px = context.resources.getDimensionPixelSize(resourceId)
            (px / context.resources.displayMetrics.density).dp
        } else {
            24.dp
        }
    }
    val insetsStatusBarTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val cutoutTop = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    val stableTopPadding = maxOf(insetsStatusBarTop, cutoutTop, systemStatusBarHeight)

    val dateString = remember(post.downloadDate) {
        SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date(post.downloadDate))
    }

    val hashtags = remember(post.caption) {
        post.caption?.split(Regex("\\s+"))?.filter { it.startsWith("#") } ?: emptyList()
    }

    val blurRadius by animateDpAsState(
        targetValue = if (showMoreOptionsSheet) 12.dp else 0.dp,
        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "backdropBlur"
    )
    val overlayAlpha by animateFloatAsState(
        targetValue = if (showMoreOptionsSheet) 0.4f else 0f,
        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "backdropOverlay"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(blurRadius) else Modifier)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(mediaAspectRatio)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    PostMediaPager(
                        mediaFiles = mediaFiles,
                        pagerState = pagerState,
                        activePage = activePage,
                        isZoomActive = isZoomActive,
                        onZoomChanged = { isZoomActive = it },
                        onSingleTap = { showChrome = !showChrome }
                    )

                    PostTopOverlayBar(
                        visible = showChrome,
                        stableTopPadding = stableTopPadding,
                        activePage = activePage,
                        totalCount = mediaFiles.size,
                        isFavorite = fav,
                        onBackClick = onBackClick,
                        onToggleFavorite = { onToggleFavorite(post.postId) },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }

                if (mediaFiles.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(mediaFiles.size) { index ->
                            val isActive = activePage == index
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .size(if (isActive) 8.dp else 6.dp)
                                    .background(
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                        },
                                        shape = CircleShape
                                    )
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${activePage + 1}/${mediaFiles.size}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .then(if (mediaFiles.size <= 1) Modifier.padding(top = 12.dp) else Modifier)
                ) {
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val annotatedCaption = remember(post.username, post.caption, primaryColor) {
                        buildPreviewAnnotatedString(
                            username = post.username,
                            caption = post.caption.orEmpty(),
                            primaryColor = primaryColor
                        )
                    }

                    Text(
                        text = annotatedCaption,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showCaptionSheet = true }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "Downloaded on $dateString",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            PostBottomActionBar(
                mediaFiles = mediaFiles,
                currentPage = pagerState.currentPage,
                onDeleteClick = { showDeleteConfirmDialog = true },
                onMoreOptionsClick = { showMoreOptionsSheet = true }
            )
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && overlayAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = overlayAlpha))
            )
        }
    }

    if (showCaptionSheet) {
        PostCaptionSheet(
            post = post,
            hashtags = hashtags,
            sheetState = sheetState,
            scope = scope,
            onDismiss = { showCaptionSheet = false },
            onSelectSpanForDialog = { selectedSpanForDialog = it }
        )
    }

    if (showMoreOptionsSheet) {
        PostMoreOptionsSheet(
            post = post,
            isFavorite = fav,
            sheetState = moreOptionsSheetState,
            scope = scope,
            onDismiss = { showMoreOptionsSheet = false },
            onToggleFavorite = { onToggleFavorite(post.postId) }
        )
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("Delete Post") },
            text = { Text("Are you sure you want to delete this post? This action cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        onDeletePost(post)
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    selectedSpanForDialog?.let { span ->
        CaptionSpanActionDialog(
            span = span,
            onDismiss = { selectedSpanForDialog = null },
            onCopyText = { label, text, successMsg ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText(label, text)
                clipboard.setPrimaryClip(clip)
                Toast.makeText(context, successMsg, Toast.LENGTH_SHORT).show()
                selectedSpanForDialog = null
            },
            onOpenLink = { url ->
                openEndpointOrBrowser(context, url)
                selectedSpanForDialog = null
            }
        )
    }
}
