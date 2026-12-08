package com.example.data.local

import com.example.data.model.SubtitleCue
import com.example.data.model.SubtitleJobPhase
import com.example.data.model.SubtitleJobStatus
import com.example.data.subtitle.SrtExporter
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class SubtitleJobRepository(private val dao: SubtitleJobDao) {

    val allJobs: Flow<List<SubtitleJobEntity>> = dao.getAllJobs()

    suspend fun getJob(id: String): SubtitleJobEntity? = dao.getJobById(id)

    suspend fun upsertJob(job: SubtitleJobEntity) = dao.upsertJob(job)

    suspend fun deleteJob(id: String) = dao.deleteJobById(id)

    suspend fun createJob(
        videoUri: String,
        videoTitle: String,
        durationMs: Long,
        targetLanguage: String,
        translateEnabled: Boolean,
        chunkDurationMs: Long = 20_000L
    ): SubtitleJobEntity {
        val safeChunkMs = chunkDurationMs.coerceIn(10_000L, 45_000L)
        val totalChunks = if (durationMs > 0L) {
            ((durationMs + safeChunkMs - 1L) / safeChunkMs).toInt().coerceAtLeast(1)
        } else {
            0
        }
        val entity = SubtitleJobEntity(
            id = UUID.randomUUID().toString(),
            videoUri = videoUri,
            videoTitle = videoTitle,
            durationMs = durationMs,
            targetLanguage = targetLanguage,
            translateEnabled = translateEnabled,
            chunkDurationMs = safeChunkMs,
            totalChunks = totalChunks,
            completedTranscribedChunks = 0,
            transcribedCuesJson = "[]",
            translatedCuesJson = "[]",
            translatedCueCount = 0,
            status = SubtitleJobStatus.QUEUED.name,
            phase = SubtitleJobPhase.TRANSCRIBING.name,
            errorMessage = null,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        dao.upsertJob(entity)
        return entity
    }

    companion object {
        fun computeProgressFraction(job: SubtitleJobEntity): Float {
            val status = SubtitleJobStatus.fromString(job.status)
            if (status == SubtitleJobStatus.COMPLETED) return 1f
            val totalChunks = job.totalChunks.coerceAtLeast(1)
            val transcribeFrac = (job.completedTranscribedChunks.toFloat() / totalChunks.toFloat()).coerceIn(0f, 1f)
            if (!job.translateEnabled) return transcribeFrac

            val phase = SubtitleJobPhase.fromString(job.phase)
            return when (phase) {
                SubtitleJobPhase.TRANSCRIBING -> transcribeFrac * 0.80f
                SubtitleJobPhase.TRANSLATING -> {
                    val totalCues = SrtExporter.cuesFromJson(job.transcribedCuesJson).size.coerceAtLeast(1)
                    val tlFrac = (job.translatedCueCount.toFloat() / totalCues.toFloat()).coerceIn(0f, 1f)
                    0.80f + tlFrac * 0.20f
                }
                SubtitleJobPhase.DONE -> 1f
            }.coerceIn(0f, 1f)
        }
    }
}
