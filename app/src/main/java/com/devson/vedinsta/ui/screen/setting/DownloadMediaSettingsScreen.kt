package com.devson.vedinsta.ui.screen.setting

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.devson.vedinsta.model.MediaQuality
import com.devson.vedinsta.model.ThumbnailQuality
import com.devson.vedinsta.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadMediaSettingsScreen(
    settingsViewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToStorageSettings: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val globalQuality by settingsViewModel.userQualityPreferenceFlow.collectAsStateWithLifecycle()
    val thumbnailQualityState by settingsViewModel.thumbnailQualityFlow.collectAsStateWithLifecycle()
    val savedTemplate by settingsViewModel.filenameTemplate.collectAsStateWithLifecycle()
    val customFilenameInput by settingsViewModel.customFilenameInput.collectAsStateWithLifecycle()
    val customFilenameIsError by settingsViewModel.customFilenameIsError.collectAsStateWithLifecycle()

    var defaultLinkAction by remember { mutableIntStateOf(settingsViewModel.defaultLinkAction) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showThumbnailQualityDialog by remember { mutableStateOf(false) }
    var showLinkActionDialog by remember { mutableStateOf(false) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var showTagsSheet by remember { mutableStateOf(false) }
    val tagsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val downloadQualityBadge = when (globalQuality) {
        MediaQuality.HIGH -> "High"
        MediaQuality.MEDIUM -> "Medium"
        MediaQuality.LOW -> "Low"
        MediaQuality.CUSTOM -> "Custom"
    }

    val thumbnailQualityBadge = when (thumbnailQualityState) {
        ThumbnailQuality.LOWEST -> "Lowest"
        ThumbnailQuality.MEDIUM -> "Medium"
        ThumbnailQuality.HIGHEST -> "Highest"
        ThumbnailQuality.SAME_AS_DOWNLOAD -> "Match"
    }

    val linkActionBadge = when (defaultLinkAction) {
        SettingsViewModel.ACTION_ASK_EVERY_TIME -> "Ask"
        SettingsViewModel.ACTION_DOWNLOAD_ALL -> "Auto"
        SettingsViewModel.ACTION_OPEN_SELECTION -> "Select"
        else -> "Ask"
    }

    ExpressiveSettingsScaffold(
        title = "Downloads & Media",
        onBackClick = onNavigateBack
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Media Quality Group
            ExpressiveSettingsGroup(title = "Media Quality") {
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Default Download Quality",
                        subtitle = "Target resolution for downloaded photos and videos",
                        icon = Icons.Default.HighQuality,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        badgeText = downloadQualityBadge,
                        onClick = { showQualityDialog = true }
                    )
                }
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Thumbnail Quality",
                        subtitle = "Resolution used for preview grids and thumbnails",
                        icon = Icons.Default.PhotoLibrary,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        iconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        badgeText = thumbnailQualityBadge,
                        onClick = { showThumbnailQualityDialog = true }
                    )
                }
            }

            // 2. Download Behavior Group
            ExpressiveSettingsGroup(title = "Download Behavior") {
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "When Sharing a Link",
                        subtitle = "Action triggered on incoming shared Instagram or Facebook links",
                        icon = Icons.Default.Link,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        badgeText = linkActionBadge,
                        onClick = { showLinkActionDialog = true }
                    )
                }
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Background & Notifications",
                        subtitle = "Foreground service handles concurrent downloads with duplicate detection",
                        icon = Icons.Default.NotificationsActive,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        badgeText = "Active",
                        showChevron = false
                    )
                }
            }

            // 3. Files & Naming Group
            ExpressiveSettingsGroup(title = "Files & Naming") {
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Custom Filename Template",
                        subtitle = "Preview: ${settingsViewModel.buildFilenamePreview(savedTemplate)}",
                        icon = Icons.Default.DriveFileRenameOutline,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = {
                            settingsViewModel.initCustomFilenameDialog(savedTemplate)
                            showCustomDialog = true
                        }
                    )
                }
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Available Filename Tags",
                        subtitle = "View {username}, {short_id}, {milliseconds}, and {date} placeholders",
                        icon = Icons.Default.Tag,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        iconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = { showTagsSheet = true }
                    )
                }
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Storage & Directories",
                        subtitle = "Configure image/video save folders and template presets",
                        icon = Icons.Default.FolderOpen,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = onNavigateToStorageSettings
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showQualityDialog) {
        ExpressiveSingleChoiceDialog(
            title = "Default Download Quality",
            options = listOf(
                ExpressiveDialogOption(
                    title = "High Resolution (Highest)",
                    description = "Downloads best available original stream quality",
                    value = MediaQuality.HIGH
                ),
                ExpressiveDialogOption(
                    title = "Medium Resolution",
                    description = "Balanced visual fidelity and lower data usage",
                    value = MediaQuality.MEDIUM
                ),
                ExpressiveDialogOption(
                    title = "Low Resolution (Fastest)",
                    description = "Fastest download speed with smaller file size",
                    value = MediaQuality.LOW
                ),
                ExpressiveDialogOption(
                    title = "Custom (Manual)",
                    description = "Prompts to pick quality individually per media item",
                    value = MediaQuality.CUSTOM
                )
            ),
            selectedValue = globalQuality,
            onSelect = {
                settingsViewModel.userQualityPreference = it
                showQualityDialog = false
            },
            onDismiss = { showQualityDialog = false }
        )
    }

    if (showThumbnailQualityDialog) {
        ExpressiveSingleChoiceDialog(
            title = "Default Thumbnail Quality",
            options = listOf(
                ExpressiveDialogOption(
                    title = "Lowest Resolution (Default)",
                    description = "Fastest feed loading speed & lowest memory consumption",
                    value = ThumbnailQuality.LOWEST
                ),
                ExpressiveDialogOption(
                    title = "Medium Resolution",
                    description = "Crisp preview clarity with moderate memory use",
                    value = ThumbnailQuality.MEDIUM
                ),
                ExpressiveDialogOption(
                    title = "Highest Resolution",
                    description = "Maximum sharpness for preview thumbnails",
                    value = ThumbnailQuality.HIGHEST
                ),
                ExpressiveDialogOption(
                    title = "Same as Download Quality",
                    description = "Mirrors selected download quality setting",
                    value = ThumbnailQuality.SAME_AS_DOWNLOAD
                )
            ),
            selectedValue = thumbnailQualityState,
            onSelect = {
                settingsViewModel.thumbnailQuality = it
                showThumbnailQualityDialog = false
            },
            onDismiss = { showThumbnailQualityDialog = false }
        )
    }

    if (showLinkActionDialog) {
        ExpressiveSingleChoiceDialog(
            title = "When Sharing a Link",
            options = listOf(
                ExpressiveDialogOption(
                    title = "Ask Every Time",
                    description = "Shows a notification with options when a link is shared",
                    value = SettingsViewModel.ACTION_ASK_EVERY_TIME
                ),
                ExpressiveDialogOption(
                    title = "Download All Immediately",
                    description = "Directly downloads all photos and videos in the background",
                    value = SettingsViewModel.ACTION_DOWNLOAD_ALL
                ),
                ExpressiveDialogOption(
                    title = "Open Media Selection",
                    description = "Opens carousel viewer to pick specific items to download",
                    value = SettingsViewModel.ACTION_OPEN_SELECTION
                )
            ),
            selectedValue = defaultLinkAction,
            onSelect = {
                settingsViewModel.defaultLinkAction = it
                defaultLinkAction = it
                showLinkActionDialog = false
            },
            onDismiss = { showLinkActionDialog = false }
        )
    }

    if (showCustomDialog) {
        CustomFilenameDialog(
            inputValue = customFilenameInput,
            isError = customFilenameIsError,
            isValid = settingsViewModel.isCustomFilenameValid,
            previewText = settingsViewModel.buildFilenamePreview(customFilenameInput.text),
            onValueChange = { settingsViewModel.updateCustomFilenameInput(it) },
            onInsertTag = { tag -> settingsViewModel.insertTagAtCursor(tag) },
            onSave = { finalTemplate ->
                settingsViewModel.setFilenameTemplate(finalTemplate)
                showCustomDialog = false
                Toast.makeText(context, "Custom template saved", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showCustomDialog = false }
        )
    }

    if (showTagsSheet) {
        TagsBottomSheet(
            sheetState = tagsSheetState,
            onDismiss = {
                coroutineScope.launch { tagsSheetState.hide() }.invokeOnCompletion {
                    showTagsSheet = false
                }
            }
        )
    }
}
