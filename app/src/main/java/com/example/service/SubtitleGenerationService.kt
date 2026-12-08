package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.ai.AudioChunkExtractor
import com.example.data.ai.GeminiFailoverClient
import com.example.data.local.ParsaDatabase
import com.example.data.local.RecentVideoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SubtitleJobEntity
import com.example.data.local.SubtitleJobRepository
import com.example.data.model.AppSettings
import com.example.data.model.SubtitleCue
import com.example.data.model.SubtitleJobPhase
import com.example.data.model.SubtitleJobStatus
import com.example.data.subtitle.SrtExporter
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.stringsFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.roundToInt

class SubtitleGenerationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var jobRepo: SubtitleJobRepository
    private lateinit var videoRepo: RecentVideoRepository
    private lateinit var notificationManager: NotificationManager
    private lateinit var geminiClient: GeminiFailoverClient

    private val pendingQueue = ConcurrentLinkedQueue<String>()
    private val queuedSet = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var currentJobId: String? = null
    @Volatile
    private var pauseRequestedForJobId: String? = null
    private var workerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val db = ParsaDatabase.getInstance(applicationContext)
        settingsRepo = SettingsRepository(applicationContext)
        jobRepo = SubtitleJobRepository(db.subtitleJobDao())
        videoRepo = RecentVideoRepository(db.recentVideoDao())
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()

        geminiClient = GeminiFailoverClient { keyId, status, err ->
            serviceScope.launch {
                val current = settingsRepo.settingsFlow.first()
                val updated = current.apiKeys.map { entry ->
                    if (entry.id == keyId) entry.copy(lastStatus = status, lastError = err) else entry
                }
                settingsRepo.saveApiKeys(updated)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val jobId = intent?.getStringExtra(EXTRA_JOB_ID)

        if (action == ACTION_PAUSE && !jobId.isNullOrBlank()) {
            pauseRequestedForJobId = jobId
            pendingQueue.remove(jobId)
            queuedSet.remove(jobId)
            serviceScope.launch {
                if (currentJobId != jobId) {
                    val job = jobRepo.getJob(jobId)
                    if (job != null && job.status != SubtitleJobStatus.COMPLETED.name) {
                        jobRepo.upsertJob(
                            job.copy(
                                status = SubtitleJobStatus.PAUSED.name,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                    stopIfIdle()
                }
            }
            return START_NOT_STICKY
        }

        val initialNotif = buildProgressNotification(
            title = "ParsaPlayer",
            text = "Preparing subtitle generator...",
            progressPercent = 0,
            indeterminate = true,
            jobId = jobId
        )
        startForegroundCompat(initialNotif)

        if (!jobId.isNullOrBlank()) {
            if (pauseRequestedForJobId == jobId) {
                pauseRequestedForJobId = null
            }
            if (queuedSet.add(jobId) && currentJobId != jobId) {
                pendingQueue.add(jobId)
            }
            serviceScope.launch {
                val existing = jobRepo.getJob(jobId)
                if (existing != null && existing.status != SubtitleJobStatus.COMPLETED.name) {
                    jobRepo.upsertJob(
                        existing.copy(
                            status = if (currentJobId == jobId) SubtitleJobStatus.RUNNING.name else SubtitleJobStatus.QUEUED.name,
                            errorMessage = null,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
                ensureWorkerRunning()
            }
        } else {
            stopIfIdle()
        }

        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                FOREGROUND_NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(FOREGROUND_NOTIF_ID, notification)
        }
    }

    private fun ensureWorkerRunning() {
        if (workerJob?.isActive == true) return
        workerJob = serviceScope.launch {
            acquireWakeLock()
            try {
                while (isActive) {
                    val nextId = pendingQueue.poll() ?: break
                    queuedSet.remove(nextId)
                    currentJobId = nextId
                    processSingleJob(nextId)
                    currentJobId = null
                }
            } finally {
                currentJobId = null
                releaseWakeLock()
                stopIfIdle()
            }
        }
    }

    private suspend fun processSingleJob(jobId: String) {
        var job = jobRepo.getJob(jobId) ?: return
        if (job.status == SubtitleJobStatus.COMPLETED.name) return

        notificationManager.cancel(resultNotifId(jobId))
        val settings = settingsRepo.settingsFlow.first()
        val strings = stringsFor(settings.uiLanguage)

        if (settings.apiKeys.none { it.enabled && it.key.isNotBlank() }) {
            markJobError(job, strings.noEnabledApiKey, strings)
            return
        }

        val uri = Uri.parse(job.videoUri)
        val resolvedDurationMs = if (job.durationMs > 0L) {
            job.durationMs
        } else {
            AudioChunkExtractor.extractDurationMs(applicationContext, uri)
        }

        if (resolvedDurationMs <= 0L) {
            markJobError(job, strings.noAudioTrack, strings)
            return
        }

        val chunkMs = job.chunkDurationMs.coerceIn(10_000L, 45_000L)
        val totalChunks = ((resolvedDurationMs + chunkMs - 1L) / chunkMs).toInt().coerceAtLeast(1)

        job = job.copy(
            durationMs = resolvedDurationMs,
            chunkDurationMs = chunkMs,
            totalChunks = totalChunks,
            status = SubtitleJobStatus.RUNNING.name,
            errorMessage = null,
            updatedAt = System.currentTimeMillis()
        )
        jobRepo.upsertJob(job)

        val transcribedCues = SrtExporter.cuesFromJson(job.transcribedCuesJson).toMutableList()
        var currentPhase = SubtitleJobPhase.fromString(job.phase)
        if (job.completedTranscribedChunks < totalChunks) {
            currentPhase = SubtitleJobPhase.TRANSCRIBING
            job = job.copy(phase = currentPhase.name)
            jobRepo.upsertJob(job)
        }

        // Phase 1: Chunk-by-chunk audio transcription (persisted after every single chunk)
        if (currentPhase == SubtitleJobPhase.TRANSCRIBING) {
            var chunkIdx = job.completedTranscribedChunks.coerceIn(0, totalChunks)
            while (chunkIdx < totalChunks) {
                if (pauseRequestedForJobId == jobId) {
                    pauseRequestedForJobId = null
                    job = job.copy(
                        status = SubtitleJobStatus.PAUSED.name,
                        updatedAt = System.currentTimeMillis()
                    )
                    jobRepo.upsertJob(job)
                    return
                }

                val liveSettings = settingsRepo.settingsFlow.first()
                val liveStrings = stringsFor(liveSettings.uiLanguage)
                val pct = (SubtitleJobRepository.computeProgressFraction(job) * 100f).roundToInt().coerceIn(0, 99)
                updateForegroundProgress(
                    title = job.videoTitle,
                    text = liveStrings.subGenNotifTranscribing(chunkIdx + 1, totalChunks, pct),
                    progressPercent = pct,
                    jobId = jobId
                )

                val startMs = chunkIdx * chunkMs
                val lenMs = minOf(chunkMs, resolvedDurationMs - startMs).coerceAtLeast(1_000L)

                val pcmRes = AudioChunkExtractor.extractPcm16kMono(applicationContext, uri, startMs, lenMs)
                if (pcmRes.isFailure) {
                    val errMsg = pcmRes.exceptionOrNull()?.localizedMessage ?: liveStrings.noAudioTrack
                    if (chunkIdx > 0 && "no audio data" in errMsg.lowercase() && chunkIdx >= totalChunks - 1) {
                        job = job.copy(
                            completedTranscribedChunks = totalChunks,
                            updatedAt = System.currentTimeMillis()
                        )
                        jobRepo.upsertJob(job)
                        break
                    }
                    markJobError(job, errMsg, liveStrings)
                    return
                }

                val pcmBytes = pcmRes.getOrThrow()
                val sttRes = geminiClient.transcribeAudioChunk(
                    pcm16kBytes = pcmBytes,
                    compressedRestAudioProvider = {
                        AudioChunkExtractor.compressPcmToFastRestAudio(applicationContext, pcmBytes)
                    },
                    chunkStartMs = startMs,
                    chunkDurationMs = lenMs,
                    settings = liveSettings,
                    directTranslateLanguage = null
                )

                if (sttRes.isFailure) {
                    val errMsg = sttRes.exceptionOrNull()?.localizedMessage ?: liveStrings.noEnabledApiKey
                    markJobError(job, errMsg, liveStrings)
                    return
                }

                val result = sttRes.getOrThrow()
                if (result.cues.isNotEmpty()) {
                    val merged = (transcribedCues + result.cues)
                        .distinctBy { "${it.startMs}_${it.text}" }
                        .sortedBy { it.startMs }
                    transcribedCues.clear()
                    transcribedCues.addAll(merged)
                }

                chunkIdx++
                job = job.copy(
                    completedTranscribedChunks = chunkIdx,
                    transcribedCuesJson = SrtExporter.cuesToJson(transcribedCues),
                    lastModelUsed = result.meta.modelUsed,
                    lastKeyLabelUsed = result.meta.keyLabelUsed,
                    updatedAt = System.currentTimeMillis()
                )
                jobRepo.upsertJob(job)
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
            jobRepo.upsertJob(job)
        }

        // Phase 2: Batch colloquial translation (persisted after every batch of 45 cues)
        var translatedCues = SrtExporter.cuesFromJson(job.translatedCuesJson).toMutableList()
        if (job.translateEnabled && currentPhase == SubtitleJobPhase.TRANSLATING && transcribedCues.isNotEmpty()) {
            val startCueIdx = job.translatedCueCount
                .coerceAtMost(translatedCues.size)
                .coerceIn(0, transcribedCues.size)
            if (translatedCues.size > startCueIdx) {
                translatedCues = translatedCues.take(startCueIdx).toMutableList()
            }

            val remaining = transcribedCues.drop(startCueIdx)
            val batches = remaining.chunked(45)
            for (batch in batches) {
                if (pauseRequestedForJobId == jobId) {
                    pauseRequestedForJobId = null
                    job = job.copy(
                        status = SubtitleJobStatus.PAUSED.name,
                        updatedAt = System.currentTimeMillis()
                    )
                    jobRepo.upsertJob(job)
                    return
                }

                val liveSettings = settingsRepo.settingsFlow.first()
                val liveStrings = stringsFor(liveSettings.uiLanguage)
                val pct = (SubtitleJobRepository.computeProgressFraction(job) * 100f).roundToInt().coerceIn(80, 99)
                updateForegroundProgress(
                    title = job.videoTitle,
                    text = liveStrings.subGenNotifTranslating(translatedCues.size, transcribedCues.size, pct),
                    progressPercent = pct,
                    jobId = jobId
                )

                val tlRes = geminiClient.translateCueBatch(
                    cues = batch,
                    targetLanguage = job.targetLanguage.ifBlank { liveSettings.defaultTargetLanguage },
                    settings = liveSettings
                )
                if (tlRes.isFailure) {
                    val errMsg = tlRes.exceptionOrNull()?.localizedMessage ?: liveStrings.noEnabledApiKey
                    markJobError(job, errMsg, liveStrings)
                    return
                }

                val tlResult = tlRes.getOrThrow()
                translatedCues.addAll(tlResult.cues)
                job = job.copy(
                    translatedCuesJson = SrtExporter.cuesToJson(translatedCues),
                    translatedCueCount = translatedCues.size,
                    lastModelUsed = tlResult.meta.modelUsed,
                    lastKeyLabelUsed = tlResult.meta.keyLabelUsed,
                    updatedAt = System.currentTimeMillis()
                )
                jobRepo.upsertJob(job)
            }
        }

        // Persist completed subtitles onto RecentVideoEntity so PlayerScreen loads them automatically
        val finalTranscriptJson = SrtExporter.cuesToJson(transcribedCues)
        val finalTranslatedJson = if (job.translateEnabled && translatedCues.isNotEmpty()) {
            SrtExporter.cuesToJson(translatedCues)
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

        job = job.copy(
            status = SubtitleJobStatus.COMPLETED.name,
            phase = SubtitleJobPhase.DONE.name,
            errorMessage = null,
            updatedAt = System.currentTimeMillis()
        )
        jobRepo.upsertJob(job)

        val doneStrings = stringsFor(settingsRepo.settingsFlow.first().uiLanguage)
        val finalCueCount = if (translatedCues.isNotEmpty()) translatedCues.size else transcribedCues.size
        postResultNotification(
            jobId = jobId,
            title = job.videoTitle,
            text = doneStrings.subGenNotifCompleted(finalCueCount),
            isError = false
        )
    }

    private suspend fun markJobError(job: SubtitleJobEntity, errorMessage: String, strings: AppStrings) {
        val updated = job.copy(
            status = SubtitleJobStatus.ERROR.name,
            errorMessage = errorMessage,
            updatedAt = System.currentTimeMillis()
        )
        jobRepo.upsertJob(updated)
        val pct = (SubtitleJobRepository.computeProgressFraction(updated) * 100f).roundToInt().coerceIn(0, 99)
        postResultNotification(
            jobId = updated.id,
            title = updated.videoTitle,
            text = strings.subGenNotifError(pct, errorMessage),
            isError = true
        )
    }

    private fun updateForegroundProgress(
        title: String,
        text: String,
        progressPercent: Int,
        jobId: String
    ) {
        notificationManager.notify(
            FOREGROUND_NOTIF_ID,
            buildProgressNotification(
                title = title,
                text = text,
                progressPercent = progressPercent,
                indeterminate = false,
                jobId = jobId
            )
        )
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        progressPercent: Int,
        indeterminate: Boolean,
        jobId: String?
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            200,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pip_play)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
            .setContentIntent(openIntent)

        if (!jobId.isNullOrBlank()) {
            val pauseIntent = PendingIntent.getService(
                this,
                jobId.hashCode(),
                Intent(this, SubtitleGenerationService::class.java).apply {
                    action = ACTION_PAUSE
                    putExtra(EXTRA_JOB_ID, jobId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(R.drawable.ic_pip_pause, "Pause", pauseIntent)
        }
        return builder.build()
    }

    private fun postResultNotification(
        jobId: String,
        title: String,
        text: String,
        isError: Boolean
    ) {
        val openIntent = PendingIntent.getActivity(
            this,
            300 + jobId.hashCode(),
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pip_play)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openIntent)

        if (isError) {
            val retryServiceIntent = Intent(this, SubtitleGenerationService::class.java).apply {
                action = ACTION_START_OR_RESUME
                putExtra(EXTRA_JOB_ID, jobId)
            }
            val retryPending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    this,
                    400 + jobId.hashCode(),
                    retryServiceIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getService(
                    this,
                    400 + jobId.hashCode(),
                    retryServiceIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            builder.addAction(R.drawable.ic_pip_play, "Retry", retryPending)
        }

        notificationManager.notify(resultNotifId(jobId), builder.build())
    }

    private fun stopIfIdle() {
        if (pendingQueue.isEmpty() && currentJobId == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val progressChannel = NotificationChannel(
                CHANNEL_ID,
                "Subtitle Generation Progress",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            val resultChannel = NotificationChannel(
                RESULT_CHANNEL_ID,
                "Subtitle Generation Status",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            notificationManager.createNotificationChannel(progressChannel)
            notificationManager.createNotificationChannel(resultChannel)
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ParsaPlayer::SubtitleGenLock")
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L) // up to 4 hours safety timeout
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    private fun resultNotifId(jobId: String): Int = 6000 + (jobId.hashCode() and 0x0FFF)

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_OR_RESUME = "com.example.service.ACTION_START_OR_RESUME"
        const val ACTION_PAUSE = "com.example.service.ACTION_PAUSE"
        const val EXTRA_JOB_ID = "extra_job_id"

        private const val CHANNEL_ID = "parsa_sub_gen_progress"
        private const val RESULT_CHANNEL_ID = "parsa_sub_gen_result"
        private const val FOREGROUND_NOTIF_ID = 5091

        fun startOrResumeJob(context: Context, jobId: String) {
            val intent = Intent(context, SubtitleGenerationService::class.java).apply {
                action = ACTION_START_OR_RESUME
                putExtra(EXTRA_JOB_ID, jobId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pauseJob(context: Context, jobId: String) {
            val intent = Intent(context, SubtitleGenerationService::class.java).apply {
                action = ACTION_PAUSE
                putExtra(EXTRA_JOB_ID, jobId)
            }
            context.startService(intent)
        }
    }
}
