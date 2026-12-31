package com.devson.vedinsta.ui.screen

import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PauseCircleOutline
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

private enum class NotificationFilter(val label: String) {
    ALL("All"),
    FAILED("Failed"),
    COMPLETED("Completed")
}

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
    var selectedFilter by remember { mutableStateOf(NotificationFilter.ALL) }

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
        val sorted = notifications
            .filter { item ->
                item.status != NotificationStatus.SAVED &&
                    !item.title.contains("Media Found", ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<NotificationEntity> {
                    it.status == NotificationStatus.EXTRACTING ||
                        it.status == NotificationStatus.DOWNLOADING ||
                        it.type == NotificationType.DOWNLOAD_PROGRESS ||
                        it.type == NotificationType.DOWNLOAD_STARTED
                }.thenByDescending {
                    it.timestamp
                }
            )
        val seenFailureKeys = HashSet<String>()
        sorted.filter { item ->
            val isFailure = item.status == NotificationStatus.FAILED ||
                item.status == NotificationStatus.CANCELLED ||
                item.type == NotificationType.DOWNLOAD_FAILED
            if (!isFailure) {
                true
            } else {
                val rawUrl = item.sourceUrl.ifBlank { item.postUrl.orEmpty() }
                val normalized = com.devson.vedinsta.util.UrlSanitizer.normalizeUrlForDeduplication(rawUrl)
                if (normalized.isBlank()) {
                    true
                } else {
                    seenFailureKeys.add("${normalized.lowercase()}|${item.title.trim()}")
                }
            }
        }
    }

    val filteredNotifications = remember(sortedNotifications, selectedFilter) {
        when (selectedFilter) {
            NotificationFilter.ALL -> sortedNotifications
            NotificationFilter.FAILED -> sortedNotifications.filter {
                it.status == NotificationStatus.FAILED ||
                    it.status == NotificationStatus.CANCELLED ||
                    it.type == NotificationType.DOWNLOAD_FAILED
            }
            NotificationFilter.COMPLETED -> sortedNotifications.filter {
                it.status == NotificationStatus.COMPLETED && it.type != NotificationType.DOWNLOAD_FAILED
            }
        }
    }

    val activeProgressCount = remember(sortedNotifications) {
        sortedNotifications.count {
            it.status == NotificationStatus.EXTRACTING ||
                it.status == NotificationStatus.DOWNLOADING ||
                it.type == NotificationType.DOWNLOAD_PROGRESS ||
                it.type == NotificationType.DOWNLOAD_STARTED
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.appSurfaces.pageBackground)
            .padding(top = contentPadding.calculateTopPadding())
    ) {
        // Activity & Retention Summary Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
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
                            "$activeProgressCount active - $limitLabel"
                        } else {
                            "${sortedNotifications.size} total - $limitLabel"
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

        // Borderless Expressive Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NotificationFilter.entries.forEach { filter ->
                val selected = selectedFilter == filter
                FilterChip(
                    selected = selected,
                    onClick = { selectedFilter = filter },
                    label = {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    shape = RoundedCornerShape(999.dp),
                    border = null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.appSurfaces.cardContainer,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }

        AnimatedContent(
            targetState = filteredNotifications.isEmpty(),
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
                                text = "Download progress, saved links, and completed items will appear here.",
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
                        bottom = contentPadding.calculateBottomPadding() + 20.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = filteredNotifications,
                        key = { it.id },
                        contentType = { it.status }
                    ) { item ->
                        NotificationActivityCard(
                            item = item,
                            onCardClick = { onNotificationClick(item) },
                            onRetryClick = { onRetryClick(item) },
                            onCopyLinkClick = {
                                coroutineScope.launch {
                                    val url = notificationViewModel.resolvePostUrl(item)
                                    if (!url.isNullOrBlank()) {
                                        clipboardManager.setText(AnnotatedString(url))
                                        Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Post link not available", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onDeleteOrCancelClick = { isProgress ->
                                if (isProgress) onCancelClick(item) else onDeleteClick(item.id)
                            }
                        )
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
                    Column(modifier = Modifier.weight(1f)) {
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

                val currentCount = notifications.size
                val limitValue = tempSliderValue.toInt()
                if (!tempIsUnrestricted && limitValue < currentCount) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = RoundedCornerShape(14.dp)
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
                                text = "Warning: Choosing a limit of $limitValue (less than current $currentCount notifications) will delete older notifications beyond the latest $limitValue entries. Downloaded media files are safe.",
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

@Composable
private fun NotificationActivityCard(
    item: NotificationEntity,
    onCardClick: () -> Unit,
    onRetryClick: () -> Unit,
    onCopyLinkClick: () -> Unit,
    onDeleteOrCancelClick: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val isProgress = item.status == NotificationStatus.EXTRACTING ||
        item.status == NotificationStatus.DOWNLOADING ||
        item.type == NotificationType.DOWNLOAD_PROGRESS ||
        item.type == NotificationType.DOWNLOAD_STARTED
    val isCancelled = item.status == NotificationStatus.CANCELLED
    val isFailed = !isCancelled && (item.status == NotificationStatus.FAILED || item.type == NotificationType.DOWNLOAD_FAILED)
    val isSaved = item.status == NotificationStatus.SAVED
    val canRetry = isFailed || isCancelled || isSaved
    val hasLink = item.sourceUrl.isNotBlank() || !item.postUrl.isNullOrBlank() || !item.postId.isNullOrBlank()
    val savedUrlPreview = item.sourceUrl.ifBlank { item.postUrl.orEmpty() }

    var isExpanded by remember(item.id) { mutableStateOf(false) }

    val relativeTime = remember(item.timestamp) {
        DateUtils.getRelativeTimeSpanString(
            item.timestamp,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE
        ).toString()
    }

    val titleColor = when {
        isFailed -> MaterialTheme.colorScheme.error
        isProgress -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(enabled = !isProgress) {
                if (isFailed || isCancelled) {
                    isExpanded = !isExpanded
                } else {
                    onCardClick()
                }
            }
            .animateContentSize(
                animationSpec = tween(220, easing = NavTransitions.ExpressiveEmphasizedEasing)
            ),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.appSurfaces.cardContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            // Zone 1: Content Row (Full width for text, no action icons competing)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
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
                    val statusBg = when {
                        isFailed -> MaterialTheme.colorScheme.errorContainer
                        isCancelled -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = statusBg,
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when {
                                isProgress -> CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                isFailed -> Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(24.dp)
                                )
                                isCancelled -> Icon(
                                    imageVector = Icons.Default.PauseCircleOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(24.dp)
                                )
                                else -> Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    // Header Row: Full readable title + compact plain timestamp
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = titleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = relativeTime,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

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
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.appSurfaces.nestedContainer
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = progressText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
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
                        }
                    } else {
                        val bodyText = if (isExpanded && !item.errorDetail.isNullOrBlank() && item.errorDetail != item.message) {
                            "${item.message}\n${item.errorDetail}"
                        } else {
                            item.message
                        }
                        Text(
                            text = bodyText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (isExpanded) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if ((isFailed || isCancelled || isSaved || isProgress) && savedUrlPreview.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = savedUrlPreview,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            maxLines = if (isExpanded) 2 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Zone 2: Compact Bottom Action Bar
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val (chipText, chipBg, chipFg) = when {
                    isFailed -> Triple(
                        "Failed",
                        MaterialTheme.colorScheme.errorContainer,
                        MaterialTheme.colorScheme.onErrorContainer
                    )
                    isCancelled -> Triple(
                        "Cancelled",
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    isProgress -> Triple(
                        "In Progress",
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    isSaved -> Triple(
                        "Saved",
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    else -> {
                        val platformLabel = when (item.platform.uppercase()) {
                            "FACEBOOK" -> "Facebook"
                            "INSTAGRAM" -> "Instagram"
                            else -> "Completed"
                        }
                        Triple(
                            platformLabel,
                            MaterialTheme.appSurfaces.nestedContainer,
                            MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = chipBg,
                    modifier = Modifier.heightIn(min = 26.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = chipText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = chipFg,
                            maxLines = 1
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (canRetry) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable(onClick = onRetryClick)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Retry",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Retry",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    if (hasLink) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.appSurfaces.nestedContainer,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onCopyLinkClick)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy Link",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.appSurfaces.nestedContainer,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onDeleteOrCancelClick(isProgress) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = if (isProgress) "Cancel Download" else "Delete",
                                tint = if (isProgress) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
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
