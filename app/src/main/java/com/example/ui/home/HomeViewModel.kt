package com.example.ui.home

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AudioChunkExtractor
import com.example.data.local.ParsaDatabase
import com.example.data.local.RecentVideoEntity
import com.example.data.local.RecentVideoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SubtitleJobEntity
import com.example.data.local.SubtitleJobRepository
import com.example.data.media.DeviceVideoItem
import com.example.data.media.DeviceVideoScanner
import com.example.data.media.VideoFolder
import com.example.data.model.AppSettings
import com.example.data.subtitle.SrtExporter
import com.example.service.SubtitleGenerationService
import com.example.ui.i18n.stringsFor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val hasPermission: Boolean = false,
    val isScanning: Boolean = false,
    val folders: List<VideoFolder> = emptyList(),
    val selectedFolderId: String? = null,
    val searchQuery: String = "",
    // AI Subtitle Studio draft state
    val studioVideoUri: String? = null,
    val studioVideoTitle: String? = null,
    val studioVideoDurationMs: Long = 0L,
    val studioTranslateEnabled: Boolean = true,
    val studioTargetLanguage: String = "",
    val studioMessage: String? = null
) {
    val allVideos: List<DeviceVideoItem>
        get() = folders.flatMap { it.videos }

    val selectedFolder: VideoFolder?
        get() = folders.find { it.bucketId == selectedFolderId }
}

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val db = ParsaDatabase.getInstance(appContext)
    private val repository = RecentVideoRepository(db.recentVideoDao())
    private val jobRepository = SubtitleJobRepository(db.subtitleJobDao())
    private val settingsRepository = SettingsRepository(appContext)

    val recentVideos: StateFlow<List<RecentVideoEntity>> = repository.recentVideos
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val subtitleJobs: StateFlow<List<SubtitleJobEntity>> = jobRepository.allJobs
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = AppSettings()
        )

    private val _uiState = MutableStateFlow(
        HomeUiState(hasPermission = DeviceVideoScanner.hasVideoPermission(appContext))
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        if (_uiState.value.hasPermission) {
            refreshDeviceVideos()
        }
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { loaded ->
                _uiState.update { state ->
                    if (state.studioTargetLanguage.isBlank()) {
                        state.copy(studioTargetLanguage = loaded.defaultTargetLanguage)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun onPermissionResult(granted: Boolean) {
        val actual = granted || DeviceVideoScanner.hasVideoPermission(appContext)
        _uiState.update { it.copy(hasPermission = actual) }
        if (actual) {
            refreshDeviceVideos()
        }
    }

    fun refreshDeviceVideos() {
        val permitted = DeviceVideoScanner.hasVideoPermission(appContext)
        _uiState.update { it.copy(hasPermission = permitted) }
        if (!permitted) return

        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            val scanned = DeviceVideoScanner.scanDeviceVideos(appContext)
            _uiState.update {
                it.copy(
                    isScanning = false,
                    folders = scanned
                )
            }
        }
    }

    fun selectFolder(bucketId: String?) {
        _uiState.update { it.copy(selectedFolderId = bucketId) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun persistUriPermissionAndRecord(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val title = resolveFileName(uri) ?: uri.lastPathSegment ?: "Video"
        viewModelScope.launch {
            repository.recordOpenedVideo(uri.toString(), title)
        }
    }

    fun recordStreamUrl(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        val title = Uri.parse(clean).lastPathSegment?.takeIf { it.isNotBlank() } ?: "Stream"
        viewModelScope.launch {
            repository.recordOpenedVideo(clean, title)
        }
    }

    fun deleteRecentVideo(uriString: String) {
        viewModelScope.launch {
            repository.deleteVideo(uriString)
        }
    }

    // --- AI Subtitle Studio Actions ---

    fun selectStudioVideoFromUri(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val title = resolveFileName(uri) ?: uri.lastPathSegment ?: "Video"
        _uiState.update {
            it.copy(
                studioVideoUri = uri.toString(),
                studioVideoTitle = title,
                studioVideoDurationMs = 0L
            )
        }
        viewModelScope.launch {
            val dur = AudioChunkExtractor.extractDurationMs(appContext, uri)
            _uiState.update { state ->
                if (state.studioVideoUri == uri.toString()) {
                    state.copy(studioVideoDurationMs = dur)
                } else state
            }
        }
    }

    fun selectStudioVideoFromDevice(video: DeviceVideoItem) {
        _uiState.update {
            it.copy(
                studioVideoUri = video.uri.toString(),
                studioVideoTitle = video.displayName,
                studioVideoDurationMs = video.durationMs
            )
        }
    }

    fun setStudioTranslateEnabled(enabled: Boolean) {
        _uiState.update { it.copy(studioTranslateEnabled = enabled) }
    }

    fun setStudioTargetLanguage(lang: String) {
        _uiState.update { it.copy(studioTargetLanguage = lang) }
    }

    fun startFullSubtitleGeneration() {
        val state = _uiState.value
        val curSettings = settings.value
        val strings = stringsFor(curSettings.uiLanguage)
        val videoUri = state.studioVideoUri ?: return
        val videoTitle = state.studioVideoTitle ?: "Video"

        if (curSettings.apiKeys.none { it.enabled && it.key.isNotBlank() }) {
            _uiState.update { it.copy(studioMessage = strings.noEnabledApiKey) }
            return
        }

        val targetLang = state.studioTargetLanguage.ifBlank { curSettings.defaultTargetLanguage }
        val chunkMs = (curSettings.aiChunkDurationSec * 1000L).coerceIn(6_000L, 45_000L)
        val activeKeysCount = curSettings.apiKeys.count { it.enabled && it.key.isNotBlank() }.coerceAtLeast(1)

        viewModelScope.launch {
            val resolvedDur = if (state.studioVideoDurationMs > 0L) {
                state.studioVideoDurationMs
            } else {
                AudioChunkExtractor.extractDurationMs(appContext, Uri.parse(videoUri))
            }
            val job = jobRepository.createJob(
                videoUri = videoUri,
                videoTitle = videoTitle,
                durationMs = resolvedDur,
                targetLanguage = targetLang,
                translateEnabled = state.studioTranslateEnabled,
                chunkDurationMs = chunkMs,
                activeKeyCount = activeKeysCount
            )
            SubtitleGenerationService.startOrResumeJob(appContext, job.id)
        }
    }

    fun resumeOrRetryJob(jobId: String) {
        val curSettings = settings.value
        val strings = stringsFor(curSettings.uiLanguage)
        if (curSettings.apiKeys.none { it.enabled && it.key.isNotBlank() }) {
            _uiState.update { it.copy(studioMessage = strings.noEnabledApiKey) }
            return
        }
        SubtitleGenerationService.startOrResumeJob(appContext, jobId)
    }

    fun pauseJob(jobId: String) {
        SubtitleGenerationService.pauseJob(appContext, jobId)
        viewModelScope.launch {
            val existing = jobRepository.getJob(jobId)
            if (existing != null && existing.status != com.example.data.model.SubtitleJobStatus.COMPLETED.name) {
                jobRepository.upsertJob(
                    existing.copy(
                        status = com.example.data.model.SubtitleJobStatus.PAUSED.name,
                        pausedByUser = true,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            com.example.service.SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(appContext, 5_000L)
        }
    }

    fun deleteJob(jobId: String) {
        com.example.service.SubtitleExecutionCoordinator.markDeleted(jobId)
        SubtitleGenerationService.pauseJob(appContext, jobId)
        val nm = appContext.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        if (nm != null) {
            com.example.service.SubtitleNotificationHelper.cancelResultNotification(nm, jobId)
        }
        viewModelScope.launch {
            jobRepository.deleteJob(jobId)
            com.example.service.SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(appContext, 5_000L)
        }
    }

    fun downloadJobSrt(job: SubtitleJobEntity, preferTranslated: Boolean) {
        val strings = stringsFor(settings.value.uiLanguage)
        viewModelScope.launch {
            val resultMessage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val translatedCues = SrtExporter.cuesFromJson(job.translatedCuesJson)
                val transcribedCues = SrtExporter.cuesFromJson(job.transcribedCuesJson)
                val useTranslated = preferTranslated && translatedCues.isNotEmpty()
                val cues = if (useTranslated) translatedCues else transcribedCues

                if (cues.isEmpty()) {
                    strings.noAiSubtitlesToExport
                } else {
                    val fileName = SrtExporter.buildVideoMatchedFileName(
                        videoTitle = job.videoTitle,
                        targetLanguage = job.targetLanguage,
                        isTranslated = useTranslated,
                        isEdited = false
                    )
                    SrtExporter.saveSrtToDownloads(appContext, fileName, cues).fold(
                        onSuccess = { path -> strings.srtSavedTo(path) },
                        onFailure = { ex -> strings.srtSaveFailed(ex.localizedMessage ?: "Error") }
                    )
                }
            }
            _uiState.update { it.copy(studioMessage = resultMessage) }
        }
    }

    fun clearStudioMessage() {
        _uiState.update { it.copy(studioMessage = null) }
    }

    private fun resolveFileName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }
}
