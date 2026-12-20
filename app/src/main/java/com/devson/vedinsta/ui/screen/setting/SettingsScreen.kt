package com.devson.vedinsta.ui.screen.setting

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.devson.vedinsta.viewmodel.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DecimalFormat

@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    onNavigateBack: () -> Unit = {},
    onNavigateToAbout: () -> Unit,
    onNavigateToAppearance: () -> Unit,
    onNavigateToPrivacyPolicy: () -> Unit,
    onNavigateToAdvancedSettings: () -> Unit,
    onNavigateToSecurityLimits: () -> Unit,
    onNavigateToStorageSettings: () -> Unit,
    onNavigateToEngineSettings: () -> Unit,
    onNavigateToDownloadMediaSettings: () -> Unit = {},
    onNavigateToSessions: () -> Unit = {},
    onNavigateToWhatsAppSaver: () -> Unit = {},
    onThemeChanged: (Int) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val isLoggedIn by settingsViewModel.isLoggedIn.collectAsStateWithLifecycle()
    val isSessionActive by settingsViewModel.isSessionActive.collectAsStateWithLifecycle()
    val engineStatus by settingsViewModel.engineRuntimeStatus.collectAsStateWithLifecycle()
    val loggedInUsername = remember(isLoggedIn) { settingsViewModel.getLoggedInUsername() }

    LaunchedEffect(Unit) {
        settingsViewModel.refreshLoginState()
    }

    var cacheSizeFormatted by remember { mutableStateOf("Calculating...") }
    var isClearingCache by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }

    val refreshCacheSize: () -> Unit = {
        coroutineScope.launch(Dispatchers.IO) {
            val totalBytes = calculateTotalCacheSize(context)
            val formatted = formatByteSize(totalBytes)
            withContext(Dispatchers.Main) {
                cacheSizeFormatted = formatted
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshCacheSize()
    }

    ExpressiveSettingsScaffold(
        title = "Settings",
        showBackButton = true,
        onBackClick = onNavigateBack
    ) { scaffoldPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Session / Account Status Hero Card
            SettingsSessionHeroCard(
                isLoggedIn = isLoggedIn,
                username = loggedInUsername
            )

            // 1. Core Group
            ExpressiveSettingsGroup(title = "Core") {
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Downloads & Media",
                        subtitle = "Quality presets, share-link behavior & filename tags",
                        icon = Icons.Default.Download,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = onNavigateToDownloadMediaSettings
                    )
                }
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Storage & Filenames",
                        subtitle = "Save directories, filename templates & presets",
                        icon = Icons.Default.FolderOpen,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        iconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = onNavigateToStorageSettings
                    )
                }
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "WhatsApp Status Saver",
                        subtitle = "View and save WhatsApp image & video statuses",
                        icon = Icons.Default.PhotoLibrary,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = onNavigateToWhatsAppSaver
                    )
                }
            }

            // 2. Engine & Performance Group (always enabled)
            ExpressiveSettingsGroup(title = "Engine & Performance") {
                item { shape ->
                    val engineBadge = when {
                        engineStatus.needsRestart -> "Restart Needed"
                        engineStatus.isDynamicActive && engineStatus.nativeEngineActive ->
                            "v${engineStatus.activeLoadedVersionInMemory} - C++17"
                        engineStatus.isDynamicActive ->
                            "v${engineStatus.activeLoadedVersionInMemory}"
                        engineStatus.nativeEngineActive -> "C++17"
                        else -> "Built-in"
                    }
                    ExpressiveSettingsRow(
                        title = "Extractor Engine & Diagnostics",
                        subtitle = "Dynamic .dex updates, C++17 native engine & live testing lab",
                        icon = Icons.Default.Build,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        badgeText = engineBadge,
                        enabled = true,
                        onClick = onNavigateToEngineSettings
                    )
                }
            }

            // 3. Appearance Group
            ExpressiveSettingsGroup(title = "Appearance") {
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Appearance & Themes",
                        subtitle = "Dynamic color, palettes, AMOLED & blur effects",
                        icon = Icons.Default.Palette,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = onNavigateToAppearance
                    )
                }
            }

            // 4. Account & Safety Group
            ExpressiveSettingsGroup(title = "Account & Safety") {
                item { shape ->
                    ExpressiveSwitchRow(
                        title = "Account Mode",
                        subtitle = if (isSessionActive) {
                            "Use saved session cookies for private/authenticated posts"
                        } else {
                            "Public-only extraction (session cookies paused)"
                        },
                        icon = Icons.Default.AccountCircle,
                        checked = isSessionActive,
                        onCheckedChange = { enabled ->
                            settingsViewModel.toggleSessionActive(enabled)
                        },
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Sessions & Accounts",
                        subtitle = "Manage Instagram & Facebook browser sessions",
                        icon = Icons.Default.AccountCircle,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = onNavigateToSessions
                    )
                }
                item { shape ->
                    val securitySubtitle = if (isLoggedIn) {
                        "Download throttling limits & quota statistics"
                    } else {
                        "Account-dependent: sign in to configure safety limits"
                    }
                    ExpressiveSettingsRow(
                        title = "Security & Rate Limits",
                        subtitle = securitySubtitle,
                        icon = Icons.Default.Security,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.errorContainer,
                        iconColor = MaterialTheme.colorScheme.onErrorContainer,
                        badgeText = if (isLoggedIn) "Protected" else "Account Only",
                        enabled = isLoggedIn,
                        onClick = onNavigateToSecurityLimits
                    )
                }
                item { shape ->
                    val networkSubtitle = if (isLoggedIn) {
                        "Custom user-agent, app ID, timeouts & jitter"
                    } else {
                        "Account-dependent: sign in to customize network headers"
                    }
                    ExpressiveSettingsRow(
                        title = "Advanced Account Settings",
                        subtitle = networkSubtitle,
                        icon = Icons.Default.Dns,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        badgeText = if (isLoggedIn) "Available" else "Account Only",
                        enabled = isLoggedIn,
                        onClick = onNavigateToAdvancedSettings
                    )
                }
            }

            // 5. Data & Maintenance Group
            ExpressiveSettingsGroup(title = "Data & Maintenance") {
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Clear Application Cache",
                        subtitle = "Frees thumbnail previews & temporary files",
                        icon = Icons.Default.Delete,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.errorContainer,
                        iconColor = MaterialTheme.colorScheme.onErrorContainer,
                        badgeText = cacheSizeFormatted,
                        onClick = { showClearCacheDialog = true }
                    )
                }
            }

            // 6. Info Group
            ExpressiveSettingsGroup(title = "Info") {
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "Privacy Policy",
                        subtitle = "View VedInsta privacy conditions and terms",
                        icon = Icons.Default.Shield,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = onNavigateToPrivacyPolicy
                    )
                }
                item { shape ->
                    ExpressiveSettingsRow(
                        title = "About VedInsta",
                        subtitle = "Version, developer details & licenses",
                        icon = Icons.Default.Info,
                        shape = shape,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = onNavigateToAbout
                    )
                }
            }

            SettingsAppFooter()

            Spacer(modifier = Modifier.height(contentPadding.calculateBottomPadding() + 24.dp))
        }
    }

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { if (!isClearingCache) showClearCacheDialog = false },
            icon = {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(MaterialTheme.colorScheme.errorContainer, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(24.dp)
                    )
                }
            },
            title = {
                Text(
                    text = "Clear Application Cache?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Current cache size: $cacheSizeFormatted",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "This will delete temporary preview thumbnails and network cache. Downloaded files in your device gallery will NOT be affected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isClearingCache) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Clearing cache...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isClearingCache = true
                        performClearCache(
                            context = context,
                            scope = coroutineScope,
                            onComplete = {
                                isClearingCache = false
                                showClearCacheDialog = false
                                refreshCacheSize()
                            }
                        )
                    },
                    enabled = !isClearingCache,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Clear Now")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearCacheDialog = false },
                    enabled = !isClearingCache
                ) {
                    Text("Cancel")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(24.dp)
        )
    }
}

