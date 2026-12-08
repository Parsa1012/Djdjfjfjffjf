package com.example.data.local

import kotlinx.coroutines.flow.Flow

class RecentVideoRepository(private val dao: RecentVideoDao) {
    val recentVideos: Flow<List<RecentVideoEntity>> = dao.getAllRecentVideos()

    suspend fun getVideo(uriString: String): RecentVideoEntity? = dao.getVideoByUri(uriString)

    suspend fun recordOpenedVideo(uriString: String, title: String) {
        val existing = dao.getVideoByUri(uriString)
        if (existing == null) {
            dao.upsertVideo(
                RecentVideoEntity(
                    uriString = uriString,
                    title = title,
                    lastPlayedAt = System.currentTimeMillis()
                )
            )
        } else {
            dao.upsertVideo(existing.copy(title = title, lastPlayedAt = System.currentTimeMillis()))
        }
    }

    suspend fun updateProgress(uriString: String, positionMs: Long, durationMs: Long) {
        dao.updatePlaybackProgress(uriString, positionMs, durationMs)
    }

    suspend fun updateSubtitleOffset(uriString: String, offsetMs: Long) {
        dao.updateSubtitleOffset(uriString, offsetMs)
    }

    suspend fun saveAiSubtitles(
        uriString: String,
        title: String,
        durationMs: Long,
        transcriptJson: String?,
        translatedJson: String?
    ) {
        val existing = dao.getVideoByUri(uriString)
        if (existing == null) {
            dao.upsertVideo(
                RecentVideoEntity(
                    uriString = uriString,
                    title = title,
                    durationMs = durationMs,
                    aiTranscriptJson = transcriptJson,
                    aiTranslatedJson = translatedJson,
                    lastPlayedAt = System.currentTimeMillis()
                )
            )
        } else {
            dao.upsertVideo(
                existing.copy(
                    title = title.ifBlank { existing.title },
                    durationMs = if (durationMs > 0L) durationMs else existing.durationMs,
                    aiTranscriptJson = transcriptJson ?: existing.aiTranscriptJson,
                    aiTranslatedJson = translatedJson ?: existing.aiTranslatedJson
                )
            )
        }
    }

    suspend fun clearAiCache(uriString: String) {
        dao.clearAiCache(uriString)
    }

    suspend fun deleteVideo(uriString: String) {
        dao.deleteByUri(uriString)
    }
}
