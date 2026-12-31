package com.devson.vedinsta.ui.navigation

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.livedata.observeAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.star
import com.devson.vedinsta.database.DownloadedPost
import com.devson.vedinsta.ui.*
import com.devson.vedinsta.viewmodel.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.compose.foundation.pager.rememberPagerState
import com.devson.vedinsta.database.NotificationType
import com.devson.vedinsta.ui.screen.FacebookLoginScreen
import com.devson.vedinsta.ui.screen.InstagramLoginScreen
import com.devson.vedinsta.ui.screen.MediaSelectionCarouselScreen
import com.devson.vedinsta.ui.screen.NotificationsScreen
import com.devson.vedinsta.ui.screen.postview.PostViewScreen
import com.devson.vedinsta.ui.screen.WhatsAppStatusViewScreen
import com.devson.vedinsta.ui.screen.setting.AboutScreen
import com.devson.vedinsta.ui.screen.setting.AdvancedSettingsScreen
import com.devson.vedinsta.ui.screen.setting.AppearanceSettingsScreen
import com.devson.vedinsta.ui.screen.setting.DownloadMediaSettingsScreen
import com.devson.vedinsta.ui.screen.setting.EngineSettingsScreen
import com.devson.vedinsta.ui.screen.setting.PrivacyPolicyScreen
import com.devson.vedinsta.ui.screen.setting.SecurityLimitsScreen
import com.devson.vedinsta.ui.screen.setting.SettingsScreen
import com.devson.vedinsta.ui.screen.setting.StorageSettingsScreen
import com.devson.vedinsta.ui.theme.appSurfaces

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(
    authViewModel: InstagramAuthViewModel,
    extractionViewModel: MediaExtractionViewModel,
    mainViewModel: MainViewModel,
    notificationViewModel: NotificationViewModel,
    settingsViewModel: SettingsViewModel,
    whatsAppViewModel: WhatsAppViewModel,
    intent: Intent?,
    onThemeChanged: (Int) -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val pagerState = rememberPagerState(pageCount = { 5 })
    val currentMainPage by remember { derivedStateOf { pagerState.currentPage } }
    val scope = rememberCoroutineScope()

    var gridColumnCount by remember { mutableStateOf(settingsViewModel.gridColumnCount) }
    var isListView by remember { mutableStateOf(settingsViewModel.isListView) }
    var showViewSettingsSheet by remember { mutableStateOf(false) }
    val viewSettingsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val extractionState by extractionViewModel.extractionState.collectAsStateWithLifecycle()
    val extractionStage by extractionViewModel.extractionStage.collectAsStateWithLifecycle()
    val duplicateLinkState by extractionViewModel.duplicateLinkState.collectAsStateWithLifecycle()
    val showRateLimitDialog by extractionViewModel.showRateLimitDialog.collectAsStateWithLifecycle()
    val showAuthRequiredDialog by extractionViewModel.showAuthRequiredDialog.collectAsStateWithLifecycle()
    val authDialogState by extractionViewModel.authDialogState.collectAsStateWithLifecycle()
    val facebookAuthDialogState by extractionViewModel.facebookAuthDialogState.collectAsStateWithLifecycle()
    val privateOrUnavailableMessage by extractionViewModel.privateOrUnavailableMessage.collectAsStateWithLifecycle()
    val isVpnActive by mainViewModel.isVpnActive.collectAsStateWithLifecycle()
    val isNetworkChanged by mainViewModel.isNetworkChanged.collectAsStateWithLifecycle()
    val authState by authViewModel.authState.collectAsStateWithLifecycle()
    val isSessionActive = authState is InstagramAuthState.LoggedIn

    val isLegalNoticeAccepted by settingsViewModel.isLegalNoticeAccepted.collectAsStateWithLifecycle()
    val navBarTransparent by settingsViewModel.isNavBarTransparent.collectAsStateWithLifecycle()
    val isBottomNavVisible by settingsViewModel.isBottomNavVisible.collectAsStateWithLifecycle()
    val isExpandedScreen = LocalConfiguration.current.screenWidthDp >= 600

    val favoritePostIds by mainViewModel.favoritePostIds.collectAsStateWithLifecycle()
    val isFavoriteHelper = { postId: String -> favoritePostIds.contains(postId) }
    val toggleFavoriteHelper: (String) -> Unit = { postId ->
        mainViewModel.toggleFavorite(postId)
    }

    val mediaRouter = remember(context) { com.devson.vedinsta.repository.UnifiedMediaRouter.createDefault(context) }
    val onFabAction: () -> Unit = {
        if (extractionState !is ExtractionState.Loading) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboard.primaryClip
            val rawText = clip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
            val detectedPlatform = if (rawText.isNotEmpty()) {
                mediaRouter.detectPlatform(rawText)
            } else {
                com.devson.vedinsta.core.contract.MediaPlatform.UNKNOWN
            }
            if (detectedPlatform != com.devson.vedinsta.core.contract.MediaPlatform.UNKNOWN) {
                extractionViewModel.extractMedia(rawText, authViewModel)
            } else {
                Toast.makeText(context, "Please copy an Instagram or Facebook link first!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler(enabled = currentRoute != Screen.MainPager.route || currentMainPage > 0) {
        if (currentRoute == Screen.MainPager.route) {
            scope.launch { pagerState.animateScrollToPage(0) }
        } else {
            navController.popBackStack()
        }
    }

    LaunchedEffect(intent) {
        if (intent?.getBooleanExtra("OPEN_LOGIN", false) == true) {
            navController.navigate(Screen.Login.route)
            intent?.removeExtra("OPEN_LOGIN")
        }
        val url = intent?.getStringExtra("POST_URL") ?: intent?.getStringExtra("instagram_url")
        if (!url.isNullOrEmpty()) {
            com.devson.vedinsta.notification.VedInstaNotificationManager.getInstance(context).cancelMultipleContentNotification()
            extractionViewModel.extractMedia(url, authViewModel)
            intent?.removeExtra("POST_URL")
            intent?.removeExtra("instagram_url")
        }
    }

    LaunchedEffect(extractionState) {
        when (val state = extractionState) {
            is ExtractionState.Success -> {
                val extractedPost = state.extractedPost
                if (extractedPost.mediaList.size > 1) {
                    navController.navigate(Screen.DownloaderDetails.route)
                } else {
                    extractionViewModel.downloadSelected(extractedPost, extractionViewModel.lastExtractedUrl, settingsViewModel.userQualityPreference)
                    Toast.makeText(context, "Download started!", Toast.LENGTH_SHORT).show()
                    extractionViewModel.reset()
                }
            }
            is ExtractionState.Error -> {
                val msg = state.message
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                extractionViewModel.reset()
            }
            else -> {}
        }
    }

    Scaffold(
        topBar = {
            if (currentRoute != Screen.PostView.route &&
                currentRoute != Screen.Login.route &&
                currentRoute != Screen.Settings.route &&
                currentRoute != Screen.About.route &&
                currentRoute != Screen.PrivacyPolicy.route &&
                currentRoute != Screen.SecurityLimits.route &&
                currentRoute != Screen.Appearance.route &&
                currentRoute != Screen.DownloaderDetails.route &&
                currentRoute != Screen.AdvancedSettings.route &&
                currentRoute != Screen.StorageSettings.route &&
                currentRoute != Screen.EngineSettings.route &&
                currentRoute != Screen.DownloadMediaSettings.route &&
                currentRoute != Screen.WhatsAppStatusView.route) {

                VedInstaTopAppBar(
                    title = if (currentRoute == Screen.MainPager.route) {
                        when (currentMainPage) {
                            0 -> "Home"
                            1 -> "History"
                            2 -> "Favorites"
                            3 -> "WA Status"
                            4 -> "Sessions"
                            else -> "VedInsta"
                        }
                    } else {
                        when (currentRoute) {
                            Screen.Settings.route -> "Settings"
                            Screen.About.route -> "About"
                            Screen.Notifications.route -> "Notifications"
                            Screen.PrivacyPolicy.route -> "Privacy Policy"
                            else -> "VedInsta"
                        }
                    },
                    showBackButton = currentRoute != Screen.MainPager.route,
                    onBackClick = { navController.popBackStack() },
                    containerColor = MaterialTheme.appSurfaces.pageBackground,
                    actions = {
                        if (currentRoute == Screen.MainPager.route) {
                            if (currentMainPage == 0) {
                                NotificationBadge(
                                    notificationViewModel = notificationViewModel,
                                    onClick = {
                                        notificationViewModel.markAllAsRead()
                                        navController.navigate(Screen.Notifications.route)
                                    }
                                )

                                IconButton(
                                    onClick = { navController.navigateSafely(Screen.Settings.route) },
                                    modifier = Modifier.padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Settings",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else if (currentMainPage == 1 || currentMainPage == 2) {
                                IconButton(onClick = { showViewSettingsSheet = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = "View Settings",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { navController.navigateSafely(Screen.Settings.route) },
                                    modifier = Modifier.padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Settings",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else if (currentMainPage == 3 || currentMainPage == 4) {
                                IconButton(
                                    onClick = { navController.navigateSafely(Screen.Settings.route) },
                                    modifier = Modifier.padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Settings",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (!isExpandedScreen && isBottomNavVisible && currentRoute == Screen.MainPager.route) {
                CapsuleNavigationBar(
                    currentMainPage = currentMainPage,
                    onPageSelected = { page ->
                        scope.launch { pagerState.animateScrollToPage(page) }
                    },
                    isNavBarTransparent = navBarTransparent
                )
            }
        },
        floatingActionButton = {
            if (currentRoute == Screen.MainPager.route && currentMainPage == 0) {
                ExpressiveActionFab(
                    extractionStage = extractionStage,
                    onClick = onFabAction
                )
            }
        },
        containerColor = MaterialTheme.appSurfaces.pageBackground
    ) { paddingValues ->
        val applyPadding = currentRoute != Screen.PostView.route &&
            currentRoute != Screen.Login.route &&
            currentRoute != Screen.Settings.route &&
            currentRoute != Screen.About.route &&
            currentRoute != Screen.PrivacyPolicy.route &&
            currentRoute != Screen.SecurityLimits.route &&
            currentRoute != Screen.Appearance.route &&
            currentRoute != Screen.DownloaderDetails.route &&
            currentRoute != Screen.AdvancedSettings.route &&
            currentRoute != Screen.StorageSettings.route &&
            currentRoute != Screen.EngineSettings.route &&
            currentRoute != Screen.DownloadMediaSettings.route &&
            currentRoute != Screen.WhatsAppStatusView.route
        val screenPadding = if (applyPadding) {
            PaddingValues(
                top = 0.dp,
                bottom = paddingValues.calculateBottomPadding()
            )
        } else {
            PaddingValues(0.dp)
        }
        
        Row(modifier = Modifier.fillMaxSize()) {
            if (isExpandedScreen && isBottomNavVisible && currentRoute == Screen.MainPager.route) {
                NavigationRail(
                    containerColor = MaterialTheme.appSurfaces.navChromeContainer
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    val railItems = listOf(
                        Triple(0, Icons.Default.Home, "Home"),
                        Triple(1, Icons.Default.History, "History"),
                        Triple(2, Icons.Default.Favorite, "Favorites"),
                        Triple(3, Icons.Default.Download, "WA Status"),
                        Triple(4, Icons.Default.AccountBox, "Sessions")
                    )
                    railItems.forEach { (pageIndex, icon, label) ->
                        val selected = currentMainPage == pageIndex
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.12f else 1.0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "railIconScale"
                        )
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                scope.launch { pagerState.animateScrollToPage(pageIndex) }
                            },
                            icon = {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = label,
                                    modifier = Modifier.scale(iconScale)
                                )
                            },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(
                        top = if (applyPadding) paddingValues.calculateTopPadding() else 0.dp,
                        bottom = 0.dp
                    )
            ) {
                NavHost(
                    navController = navController,
                    startDestination = Screen.MainPager.route,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = { NavTransitions.sharedAxisXEnter },
                    exitTransition = { NavTransitions.sharedAxisXExit },
                    popEnterTransition = { NavTransitions.sharedAxisXPopEnter },
                    popExitTransition = { NavTransitions.sharedAxisXPopExit }
                ) {
                composable(Screen.MainPager.route) {
                    MainPagerScreen(
                        pagerState = pagerState,
                        mainViewModel = mainViewModel,
                        authViewModel = authViewModel,
                        whatsAppViewModel = whatsAppViewModel,
                        settingsViewModel = settingsViewModel,
                        gridColumnCount = gridColumnCount,
                        onGridColumnsChanged = { cols ->
                            gridColumnCount = cols
                            scope.launch(Dispatchers.IO) {
                                settingsViewModel.gridColumnCount = cols
                            }
                        },
                        isListView = isListView,
                        onListViewChanged = { listMode ->
                            settingsViewModel.isListView = listMode
                            isListView = listMode
                        },
                        isFavorite = isFavoriteHelper,
                        onToggleFavorite = toggleFavoriteHelper,
                        onFabAction = onFabAction,
                        extractionStage = extractionStage,
                        onCancelExtraction = { extractionViewModel.cancelActiveExtraction() },
                        onExtractUrl = { url ->
                            extractionViewModel.extractMedia(url, authViewModel)
                        },
                        onPostClick = { post ->
                            navController.navigateSafely(Screen.PostView.createRoute(post.postId))
                        },
                        onNavigateToWhatsAppStatus = { index ->
                            navController.navigateSafely(Screen.WhatsAppStatusView.createRoute(index))
                        },
                        onNavigateToLogin = {
                            navController.navigateSafely(Screen.Login.route)
                        },
                        onNavigateToFacebookLogin = {
                            navController.navigateSafely(Screen.FacebookLogin.route)
                        },
                        onNavigateToSecurityLimits = {
                            navController.navigateSafely(Screen.SecurityLimits.route)
                        },
                        contentPadding = screenPadding
                    )
                }
                composable(
                    route = Screen.DownloaderDetails.route,
                    enterTransition = { NavTransitions.mediaViewerEnter },
                    exitTransition = { NavTransitions.mediaViewerExit },
                    popEnterTransition = { NavTransitions.mediaViewerPopEnter },
                    popExitTransition = { NavTransitions.mediaViewerPopExit }
                ) {
                    MediaSelectionCarouselScreen(
                        authViewModel = authViewModel,
                        extractionViewModel = extractionViewModel,
                        settingsViewModel = settingsViewModel,
                        onNavigateBack = {
                            extractionViewModel.reset()
                            navController.popBackStack()
                        },
                        onNavigateToNotifications = {
                            extractionViewModel.reset()
                            navController.navigate(Screen.Notifications.route) {
                                popUpTo(Screen.MainPager.route)
                            }
                            notificationViewModel.markAllAsRead()
                        }
                    )
                }
                composable(
                    route = Screen.Login.route,
                    enterTransition = { NavTransitions.fadeThroughEnter },
                    exitTransition = { NavTransitions.fadeThroughExit },
                    popEnterTransition = { NavTransitions.fadeThroughPopEnter },
                    popExitTransition = { NavTransitions.fadeThroughPopExit }
                ) {
                    InstagramLoginScreen(
                        authViewModel = authViewModel,
                        onBackClick = { navController.popBackStack() }
                    )
                    val authState by authViewModel.authState.collectAsStateWithLifecycle()
                    LaunchedEffect(authState) {
                        if (authState is InstagramAuthState.LoggedIn) {
                            navController.popBackStack()
                        }
                    }
                }
                composable(
                    route = Screen.FacebookLogin.route,
                    enterTransition = { NavTransitions.fadeThroughEnter },
                    exitTransition = { NavTransitions.fadeThroughExit },
                    popEnterTransition = { NavTransitions.fadeThroughPopEnter },
                    popExitTransition = { NavTransitions.fadeThroughPopExit }
                ) {
                    FacebookLoginScreen(
                        onBackClick = { navController.popBackStack() },
                        onLoginSuccess = { navController.popBackStack() }
                    )
                }
                composable(Screen.Settings.route) {
                    SettingsScreen(
                        settingsViewModel = settingsViewModel,
                        onNavigateBack = { navController.popBackStack() },
                        onNavigateToAbout = { navController.navigateSafely(Screen.About.route) },
                        onNavigateToAppearance = { navController.navigateSafely(Screen.Appearance.route) },
                        onNavigateToPrivacyPolicy = { navController.navigateSafely(Screen.PrivacyPolicy.route) },
                        onNavigateToAdvancedSettings = { navController.navigateSafely(Screen.AdvancedSettings.route) },
                        onNavigateToSecurityLimits = { navController.navigateSafely(Screen.SecurityLimits.route) },
                        onNavigateToStorageSettings = { navController.navigateSafely(Screen.StorageSettings.route) },
                        onNavigateToEngineSettings = { navController.navigateSafely(Screen.EngineSettings.route) },
                        onNavigateToDownloadMediaSettings = { navController.navigateSafely(Screen.DownloadMediaSettings.route) },
                        onNavigateToSessions = {
                            scope.launch { pagerState.animateScrollToPage(4) }
                            navController.popBackStack(Screen.MainPager.route, inclusive = false)
                        },
                        onNavigateToWhatsAppSaver = {
                            scope.launch { pagerState.animateScrollToPage(3) }
                            navController.popBackStack(Screen.MainPager.route, inclusive = false)
                        },
                        onThemeChanged = onThemeChanged,
                        contentPadding = screenPadding
                    )
                }
                composable(Screen.StorageSettings.route) {
                    StorageSettingsScreen(
                        settingsViewModel = settingsViewModel,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
                composable(Screen.EngineSettings.route) {
                    EngineSettingsScreen(
                        onNavigateBack = { navController.popBackStack() },
                        settingsViewModel = settingsViewModel
                    )
                }
                composable(Screen.DownloadMediaSettings.route) {
                    DownloadMediaSettingsScreen(
                        settingsViewModel = settingsViewModel,
                        onNavigateBack = { navController.popBackStack() },
                        onNavigateToStorageSettings = { navController.navigate(Screen.StorageSettings.route) }
                    )
                }
                composable(Screen.AdvancedSettings.route) {
                    AdvancedSettingsScreen(
                        onNavigateBack = { navController.popBackStack() },
                        settingsViewModel = settingsViewModel
                    )
                }
                composable(Screen.Appearance.route) {
                    AppearanceSettingsScreen(
                        onNavigateBack = { navController.popBackStack() },
                        settingsViewModel = settingsViewModel
                    )
                }
                composable(Screen.SecurityLimits.route) {
                    SecurityLimitsScreen(
                        onNavigateBack = { navController.popBackStack() },
                        settingsViewModel = settingsViewModel
                    )
                }
                composable(Screen.About.route) {
                    AboutScreen(onNavigateBack = { navController.popBackStack() })
                }
                composable(Screen.PrivacyPolicy.route) {
                    PrivacyPolicyScreen(onNavigateBack = { navController.popBackStack() })
                }
                composable(Screen.Notifications.route) {
                    val notifications by notificationViewModel.allNotifications.observeAsState(emptyList())
                    LaunchedEffect(Unit) {
                        notificationViewModel.pruneNotifications(settingsViewModel.maxNotificationsLimit)
                    }
                    NotificationsScreen(
                        notifications = notifications,
                        onNotificationClick = { notification ->
                            notificationViewModel.markAsRead(notification.id)
                            if (notification.type == NotificationType.DOWNLOAD_COMPLETED && notification.postId != null) {
                                scope.launch {
                                    val post = mainViewModel.getPostById(notification.postId)
                                    if (post != null) {
                                        navController.navigate(
                                            Screen.PostView.createRoute(
                                                notification.postId
                                            )
                                        )
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "Post files were deleted or moved",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        },
                        onDeleteClick = { id -> notificationViewModel.deleteNotification(id) },
                        onCancelClick = { item -> notificationViewModel.cancelDownload(item) },
                        onRetryClick = { item -> notificationViewModel.retryDownload(item) },
                        settingsViewModel = settingsViewModel,
                        notificationViewModel = notificationViewModel,
                        contentPadding = screenPadding
                    )
                }
                composable(
                    route = Screen.PostView.route,
                    arguments = listOf(navArgument("postId") { type = NavType.StringType }),
                    enterTransition = { NavTransitions.mediaViewerEnter },
                    exitTransition = { NavTransitions.mediaViewerExit },
                    popEnterTransition = { NavTransitions.mediaViewerPopEnter },
                    popExitTransition = { NavTransitions.mediaViewerPopExit }
                ) { backStackEntry ->
                    val postId = backStackEntry.arguments?.getString("postId").orEmpty()
                    var post by remember { mutableStateOf<DownloadedPost?>(null) }
                    
                    LaunchedEffect(postId) {
                        post = mainViewModel.getPostById(postId)
                    }
                    
                    post?.let { loadedPost ->
                        PostViewScreen(
                            post = loadedPost,
                            isFavorite = isFavoriteHelper,
                            onToggleFavorite = toggleFavoriteHelper,
                            onBackClick = { navController.popBackStack() },
                            onDeletePost = { deletedPost ->
                                mainViewModel.deleteDownloadedPost(deletedPost)
                                Toast.makeText(context, "Post deleted", Toast.LENGTH_SHORT).show()
                                navController.popBackStack()
                            }
                        )
                    }
                }
                composable(
                    route = Screen.WhatsAppStatusView.route,
                    arguments = listOf(navArgument("initialIndex") { type = NavType.IntType }),
                    enterTransition = { NavTransitions.mediaViewerEnter },
                    exitTransition = { NavTransitions.mediaViewerExit },
                    popEnterTransition = { NavTransitions.mediaViewerPopEnter },
                    popExitTransition = { NavTransitions.mediaViewerPopExit }
                ) { backStackEntry ->
                    val initialIndex = backStackEntry.arguments?.getInt("initialIndex") ?: 0
                    WhatsAppStatusViewScreen(
                        viewModel = whatsAppViewModel,
                        initialIndex = initialIndex,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }

            // Fresh Install Legal & Account Notice Dialog
            if (!isLegalNoticeAccepted) {
                com.devson.vedinsta.ui.dialog.LegalNoticeDialog(
                    onAccept = {
                        settingsViewModel.acceptLegalNotice()
                    }
                )
            }

            // Duplicate Link Detected Dialog
            when (val state = duplicateLinkState) {
                is com.devson.vedinsta.viewmodel.DuplicateLinkState.Idle -> {}
                is com.devson.vedinsta.viewmodel.DuplicateLinkState.DuplicateFound -> {
                    com.devson.vedinsta.ui.dialog.DuplicateDownloadDialog(
                        sanitizedUrl = state.sanitizedUrl,
                        existingPost = state.existingPost,
                        onDismiss = {
                            extractionViewModel.dismissDuplicateDialog()
                        },
                        onDownloadAgain = {
                            extractionViewModel.downloadAgain(authViewModel)
                        }
                    )
                }
            }

            // 429 Too Many Requests Rate Limit Dialog
            if (showRateLimitDialog) {
                AlertDialog(
                    onDismissRequest = { extractionViewModel.dismissRateLimitDialog() },
                    title = {
                        Text(
                            text = "Too Many Downloads At Once",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    text = {
                        Text(text = "Instagram has asked us to slow down. To keep your account completely safe from flags, Vedinsta will pause downloads for 15 minutes. Please take a short break!")
                    },
                    confirmButton = {
                        TextButton(onClick = { extractionViewModel.dismissRateLimitDialog() }) {
                            Text("OK")
                        }
                    }
                )
            }

            val currentAuthDialogState = authDialogState
            when (currentAuthDialogState) {
                is com.devson.vedinsta.viewmodel.AuthDialogState.Hidden -> {}
                is com.devson.vedinsta.viewmodel.AuthDialogState.RequiresLogin -> {
                    AlertDialog(
                        onDismissRequest = { extractionViewModel.dismissAuthRequiredDialog() },
                        title = {
                            Text(
                                text = "Account Required",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(text = "This post is private or age-restricted. Please sign in to your Instagram account to download this specific content.")
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    extractionViewModel.dismissAuthRequiredDialog()
                                    navController.navigate(Screen.Login.route)
                                }
                            ) {
                                Text("Sign In")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { extractionViewModel.dismissAuthRequiredDialog() }
                            ) {
                                Text("Cancel")
                            }
                        }
                    )
                }
                is com.devson.vedinsta.viewmodel.AuthDialogState.RequiresActivation -> {
                    AlertDialog(
                        onDismissRequest = { extractionViewModel.dismissAuthRequiredDialog() },
                        title = {
                            Text(
                                text = "Private Content Detected",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(text = "This post is private. You have a paused session. Would you like to activate it to download this post?")
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    extractionViewModel.activateSessionAndRetry(extractionViewModel.lastExtractedUrl, authViewModel)
                                }
                            ) {
                                Text("Activate & Retry")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { extractionViewModel.dismissAuthRequiredDialog() }
                            ) {
                                Text("Cancel")
                            }
                        }
                    )
                }
                is com.devson.vedinsta.viewmodel.AuthDialogState.SessionExpired -> {
                    AlertDialog(
                        onDismissRequest = { extractionViewModel.dismissAuthRequiredDialog() },
                        title = {
                            Text(
                                text = "Session Expired or Restricted",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(text = "Your active Instagram session could not access this content. Your session cookie may have expired, or this account may not have permission to view this post.")
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    extractionViewModel.dismissAuthRequiredDialog()
                                    navController.navigate(Screen.Login.route)
                                }
                            ) {
                                Text("Re-sign In")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { extractionViewModel.dismissAuthRequiredDialog() }
                            ) {
                                Text("Cancel")
                            }
                        }
                    )
                }
            }

            privateOrUnavailableMessage?.let { unavailableMsg ->
                AlertDialog(
                    onDismissRequest = { extractionViewModel.dismissPrivateOrUnavailableDialog() },
                    title = {
                        Text(
                            text = "Facebook Post Unavailable",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Text(text = unavailableMsg)
                    },
                    confirmButton = {
                        TextButton(
                            onClick = { extractionViewModel.dismissPrivateOrUnavailableDialog() }
                        ) {
                            Text("OK")
                        }
                    }
                )
            }

            when (facebookAuthDialogState) {
                is com.devson.vedinsta.viewmodel.FacebookAuthDialogState.Hidden -> {}
                is com.devson.vedinsta.viewmodel.FacebookAuthDialogState.RequiresLogin -> {
                    AlertDialog(
                        onDismissRequest = { extractionViewModel.dismissFacebookAuthDialog() },
                        title = {
                            Text(
                                text = "Facebook Login Required",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(
                                text = "Personal profile posts on Facebook require a logged-in Facebook session. Sign in to Facebook to download this post."
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    extractionViewModel.dismissFacebookAuthDialog()
                                    navController.navigate(Screen.FacebookLogin.route)
                                }
                            ) {
                                Text("Sign In to Facebook")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { extractionViewModel.dismissFacebookAuthDialog() }
                            ) {
                                Text("Cancel")
                            }
                        }
                    )
                }
                is com.devson.vedinsta.viewmodel.FacebookAuthDialogState.RequiresActivation -> {
                    AlertDialog(
                        onDismissRequest = { extractionViewModel.dismissFacebookAuthDialog() },
                        title = {
                            Text(
                                text = "Activate Facebook Session",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(
                                text = "This Facebook personal profile post requires login. Your Facebook session is currently paused. Activate it and retry?"
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    extractionViewModel.activateFacebookSessionAndRetry(
                                        extractionViewModel.lastExtractedUrl,
                                        authViewModel
                                    )
                                }
                            ) {
                                Text("Activate & Retry")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { extractionViewModel.dismissFacebookAuthDialog() }
                            ) {
                                Text("Cancel")
                            }
                        }
                    )
                }
            }

            var showVpnWarningDialog by remember { mutableStateOf(false) }
            var showNetworkChangeWarningDialog by remember { mutableStateOf(false) }

            LaunchedEffect(isVpnActive, isSessionActive) {
                if (isSessionActive && isVpnActive) {
                    showVpnWarningDialog = true
                } else {
                    showVpnWarningDialog = false
                }
            }

            LaunchedEffect(isNetworkChanged, isSessionActive) {
                if (isSessionActive && isNetworkChanged) {
                    showNetworkChangeWarningDialog = true
                }
            }

            if (showVpnWarningDialog) {
                AlertDialog(
                    onDismissRequest = { showVpnWarningDialog = false },
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "VPN Warning",
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    title = {
                        Text(
                            text = "VPN Active",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Text(text = "Using a VPN while downloading can sometimes cause Instagram to flag your account. We recommend turning it off for the best safety.")
                    },
                    confirmButton = {
                        TextButton(onClick = { showVpnWarningDialog = false }) {
                            Text("Understand")
                        }
                    }
                )
            }

            if (showNetworkChangeWarningDialog) {
                AlertDialog(
                    onDismissRequest = { 
                        showNetworkChangeWarningDialog = false
                        mainViewModel.resetNetworkChangeWarning()
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Network Change Warning",
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    title = {
                        Text(
                            text = "Network Switched",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Text(text = "We detected a switch in your network connection. Switching networks or VPNs while downloading can look suspicious to Instagram. Please try to stay on a stable connection.")
                    },
                    confirmButton = {
                        TextButton(onClick = { 
                            showNetworkChangeWarningDialog = false
                            mainViewModel.resetNetworkChangeWarning()
                        }) {
                            Text("OK")
                        }
                    }
                )
            }
            }
        }
    }
}

@Composable
fun NotificationBadge(
    notificationViewModel: NotificationViewModel,
    onClick: () -> Unit
) {
    val unreadCount by notificationViewModel.unreadCount.observeAsState(0)
    IconButton(onClick = onClick) {
        Box(modifier = Modifier.wrapContentSize()) {
            Icon(
                imageVector = Icons.Default.Notifications,
                contentDescription = "Notifications",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (unreadCount > 0) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp, y = (-4).dp)
                        .background(MaterialTheme.colorScheme.error, androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (unreadCount > 9) "9+" else unreadCount.toString(),
                        color = MaterialTheme.colorScheme.onError,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = androidx.compose.ui.text.TextStyle(
                            platformStyle = androidx.compose.ui.text.PlatformTextStyle(
                                includeFontPadding = false
                            )
                        )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveActionFab(
    extractionStage: ExtractionStage,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isActiveOrDone = extractionStage.isActive || extractionStage is ExtractionStage.Completed
    val isCompleted = extractionStage is ExtractionStage.Completed

    LaunchedEffect(isCompleted) {
        if (isCompleted) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val morphSpringDp = spring<androidx.compose.ui.unit.Dp>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
    val morphSpringColor = spring<Color>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    val cornerRadius by animateDpAsState(
        targetValue = if (isActiveOrDone) 28.dp else 18.dp,
        animationSpec = morphSpringDp,
        label = "FabCornerMorph"
    )
    val containerColor by animateColorAsState(
        targetValue = if (isActiveOrDone) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.primary
        },
        animationSpec = morphSpringColor,
        label = "FabColorMorph"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && !isActiveOrDone) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "FabPressScale"
    )

    val fabShape = RoundedCornerShape(cornerRadius)

    Surface(
        modifier = modifier
            .height(56.dp)
            .widthIn(min = 56.dp)
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(fabShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = !isActiveOrDone
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        shape = fabShape,
        color = containerColor,
        shadowElevation = if (isActiveOrDone) 4.dp else 6.dp,
        tonalElevation = 0.dp
    ) {
        AnimatedContent(
            targetState = isActiveOrDone,
            transitionSpec = {
                (scaleIn(
                    initialScale = 0.82f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) + fadeIn(tween(180, easing = NavTransitions.ExpressiveEmphasizedEasing))) togetherWith
                    (scaleOut(
                        targetScale = 0.82f,
                        animationSpec = tween(140, easing = NavTransitions.ExpressiveEmphasizedEasing)
                    ) + fadeOut(tween(140, easing = NavTransitions.ExpressiveEmphasizedEasing)))
            },
            label = "ExpressiveFabState"
        ) { active ->
            if (active) {
                Row(
                    modifier = Modifier
                        .height(56.dp)
                        .padding(start = 12.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Done",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        ContainedLoadingIndicator(
                            modifier = Modifier.size(32.dp),
                            containerColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }

                    AnimatedContent(
                        targetState = extractionStage.fabLabel,
                        transitionSpec = {
                            ((slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 2 } +
                                fadeIn(tween(160, easing = NavTransitions.ExpressiveEmphasizedEasing))) togetherWith
                                (slideOutVertically(tween(130)) { -it / 2 } +
                                    fadeOut(tween(110))))
                                .using(SizeTransform(clip = false))
                        },
                        label = "ExpressiveFabTicker"
                    ) { labelText ->
                        Text(
                            text = labelText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier.size(56.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Paste & Download",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }
}

@Composable
fun CapsuleNavigationBar(
    currentMainPage: Int,
    onPageSelected: (Int) -> Unit,
    isNavBarTransparent: Boolean,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.appSurfaces.navChromeContainer,
            tonalElevation = 0.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(32.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val navItems = listOf(
                    Triple(0, Icons.Default.Home, "Home"),
                    Triple(1, Icons.Default.History, "History"),
                    Triple(2, Icons.Default.Favorite, "Favorites"),
                    Triple(3, Icons.Default.Download, "WA Status"),
                    Triple(4, Icons.Default.AccountBox, "Sessions")
                )

                navItems.forEach { (pageIndex, icon, label) ->
                    val isSelected = currentMainPage == pageIndex

                    CapsuleNavItem(
                        selected = isSelected,
                        icon = icon,
                        label = label,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPageSelected(pageIndex)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun CapsuleNavItem(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.15f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "iconScale"
    )

    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
        },
        animationSpec = tween(durationMillis = 200),
        label = "contentColor"
    )

    val pillColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 200),
        label = "pillColor"
    )

    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .width(48.dp)
                    .background(pillColor, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier
                        .size(22.dp)
                        .scale(iconScale)
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = label,
                fontSize = 10.sp,
                maxLines = 1,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor
            )
        }
    }
}
