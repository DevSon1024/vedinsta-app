package com.devson.vedinsta.ui.screen.postview

import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lifecycle-aware video player for the currently settled [PostMediaPager] page.
 */
@Composable
fun PostVideoPlayer(
    file: File,
    isCurrentPage: Boolean
) {
    var isPlaying by remember { mutableStateOf(false) }
    val mediaPlayerRef = remember { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember { mutableStateOf(false) }

    LaunchedEffect(isCurrentPage) {
        isPlaying = isCurrentPage
    }

    var videoAspectRatio by remember(file) { mutableStateOf(16f / 9f) }
    LaunchedEffect(file) {
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            val ratio = try {
                retriever.setDataSource(file.absolutePath)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toFloatOrNull() ?: 16f
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toFloatOrNull() ?: 9f
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0

                val actualWidth = if (rotation == 90 || rotation == 270) height else width
                val actualHeight = if (rotation == 90 || rotation == 270) width else height

                if (actualWidth > 0 && actualHeight > 0) {
                    actualWidth / actualHeight
                } else {
                    16f / 9f
                }
            } catch (_: Exception) {
                16f / 9f
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
            videoAspectRatio = ratio
        }
    }

    val releasePlayer = remember {
        { player: MediaPlayer? ->
            if (player != null) {
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        player.stop()
                    } catch (_: Exception) {
                    }
                    try {
                        player.release()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, file) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isPlaying = false
                    try {
                        mediaPlayerRef.value?.let { mp ->
                            if (mp.isPlaying) mp.pause()
                        }
                    } catch (_: Exception) {
                    }
                }
                Lifecycle.Event.ON_DESTROY -> {
                    val player = mediaPlayerRef.value
                    mediaPlayerRef.value = null
                    isPrepared = false
                    releasePlayer(player)
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val player = mediaPlayerRef.value
            mediaPlayerRef.value = null
            isPrepared = false
            releasePlayer(player)
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            val surface = Surface(surfaceTexture)
                            val oldPlayer = mediaPlayerRef.value
                            mediaPlayerRef.value = null
                            isPrepared = false
                            releasePlayer(oldPlayer)

                            try {
                                val mp = MediaPlayer().apply {
                                    setDataSource(ctx, Uri.fromFile(file))
                                    setSurface(surface)
                                    isLooping = true
                                    setOnPreparedListener {
                                        isPrepared = true
                                        if (isPlaying) {
                                            start()
                                        } else {
                                            seekTo(1)
                                        }
                                    }
                                    prepareAsync()
                                }
                                mediaPlayerRef.value = mp
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                        }

                        override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                            val player = mediaPlayerRef.value
                            mediaPlayerRef.value = null
                            isPrepared = false
                            releasePlayer(player)
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {}
                    }
                }
            },
            update = {
                mediaPlayerRef.value?.let { mp ->
                    try {
                        if (isPrepared) {
                            if (isPlaying) {
                                if (!mp.isPlaying) mp.start()
                            } else {
                                if (mp.isPlaying) mp.pause()
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            },
            modifier = Modifier.aspectRatio(videoAspectRatio)
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable { isPlaying = !isPlaying }
        )

        if (!isPlaying) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Paused",
                tint = Color.White,
                modifier = Modifier
                    .size(56.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(28.dp))
                    .padding(12.dp)
            )
        }
    }
}