@Composable
private fun SettingsSessionHeroCard(
    isLoggedIn: Boolean,
    username: String?
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (isLoggedIn) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            }
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (isLoggedIn) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(
                        color = if (isLoggedIn) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isLoggedIn) Icons.Default.CheckCircle else Icons.Default.AccountCircle,
                    contentDescription = null,
                    tint = if (isLoggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isLoggedIn && !username.isNullOrBlank()) "@$username" else "Public Mode Active",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (isLoggedIn) {
                        "Authenticated session active for private posts & stories"
                    } else {
                        "Extracting public posts & reels without login"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsAppFooter() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "VedInsta",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "100% Native Media Downloader",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        )
    }
}

private fun calculateTotalCacheSize(context: Context): Long {
    var total = getFolderSize(context.cacheDir)
    context.externalCacheDir?.let { total += getFolderSize(it) }
    return total
}

private fun getFolderSize(file: File?): Long {
    if (file == null || !file.exists()) return 0L
    if (!file.isDirectory) return file.length()
    return file.listFiles()?.sumOf { getFolderSize(it) } ?: 0L
}

private fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
        .coerceIn(0, units.lastIndex)
    return DecimalFormat("#,##0.#").format(bytes / Math.pow(1024.0, digitGroups.toDouble())) +
        " " + units[digitGroups]
}

private fun performClearCache(
    context: Context,
    scope: CoroutineScope,
    onComplete: () -> Unit
) {
    scope.launch(Dispatchers.IO) {
        try {
            deleteDir(context.cacheDir)
            context.externalCacheDir?.let { deleteDir(it) }
        } catch (_: Exception) {
            // Ignored
        }
        withContext(Dispatchers.Main) {
            Toast.makeText(context, "Cache cleared", Toast.LENGTH_SHORT).show()
            onComplete()
        }
    }
}

private fun deleteDir(dir: File?): Boolean {
    if (dir == null || !dir.exists()) return false
    if (dir.isDirectory) {
        dir.listFiles()?.forEach { child ->
            deleteDir(child)
        }
    }
    return dir.delete()
}
