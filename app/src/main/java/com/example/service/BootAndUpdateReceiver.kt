package com.example.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.ParsaDatabase
import com.example.data.local.SubtitleJobRepository
import com.example.data.model.SubtitleJobStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootAndUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appContext = context.applicationContext

        when (action) {
            ACTION_PAUSE_JOB -> {
                val jobId = intent.getStringExtra(SubtitleGenerationService.EXTRA_JOB_ID) ?: return
                SubtitleExecutionCoordinator.requestPause(jobId)
                SubtitleGenerationService.pauseJob(appContext, jobId)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = ParsaDatabase.getInstance(appContext)
                        val repo = SubtitleJobRepository(db.subtitleJobDao())
                        val job = repo.getJob(jobId)
                        if (job != null && job.status != SubtitleJobStatus.COMPLETED.name) {
                            repo.upsertJob(
                                job.copy(
                                    status = SubtitleJobStatus.PAUSED.name,
                                    pausedByUser = true,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        nm?.cancel(SubtitleNotificationHelper.BACKGROUND_PROGRESS_NOTIF_ID)
                        SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(appContext, 5_000L)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(appContext, 5_000L)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_PAUSE_JOB = "com.example.service.ACTION_PAUSE_JOB"
    }
}
