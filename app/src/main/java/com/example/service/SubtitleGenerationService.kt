package com.example.service

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.example.data.local.ParsaDatabase
import com.example.data.local.SubtitleJobRepository
import com.example.data.model.SubtitleJobStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

class SubtitleGenerationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var jobRepo: SubtitleJobRepository
    private lateinit var notificationManager: NotificationManager
    private lateinit var jobRunner: SubtitleJobRunner

    private val pendingQueue = ConcurrentLinkedQueue<String>()
    private val queuedSet = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var currentJobId: String? = null
    private var workerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val db = ParsaDatabase.getInstance(applicationContext)
        jobRepo = SubtitleJobRepository(db.subtitleJobDao())
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        SubtitleNotificationHelper.ensureChannels(notificationManager)
        jobRunner = SubtitleJobRunner(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val jobId = intent?.getStringExtra(EXTRA_JOB_ID)

        if (action == ACTION_PAUSE && !jobId.isNullOrBlank()) {
            SubtitleExecutionCoordinator.requestPause(jobId)
            pendingQueue.remove(jobId)
            queuedSet.remove(jobId)
            serviceScope.launch {
                if (currentJobId != jobId) {
                    val job = jobRepo.getJob(jobId)
                    if (job != null && job.status != SubtitleJobStatus.COMPLETED.name) {
                        jobRepo.upsertJob(
                            job.copy(
                                status = SubtitleJobStatus.PAUSED.name,
                                pausedByUser = true,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                    SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(applicationContext, 5_000L)
                    stopIfIdle()
                }
            }
            return START_NOT_STICKY
        }

        val initialNotif = SubtitleNotificationHelper.buildProgressNotification(
            context = this,
            title = "ParsaPlayer",
            text = "Preparing subtitle generator...",
            progressPercent = 0,
            indeterminate = true,
            jobId = jobId
        )
        startForegroundCompat(initialNotif)

        if (!jobId.isNullOrBlank()) {
            SubtitleExecutionCoordinator.clearPauseRequest(jobId)
            if (queuedSet.add(jobId) && currentJobId != jobId) {
                pendingQueue.add(jobId)
            }
            serviceScope.launch {
                val existing = jobRepo.getJob(jobId)
                if (existing != null && existing.status != SubtitleJobStatus.COMPLETED.name) {
                    jobRepo.upsertJob(
                        existing.copy(
                            status = if (currentJobId == jobId) SubtitleJobStatus.RUNNING.name else SubtitleJobStatus.QUEUED.name,
                            pausedByUser = false,
                            autoRetryable = true,
                            autoRetryCount = 0,
                            errorMessage = null,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
                ensureWorkerRunning()
            }
        } else {
            serviceScope.launch {
                val pending = jobRepo.getPendingAutoResumeJobs()
                if (pending.isEmpty()) {
                    stopIfIdle()
                } else {
                    pending.forEach { job ->
                        if (queuedSet.add(job.id) && currentJobId != job.id) {
                            pendingQueue.add(job.id)
                        }
                    }
                    ensureWorkerRunning()
                }
            }
        }

        return START_REDELIVER_INTENT
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                SubtitleNotificationHelper.FOREGROUND_NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(SubtitleNotificationHelper.FOREGROUND_NOTIF_ID, notification)
        }
    }

    private fun ensureWorkerRunning() {
        if (workerJob?.isActive == true) return
        workerJob = serviceScope.launch {
            acquireWakeLock()
            var minRetryDelayMs: Long? = null
            var retryRequiresNetwork = true
            try {
                while (isActive) {
                    val nextId = pendingQueue.poll() ?: break
                    queuedSet.remove(nextId)
                    currentJobId = nextId
                    SubtitleNotificationHelper.cancelResultNotification(notificationManager, nextId)

                    val outcome = jobRunner.runJob(
                        jobId = nextId,
                        onProgress = { title, text, pct, pauseLabel ->
                            val notif = SubtitleNotificationHelper.buildProgressNotification(
                                context = this@SubtitleGenerationService,
                                title = title,
                                text = text,
                                progressPercent = pct,
                                indeterminate = false,
                                jobId = nextId,
                                pauseActionLabel = pauseLabel
                            )
                            notificationManager.notify(SubtitleNotificationHelper.FOREGROUND_NOTIF_ID, notif)
                        },
                        onFinishedNotification = { title, text, isError, retryLabel ->
                            SubtitleNotificationHelper.postResultNotification(
                                context = this@SubtitleGenerationService,
                                notificationManager = notificationManager,
                                jobId = nextId,
                                title = title,
                                text = text,
                                isError = isError,
                                retryActionLabel = retryLabel
                            )
                        }
                    )

                    if (outcome is SubtitleRunOutcome.RetryNeeded) {
                        minRetryDelayMs = minOf(minRetryDelayMs ?: outcome.delayMs, outcome.delayMs)
                        retryRequiresNetwork = retryRequiresNetwork || outcome.requireNetwork
                    }
                    currentJobId = null
                }
            } finally {
                currentJobId = null
                releaseWakeLock()
                val delayMs = minRetryDelayMs
                if (delayMs != null) {
                    SubtitleAutoResumeScheduler.scheduleRetry(
                        context = applicationContext,
                        delayMs = delayMs,
                        requireNetwork = retryRequiresNetwork
                    )
                } else {
                    SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(applicationContext, 8_000L)
                }
                stopIfIdle()
            }
        }
    }

    private fun stopIfIdle() {
        if (pendingQueue.isEmpty() && currentJobId == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ParsaPlayer::SubtitleGenLock")
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L)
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

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Ensure any in-progress or queued non-paused jobs resume cleanly in background via JobScheduler
        // even if the user swipes the app out of Recents.
        if (currentJobId != null || pendingQueue.isNotEmpty()) {
            SubtitleAutoResumeScheduler.scheduleRetry(
                context = applicationContext,
                delayMs = 3_000L,
                requireNetwork = true
            )
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (currentJobId != null || pendingQueue.isNotEmpty()) {
            SubtitleAutoResumeScheduler.scheduleRetry(
                context = applicationContext,
                delayMs = 4_000L,
                requireNetwork = true
            )
        }
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_OR_RESUME = "com.example.service.ACTION_START_OR_RESUME"
        const val ACTION_PAUSE = "com.example.service.ACTION_PAUSE"
        const val EXTRA_JOB_ID = "extra_job_id"

        fun startOrResumeJob(context: Context, jobId: String) {
            val intent = Intent(context, SubtitleGenerationService::class.java).apply {
                action = ACTION_START_OR_RESUME
                putExtra(EXTRA_JOB_ID, jobId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pauseJob(context: Context, jobId: String) {
            SubtitleExecutionCoordinator.requestPause(jobId)
            val intent = Intent(context, SubtitleGenerationService::class.java).apply {
                action = ACTION_PAUSE
                putExtra(EXTRA_JOB_ID, jobId)
            }
            runCatching { context.startService(intent) }
        }
    }
}
