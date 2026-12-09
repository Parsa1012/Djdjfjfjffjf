package com.example.data.subtitle

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.model.SubtitleCue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

object SrtExporter {

    fun toSrtString(cues: List<SubtitleCue>): String {
        val validCues = cues
            .filter { it.text.isNotBlank() }
            .sortedBy { it.startMs }
        if (validCues.isEmpty()) return ""

        val sb = StringBuilder()
        validCues.forEachIndexed { index, cue ->
            val start = cue.startMs.coerceAtLeast(0L)
            val end = cue.endMs.coerceAtLeast(start + 200L)
            sb.append(index + 1).append('\n')
            sb.append(formatSrtTimestamp(start))
                .append(" --> ")
                .append(formatSrtTimestamp(end))
                .append('\n')
            sb.append(cue.text.trim()).append("\n\n")
        }
        return sb.toString().trimEnd() + "\n"
    }

    fun formatSrtTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val millis = clamped % 1_000L
        return String.format(
            Locale.US,
            "%02d:%02d:%02d,%03d",
            hours,
            minutes,
            seconds,
            millis
        )
    }

    private val KNOWN_MEDIA_EXTENSIONS = setOf(
        "mp4", "mkv", "avi", "mov", "webm", "flv", "wmv", "m4v",
        "ts", "m3u8", "3gp", "mpg", "mpeg", "ogg", "ogv",
        "srt", "vtt", "ass", "ssa"
    )

    fun cleanVideoBaseName(videoTitle: String): String {
        val trimmed = videoTitle.trim()
        val ext = trimmed.substringAfterLast('.', "").lowercase(Locale.US)
        val withoutExt = if (ext in KNOWN_MEDIA_EXTENSIONS && '.' in trimmed) {
            trimmed.substringBeforeLast('.')
        } else {
            trimmed
        }
        return withoutExt
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '.', '_')
            .ifBlank { "ParsaPlayer_Subtitle" }
    }

    fun extractLanguageCode(targetLanguage: String?): String? {
        val raw = targetLanguage?.trim().orEmpty().lowercase(Locale.US)
        if (raw.isEmpty()) return null
        return when {
            "فارسی" in raw || "persian" in raw || "farsi" in raw || raw == "fa" -> "fa"
            "english" in raw || "انگلیسی" in raw || raw == "en" -> "en"
            "عرب" in raw || "arabic" in raw || raw == "ar" -> "ar"
            "français" in raw || "francais" in raw || "french" in raw || "فرانس" in raw || raw == "fr" -> "fr"
            "español" in raw || "espanol" in raw || "spanish" in raw || "اسپانی" in raw || raw == "es" -> "es"
            "deutsch" in raw || "german" in raw || "آلمان" in raw || raw == "de" -> "de"
            "türk" in raw || "turkish" in raw || "ترکی" in raw || raw == "tr" -> "tr"
            "рус" in raw || "russian" in raw || "روسی" in raw || raw == "ru" -> "ru"
            else -> raw
                .replace(Regex("""\([^)]*\)"""), "")
                .replace(Regex("""[^a-z0-9_-]"""), "")
                .take(10)
                .ifBlank { null }
        }
    }

    fun buildSuggestedFileName(
        videoTitle: String,
        isTranslated: Boolean
    ): String {
        val base = cleanVideoBaseName(videoTitle)
        val suffix = if (isTranslated) "_ai_translated.srt" else "_ai.srt"
        return "$base$suffix"
    }

    fun buildVideoMatchedFileName(
        videoTitle: String,
        targetLanguage: String? = null,
        isTranslated: Boolean = false,
        isEdited: Boolean = false
    ): String {
        val base = cleanVideoBaseName(videoTitle)
        val langCode = extractLanguageCode(targetLanguage)
        return when {
            isEdited && isTranslated && langCode != null -> "$base.$langCode.edited.srt"
            isEdited -> "$base.edited.srt"
            isTranslated && langCode != null -> "$base.$langCode.srt"
            isTranslated -> "$base.translated.srt"
            else -> "$base.srt"
        }
    }

    fun saveSrtToUri(
        context: Context,
        uri: Uri,
        cues: List<SubtitleCue>
    ): Result<Unit> = runCatching {
        val srt = toSrtString(cues)
        require(srt.isNotBlank()) { "No subtitle cues to export." }
        val out = context.contentResolver.openOutputStream(uri, "wt")
            ?: context.contentResolver.openOutputStream(uri)
            ?: error("Could not open output stream.")
        out.use { stream ->
            stream.write(srt.toByteArray(Charsets.UTF_8))
            stream.flush()
        }
    }

    fun saveSrtToDownloads(
        context: Context,
        fileName: String,
        cues: List<SubtitleCue>
    ): Result<String> = runCatching {
        val srt = toSrtString(cues)
        require(srt.isNotBlank()) { "No subtitle cues to export." }
        val safeName = if (fileName.lowercase().endsWith(".srt")) fileName else "$fileName.srt"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ParsaPlayer")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create file in Downloads.")
            try {
                resolver.openOutputStream(itemUri)?.use { stream ->
                    stream.write(srt.toByteArray(Charsets.UTF_8))
                    stream.flush()
                } ?: error("Could not write to Downloads.")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            } catch (ex: Exception) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw ex
            }
            "Downloads/ParsaPlayer/$safeName"
        } else {
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                "ParsaPlayer"
            )
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, safeName)
            outFile.writeText(srt, Charsets.UTF_8)
            outFile.absolutePath
        }
    }

    fun cuesToJson(cues: List<SubtitleCue>): String {
        val arr = JSONArray()
        cues.forEach { cue ->
            arr.put(
                JSONObject().apply {
                    put("id", cue.id)
                    put("startMs", cue.startMs)
                    put("endMs", cue.endMs)
                    put("text", cue.text)
                }
            )
        }
        return arr.toString()
    }

    fun cuesFromJson(json: String?): List<SubtitleCue> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val text = obj.optString("text").trim()
                    if (text.isNotEmpty()) {
                        add(
                            SubtitleCue(
                                id = obj.optString("id", "cue_$i"),
                                startMs = obj.optLong("startMs", 0L),
                                endMs = obj.optLong("endMs", 0L),
                                text = text
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}
