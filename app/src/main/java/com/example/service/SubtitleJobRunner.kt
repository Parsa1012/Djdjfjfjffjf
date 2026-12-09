package com.example.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import com.example.data.ai.AudioChunkExtractor
import com.example.data.ai.GeminiFailoverClient
import com.example.data.local.ParsaDatabase
import com.example.data.local.RecentVideoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SubtitleJobEntity
import com.example.data.local.SubtitleJobRepository
import com.example.data.model.SubtitleCue
import com.example.data.model.SubtitleJobPhase
import com.example.data.model.SubtitleJobStatus
import com.example.data.subtitle.SrtExporter
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.stringsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Coordinates pause/active flags across both foreground service and background JobService
 * so two runners never process the same job concurrently.
 */
object SubtitleExecutionCoordinator {
    private val activeJobIds = ConcurrentHashMap.newKeySet<String>()
    private val pauseRequestedJobIds = ConcurrentHashMap.newKeySet<String>()
    private val deletedJobIds = ConcurrentHashMap.newKeySet<String>()

    fun tryAcquireJob(jobId: String): Boolean = activeJobIds.add(jobId)

    fun releaseJob(jobId: String) {
        activeJobIds.remove(jobId)
    }

    fun isJobActive(jobId: String): Boolean = activeJobIds.contains(jobId)

    fun requestPause(jobId: String) {
        pauseRequestedJobIds.add(jobId)
    }

    fun clearPauseRequest(jobId: String) {
        pauseRequestedJobIds.remove(jobId)
        deletedJobIds.remove(jobId)
    }

    fun isPauseRequested(jobId: String): Boolean = pauseRequestedJobIds.contains(jobId)

    fun markDeleted(jobId: String) {
        deletedJobIds.add(jobId)
        pauseRequestedJobIds.add(jobId)
    }

    fun isDeleted(jobId: String): Boolean = deletedJobIds.contains(jobId)
}

sealed class SubtitleRunOutcome {
    data object Completed : SubtitleRunOutcome()
    data object PausedByUser : SubtitleRunOutcome()
    data object AlreadyRunning : SubtitleRunOutcome()
    data class RetryNeeded(val delayMs: Long, val requireNetwork: Boolean) : SubtitleRunOutcome()
    data object FailedPermanent : SubtitleRunOutcome()
}

class SubtitleJobRunner(private val context: Context) {

    private val appContext = context.applicationContext
    private val db = ParsaDatabase.getInstance(appContext)
    private val settingsRepo = SettingsRepository(appContext)
    private val jobRepo = SubtitleJobRepository(db.subtitleJobDao())
    private val videoRepo = RecentVideoRepository(db.recentVideoDao())
    private val runnerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val geminiClient = GeminiFailoverClient { keyId, status, err ->
        runnerScope.launch {
            settingsRepo.updateApiKeyStatus(keyId, status, err)
        }
    }

