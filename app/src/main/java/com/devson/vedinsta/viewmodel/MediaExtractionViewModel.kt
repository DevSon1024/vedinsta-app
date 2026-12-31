package com.devson.vedinsta.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.devson.vedinsta.VedInstaApplication
import com.devson.vedinsta.model.MediaItem
import com.devson.vedinsta.model.ExtractedMediaNode
import com.devson.vedinsta.model.ExtractedPost
import com.devson.vedinsta.model.MediaQuality
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.repository.MediaFetcherRepository
import com.devson.vedinsta.repository.UnifiedMediaRouter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import com.devson.vedinsta.repository.DownloadQuotaManager

sealed class ExtractionState {
    object Idle : ExtractionState()
    object Loading : ExtractionState()
    data class Success(val extractedPost: ExtractedPost) : ExtractionState()
    data class Error(val message: String) : ExtractionState()
}

sealed class AuthDialogState {
    object Hidden : AuthDialogState()
    object RequiresLogin : AuthDialogState()
    object RequiresActivation : AuthDialogState()
    object SessionExpired : AuthDialogState()
}

sealed class FacebookAuthDialogState {
    object Hidden : FacebookAuthDialogState()
    object RequiresLogin : FacebookAuthDialogState()
    object RequiresActivation : FacebookAuthDialogState()
}

sealed class DuplicateLinkState {
    object Idle : DuplicateLinkState()
    data class DuplicateFound(
        val sanitizedUrl: String,
        val originalInput: String,
        val existingPost: com.devson.vedinsta.database.DownloadedPost? = null
    ) : DuplicateLinkState()
}

class MediaExtractionViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MediaFetcherRepository(application.applicationContext)
    private val mediaRouter = UnifiedMediaRouter.createDefault(application.applicationContext)
    private val app = application as VedInstaApplication
    private val postDao = com.devson.vedinsta.database.AppDatabase.getDatabase(application).downloadedPostDao()

    private val _duplicateLinkState = MutableStateFlow<DuplicateLinkState>(DuplicateLinkState.Idle)
    val duplicateLinkState: StateFlow<DuplicateLinkState> = _duplicateLinkState.asStateFlow()

    fun dismissDuplicateDialog() {
        _duplicateLinkState.value = DuplicateLinkState.Idle
    }

    fun downloadAgain(authViewModel: InstagramAuthViewModel) {
        val current = _duplicateLinkState.value
        if (current is DuplicateLinkState.DuplicateFound) {
            val original = current.originalInput
            _duplicateLinkState.value = DuplicateLinkState.Idle
            extractMedia(urlOrShortcode = original, authViewModel = authViewModel, forceDownload = true)
        }
    }

    private val quotaManager = DownloadQuotaManager(application.applicationContext)
    private val _quotaState = MutableStateFlow<DownloadQuotaManager.QuotaStatus>(quotaManager.checkQuota())
    val quotaState: StateFlow<DownloadQuotaManager.QuotaStatus> = _quotaState.asStateFlow()

    fun refreshQuota() {
        _quotaState.value = quotaManager.checkQuota()
    }

    private val _extractionState = MutableStateFlow<ExtractionState>(ExtractionState.Idle)
    val extractionState: StateFlow<ExtractionState> = _extractionState.asStateFlow()

    private val _extractionStage = MutableStateFlow<ExtractionStage>(ExtractionStage.Idle)
    val extractionStage: StateFlow<ExtractionStage> = _extractionStage.asStateFlow()

    private var activeExtractionJob: kotlinx.coroutines.Job? = null
    private var activeNotificationRecordId: Long = -1L
    private val notificationDao = com.devson.vedinsta.database.AppDatabase.getDatabase(application).notificationDao()

    fun cancelActiveExtraction() {
        activeExtractionJob?.cancel()
        activeExtractionJob = null
        val recordId = activeNotificationRecordId
        activeNotificationRecordId = -1L
        if (recordId > 0L) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    notificationDao.updateLifecycleStatus(
                        id = recordId,
                        status = com.devson.vedinsta.database.NotificationStatus.CANCELLED,
                        type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_FAILED,
                        title = "Download Cancelled",
                        message = "Link saved. Tap Retry anytime to resume.",
                        errorDetail = "Cancelled by user"
                    )
                } catch (e: Exception) {
                    Log.e("MediaExtractionVM", "Failed to mark cancelled extraction in DB", e)
                }
            }
        }
        _extractionStage.value = ExtractionStage.Idle
        _extractionState.value = ExtractionState.Idle
    }

    private val _showRateLimitDialog = MutableStateFlow(false)
    val showRateLimitDialog: StateFlow<Boolean> = _showRateLimitDialog.asStateFlow()

    fun dismissRateLimitDialog() {
        _showRateLimitDialog.value = false
    }

    private val _authDialogState = MutableStateFlow<AuthDialogState>(AuthDialogState.Hidden)
    val authDialogState: StateFlow<AuthDialogState> = _authDialogState.asStateFlow()

    private val _facebookAuthDialogState = MutableStateFlow<FacebookAuthDialogState>(FacebookAuthDialogState.Hidden)
    val facebookAuthDialogState: StateFlow<FacebookAuthDialogState> = _facebookAuthDialogState.asStateFlow()

    fun dismissFacebookAuthDialog() {
        _facebookAuthDialogState.value = FacebookAuthDialogState.Hidden
    }

    fun activateFacebookSessionAndRetry(urlOrShortcode: String, authViewModel: InstagramAuthViewModel) {
        val securePrefs = com.devson.vedinsta.repository.SecurePreferences(getApplication())
        securePrefs.setFacebookSessionActive(true)
        dismissFacebookAuthDialog()
        extractMedia(urlOrShortcode, authViewModel)
    }

    private val _privateOrUnavailableMessage = MutableStateFlow<String?>(null)
    val privateOrUnavailableMessage: StateFlow<String?> = _privateOrUnavailableMessage.asStateFlow()

    fun dismissPrivateOrUnavailableDialog() {
        _privateOrUnavailableMessage.value = null
    }

    val showAuthRequiredDialog: StateFlow<Boolean> = _authDialogState.map { it != AuthDialogState.Hidden }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun dismissAuthRequiredDialog() {
        _authDialogState.value = AuthDialogState.Hidden
    }

    // Holds set of selected media item indexes
    private val _selectedIndexes = MutableStateFlow<Set<Int>>(emptySet())
    val selectedIndexes: StateFlow<Set<Int>> = _selectedIndexes.asStateFlow()

    // Holds chosen quality URL for each item index
    private val _chosenQualities = MutableStateFlow<Map<Int, String>>(emptyMap())
    val chosenQualities: StateFlow<Map<Int, String>> = _chosenQualities.asStateFlow()

    // Holds the URL of the currently extracted post
    var lastExtractedUrl: String = ""
        private set

    /**
     * Triggers the native media extraction and updates flow states.
     */
    fun extractMedia(
        urlOrShortcode: String,
        authViewModel: InstagramAuthViewModel,
        forceDownload: Boolean = false,
        isActivationRetry: Boolean = false
    ) {
        if (activeExtractionJob?.isActive == true) {
            return
        }
        if (urlOrShortcode.isBlank()) {
            _extractionState.value = ExtractionState.Error("Please enter a valid Instagram or Facebook URL")
            return
        }
        lastExtractedUrl = urlOrShortcode
        _extractionStage.value = ExtractionStage.DetectingPlatform

        val detectedPlatform = mediaRouter.detectPlatform(urlOrShortcode)
        val platformLabel = detectedPlatform.displayName.takeIf { detectedPlatform != MediaPlatform.UNKNOWN }
        if (detectedPlatform != MediaPlatform.FACEBOOK) {
            refreshQuota()
            val currentQuota = _quotaState.value
            if (currentQuota is DownloadQuotaManager.QuotaStatus.Exceeded) {
                val limitWord = when (currentQuota.limitType) {
                    DownloadQuotaManager.LimitType.HOURLY -> "Hourly"
                    DownloadQuotaManager.LimitType.DAILY -> "Daily"
                    DownloadQuotaManager.LimitType.WEEKLY -> "Weekly"
                }
                _extractionStage.value = ExtractionStage.Idle
                _extractionState.value = ExtractionState.Error("$limitWord quota limit reached. You have already used more than your set up downloading limit. Please wait for the limit to reset before downloading again.")
                return
            }
        }

        activeExtractionJob = viewModelScope.launch {
            _extractionStage.value = ExtractionStage.ResolvingLink(platformLabel)
            val extractedFirstUrl = mediaRouter.extractFirstUrl(urlOrShortcode) ?: urlOrShortcode.trim()
            val initialSanitizedUrl = if (detectedPlatform == MediaPlatform.FACEBOOK) {
                extractedFirstUrl
            } else {
                com.devson.vedinsta.util.UrlSanitizer.sanitizeInstagramUrl(extractedFirstUrl).ifBlank { extractedFirstUrl }
            }
            val sanitizedUrl = if (detectedPlatform == MediaPlatform.INSTAGRAM &&
                com.devson.vedinsta.util.UrlSanitizer.isInstagramShareRedirect(initialSanitizedUrl)
            ) {
                com.devson.vedinsta.extractor.UnauthenticatedNetworkModule.resolveShareRedirectUrl(initialSanitizedUrl)
            } else {
                initialSanitizedUrl
            }
            val effectiveTarget = if (detectedPlatform == MediaPlatform.INSTAGRAM &&
                !com.devson.vedinsta.util.UrlSanitizer.isInstagramShareRedirect(sanitizedUrl)
            ) {
                sanitizedUrl
            } else {
                urlOrShortcode
            }
            lastExtractedUrl = effectiveTarget

            if (!forceDownload) {
                val shortcode = mediaRouter.getCanonicalId(effectiveTarget)
                    ?: com.devson.vedinsta.util.UrlSanitizer.extractBaseShortcode(effectiveTarget)
                if (!shortcode.isNullOrBlank()) {
                    val existingPost = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        postDao.getPostByShortcode(shortcode)
                    }
                    if (existingPost != null) {
                        _extractionStage.value = ExtractionStage.Idle
                        _duplicateLinkState.value = DuplicateLinkState.DuplicateFound(
                            sanitizedUrl = sanitizedUrl,
                            originalInput = effectiveTarget,
                            existingPost = existingPost
                        )
                        return@launch
                    }
                }
            }

            val normalizedSourceUrl = com.devson.vedinsta.util.UrlSanitizer
                .normalizeUrlForDeduplication(sanitizedUrl)
                .ifBlank { sanitizedUrl }

            // Persist the link to Room immediately BEFORE starting extraction
            val recordId = kotlinx.coroutines.withContext(Dispatchers.IO) {
                notificationDao.insertAndReturnId(
                    com.devson.vedinsta.database.NotificationEntity(
                        title = "Extracting media...",
                        message = sanitizedUrl,
                        type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_PROGRESS,
                        postUrl = sanitizedUrl,
                        sourceUrl = normalizedSourceUrl,
                        status = com.devson.vedinsta.database.NotificationStatus.EXTRACTING,
                        platform = detectedPlatform.name
                    )
                )
            }
            activeNotificationRecordId = recordId

            _extractionState.value = ExtractionState.Loading
            _selectedIndexes.value = emptySet()
            _chosenQualities.value = emptyMap()
            try {
                _extractionStage.value = ExtractionStage.FetchingMedia(platformName = platformLabel)
                val extractedPost = repository.fetchMedia(effectiveTarget) { stage ->
                    _extractionStage.value = stage
                }
                val isOpeningSelector = extractedPost.mediaList.size > 1
                _extractionStage.value = ExtractionStage.SavingMedia(isOpeningSelector = isOpeningSelector)
                if (isOpeningSelector) {
                    // Do not persist transient "Link Saved" / "Multiple Media Found" cards in Room;
                    // a final COMPLETED or FAILED row is created only if the user starts downloading.
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        if (recordId > 0L) {
                            notificationDao.deleteNotificationById(recordId)
                        }
                    }
                    activeNotificationRecordId = -1L
                }
                _extractionState.value = ExtractionState.Success(extractedPost)
                if (isOpeningSelector) {
                    kotlinx.coroutines.delay(300L)
                    _extractionStage.value = ExtractionStage.Idle
                }
                
                // Select all extracted item indexes by default
                val defaultIndexes = extractedPost.mediaList.mapNotNull { it.index }.toSet()
                _selectedIndexes.value = defaultIndexes
                
                // Populate default chosen qualities to highest resolution url
                val defaultQualities = extractedPost.mediaList.associate { item ->
                    val defaultUrl = item.qualities?.firstOrNull()?.url ?: item.url ?: ""
                    (item.index ?: 1) to defaultUrl
                }
                _chosenQualities.value = defaultQualities
            } catch (e: kotlinx.coroutines.CancellationException) {
                _extractionStage.value = ExtractionStage.Idle
                throw e
            } catch (e: com.devson.vedinsta.core.contract.ExtractionException.PrivateOrUnavailable) {
                val msg = if (e.platform == MediaPlatform.FACEBOOK) {
                    "This Facebook post is private, deleted, or requires login and cannot be downloaded."
                } else {
                    e.message ?: "Post is private or unavailable"
                }
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    notificationDao.upsertFailureNotification(
                        existingRecordId = recordId,
                        sourceUrl = normalizedSourceUrl,
                        title = "Extraction Failed",
                        message = msg,
                        errorDetail = e.message ?: msg,
                        platform = detectedPlatform.name
                    )
                }
                activeNotificationRecordId = -1L
                if (e.platform == MediaPlatform.FACEBOOK) {
                    _privateOrUnavailableMessage.value = msg
                }
                _extractionStage.value = ExtractionStage.Idle
                _extractionState.value = ExtractionState.Error(msg)
            } catch (e: com.devson.vedinsta.extractor.AuthRequiredException) {
                val errorMessage = e.message ?: "Authentication required"
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    notificationDao.upsertFailureNotification(
                        existingRecordId = recordId,
                        sourceUrl = normalizedSourceUrl,
                        title = "Login Required",
                        message = "Authentication required to access this link.",
                        errorDetail = errorMessage,
                        platform = detectedPlatform.name
                    )
                }
                activeNotificationRecordId = -1L
                _extractionStage.value = ExtractionStage.Idle
                _extractionState.value = ExtractionState.Error(errorMessage)
                val securePrefs = com.devson.vedinsta.repository.SecurePreferences(getApplication())
                if (detectedPlatform == MediaPlatform.FACEBOOK) {
                    if (securePrefs.hasValidFacebookSession()) {
                        _facebookAuthDialogState.value = FacebookAuthDialogState.RequiresActivation
                    } else {
                        _facebookAuthDialogState.value = FacebookAuthDialogState.RequiresLogin
                    }
                } else {
                    _authDialogState.value = if (isActivationRetry) {
                        if (securePrefs.hasValidSession()) AuthDialogState.SessionExpired else AuthDialogState.RequiresLogin
                    } else {
                        resolveInstagramAuthDialogState(
                            hasSavedSession = securePrefs.hasValidSession(),
                            isSessionActive = securePrefs.isSessionActive()
                        )
                    }
                }
            } catch (e: Exception) {
                val errorMessage = e.message ?: "Extraction failed"
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    notificationDao.upsertFailureNotification(
                        existingRecordId = recordId,
                        sourceUrl = normalizedSourceUrl,
                        title = "Extraction Failed",
                        message = errorMessage,
                        errorDetail = e.stackTraceToString().take(500),
                        platform = detectedPlatform.name
                    )
                }
                activeNotificationRecordId = -1L
                _extractionStage.value = ExtractionStage.Idle
                _extractionState.value = ExtractionState.Error(errorMessage)
                
                if (errorMessage.contains("Too Many Requests", ignoreCase = true) ||
                    errorMessage.contains("rate_limit_429", ignoreCase = true) ||
                    errorMessage.contains("wait 15 minutes", ignoreCase = true)) {
                    _showRateLimitDialog.value = true
                }
                
                // If a cookie-related authorization error occurs, alert AuthViewModel to refresh states
                if (errorMessage.contains("sessionid missing", ignoreCase = true) ||
                    errorMessage.contains("re-export cookies", ignoreCase = true) ||
                    errorMessage.contains("cookie file not found", ignoreCase = true) ||
                    errorMessage.contains("Login required", ignoreCase = true) ||
                    errorMessage.contains("API returned 401", ignoreCase = true) ||
                    errorMessage.contains("API returned 403", ignoreCase = true)) {
                    authViewModel.notifySessionExpired(errorMessage)
                }
            }
        }
    }

    fun activateSessionAndRetry(urlOrShortcode: String, authViewModel: InstagramAuthViewModel) {
        val securePrefs = com.devson.vedinsta.repository.SecurePreferences(getApplication())
        securePrefs.setSessionActive(true)
        dismissAuthRequiredDialog()
        extractMedia(
            urlOrShortcode = urlOrShortcode,
            authViewModel = authViewModel,
            isActivationRetry = true
        )
    }

    companion object {
        fun resolveInstagramAuthDialogState(
            hasSavedSession: Boolean,
            isSessionActive: Boolean
        ): AuthDialogState {
            return when {
                !hasSavedSession -> AuthDialogState.RequiresLogin
                !isSessionActive -> AuthDialogState.RequiresActivation
                else -> AuthDialogState.SessionExpired
            }
        }
    }

    fun reset() {
        _extractionState.value = ExtractionState.Idle
        _extractionStage.value = ExtractionStage.Idle
        _selectedIndexes.value = emptySet()
        _chosenQualities.value = emptyMap()
        lastExtractedUrl = ""
        _duplicateLinkState.value = DuplicateLinkState.Idle
    }

    fun toggleSelection(index: Int) {
        val current = _selectedIndexes.value.toMutableSet()
        if (current.contains(index)) {
            current.remove(index)
        } else {
            current.add(index)
        }
        _selectedIndexes.value = current
    }

    fun changeQuality(index: Int, newUrl: String) {
        val current = _chosenQualities.value.toMutableMap()
        current[index] = newUrl
        _chosenQualities.value = current
    }

    fun selectAll(mediaList: List<ExtractedMediaNode>) {
        _selectedIndexes.value = mediaList.mapNotNull { it.index }.toSet()
    }

    fun selectNone() {
        _selectedIndexes.value = emptySet()
    }

    /**
     * Map selected results to MediaSelectionAdapter.MediaItem and download them.
     */
    fun downloadSelected(extractedPost: ExtractedPost, postUrl: String, globalQuality: MediaQuality) {
        refreshQuota()
        val currentQuota = _quotaState.value
        if (currentQuota is DownloadQuotaManager.QuotaStatus.Exceeded) {
            val limitWord = when (currentQuota.limitType) {
                DownloadQuotaManager.LimitType.HOURLY -> "Hourly"
                DownloadQuotaManager.LimitType.DAILY -> "Daily"
                DownloadQuotaManager.LimitType.WEEKLY -> "Weekly"
            }
            _extractionState.value = ExtractionState.Error("$limitWord quota limit reached. You have already used more than your set up downloading limit. Please wait for the limit to reset before downloading again.")
            return
        }

        val selectedIdxs = _selectedIndexes.value
        val chosenUrls = _chosenQualities.value
        
        val itemsToDownload = extractedPost.mediaList.filter { selectedIdxs.contains(it.index ?: -1) }.map { result ->
            val index = result.index ?: 1
            val chosenUrl = if (globalQuality != MediaQuality.CUSTOM) {
                result.downloadVariants.firstOrNull()?.url ?: result.url ?: ""
            } else {
                chosenUrls[index] ?: result.url ?: ""
            }
            MediaItem(
                url = chosenUrl,
                type = result.type ?: "image",
                index = index,
                isSelected = true
            )
        }

        if (itemsToDownload.isEmpty()) {
            return
        }

        viewModelScope.launch {
            try {
                _extractionStage.value = ExtractionStage.SavingMedia(isOpeningSelector = false)
                val recordId = activeNotificationRecordId
                if (recordId > 0L) {
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        notificationDao.updateLifecycleStatus(
                            id = recordId,
                            status = com.devson.vedinsta.database.NotificationStatus.DOWNLOADING,
                            type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_PROGRESS,
                            title = "Downloading media...",
                            message = "0/${itemsToDownload.size}",
                            postId = extractedPost.postId
                        )
                    }
                }
                app.downloadSelectedMedia(
                    mediaItems = itemsToDownload,
                    postUrl = postUrl,
                    username = extractedPost.username,
                    caption = extractedPost.caption,
                    postId = extractedPost.postId,
                    notificationRecordId = recordId
                )
                activeNotificationRecordId = -1L
                _extractionStage.value = ExtractionStage.Completed("Queued for download")
                kotlinx.coroutines.delay(1400L)
                if (_extractionStage.value is ExtractionStage.Completed) {
                    _extractionStage.value = ExtractionStage.Idle
                }
            } catch (e: Exception) {
                Log.e("MediaExtractionVM", "Failed to start download of selected media", e)
                _extractionStage.value = ExtractionStage.Idle
            }
        }
    }
}
