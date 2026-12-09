package com.example.ui.editor

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.ParsaDatabase
import com.example.data.local.SettingsRepository
import com.example.data.model.AppSettings
import com.example.data.model.SubtitleCue
import com.example.data.model.SubtitleSourceType
import com.example.data.subtitle.SrtExporter
import com.example.data.subtitle.SubtitleParser
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.stringsFor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class EditorSourceCandidate(
    val id: String,
    val title: String,
    val videoTitle: String,
    val targetLanguage: String?,
    val isTranslated: Boolean,
    val cuesCount: Int,
    val cues: List<SubtitleCue>
)

data class SubtitleEditorUiState(
    val cues: List<SubtitleCue> = emptyList(),
    val fileName: String = "subtitle.edited.srt",
    val sourceLabel: String = "",
    val linkedPlayerSlot: SubtitleSourceType? = null,
    val fromPlayerMode: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val searchQuery: String = "",
    val statusMessage: String? = null,
    val availableSources: List<EditorSourceCandidate> = emptyList()
)

class SubtitleEditorViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val db = ParsaDatabase.getInstance(appContext)
    private val settingsRepo = SettingsRepository(appContext)

    private val _settings = MutableStateFlow(AppSettings())
    private val _uiState = MutableStateFlow(SubtitleEditorUiState())
    val uiState: StateFlow<SubtitleEditorUiState> = _uiState.asStateFlow()

    private val currentStrings: AppStrings
        get() = stringsFor(_settings.value.uiLanguage)

    init {
        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { _settings.value = it }
        }
        viewModelScope.launch {
            combine(
                db.recentVideoDao().getAllRecentVideos(),
                db.subtitleJobDao().getAllJobs()
            ) { recents, jobs ->
                buildList {
                    jobs.forEach { job ->
                        val translated = SrtExporter.cuesFromJson(job.translatedCuesJson)
                        if (translated.isNotEmpty()) {
                            add(
                                EditorSourceCandidate(
                                    id = "job_tl_${job.id}",
                                    title = currentStrings.aiTranslated,
                                    videoTitle = job.videoTitle,
                                    targetLanguage = job.targetLanguage,
                                    isTranslated = true,
                                    cuesCount = translated.size,
                                    cues = translated
                                )
                            )
                        }
                        val transcribed = SrtExporter.cuesFromJson(job.transcribedCuesJson)
                        if (transcribed.isNotEmpty()) {
                            add(
                                EditorSourceCandidate(
                                    id = "job_tr_${job.id}",
                                    title = currentStrings.aiTranscript,
                                    videoTitle = job.videoTitle,
                                    targetLanguage = null,
                                    isTranslated = false,
                                    cuesCount = transcribed.size,
                                    cues = transcribed
                                )
                            )
                        }
                    }
                    recents.forEach { video ->
                        val translated = SrtExporter.cuesFromJson(video.aiTranslatedJson)
                        if (translated.isNotEmpty()) {
                            add(
                                EditorSourceCandidate(
                                    id = "recent_tl_${video.uriString}",
                                    title = currentStrings.aiTranslated,
                                    videoTitle = video.title,
                                    targetLanguage = _settings.value.defaultTargetLanguage,
                                    isTranslated = true,
                                    cuesCount = translated.size,
                                    cues = translated
                                )
                            )
                        }
                        val transcribed = SrtExporter.cuesFromJson(video.aiTranscriptJson)
                        if (transcribed.isNotEmpty()) {
                            add(
                                EditorSourceCandidate(
                                    id = "recent_tr_${video.uriString}",
                                    title = currentStrings.aiTranscript,
                                    videoTitle = video.title,
                                    targetLanguage = null,
                                    isTranslated = false,
                                    cuesCount = transcribed.size,
                                    cues = transcribed
                                )
                            )
                        }
                    }
                }
            }.collect { candidates ->
                _uiState.update { it.copy(availableSources = candidates) }
            }
        }
    }

    fun loadFromUri(uri: Uri) {
        viewModelScope.launch {
            val displayName = resolveDisplayName(uri)
            val parsed = SubtitleParser.parseFromUri(appContext, uri, displayName)
            if (parsed.isEmpty()) {
                _uiState.update { it.copy(statusMessage = currentStrings.unsupportedSubtitleFile) }
                return@launch
            }
            val matchedName = SrtExporter.buildVideoMatchedFileName(
                videoTitle = displayName ?: uri.lastPathSegment?.substringBefore('?') ?: "subtitle",
                targetLanguage = null,
                isTranslated = false,
                isEdited = true
            )
            _uiState.update {
                it.copy(
                    cues = parsed,
                    fileName = matchedName,
                    sourceLabel = displayName ?: matchedName,
                    linkedPlayerSlot = null,
                    fromPlayerMode = false,
                    hasUnsavedChanges = false,
                    searchQuery = ""
                )
            }
        }
    }

    fun loadCandidate(candidate: EditorSourceCandidate) {
        loadFromCues(
            cues = candidate.cues,
            videoTitle = candidate.videoTitle,
            targetLanguage = candidate.targetLanguage,
            slot = null,
            isTranslated = candidate.isTranslated,
            fromPlayer = false
        )
    }

    fun loadFromCues(
        cues: List<SubtitleCue>,
        videoTitle: String,
        targetLanguage: String?,
        slot: SubtitleSourceType?,
        isTranslated: Boolean,
        fromPlayer: Boolean
    ) {
        val suggestedName = SrtExporter.buildVideoMatchedFileName(
            videoTitle = videoTitle,
            targetLanguage = targetLanguage,
            isTranslated = isTranslated,
            isEdited = true
        )
        _uiState.update {
            it.copy(
                cues = cues.sortedBy { c -> c.startMs },
                fileName = suggestedName,
                sourceLabel = videoTitle,
                linkedPlayerSlot = slot,
                fromPlayerMode = fromPlayer,
                hasUnsavedChanges = false,
                searchQuery = ""
            )
        }
    }

    fun createNewEmpty() {
        val starterCue = SubtitleCue(
            id = UUID.randomUUID().toString(),
            startMs = 0L,
            endMs = 3_000L,
            text = "Subtitle line 1"
        )
        _uiState.update {
            it.copy(
                cues = listOf(starterCue),
                fileName = "subtitle.edited.srt",
                sourceLabel = "",
                linkedPlayerSlot = null,
                fromPlayerMode = false,
                hasUnsavedChanges = true,
                searchQuery = ""
            )
        }
    }

    fun updateFileName(newName: String) {
        _uiState.update { it.copy(fileName = newName) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun saveCueEdit(index: Int, startMs: Long, endMs: Long, text: String) {
        val cur = _uiState.value.cues.toMutableList()
        if (index !in cur.indices) return
        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 200L)
        val trimmedText = text.trim()
        if (trimmedText.isEmpty()) {
            cur.removeAt(index)
        } else {
            cur[index] = cur[index].copy(
                startMs = safeStart,
                endMs = safeEnd,
                text = trimmedText
            )
        }
        _uiState.update {
            it.copy(
                cues = cur.sortedBy { c -> c.startMs },
                hasUnsavedChanges = true
            )
        }
    }

    fun addCue(afterIndex: Int? = null) {
        val cur = _uiState.value.cues.toMutableList()
        val startMs = when {
            afterIndex != null && afterIndex in cur.indices -> cur[afterIndex].endMs + 200L
            cur.isNotEmpty() -> cur.last().endMs + 200L
            else -> 0L
        }
        val newCue = SubtitleCue(
            id = UUID.randomUUID().toString(),
            startMs = startMs,
            endMs = startMs + 2_500L,
            text = "New subtitle line"
        )
        cur.add(newCue)
        _uiState.update {
            it.copy(
                cues = cur.sortedBy { c -> c.startMs },
                hasUnsavedChanges = true
            )
        }
    }

    fun duplicateCue(index: Int) {
        val cur = _uiState.value.cues.toMutableList()
        val target = cur.getOrNull(index) ?: return
        val duration = (target.endMs - target.startMs).coerceAtLeast(500L)
        val newStart = target.endMs + 100L
        val copy = SubtitleCue(
            id = UUID.randomUUID().toString(),
            startMs = newStart,
            endMs = newStart + duration,
            text = target.text
        )
        cur.add(copy)
        _uiState.update {
            it.copy(
                cues = cur.sortedBy { c -> c.startMs },
                hasUnsavedChanges = true
            )
        }
    }

    fun splitCue(index: Int) {
        val cur = _uiState.value.cues.toMutableList()
        val target = cur.getOrNull(index) ?: return
        val split = splitCueInHalf(target)
        if (split.size <= 1) return
        cur.removeAt(index)
        cur.addAll(index, split)
        _uiState.update {
            it.copy(
                cues = cur.sortedBy { c -> c.startMs },
                hasUnsavedChanges = true
            )
        }
    }

    fun deleteCue(index: Int) {
        val cur = _uiState.value.cues.toMutableList()
        if (index !in cur.indices) return
        cur.removeAt(index)
        _uiState.update {
            it.copy(
                cues = cur,
                hasUnsavedChanges = true
            )
        }
    }

    fun shiftCues(deltaMs: Long, fromIndex: Int = 0) {
        if (deltaMs == 0L) return
        val shifted = applyTimingShift(_uiState.value.cues, deltaMs, fromIndex)
        _uiState.update {
            it.copy(
                cues = shifted,
                hasUnsavedChanges = true
            )
        }
    }

    fun sortAndFixOverlaps() {
        val (fixed, count) = sortAndResolveOverlaps(_uiState.value.cues)
        _uiState.update {
            it.copy(
                cues = fixed,
                hasUnsavedChanges = it.hasUnsavedChanges || count > 0,
                statusMessage = currentStrings.overlapsFixedMessage(count)
            )
        }
    }

    fun saveToDownloads() {
        val state = _uiState.value
        if (state.cues.isEmpty()) {
            _uiState.update { it.copy(statusMessage = currentStrings.noCuesInEditor) }
            return
        }
        val cleanName = ensureSrtExtension(state.fileName)
        viewModelScope.launch {
            val res = SrtExporter.saveSrtToDownloads(appContext, cleanName, state.cues)
            _uiState.update { cur ->
                res.fold(
                    onSuccess = { path ->
                        cur.copy(
                            fileName = cleanName,
                            hasUnsavedChanges = false,
                            statusMessage = currentStrings.srtSavedTo(path)
                        )
                    },
                    onFailure = { ex ->
                        cur.copy(
                            statusMessage = currentStrings.srtSaveFailed(ex.localizedMessage ?: "Error")
                        )
                    }
                )
            }
        }
    }

    fun saveToUri(uri: Uri) {
        val state = _uiState.value
        if (state.cues.isEmpty()) {
            _uiState.update { it.copy(statusMessage = currentStrings.noCuesInEditor) }
            return
        }
        viewModelScope.launch {
            val res = SrtExporter.saveSrtToUri(appContext, uri, state.cues)
            _uiState.update { cur ->
                res.fold(
                    onSuccess = {
                        cur.copy(
                            hasUnsavedChanges = false,
                            statusMessage = currentStrings.srtSavedTo(ensureSrtExtension(cur.fileName))
                        )
                    },
                    onFailure = { ex ->
                        cur.copy(
                            statusMessage = currentStrings.srtSaveFailed(ex.localizedMessage ?: "Error")
                        )
                    }
                )
            }
        }
    }

    fun markAppliedToPlayer() {
        _uiState.update {
            it.copy(
                hasUnsavedChanges = false,
                statusMessage = currentStrings.appliedToVideoMessage
            )
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun ensureSrtExtension(name: String): String {
        val clean = name.trim().replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "subtitle" }
        return if (clean.lowercase().endsWith(".srt")) clean else "$clean.srt"
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    companion object {
        fun applyTimingShift(
            cues: List<SubtitleCue>,
            deltaMs: Long,
            fromIndex: Int = 0
        ): List<SubtitleCue> {
            return cues.mapIndexed { idx, cue ->
                if (idx < fromIndex) {
                    cue
                } else {
                    val dur = (cue.endMs - cue.startMs).coerceAtLeast(200L)
                    val newStart = (cue.startMs + deltaMs).coerceAtLeast(0L)
                    val newEnd = (cue.endMs + deltaMs).coerceAtLeast(newStart + dur.coerceAtMost(200L))
                    cue.copy(startMs = newStart, endMs = newEnd)
                }
            }.sortedBy { it.startMs }
        }

        fun sortAndResolveOverlaps(
            cues: List<SubtitleCue>,
            minDurationMs: Long = 300L
        ): Pair<List<SubtitleCue>, Int> {
            if (cues.isEmpty()) return emptyList<SubtitleCue>() to 0
            val sorted = cues.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
            if (sorted.isEmpty()) return emptyList<SubtitleCue>() to 0

            val fixed = sorted.toMutableList()
            var fixCount = 0

            for (i in fixed.indices) {
                val cur = fixed[i]
                val safeStart = cur.startMs.coerceAtLeast(0L)
                var safeEnd = cur.endMs
                if (safeEnd < safeStart + minDurationMs) {
                    safeEnd = safeStart + minDurationMs
                    fixCount++
                }
                if (i < fixed.lastIndex) {
                    val nextStart = fixed[i + 1].startMs.coerceAtLeast(0L)
                    if (safeEnd > nextStart) {
                        val trimmedEnd = (nextStart - 10L).coerceAtLeast(safeStart + 200L)
                        if (trimmedEnd < safeEnd) {
                            safeEnd = trimmedEnd
                        }
                        if (nextStart < safeEnd) {
                            fixed[i + 1] = fixed[i + 1].copy(
                                startMs = safeEnd + 10L,
                                endMs = fixed[i + 1].endMs.coerceAtLeast(safeEnd + 10L + minDurationMs)
                            )
                        }
                        fixCount++
                    }
                }
                fixed[i] = cur.copy(startMs = safeStart, endMs = safeEnd)
            }
            return fixed to fixCount
        }

        fun splitCueInHalf(cue: SubtitleCue): List<SubtitleCue> {
            val duration = cue.endMs - cue.startMs
            if (duration < 400L) return listOf(cue)
            val midMs = cue.startMs + duration / 2L

            val text = cue.text.trim()
            val lines = text.lines().filter { it.isNotBlank() }
            val (part1, part2) = when {
                lines.size >= 2 -> {
                    val half = lines.size / 2
                    lines.take(half).joinToString("\n") to lines.drop(half).joinToString("\n")
                }
                else -> {
                    val words = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }
                    if (words.size >= 2) {
                        val half = words.size / 2
                        words.take(half).joinToString(" ") to words.drop(half).joinToString(" ")
                    } else {
                        text to text
                    }
                }
            }
            return listOf(
                cue.copy(
                    id = "${cue.id}_a",
                    startMs = cue.startMs,
                    endMs = midMs,
                    text = part1
                ),
                cue.copy(
                    id = "${cue.id}_b",
                    startMs = midMs + 20L,
                    endMs = cue.endMs.coerceAtLeast(midMs + 220L),
                    text = part2
                )
            )
        }
    }
}