    suspend fun runJob(
        jobId: String,
        onProgress: (title: String, text: String, progressPercent: Int, pauseLabel: String) -> Unit,
        onFinishedNotification: (title: String, text: String, isError: Boolean, retryLabel: String) -> Unit
    ): SubtitleRunOutcome {
        if (!SubtitleExecutionCoordinator.tryAcquireJob(jobId)) {
            return SubtitleRunOutcome.AlreadyRunning
        }

        try {
            var job = jobRepo.getJob(jobId) ?: return SubtitleRunOutcome.Completed
            if (job.status == SubtitleJobStatus.COMPLETED.name) return SubtitleRunOutcome.Completed
            if (SubtitleExecutionCoordinator.isPauseRequested(jobId)) {
                markPaused(job)
                return SubtitleRunOutcome.PausedByUser
            }

            val initialSettings = settingsRepo.settingsFlow.first()
            val initialStrings = stringsFor(initialSettings.uiLanguage)
            val enabledKeys = initialSettings.apiKeys.filter { it.enabled && it.key.isNotBlank() }

            if (enabledKeys.isEmpty()) {
                val updated = markJobError(
                    job = job,
                    errorMessage = initialStrings.noEnabledApiKey,
                    autoRetryable = false,
                    strings = initialStrings,
                    onFinishedNotification = onFinishedNotification
                )
                return SubtitleRunOutcome.FailedPermanent
            }

            val uri = Uri.parse(job.videoUri)
            val resolvedDurationMs = if (job.durationMs > 0L) {
                job.durationMs
            } else {
                AudioChunkExtractor.extractDurationMs(appContext, uri)
            }

            if (resolvedDurationMs <= 0L) {
                markJobError(
                    job = job,
                    errorMessage = initialStrings.noAudioTrack,
                    autoRetryable = false,
                    strings = initialStrings,
                    onFinishedNotification = onFinishedNotification
                )
                return SubtitleRunOutcome.FailedPermanent
            }

            val chunkMs = job.chunkDurationMs.coerceIn(6_000L, 45_000L)
            val totalChunks = ((resolvedDurationMs + chunkMs - 1L) / chunkMs).toInt().coerceAtLeast(1)

            val completedChunkSet = SubtitleJobRepository.decodeIntSet(job.completedChunksJson)
            if (completedChunkSet.isEmpty() && job.completedTranscribedChunks > 0) {
                val legacyCount = job.completedTranscribedChunks.coerceAtMost(totalChunks)
                for (i in 0 until legacyCount) completedChunkSet.add(i)
            }

            val transcribedCues = SrtExporter.cuesFromJson(job.transcribedCuesJson).toMutableList()
            var currentPhase = SubtitleJobPhase.fromString(job.phase)
            if (completedChunkSet.size < totalChunks) {
                currentPhase = SubtitleJobPhase.TRANSCRIBING
            } else if (job.translateEnabled && transcribedCues.isNotEmpty() && currentPhase == SubtitleJobPhase.TRANSCRIBING) {
                currentPhase = SubtitleJobPhase.TRANSLATING
            }

            job = job.copy(
                durationMs = resolvedDurationMs,
                chunkDurationMs = chunkMs,
                totalChunks = totalChunks,
                completedTranscribedChunks = completedChunkSet.size,
                completedChunksJson = SubtitleJobRepository.encodeIntSet(completedChunkSet),
                transcribedCueCount = transcribedCues.size,
                status = SubtitleJobStatus.RUNNING.name,
                phase = currentPhase.name,
                pausedByUser = false,
                autoRetryable = true,
                activeKeyCount = enabledKeys.size.coerceAtLeast(1),
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            jobRepo.upsertJob(job)

            val stateMutex = Mutex()
            val extractSemaphore = Semaphore(permits = 2)

            // =========================================================================
            // PHASE 1: PARALLEL MULTI-KEY AUDIO TRANSCRIPTION
            // =========================================================================
            if (currentPhase == SubtitleJobPhase.TRANSCRIBING) {
                val remainingChunks = (0 until totalChunks).filter { it !in completedChunkSet }
                if (remainingChunks.isNotEmpty()) {
                    val liveSettings = settingsRepo.settingsFlow.first()
                    val activeKeys = liveSettings.apiKeys.filter { it.enabled && it.key.isNotBlank() }
                    if (activeKeys.isEmpty()) {
                        markJobError(job, initialStrings.noEnabledApiKey, false, initialStrings, onFinishedNotification)
                        return SubtitleRunOutcome.FailedPermanent
                    }

                    val pct0 = (SubtitleJobRepository.computeProgressFraction(job) * 100f).roundToInt().coerceIn(0, 99)
                    onProgress(
                        job.videoTitle,
                        buildParallelProgressText(
                            base = initialStrings.subGenNotifTranscribing(completedChunkSet.size, totalChunks, pct0),
                            activeKeyCount = activeKeys.size
                        ),
                        pct0,
                        initialStrings.subGenPauseAction
                    )

                    val chunkQueue = ConcurrentLinkedQueue(remainingChunks)
                    val firstFailure = AtomicReference<Throwable?>(null)
                    val workerCount = minOf(activeKeys.size, remainingChunks.size, MAX_PARALLEL_WORKERS).coerceAtLeast(1)

                    try {
                        coroutineScope {
                            val parallelScope = this
                            val workers = (0 until workerCount).map { workerIdx ->
                                val pinnedKey = activeKeys[workerIdx]
                                launch(Dispatchers.IO) {
                                    while (isActive &&
                                        firstFailure.get() == null &&
                                        !SubtitleExecutionCoordinator.isPauseRequested(jobId)
                                    ) {
                                        val chunkIdx = chunkQueue.poll() ?: break
                                        val startMs = chunkIdx * chunkMs
                                        val lenMs = minOf(chunkMs, resolvedDurationMs - startMs).coerceAtLeast(1_000L)

                                        val chunkOutcome = processSingleChunkWithInProcessRetry(
                                            jobId = jobId,
                                            uri = uri,
                                            chunkIdx = chunkIdx,
                                            startMs = startMs,
                                            lenMs = lenMs,
                                            preferredKeyId = pinnedKey.id,
                                            extractSemaphore = extractSemaphore
                                        )

                                        if (chunkOutcome.isFailure) {
                                            val err = chunkOutcome.exceptionOrNull()
                                                ?: IllegalStateException("Transcription failed")
                                            if (err is CancellationException) throw err
                                            firstFailure.compareAndSet(null, err)
                                            parallelScope.cancel()
                                            break
                                        }

                                        val sttResult = chunkOutcome.getOrThrow()
                                        val iterSettings = settingsRepo.settingsFlow.first()
                                        val iterStrings = stringsFor(iterSettings.uiLanguage)

                                        val snapshot = withContext(NonCancellable) {
                                            stateMutex.withLock {
                                                completedChunkSet.add(chunkIdx)
                                                if (sttResult.cues.isNotEmpty()) {
                                                    val merged = (transcribedCues + sttResult.cues)
                                                        .distinctBy { it.id.ifBlank { "${it.startMs}_${it.text}" } }
                                                        .sortedBy { it.startMs }
                                                    transcribedCues.clear()
                                                    transcribedCues.addAll(merged)
                                                }
                                                job = job.copy(
                                                    completedTranscribedChunks = completedChunkSet.size,
                                                    completedChunksJson = SubtitleJobRepository.encodeIntSet(completedChunkSet),
                                                    transcribedCuesJson = SrtExporter.cuesToJson(transcribedCues),
                                                    transcribedCueCount = transcribedCues.size,
                                                    activeKeyCount = iterSettings.apiKeys.count { it.enabled && it.key.isNotBlank() }.coerceAtLeast(1),
                                                    lastModelUsed = sttResult.meta.modelUsed.ifBlank { job.lastModelUsed },
                                                    lastKeyLabelUsed = sttResult.meta.keyLabelUsed.ifBlank { job.lastKeyLabelUsed },
                                                    updatedAt = System.currentTimeMillis()
                                                )
                                                if (!SubtitleExecutionCoordinator.isDeleted(jobId) && jobRepo.getJob(jobId) != null) {
                                                    jobRepo.upsertJob(job)
                                                }
                                                job
                                            }
                                        }

                                        val pct = (SubtitleJobRepository.computeProgressFraction(snapshot) * 100f)
                                            .roundToInt().coerceIn(0, 99)
                                        onProgress(
                                            snapshot.videoTitle,
                                            buildParallelProgressText(
                                                base = iterStrings.subGenNotifTranscribing(
                                                    snapshot.completedTranscribedChunks,
                                                    totalChunks,
                                                    pct
                                                ),
                                                activeKeyCount = snapshot.activeKeyCount
                                            ),
                                            pct,
                                            iterStrings.subGenPauseAction
                                        )
                                    }
                                }
                            }
                            workers.forEach { it.join() }
                        }
                    } catch (ce: CancellationException) {
                        if (!currentCoroutineContext().isActive &&
                            firstFailure.get() == null &&
                            !SubtitleExecutionCoordinator.isPauseRequested(jobId)
                        ) {
                            throw ce
                        }
                    }

                    if (SubtitleExecutionCoordinator.isDeleted(jobId)) {
                        return SubtitleRunOutcome.PausedByUser
                    }

                    if (SubtitleExecutionCoordinator.isPauseRequested(jobId)) {
                        markPaused(job)
                        return SubtitleRunOutcome.PausedByUser
                    }

                    firstFailure.get()?.let { err ->
                        val latestSettings = settingsRepo.settingsFlow.first()
                        val latestStrings = stringsFor(latestSettings.uiLanguage)
                        return handleRunFailure(job, err, latestStrings, onFinishedNotification)
                    }
                }

                currentPhase = if (job.translateEnabled && transcribedCues.isNotEmpty()) {
                    SubtitleJobPhase.TRANSLATING
                } else {
                    SubtitleJobPhase.DONE
                }
                job = job.copy(
                    phase = currentPhase.name,
                    updatedAt = System.currentTimeMillis()
                )
                if (!SubtitleExecutionCoordinator.isDeleted(jobId) && jobRepo.getJob(jobId) != null) {
                    jobRepo.upsertJob(job)
                }
            }

            // =========================================================================
            // PHASE 2: PARALLEL MULTI-KEY COLLOQUIAL TRANSLATION
            // =========================================================================
            val existingTranslated = SrtExporter.cuesFromJson(job.translatedCuesJson)
            val translatedBySourceId = ConcurrentHashMap<String, SubtitleCue>().apply {
                existingTranslated.forEach { tl ->
                    val origId = tl.id.removePrefix("tr_")
                    put(origId, tl)
                }
            }

            if (job.translateEnabled && currentPhase == SubtitleJobPhase.TRANSLATING && transcribedCues.isNotEmpty()) {
                val indexedBatches = transcribedCues.chunked(TRANSLATE_BATCH_SIZE).mapIndexed { idx, batch ->
                    idx to batch
                }
                val completedBatchSet = SubtitleJobRepository.decodeIntSet(job.completedTranslateBatchesJson)
                if (completedBatchSet.isEmpty() && job.translatedCueCount > 0) {
                    val legacyBatches = job.translatedCueCount / TRANSLATE_BATCH_SIZE
                    for (b in 0 until legacyBatches.coerceAtMost(indexedBatches.size)) {
                        completedBatchSet.add(b)
                    }
                }

                val remainingBatches = indexedBatches.filter { (batchIdx, batch) ->
                    batchIdx !in completedBatchSet && batch.any { !translatedBySourceId.containsKey(it.id) }
                }

                if (remainingBatches.isNotEmpty()) {
                    val liveSettings = settingsRepo.settingsFlow.first()
                    val activeKeys = liveSettings.apiKeys.filter { it.enabled && it.key.isNotBlank() }
                    if (activeKeys.isEmpty()) {
                        markJobError(job, initialStrings.noEnabledApiKey, false, initialStrings, onFinishedNotification)
                        return SubtitleRunOutcome.FailedPermanent
                    }

                    val batchQueue = ConcurrentLinkedQueue(remainingBatches)
                    val firstFailure = AtomicReference<Throwable?>(null)
                    val workerCount = minOf(activeKeys.size, remainingBatches.size, MAX_PARALLEL_WORKERS).coerceAtLeast(1)

                    try {
                        coroutineScope {
                            val parallelScope = this
                            val workers = (0 until workerCount).map { workerIdx ->
                                val pinnedKey = activeKeys[workerIdx]
                                launch(Dispatchers.IO) {
                                    while (isActive &&
                                        firstFailure.get() == null &&
                                        !SubtitleExecutionCoordinator.isPauseRequested(jobId)
                                    ) {
                                        val (batchIdx, batch) = batchQueue.poll() ?: break
                                        val iterSettings = settingsRepo.settingsFlow.first()
                                        val iterStrings = stringsFor(iterSettings.uiLanguage)
                                        val targetLang = job.targetLanguage.ifBlank { iterSettings.defaultTargetLanguage }

                                        val tlOutcome = translateBatchWithInProcessRetry(
                                            jobId = jobId,
                                            cues = batch,
                                            targetLanguage = targetLang,
                                            preferredKeyId = pinnedKey.id
                                        )

                                        if (tlOutcome.isFailure) {
                                            val err = tlOutcome.exceptionOrNull()
                                                ?: IllegalStateException("Translation failed")
                                            if (err is CancellationException) throw err
                                            firstFailure.compareAndSet(null, err)
                                            parallelScope.cancel()
                                            break
                                        }

                                        val tlResult = tlOutcome.getOrThrow()
                                        val snapshot = withContext(NonCancellable) {
                                            stateMutex.withLock {
                                                completedBatchSet.add(batchIdx)
                                                batch.forEachIndexed { localIdx, orig ->
                                                    val trCue = tlResult.cues.getOrNull(localIdx)
                                                    if (trCue != null) {
                                                        translatedBySourceId[orig.id] = trCue
                                                    }
                                                }
                                                val orderedTranslated = transcribedCues.mapNotNull { translatedBySourceId[it.id] }
                                                job = job.copy(
                                                    translatedCuesJson = SrtExporter.cuesToJson(orderedTranslated),
                                                    translatedCueCount = orderedTranslated.size,
                                                    completedTranslateBatchesJson = SubtitleJobRepository.encodeIntSet(completedBatchSet),
                                                    activeKeyCount = iterSettings.apiKeys.count { it.enabled && it.key.isNotBlank() }.coerceAtLeast(1),
                                                    lastModelUsed = tlResult.meta.modelUsed.ifBlank { job.lastModelUsed },
                                                    lastKeyLabelUsed = tlResult.meta.keyLabelUsed.ifBlank { job.lastKeyLabelUsed },
                                                    updatedAt = System.currentTimeMillis()
                                                )
                                                if (!SubtitleExecutionCoordinator.isDeleted(jobId) && jobRepo.getJob(jobId) != null) {
                                                    jobRepo.upsertJob(job)
                                                }
                                                job
                                            }
                                        }

                                        val pct = (SubtitleJobRepository.computeProgressFraction(snapshot) * 100f)
                                            .roundToInt().coerceIn(80, 99)
                                        onProgress(
                                            snapshot.videoTitle,
                                            buildParallelProgressText(
                                                base = iterStrings.subGenNotifTranslating(
                                                    snapshot.translatedCueCount,
                                                    transcribedCues.size,
                                                    pct
                                                ),
                                                activeKeyCount = snapshot.activeKeyCount
                                            ),
                                            pct,
                                            iterStrings.subGenPauseAction
                                        )
                                    }
                                }
                            }
                            workers.forEach { it.join() }
                        }
                    } catch (ce: CancellationException) {
                        if (!currentCoroutineContext().isActive &&
                            firstFailure.get() == null &&
                            !SubtitleExecutionCoordinator.isPauseRequested(jobId)
                        ) {
                            throw ce
                        }
                    }

                    if (SubtitleExecutionCoordinator.isDeleted(jobId)) {
                        return SubtitleRunOutcome.PausedByUser
                    }

                    if (SubtitleExecutionCoordinator.isPauseRequested(jobId)) {
                        markPaused(job)
                        return SubtitleRunOutcome.PausedByUser
                    }

                    firstFailure.get()?.let { err ->
                        val latestSettings = settingsRepo.settingsFlow.first()
                        val latestStrings = stringsFor(latestSettings.uiLanguage)
                        return handleRunFailure(job, err, latestStrings, onFinishedNotification)
                    }
                }
            }

            // =========================================================================
            // FINALIZE & CACHE IN RECENT VIDEOS
            // =========================================================================
            val finalTranslated = if (job.translateEnabled) {
                transcribedCues.mapNotNull { translatedBySourceId[it.id] }
                    .ifEmpty { SrtExporter.cuesFromJson(job.translatedCuesJson) }
            } else {
                emptyList()
            }

            val finalTranscriptJson = SrtExporter.cuesToJson(transcribedCues)
            val finalTranslatedJson = if (job.translateEnabled && finalTranslated.isNotEmpty()) {
                SrtExporter.cuesToJson(finalTranslated)
            } else {
                null
            }

            videoRepo.saveAiSubtitles(
                uriString = job.videoUri,
                title = job.videoTitle,
                durationMs = job.durationMs,
                transcriptJson = finalTranscriptJson,
                translatedJson = finalTranslatedJson
            )

            if (SubtitleExecutionCoordinator.isDeleted(jobId) || jobRepo.getJob(jobId) == null) {
                return SubtitleRunOutcome.PausedByUser
            }
            job = job.copy(
                transcribedCueCount = transcribedCues.size,
                translatedCueCount = finalTranslated.size,
                translatedCuesJson = finalTranslatedJson ?: "[]",
                status = SubtitleJobStatus.COMPLETED.name,
                phase = SubtitleJobPhase.DONE.name,
                errorMessage = null,
                pausedByUser = false,
                autoRetryCount = 0,
                autoRetryable = false,
                updatedAt = System.currentTimeMillis()
            )
            jobRepo.upsertJob(job)

            val doneStrings = stringsFor(settingsRepo.settingsFlow.first().uiLanguage)
            val finalCueCount = if (finalTranslated.isNotEmpty()) finalTranslated.size else transcribedCues.size
            onFinishedNotification(
                job.videoTitle,
                doneStrings.subGenNotifCompleted(finalCueCount),
                false,
                doneStrings.subGenRetryAction
            )
            return SubtitleRunOutcome.Completed
        } finally {
            SubtitleExecutionCoordinator.clearPauseRequest(jobId)
            SubtitleExecutionCoordinator.releaseJob(jobId)
        }
    }

    private suspend fun processSingleChunkWithInProcessRetry(
        jobId: String,
        uri: Uri,
        chunkIdx: Int,
        startMs: Long,
        lenMs: Long,
        preferredKeyId: String,
        extractSemaphore: Semaphore
    ): Result<com.example.data.ai.TranscribeChunkResult> {
        val pcmRes = extractSemaphore.withPermit {
            AudioChunkExtractor.extractPcm16kMono(appContext, uri, startMs, lenMs)
        }
        if (pcmRes.isFailure) {
            return Result.failure(pcmRes.exceptionOrNull() ?: IllegalStateException("Audio extraction error"))
        }

        val pcmBytes = pcmRes.getOrThrow()
        if (pcmBytes.isEmpty()) {
            val s = settingsRepo.settingsFlow.first()
            return Result.success(
                com.example.data.ai.TranscribeChunkResult(
                    cues = emptyList(),
                    meta = com.example.data.ai.AiExecutionMeta(
                        modelUsed = s.modelPriorities.transcribeModels.firstOrNull().orEmpty(),
                        keyLabelUsed = s.apiKeys.firstOrNull { it.id == preferredKeyId }?.label.orEmpty()
                    )
                )
            )
        }

        var lastError: Throwable? = null
        val backoffsMs = longArrayOf(2_500L, 6_000L, 12_000L)
        for (attempt in 0..backoffsMs.size) {
            if (SubtitleExecutionCoordinator.isPauseRequested(jobId)) {
                return Result.failure(CancellationException("Paused by user"))
            }
            if (!isNetworkAvailable(appContext)) {
                return Result.failure(NetworkOfflineException("No active internet connection."))
            }
            val liveSettings = settingsRepo.settingsFlow.first()
            val sttRes = geminiClient.transcribeAudioChunk(
                pcm16kBytes = pcmBytes,
                compressedRestAudioProvider = {
                    AudioChunkExtractor.compressPcmToFastRestAudio(appContext, pcmBytes)
                },
                chunkStartMs = startMs,
                chunkDurationMs = lenMs,
                settings = liveSettings,
                directTranslateLanguage = null,
                preferredKeyId = preferredKeyId
            )
            if (sttRes.isSuccess) return sttRes
            val err = sttRes.exceptionOrNull() ?: IllegalStateException("Transcription failed")
            lastError = err
            if (isPermanentFailure(err) || attempt == backoffsMs.size) break
            delay(backoffsMs[attempt])
        }
        return Result.failure(lastError ?: IllegalStateException("Chunk $chunkIdx failed"))
    }

    private suspend fun translateBatchWithInProcessRetry(
        jobId: String,
        cues: List<SubtitleCue>,
        targetLanguage: String,
        preferredKeyId: String
    ): Result<com.example.data.ai.TranslateSubtitlesResult> {
        var lastError: Throwable? = null
        val backoffsMs = longArrayOf(2_500L, 6_000L, 12_000L)
        for (attempt in 0..backoffsMs.size) {
            if (SubtitleExecutionCoordinator.isPauseRequested(jobId)) {
                return Result.failure(CancellationException("Paused by user"))
            }
            if (!isNetworkAvailable(appContext)) {
                return Result.failure(NetworkOfflineException("No active internet connection."))
            }
            val liveSettings = settingsRepo.settingsFlow.first()
            val res = geminiClient.translateCueBatch(
                cues = cues,
                targetLanguage = targetLanguage,
                settings = liveSettings,
                preferredKeyId = preferredKeyId
            )
            if (res.isSuccess) return res
            val err = res.exceptionOrNull() ?: IllegalStateException("Translation failed")
            lastError = err
            if (isPermanentFailure(err) || attempt == backoffsMs.size) break
            delay(backoffsMs[attempt])
        }
        return Result.failure(lastError ?: IllegalStateException("Translation batch failed"))
    }

    private suspend fun markPaused(job: SubtitleJobEntity) {
        withContext(NonCancellable) {
            if (SubtitleExecutionCoordinator.isDeleted(job.id) || jobRepo.getJob(job.id) == null) return@withContext
            val paused = job.copy(
                status = SubtitleJobStatus.PAUSED.name,
                pausedByUser = true,
                updatedAt = System.currentTimeMillis()
            )
            jobRepo.upsertJob(paused)
        }
    }

    private suspend fun handleRunFailure(
        job: SubtitleJobEntity,
        err: Throwable,
        strings: AppStrings,
        onFinishedNotification: (title: String, text: String, isError: Boolean, retryLabel: String) -> Unit
    ): SubtitleRunOutcome {
        val permanent = isPermanentFailure(err)
        val nextRetryCount = if (permanent) job.autoRetryCount else (job.autoRetryCount + 1)
        val canAutoRetry = !permanent && nextRetryCount <= MAX_AUTO_RETRY_ATTEMPTS
        val errMsg = err.localizedMessage ?: strings.noEnabledApiKey

        markJobError(
            job = job.copy(autoRetryCount = nextRetryCount),
            errorMessage = errMsg,
            autoRetryable = canAutoRetry,
            strings = strings,
            onFinishedNotification = onFinishedNotification
        )

        return if (canAutoRetry) {
            val delayMs = when {
                err is NetworkOfflineException -> 5_000L
                nextRetryCount <= 2 -> 12_000L
                nextRetryCount <= 5 -> 30_000L
                else -> 60_000L
            }
            SubtitleRunOutcome.RetryNeeded(delayMs = delayMs, requireNetwork = true)
        } else {
            SubtitleRunOutcome.FailedPermanent
        }
    }

    private suspend fun markJobError(
        job: SubtitleJobEntity,
        errorMessage: String,
        autoRetryable: Boolean,
        strings: AppStrings,
        onFinishedNotification: (title: String, text: String, isError: Boolean, retryLabel: String) -> Unit
    ): SubtitleJobEntity {
        val updated = job.copy(
            status = SubtitleJobStatus.ERROR.name,
            errorMessage = errorMessage,
            autoRetryable = autoRetryable,
            pausedByUser = false,
            updatedAt = System.currentTimeMillis()
        )
        if (SubtitleExecutionCoordinator.isDeleted(job.id) || jobRepo.getJob(job.id) == null) {
            return updated
        }
        jobRepo.upsertJob(updated)
        val pct = (SubtitleJobRepository.computeProgressFraction(updated) * 100f).roundToInt().coerceIn(0, 99)
        val notifText = if (autoRetryable) {
            strings.subGenNotifAutoRetry(pct, updated.autoRetryCount.coerceAtLeast(1))
        } else {
            strings.subGenNotifError(pct, errorMessage)
        }
        onFinishedNotification(updated.videoTitle, notifText, true, strings.subGenRetryAction)
        return updated
    }

    private fun buildParallelProgressText(base: String, activeKeyCount: Int): String {
        return if (activeKeyCount > 1) "$base • ${activeKeyCount}x" else base
    }

    private fun isPermanentFailure(err: Throwable): Boolean {
        if (err is SecurityException || err is FileNotFoundException) return true
        val msg = err.message.orEmpty().lowercase()
        return "no audio track" in msg ||
            "تراک صوتی یافت نشد" in msg ||
            "هیچ کلید api فعالی" in msg ||
            "no active gemini api key" in msg ||
            "هیچ مدلی برای این قابلیت" in msg
    }

    private class NetworkOfflineException(message: String) : Exception(message)

    companion object {
        private const val MAX_PARALLEL_WORKERS = 8
        private const val MAX_AUTO_RETRY_ATTEMPTS = 20
        private const val TRANSLATE_BATCH_SIZE = 45

        fun isNetworkAvailable(context: Context): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val network = cm.activeNetwork ?: return false
                    val caps = cm.getNetworkCapabilities(network) ?: return false
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                } else {
                    @Suppress("DEPRECATION")
                    cm.activeNetworkInfo?.isConnected == true
                }
            }.getOrDefault(true)
        }
    }
}
