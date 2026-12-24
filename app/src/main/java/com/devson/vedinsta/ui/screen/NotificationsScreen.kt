package com.devson.vedinsta.ui.screen

import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.devson.vedinsta.R
import com.devson.vedinsta.database.NotificationEntity
import com.devson.vedinsta.database.NotificationStatus
import com.devson.vedinsta.database.NotificationType
import com.devson.vedinsta.ui.navigation.NavTransitions
import com.devson.vedinsta.ui.theme.appSurfaces
import com.devson.vedinsta.viewmodel.NotificationViewModel
import com.devson.vedinsta.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    notifications: List<NotificationEntity>,
    onNotificationClick: (NotificationEntity) -> Unit,
    onDeleteClick: (Long) -> Unit,
    onCancelClick: (NotificationEntity) -> Unit,
    onRetryClick: (NotificationEntity) -> Unit,
    settingsViewModel: SettingsViewModel,
    notificationViewModel: NotificationViewModel,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    var showSettingsSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var maxNotificationsLimit by remember { mutableStateOf(settingsViewModel.maxNotificationsLimit) }
    var tempIsUnrestricted by remember { mutableStateOf(maxNotificationsLimit == 0) }
    var tempSliderValue by remember { mutableStateOf(if (maxNotificationsLimit > 0) maxNotificationsLimit.toFloat() else 50f) }

    LaunchedEffect(showSettingsSheet) {
        if (showSettingsSheet) {
            val limit = settingsViewModel.maxNotificationsLimit
            tempIsUnrestricted = (limit == 0)
            tempSliderValue = if (limit > 0) limit.toFloat() else 50f
        }
    }

    val sortedNotifications = remember(notifications) {
        notifications.sortedWith(
            compareByDescending<NotificationEntity> {
                it.type == NotificationType.DOWNLOAD_PROGRESS || it.type == NotificationType.DOWNLOAD_STARTED
            }.thenByDescending {
                it.timestamp
            }
        )
    }

    val activeProgressCount = remember(sortedNotifications) {
        sortedNotifications.count {
            it.type == NotificationType.DOWNLOAD_PROGRESS || it.type == NotificationType.DOWNLOAD_STARTED
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.appSurfaces.pageBackground)
            .padding(top = contentPadding.calculateTopPadding())
    ) {
        // Expressive Summary & Cleanup Controls Bar
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.appSurfaces.cardContainer)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.appSurfaces.nestedContainer,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Activity & Retention",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val limitLabel = if (maxNotificationsLimit == 0) "Unlimited history" else "Keep latest $maxNotificationsLimit"
                        val summaryText = if (activeProgressCount > 0) {
                            "$activeProgressCount active • $limitLabel"
                        } else {
                            "${sortedNotifications.size} total • $limitLabel"
                        }
                        Text(
                            text = summaryText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                FilledTonalButton(
                    onClick = { showSettingsSheet = true },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.appSurfaces.nestedContainer,
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text(
                        text = "Limits",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        AnimatedContent(
            targetState = sortedNotifications.isEmpty(),
            transitionSpec = {
                fadeIn(tween(220, easing = NavTransitions.ExpressiveEmphasizedEasing)) togetherWith
                    fadeOut(tween(160, easing = NavTransitions.ExpressiveEmphasizedEasing))
            },
            label = "NotificationsContentTransition",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { isEmpty ->
            if (isEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(28.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.appSurfaces.cardContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.appSurfaces.nestedContainer,
                                modifier = Modifier.size(64.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.NotificationsNone,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }
                            Text(
                                text = "All Caught Up",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Download progress, completed saves, and failed items will appear here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                val listState = rememberLazyListState()

                LaunchedEffect(activeProgressCount) {
                    if (activeProgressCount > 0) {
                        listState.scrollToItem(0)
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = contentPadding.calculateBottomPadding() + 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = sortedNotifications,
                        key = { it.id },
                        contentType = { it.type }
                    ) { item ->
                        val isProgress = item.status == NotificationStatus.EXTRACTING ||
                            item.status == NotificationStatus.DOWNLOADING ||
                            item.type == NotificationType.DOWNLOAD_PROGRESS ||
                            item.type == NotificationType.DOWNLOAD_STARTED
                        val isFailed = item.status == NotificationStatus.FAILED ||
                            item.status == NotificationStatus.CANCELLED ||
                            item.type == NotificationType.DOWNLOAD_FAILED
                        val relativeTime = remember(item.timestamp) {
                            DateUtils.getRelativeTimeSpanString(
                                item.timestamp,
                                System.currentTimeMillis(),
                                DateUtils.MINUTE_IN_MILLIS,
                                DateUtils.FORMAT_ABBREV_RELATIVE
                            ).toString()
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .clickable(enabled = !isProgress) { onNotificationClick(item) },
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.appSurfaces.cardContainer)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!item.thumbnailPath.isNullOrBlank()) {
                                    val imageRequest = remember(item.thumbnailPath) {
                                        ImageRequest.Builder(context)
                                            .data(item.thumbnailPath)
                                            .size(120, 120)
                                            .precision(Precision.INEXACT)
                                            .crossfade(true)
                                            .memoryCacheKey(item.thumbnailPath)
                                            .diskCacheKey(item.thumbnailPath)
                                            .error(R.drawable.ic_error)
                                            .fallback(R.drawable.ic_error)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = imageRequest,
                                        contentDescription = "Preview",
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.appSurfaces.nestedContainer),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    val (iconVec, iconBg, iconTint) = when {
                                        isProgress -> Triple(
                                            Icons.Default.Download,
                                            MaterialTheme.colorScheme.secondaryContainer,
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        isFailed -> Triple(
                                            Icons.Default.ErrorOutline,
                                            MaterialTheme.colorScheme.errorContainer,
                                            MaterialTheme.colorScheme.error
                                        )
                                        else -> Triple(
                                            Icons.Default.CheckCircle,
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = iconBg,
                                        modifier = Modifier.size(52.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = iconVec,
                                                contentDescription = null,
                                                tint = iconTint,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    Spacer(modifier = Modifier.height(4.dp))

                                    if (isProgress) {
                                        val message = item.message
                                        val isPercentOrFraction = message.endsWith("%") || message.contains("/")
                                        if (isPercentOrFraction) {
                                            val progressPercent: Float
                                            val progressText: String

                                            if (message.contains("/")) {
                                                val parts = message.split("/")
                                                val completed = parts.getOrNull(0)?.toFloatOrNull() ?: 0f
                                                val total = parts.getOrNull(1)?.toFloatOrNull() ?: 1f
                                                progressPercent = if (total > 0f) completed / total else 0f
                                                progressText = message
                                            } else {
                                                val percentVal = message.removeSuffix("%").toIntOrNull() ?: 0
                                                progressPercent = percentVal / 100f
                                                progressText = "$percentVal%"
                                            }

                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                LinearProgressIndicator(
                                                    progress = { progressPercent },
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(7.dp)
                                                        .clip(RoundedCornerShape(4.dp)),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    trackColor = MaterialTheme.appSurfaces.nestedContainer
                                                )
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Text(
                                                    text = progressText,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        } else {
                                            LinearProgressIndicator(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(5.dp)
                                                    .clip(RoundedCornerShape(3.dp)),
                                                color = MaterialTheme.colorScheme.primary,
                                                trackColor = MaterialTheme.appSurfaces.nestedContainer
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = message,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    } else {
                                        val displayMsg = if (isFailed && !item.errorDetail.isNullOrBlank() && item.errorDetail != item.message) {
                                            "${item.message} (${item.errorDetail})"
                                        } else {
                                            item.message
                                        }
                                        Text(
                                            text = displayMsg,
                                            color = if (isFailed) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))

                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.appSurfaces.nestedContainer
                                    ) {
                                        Text(
                                            text = relativeTime,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(4.dp))

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isFailed) {
                                        IconButton(onClick = { onRetryClick(item) }) {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = "Retry Download",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            coroutineScope.launch {
                                                val url = notificationViewModel.resolvePostUrl(item)
                                                if (!url.isNullOrBlank()) {
                                                    clipboardManager.setText(AnnotatedString(url))
                                                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    Toast.makeText(context, "Post link not available", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = "Copy Post Link",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (isProgress) onCancelClick(item) else onDeleteClick(item.id)
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = if (isProgress) "Cancel & Delete Download" else "Delete",
                                            tint = if (isProgress) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                            },
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                val finalLimit = if (tempIsUnrestricted) 0 else tempSliderValue.toInt()
                settingsViewModel.maxNotificationsLimit = finalLimit
                maxNotificationsLimit = finalLimit
                notificationViewModel.pruneNotifications(finalLimit)
                showSettingsSheet = false
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.appSurfaces.cardContainer,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Notification Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Unrestricted Keep Limit",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Keep all notifications history indefinitely",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = tempIsUnrestricted,
                        onCheckedChange = { checked ->
                            tempIsUnrestricted = checked
                        }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Maximum Keep Count: ${tempSliderValue.toInt()}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = if (tempIsUnrestricted) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) else MaterialTheme.colorScheme.onSurface
                    )
                    Slider(
                        value = tempSliderValue,
                        onValueChange = { valRounded ->
                            tempSliderValue = valRounded
                        },
                        valueRange = 10f..200f,
                        steps = 18,
                        enabled = !tempIsUnrestricted,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                }

                // Show Warning Card when user restricts limit below current notifications count
                val currentCount = notifications.size
                val limitValue = tempSliderValue.toInt()
                if (!tempIsUnrestricted && limitValue < currentCount) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Warning",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Warning: Choosing a limit of $limitValue (which is less than the current $currentCount notifications) will immediately delete all older notifications except for the latest $limitValue entries. Downloaded media files are safe and will not be deleted.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
