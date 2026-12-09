package com.example.service

import android.app.NotificationManager
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Context
import com.example.data.local.ParsaDatabase
import com.example.data.local.SubtitleJobRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Background JobService that automatically resumes interrupted or errored subtitle generation jobs
 * even when the app is closed or swiped away, without calling startForegroundService from background.
 */
class SubtitleAutoResumeJobService : JobService() {

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeTask: Job? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        val appContext = applicationContext
        val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        SubtitleNotificationHelper.ensureChannels(notificationManager)

        activeTask?.cancel()
        activeTask = jobScope.launch {
            val db = ParsaDatabase.getInstance(appContext)
            val jobRepo = SubtitleJobRepository(db.subtitleJobDao())
            val runner = SubtitleJobRunner(appContext)
            var minRetryDelayMs: Long? = null

            try {
                val pendingJobs = jobRepo.getPendingAutoResumeJobs()
                for (pending in pendingJobs) {
                    if (!isActive) break
                    if (SubtitleExecutionCoordinator.isJobActive(pending.id)) continue

                    SubtitleNotificationHelper.cancelResultNotification(notificationManager, pending.id)
                    val outcome = runner.runJob(
                        jobId = pending.id,
                        onProgress = { title, text, pct, pauseLabel ->
                            val notif = SubtitleNotificationHelper.buildProgressNotification(
                                context = appContext,
                                title = title,
                                text = text,
                                progressPercent = pct,
                                indeterminate = false,
                                jobId = pending.id,
                                pauseActionLabel = pauseLabel
                            )
                            notificationManager.notify(
                                SubtitleNotificationHelper.BACKGROUND_PROGRESS_NOTIF_ID,
                                notif
                            )
                        },
                        onFinishedNotification = { title, text, isError, retryLabel ->
                            SubtitleNotificationHelper.postResultNotification(
                                context = appContext,
                                notificationManager = notificationManager,
                                jobId = pending.id,
                                title = title,
                                text = text,
                                isError = isError,
                                retryActionLabel = retryLabel
                            )
                        }
                    )

                    if (outcome is SubtitleRunOutcome.RetryNeeded) {
                        minRetryDelayMs = minOf(minRetryDelayMs ?: outcome.delayMs, outcome.delayMs)
                    }
                }
            } finally {
                notificationManager.cancel(SubtitleNotificationHelper.BACKGROUND_PROGRESS_NOTIF_ID)
                val retryDelay = minRetryDelayMs
                if (retryDelay != null) {
                    SubtitleAutoResumeScheduler.scheduleRetry(
                        context = appContext,
                        delayMs = retryDelay,
                        requireNetwork = true
                    )
                }
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        activeTask?.cancel()
        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        notificationManager?.cancel(SubtitleNotificationHelper.BACKGROUND_PROGRESS_NOTIF_ID)
        // Return true so JobScheduler reschedules automatically if interrupted before completion
        return true
    }

    override fun onDestroy() {
        activeTask?.cancel()
        jobScope.cancel()
        super.onDestroy()
    }
}
