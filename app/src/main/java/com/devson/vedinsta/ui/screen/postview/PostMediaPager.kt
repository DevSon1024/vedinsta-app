package com.devson.vedinsta.ui.screen.postview

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size
import com.devson.vedinsta.R
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.absoluteValue

/**
 * Horizontal media pager supporting pinch-to-zoom images and settled-page video playback.
 */
@Composable
fun PostMediaPager(
    mediaFiles: List<File>,
    pagerState: PagerState,
    activePage: Int,
    isZoomActive: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    if (mediaFiles.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Media not found",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = "Media not found. The file was deleted from your device.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    HorizontalPager(
        state = pagerState,
        modifier = modifier.fillMaxSize(),
        userScrollEnabled = !isZoomActive,
        key = { index -> mediaFiles[index].absolutePath }
    ) { page ->
        val file = mediaFiles[page]
        val isVideo = file.extension.lowercase() in listOf("mp4", "mov", "avi", "mkv", "webm")

        val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction).absoluteValue
        val fraction = 1f - pageOffset.coerceIn(0f, 1f)
        val pageScale = 0.95f + 0.05f * fraction

        val coroutineScope = rememberCoroutineScope()
        val zoomScale = remember { Animatable(1f) }
        val zoomOffsetX = remember { Animatable(0f) }
        val zoomOffsetY = remember { Animatable(0f) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isVideo) {
                    awaitEachGesture {
                        awaitFirstDown()
                        var moved = false
                        do {
                            val event = awaitPointerEvent()
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val isMultiTouch = event.changes.size > 1
                            if (pan.getDistance() > 4f || isMultiTouch) {
                                moved = true
                            }

                            if (isMultiTouch || zoomScale.value > 1f) {
                                coroutineScope.launch {
                                    val newScale = (zoomScale.value * zoom).coerceIn(1f, 5f)
                                    zoomScale.snapTo(newScale)
                                    onZoomChanged(newScale > 1f)
                                    if (newScale > 1f) {
                                        zoomOffsetX.snapTo(zoomOffsetX.value + pan.x)
                                        zoomOffsetY.snapTo(zoomOffsetY.value + pan.y)
                                    } else {
                                        zoomOffsetX.snapTo(0f)
                                        zoomOffsetY.snapTo(0f)
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })

                        if (!moved && !isVideo) {
                            onSingleTap()
                        }

                        coroutineScope.launch {
                            zoomScale.animateTo(1f)
                            zoomOffsetX.animateTo(0f)
                            zoomOffsetY.animateTo(0f)
                            onZoomChanged(false)
                        }
                    }
                }
                .graphicsLayer {
                    scaleX = zoomScale.value * pageScale
                    scaleY = zoomScale.value * pageScale
                    translationX = zoomOffsetX.value
                    translationY = zoomOffsetY.value
                },
            contentAlignment = Alignment.Center
        ) {
            if (isVideo) {
                PostVideoPlayer(file = file, isCurrentPage = pagerState.settledPage == page)
            } else {
                val mediaPath = file.absolutePath
                val imageRequest = remember(mediaPath) {
                    ImageRequest.Builder(context)
                        .data(mediaPath)
                        .size(Size.ORIGINAL)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .memoryCacheKey(mediaPath)
                        .diskCacheKey(mediaPath)
                        .crossfade(true)
                        .error(R.drawable.ic_error)
                        .build()
                }
                AsyncImage(
                    model = imageRequest,
                    contentDescription = "Post Media",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}
