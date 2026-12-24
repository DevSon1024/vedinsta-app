package com.devson.vedinsta.ui.screen.setting

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.devson.vedinsta.plugin.EngineUpdateStage
import com.devson.vedinsta.plugin.buttonLabel
import com.devson.vedinsta.plugin.isBusy
import com.devson.vedinsta.ui.navigation.NavTransitions
import com.devson.vedinsta.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EngineSettingsScreen(
    onNavigateBack: () -> Unit,
    settingsViewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    val runtimeStatus by settingsViewModel.engineRuntimeStatus.collectAsStateWithLifecycle()
    val engineVersionCode by settingsViewModel.engineVersionCode.collectAsStateWithLifecycle()
    val engineVersionName by settingsViewModel.engineVersionName.collectAsStateWithLifecycle()
    val isCheckingUpdate by settingsViewModel.isCheckingEngineUpdate.collectAsStateWithLifecycle()
    val isInstallingUpdate by settingsViewModel.isInstallingEngineUpdate.collectAsStateWithLifecycle()
    val availableUpdate by settingsViewModel.availableEngineUpdate.collectAsStateWithLifecycle()
    val engineStatusMessage by settingsViewModel.engineStatusMessage.collectAsStateWithLifecycle()
    val engineUpdateStage by settingsViewModel.engineUpdateStage.collectAsStateWithLifecycle()

    val isRunningSelfTest by settingsViewModel.isRunningSelfTest.collectAsStateWithLifecycle()
    val selfTestResults by settingsViewModel.selfTestResults.collectAsStateWithLifecycle()
    val isDryRunTesting by settingsViewModel.isDryRunTesting.collectAsStateWithLifecycle()
    val dryRunResult by settingsViewModel.dryRunResult.collectAsStateWithLifecycle()

    val tokens = rememberSettingsSurfaceTokens()
    var dryRunUrl by remember { mutableStateOf("") }

    ExpressiveSettingsScaffold(
        title = "Extractor Engine & Diagnostics",
        onBackClick = onNavigateBack
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Active Engine Status Dashboard
            val pillText = when {
                runtimeStatus.needsRestart ->
                    "Restart Required to Activate v${runtimeStatus.installedVersionOnDisk}"
                runtimeStatus.isDynamicActive ->
                    "Dynamic Engine v${runtimeStatus.activeLoadedVersionInMemory} (Active)"
                else ->
                    "Built-in Fallback"
            }

            val pillContainerColor = when {
                runtimeStatus.needsRestart -> MaterialTheme.colorScheme.errorContainer
                runtimeStatus.isDynamicActive -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.secondaryContainer
            }

            val pillContentColor = when {
                runtimeStatus.needsRestart -> MaterialTheme.colorScheme.onErrorContainer
                runtimeStatus.isDynamicActive -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSecondaryContainer
            }

            ExpressiveSettingsCard(
                containerColor = tokens.cardContainer
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Runtime Status",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = pillContainerColor
                        ) {
                            Text(
                                text = pillText,
                                color = pillContentColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    StatusMetricRow(
                        label = "Installed on Disk",
                        value = if (runtimeStatus.installedVersionOnDisk > 0) {
                            val namePart = runtimeStatus.installedVersionName.takeIf { it.isNotBlank() }
                                ?.let { " ($it)" }.orEmpty()
                            "v${runtimeStatus.installedVersionOnDisk}$namePart"
                        } else {
                            "None (Using Built-in)"
                        }
                    )
                    StatusMetricRow(
                        label = "Loaded in Memory",
                        value = if (runtimeStatus.activeLoadedVersionInMemory > 0) {
                            "v${runtimeStatus.activeLoadedVersionInMemory}"
                        } else {
                            "Built-in (v0)"
                        }
                    )
                    StatusMetricRow(
                        label = "ClassLoader",
                        value = runtimeStatus.classLoaderName
                    )
                    StatusMetricRow(
                        label = "Native Engine (C++17)",
                        value = if (runtimeStatus.nativeEngineActive) "Active (C++17)" else "Fallback (Kotlin)",
                        highlight = runtimeStatus.nativeEngineActive
                    )

                    runtimeStatus.lastLoadError?.takeIf { it.isNotBlank() }?.let { err ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = "Last Load Error: $err",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            // Restart Warning Banner when installedVersionOnDisk != activeLoadedVersionInMemory
            if (runtimeStatus.needsRestart) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "Dynamic Engine v${runtimeStatus.installedVersionOnDisk} is installed on disk but not active in memory yet.",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Button(
                            onClick = {
                                val launchIntent = context.packageManager
                                    .getLaunchIntentForPackage(context.packageName)
                                if (launchIntent?.component != null) {
                                    val restartIntent = Intent.makeRestartActivityTask(launchIntent.component)
                                    context.startActivity(restartIntent)
                                    Runtime.getRuntime().exit(0)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.RestartAlt, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Restart App Now", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 2. Update Controls Card
            ExpressiveSettingsCard(
                containerColor = tokens.cardContainer
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Engine Updates",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    val currentLabel = if (engineVersionCode > 0) {
                        val suffix = engineVersionName.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                        "Engine v$engineVersionCode$suffix"
                    } else {
                        "Built-in Fallback (v0)"
                    }
                    StatusMetricRow(label = "Installed Version", value = currentLabel)

                    engineStatusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                        Text(
                            text = msg,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val isBusy = engineUpdateStage.isBusy || isCheckingUpdate || isInstallingUpdate
                    val isSuccessStage = engineUpdateStage is EngineUpdateStage.Completed ||
                        engineUpdateStage is EngineUpdateStage.UpToDate

                    Button(
                        onClick = { settingsViewModel.checkForEngineUpdates() },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .animateContentSize(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isSuccessStage) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            contentColor = if (isSuccessStage) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimary
                            },
                            disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val leadingKey = when {
                                engineUpdateStage is EngineUpdateStage.DownloadingDex &&
                                    (engineUpdateStage as EngineUpdateStage.DownloadingDex).progress != null -> 1
                                isBusy -> 2
                                isSuccessStage -> 3
                                else -> 0
                            }
                            AnimatedContent(
                                targetState = leadingKey,
                                transitionSpec = {
                                    (scaleIn(
                                        initialScale = 0.78f,
                                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                    ) + fadeIn(tween(180))) togetherWith
                                        (scaleOut(
                                            targetScale = 0.78f,
                                            animationSpec = tween(140)
                                        ) + fadeOut(tween(140)))
                                },
                                label = "EngineUpdateLeadingIcon"
                            ) { stateKey ->
                                when (stateKey) {
                                    1 -> {
                                        val rawProgress = (engineUpdateStage as? EngineUpdateStage.DownloadingDex)?.progress ?: 0f
                                        val animatedProgress by animateFloatAsState(
                                            targetValue = rawProgress,
                                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                            label = "DexDownloadProgress"
                                        )
                                        ContainedLoadingIndicator(
                                            progress = { animatedProgress },
                                            modifier = Modifier.size(32.dp),
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                    2 -> {
                                        ContainedLoadingIndicator(
                                            modifier = Modifier.size(32.dp),
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                    3 -> {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            AnimatedContent(
                                targetState = engineUpdateStage.buttonLabel,
                                transitionSpec = {
                                    ((slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 2 } +
                                        fadeIn(tween(180, easing = NavTransitions.ExpressiveEmphasizedEasing))) togetherWith
                                        (slideOutVertically(tween(150)) { -it / 2 } +
                                            fadeOut(tween(140))))
                                        .using(SizeTransform(clip = false))
                                },
                                label = "EngineUpdateButtonLabel"
                            ) { labelText ->
                                Text(
                                    text = labelText,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (engineVersionCode > 0 || runtimeStatus.installedVersionOnDisk > 0) {
                        OutlinedButton(
                            onClick = { settingsViewModel.resetExtractorEngine() },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Reset to Built-in Engine", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 3. Engine Testing Area: Automated Self-Test Suite
            ExpressiveSettingsCard(
                containerColor = tokens.cardContainer
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Science,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Engine Testing Area - Self-Test Suite",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Button(
                        onClick = { settingsViewModel.runEngineSelfTest() },
                        enabled = !isRunningSelfTest,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isRunningSelfTest) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Running Self-Test...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Run Self-Test", fontWeight = FontWeight.Bold)
                        }
                    }

                    selfTestResults.forEach { check ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = tokens.nestedContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (check.passed) Icons.Default.CheckCircle else Icons.Default.Error,
                                    contentDescription = null,
                                    tint = if (check.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = check.name,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp
                                        )
                                        Text(
                                            text = "${check.latencyMs} ms",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = check.detail,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Live URL Dry-Run Tester
            ExpressiveSettingsCard(
                containerColor = tokens.cardContainer
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Live URL Dry-Run Tester",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Text(
                        text = "Paste any public Instagram or Facebook URL to test extraction without downloading files or writing to history.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = dryRunUrl,
                        onValueChange = { dryRunUrl = it },
                        label = { Text("Instagram or Facebook URL") },
                        placeholder = { Text("https://www.instagram.com/p/...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    )

                    Button(
                        onClick = { settingsViewModel.testExtractUrl(dryRunUrl) },
                        enabled = dryRunUrl.isNotBlank() && !isDryRunTesting,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isDryRunTesting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Testing Extraction...", fontWeight = FontWeight.Bold)
                        } else {
                            Text("Test Extract", fontWeight = FontWeight.Bold)
                        }
                    }

                    dryRunResult?.let { res ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = tokens.nestedContainer
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (res.success) Icons.Default.CheckCircle else Icons.Default.Error,
                                        contentDescription = null,
                                        tint = if (res.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (res.success) "Extraction Succeeded" else "Extraction Failed",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = if (res.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                }
                                StatusMetricRow(label = "Platform", value = res.detectedPlatform)
                                StatusMetricRow(label = "Engine Used", value = res.engineUsed)
                                StatusMetricRow(label = "Latency", value = "${res.extractionTimeMs} ms")
                                res.author?.let { StatusMetricRow(label = "Author", value = it) }
                                res.mediaSummary?.let { StatusMetricRow(label = "Media", value = it) }
                                res.errorMessage?.let { err ->
                                    Text(
                                        text = err,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    availableUpdate?.let { release ->
        AlertDialog(
            onDismissRequest = { settingsViewModel.dismissAvailableEngineUpdate() },
            title = {
                Text(
                    text = "Engine Update v${release.versionCode} (${release.versionName})",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = release.changelog.ifBlank {
                        "A newer extractor engine update is available."
                    }
                )
            },
            confirmButton = {
                Button(onClick = { settingsViewModel.installEngineUpdate(release) }) {
                    Text("Install Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { settingsViewModel.dismissAvailableEngineUpdate() }) {
                    Text("Later")
                }
            }
        )
    }
}

@Composable
private fun StatusMetricRow(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}
