package com.devson.vedinsta.ui.navigation

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.devson.vedinsta.database.DownloadedPost
import com.devson.vedinsta.ui.screen.FavoritesScreen
import com.devson.vedinsta.ui.screen.HistoryScreen
import com.devson.vedinsta.ui.screen.HomeScreen
import com.devson.vedinsta.ui.screen.SessionsScreen
import com.devson.vedinsta.ui.screen.setting.WhatsAppSaverScreen
import com.devson.vedinsta.ui.theme.appSurfaces
import com.devson.vedinsta.viewmodel.ExtractionStage
import com.devson.vedinsta.viewmodel.InstagramAuthViewModel
import com.devson.vedinsta.viewmodel.MainViewModel
import com.devson.vedinsta.viewmodel.SettingsViewModel
import com.devson.vedinsta.viewmodel.WhatsAppViewModel
import kotlinx.coroutines.launch

@Composable
fun MainPagerScreen(
    pagerState: PagerState,
    mainViewModel: MainViewModel,
    authViewModel: InstagramAuthViewModel,
    whatsAppViewModel: WhatsAppViewModel,
    settingsViewModel: SettingsViewModel,
    gridColumnCount: Int,
    onGridColumnsChanged: (Int) -> Unit,
    isListView: Boolean,
    onListViewChanged: (Boolean) -> Unit,
    isFavorite: (String) -> Boolean,
    onToggleFavorite: (String) -> Unit,
    onFabAction: () -> Unit,
    extractionStage: ExtractionStage = ExtractionStage.Idle,
    onCancelExtraction: () -> Unit = {},
    onExtractUrl: (String) -> Unit = {},
    onPostClick: (DownloadedPost) -> Unit,
    onNavigateToWhatsAppStatus: (Int) -> Unit,
    onNavigateToLogin: () -> Unit,
    onNavigateToFacebookLogin: () -> Unit = {},
    onNavigateToSecurityLimits: () -> Unit,
    contentPadding: PaddingValues
) {
    val coroutineScope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    androidx.compose.runtime.LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage == 3) {
            whatsAppViewModel.checkPermission(context)
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.appSurfaces.pageBackground),
        beyondViewportPageCount = 1,
        flingBehavior = PagerDefaults.flingBehavior(
            state = pagerState,
            snapAnimationSpec = spring(stiffness = Spring.StiffnessMediumLow)
        )
    ) { page ->
        when (page) {
            0 -> HomeScreen(
                mainViewModel = mainViewModel,
                extractionStage = extractionStage,
                onCancelExtraction = onCancelExtraction,
                onFabAction = onFabAction,
                onExtractUrl = onExtractUrl,
                onNavigateToFavorites = {
                    coroutineScope.launch { pagerState.animateScrollToPage(2) }
                },
                onNavigateToHistory = {
                    coroutineScope.launch { pagerState.animateScrollToPage(1) }
                },
                onNavigateToSessions = {
                    coroutineScope.launch { pagerState.animateScrollToPage(4) }
                },
                onNavigateToWhatsAppSaver = {
                    coroutineScope.launch { pagerState.animateScrollToPage(3) }
                },
                onPostClick = onPostClick,
                onNavigateToSecurityLimits = onNavigateToSecurityLimits,
                contentPadding = contentPadding
            )
            1 -> HistoryScreen(
                mainViewModel = mainViewModel,
                gridColumnCount = gridColumnCount,
                onGridColumnsChanged = onGridColumnsChanged,
                isListView = isListView,
                onListViewChanged = onListViewChanged,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite,
                onPostClick = onPostClick,
                contentPadding = contentPadding
            )
            2 -> FavoritesScreen(
                mainViewModel = mainViewModel,
                gridColumnCount = gridColumnCount,
                onGridColumnsChanged = onGridColumnsChanged,
                isListView = isListView,
                onListViewChanged = onListViewChanged,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite,
                onPostClick = onPostClick,
                contentPadding = contentPadding
            )
            3 -> WhatsAppSaverScreen(
                viewModel = whatsAppViewModel,
                onStatusClick = onNavigateToWhatsAppStatus,
                contentPadding = contentPadding
            )
            4 -> SessionsScreen(
                authViewModel = authViewModel,
                settingsViewModel = settingsViewModel,
                onNavigateToLogin = onNavigateToLogin,
                onNavigateToFacebookLogin = onNavigateToFacebookLogin,
                contentPadding = contentPadding
            )
        }
    }
}
