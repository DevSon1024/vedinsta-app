package com.devson.vedinsta.ui.screen.setting

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devson.vedinsta.nativeengine.NativeEngine
import com.devson.vedinsta.ui.VedInstaTopAppBar
import com.devson.vedinsta.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedSettingsScreen(
    onNavigateBack: () -> Unit,
    settingsViewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    var userAgent by remember { mutableStateOf(settingsViewModel.customUserAgent) }
    var igAppId by remember { mutableStateOf(settingsViewModel.customIgAppId) }
    var acceptLanguage by remember { mutableStateOf(settingsViewModel.acceptLanguage) }
    var xAsbdId by remember { mutableStateOf(settingsViewModel.xAsbdId) }
    var viewportWidth by remember { mutableStateOf(settingsViewModel.viewportWidth) }
    var minJitterDelay by remember { mutableStateOf(settingsViewModel.minJitterDelay.toString()) }
    var maxJitterDelay by remember { mutableStateOf(settingsViewModel.maxJitterDelay.toString()) }

    var timeoutSeconds by remember { mutableFloatStateOf(settingsViewModel.networkTimeoutSeconds.toFloat()) }
    var maxRetries by remember { mutableFloatStateOf(settingsViewModel.maxRetries.toFloat()) }

    var showHelpSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val engineVersionCode by settingsViewModel.engineVersionCode.collectAsState()
    val engineVersionName by settingsViewModel.engineVersionName.collectAsState()
    val isCheckingEngineUpdate by settingsViewModel.isCheckingEngineUpdate.collectAsState()
    val isInstallingEngineUpdate by settingsViewModel.isInstallingEngineUpdate.collectAsState()
    val availableEngineUpdate by settingsViewModel.availableEngineUpdate.collectAsState()
    val engineStatusMessage by settingsViewModel.engineStatusMessage.collectAsState()

    val onResetAction = {
        userAgent = ""
        igAppId = ""
        acceptLanguage = ""
        xAsbdId = ""
        viewportWidth = ""
        minJitterDelay = "3000"
        maxJitterDelay = "8000"
        timeoutSeconds = 15f
        maxRetries = 3f

        settingsViewModel.customUserAgent = ""
        settingsViewModel.customIgAppId = ""
        settingsViewModel.acceptLanguage = ""
        settingsViewModel.xAsbdId = ""
        settingsViewModel.viewportWidth = ""
        settingsViewModel.minJitterDelay = 3000L
        settingsViewModel.maxJitterDelay = 8000L
        settingsViewModel.networkTimeoutSeconds = 15
        settingsViewModel.maxRetries = 3

        Toast.makeText(
            context,
            "Network settings reset to default",
            Toast.LENGTH_SHORT
        ).show()
    }

    Scaffold(
        topBar = {
            VedInstaTopAppBar(
                title = "Advanced Network",
                showBackButton = true,
                onBackClick = onNavigateBack,
                actions = {
                    TextButton(onClick = onResetAction) {
                        Text("Reset Defaults", fontWeight = FontWeight.Bold)
                    }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(scrollState)
                .padding(16.dp)
        ) {
            // Section 1: Network Headers
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Network Headers Override",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )

                IconButton(onClick = { showHelpSheet = true }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = "How to get headers",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Customize client headers to bypass Instagram connection blocks. Leave blank to use default values.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AdvancedSettingsTextField(
                        label = "Custom User-Agent",
                        placeholder = "Instagram 319.0.0.28.119 Android",
                        value = userAgent,
                        onValueChange = {
                            userAgent = it
                            settingsViewModel.customUserAgent = it
                        }
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AdvancedSettingsTextField(
                        label = "Custom X-IG-App-ID",
                        placeholder = "936619743392459",
                        value = igAppId,
                        onValueChange = {
                            igAppId = it
                            settingsViewModel.customIgAppId = it
                        }
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AdvancedSettingsTextField(
                        label = "Custom X-ASBD-ID",
                        placeholder = "198387",
                        value = xAsbdId,
                        onValueChange = {
                            xAsbdId = it
                            settingsViewModel.xAsbdId = it
                        }
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AdvancedSettingsTextField(
                        label = "Custom Accept-Language",
                        placeholder = "en-US,en;q=0.9",
                        value = acceptLanguage,
                        onValueChange = {
                            acceptLanguage = it
                            settingsViewModel.acceptLanguage = it
                        }
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AdvancedSettingsTextField(
                        label = "Custom Viewport-Width",
                        placeholder = "1080",
                        value = viewportWidth,
                        onValueChange = {
                            viewportWidth = it
                            settingsViewModel.viewportWidth = it
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Section 2: Extraction Behavior
            Text(
                text = "Extraction Behavior",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Set random delay bounds (in milliseconds) between extraction queries to prevent rate limits.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AdvancedSettingsTextField(
                        label = "Minimum Jitter Delay (ms)",
                        placeholder = "3000",
                        value = minJitterDelay,
                        onValueChange = { newValue ->
                            val clean = newValue.filter { it.isDigit() }
                            minJitterDelay = clean
                            val delayVal = clean.toLongOrNull() ?: 3000L
                            settingsViewModel.minJitterDelay = delayVal
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AdvancedSettingsTextField(
                        label = "Maximum Jitter Delay (ms)",
                        placeholder = "8000",
                        value = maxJitterDelay,
                        onValueChange = { newValue ->
                            val clean = newValue.filter { it.isDigit() }
                            maxJitterDelay = clean
                            val delayVal = clean.toLongOrNull() ?: 8000L
                            settingsViewModel.maxJitterDelay = delayVal
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Category: Network Tolerances
            Text(
                text = "Network Tolerances",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Network Timeout: ${timeoutSeconds.toInt()}s",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = timeoutSeconds,
                        onValueChange = {
                            timeoutSeconds = it
                            settingsViewModel.networkTimeoutSeconds = it.toInt()
                        },
                        valueRange = 10f..60f,
                        steps = 50
                    )
                    Text(
                        text = "Determines how long connection attempts will wait before timing out.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Text(
                        text = "Maximum Retry Count: ${maxRetries.toInt()}",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = maxRetries,
                        onValueChange = {
                            maxRetries = it
                            settingsViewModel.maxRetries = it.toInt()
                        },
                        valueRange = 1f..10f,
                        steps = 9
                    )
                    Text(
                        text = "Number of times a request will re-attempt automatically on timeout or rate-limiting.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Section 3: Extractor Engine & Native Diagnostics
            Text(
                text = "Extractor Engine",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Current Engine Version",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (engineVersionCode > 0) {
                                val nameSuffix = if (engineVersionName.isNotBlank()) " ($engineVersionName)" else ""
                                "Engine v$engineVersionCode$nameSuffix (Dynamic)"
                            } else {
                                "Built-in Fallback"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (engineVersionCode > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Native Engine",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (NativeEngine.isAvailable) "Active (C++17)" else "Fallback (Kotlin)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (NativeEngine.isAvailable) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            }
                        )
                    }

                    if (!engineStatusMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = engineStatusMessage.orEmpty(),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    val isBusy = isCheckingEngineUpdate || isInstallingEngineUpdate
                    Button(
                        onClick = { settingsViewModel.checkForEngineUpdates() },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isInstallingEngineUpdate) "Installing Update..." else "Checking...",
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Text("Check for Engine Updates", fontWeight = FontWeight.Bold)
                        }
                    }

                    if (engineVersionCode > 0) {
                        Spacer(modifier = Modifier.height(8.dp))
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

            Spacer(modifier = Modifier.height(24.dp))

            OutlinedButton(
                onClick = onResetAction,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Reset to Defaults", fontWeight = FontWeight.Bold)
            }
        }
    }

    availableEngineUpdate?.let { release ->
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

    if (showHelpSheet) {
        ModalBottomSheet(
            onDismissRequest = { showHelpSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Text(
                    text = "How to Extract Custom Headers",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Text(
                    text = "If Instagram limits your downloads, you can bypass constraints by copying header identities directly from your logged-in browser session:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                val steps = listOf(
                    "Open Instagram in a desktop web browser (Chrome, Edge, or Firefox) and log in.",
                    "Press F12 (or right-click -> inspect) to open DevTools, then navigate to the Network tab.",
                    "Refresh the page, then filter request entries by typing 'graphql' in the filter input.",
                    "Select any matching request and navigate to its Headers sub-tab.",
                    "Scroll down to 'Request Headers' and locate the User-Agent and X-IG-App-ID header values.",
                    "Copy those values and paste them into the input fields on this screen."
                )

                steps.forEachIndexed { index, step ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "${index + 1}. ",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = step,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Button(
                    onClick = { showHelpSheet = false },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Got it")
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
fun AdvancedSettingsTextField(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = {
            Text(
                text = placeholder,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
        },
        keyboardOptions = keyboardOptions,
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline
        )
    )
}
