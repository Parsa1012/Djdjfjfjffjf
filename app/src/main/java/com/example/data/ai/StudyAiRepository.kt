package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.GlossaryItem
import com.example.data.model.LearningTable
import com.example.data.model.LearningTableType
import com.example.data.model.TableRowData
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "StudyAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class SummarizedHandoutResult(
    val title: String,
    val subject: String,
    val summaryText: String,
    val keyPoints: List<String>,
    val glossaryItems: List<GlossaryItem>,
    val tables: List<LearningTable>,
    val imageSuggestions: List<String>
)

class StudyAiRepository {

    private val summarySchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "عنوان دقیق و علمی جزوه به فارسی"),
                "subject" to Schema.string(description = "نام درس یا حوزه علمی به فارسی"),
                "summaryText" to Schema.string(
                    description = "خلاصه جامع، ساختاریافته و دقیق علمی به فارسی با حفظ اصطلاحات تخصصی انگلیسی و فرمول‌ها"
                ),
                "keyPoints" to Schema.array(
                    items = Schema.string(),
                    description = "فهرست نکات کلیدی و امتحانی"
                ),
                "glossaryItems" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "term" to Schema.string(description = "اصطلاح علمی"),
                            "definition" to Schema.string(description = "تعریف دقیق و روان فارسی")
                        )
                    ),
                    description = "واژه‌نامه اصطلاحات علمی متن"
                ),
                "tables" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "عنوان جدول یادگیری"),
                            "tableType" to Schema.enumeration(
                                values = listOf("COMPARISON", "CONCEPT_MATRIX", "QA_STUDY", "FORMULA_SHEET", "SUMMARY_GRID"),
                                description = "نوع جدول آموزشی"
                            ),
                            "headers" to Schema.array(
                                items = Schema.string(),
                                description = "سرستون‌های جدول"
                            ),
                            "rows" to Schema.array(
                                items = Schema.array(items = Schema.string()),
                                description = "ردیف‌های جدول، هر ردیف متناظر با سرستون‌ها"
                            )
                        )
                    ),
                    description = "۱ تا ۳ جدول آموزشی برای یادگیری عمیق‌تر جزوه"
                ),
                "imageSuggestions" to Schema.array(
                    items = Schema.string(),
                    description = "پیشنهاد موضوع تصویر یا نمودار علمی برای درک بهتر جزوه"
                )
            )
        )
    }

    private val tablesOnlySchema by lazy {
        Schema.obj(
            properties = mapOf(
                "tables" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "عنوان جدول یادگیری"),
                            "tableType" to Schema.enumeration(
                                values = listOf("COMPARISON", "CONCEPT_MATRIX", "QA_STUDY", "FORMULA_SHEET", "SUMMARY_GRID"),
                                description = "نوع جدول"
                            ),
                            "headers" to Schema.array(
                                items = Schema.string(),
                                description = "سرستون‌های جدول"
                            ),
                            "rows" to Schema.array(
                                items = Schema.array(items = Schema.string()),
                                description = "ردیف‌های جدول"
                            )
                        )
                    )
                )
            )
        )
    }

    private fun summaryConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = summarySchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun tablesConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = tablesOnlySchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val systemPrompt = content {
        text(
            "شما یک استاد دانشگاه و متخصص خلاصه‌سازی جزوات علمی به زبان فارسی هستید. " +
                "همیشه با دقت علمی بالا، ساختار منظم، اصطلاحات تخصصی دقیق (همراه با معادل انگلیسی درون پرانتز در صورت نیاز)، " +
                "و بدون حذف جزئیات کلیدی خلاصه بنویسید. جداول یادگیری را دقیق، مقایسه‌ای و قابل مطالعه طراحی کنید."
        )
    }

    private val primarySummaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = summaryConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackSummaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = summaryConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val primaryTableModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = tablesConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackTableModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = tablesConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun imageModel(aspectRatio: AspectRatio? = null): GenerativeModel {
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.IMAGE)
            if (aspectRatio != null) {
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(aspectRatio)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        }
        return Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = config
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun summarizeHandout(
        rawText: String,
        images: List<Bitmap>,
        pdfBytes: ByteArray?,
        detailLevel: String,
        preferredTableType: LearningTableType,
        onStreamingChars: (Int) -> Unit = {}
    ): SummarizedHandoutResult {
        val promptContent = content {
            text(
                buildString {
                    appendLine("لطفاً این جزوه علمی را با سطح جزئیات «$detailLevel» خلاصه و ساختاردهی کن.")
                    appendLine("حتماً:")
                    appendLine("۱) خلاصه جامع، بخش‌بندی‌شده و دقیق علمی به فارسی بنویس.")
                    appendLine("۲) نکات کلیدی و امتحانی را استخراج کن.")
                    appendLine("۳) واژه‌نامه اصطلاحات علمی را استخراج کن.")
                    appendLine("۴) حداقل ۱ تا ۲ جدول آموزشی بساز (اولویت اول: ${preferredTableType.name}).")
                    appendLine("۵) اگر تصاویر یا نمودارهایی در جزوه هست، محتوای علمی آن‌ها را هم در خلاصه و جداول لحاظ کن و پیشنهاد تصویر علمی بده.")
                    if (rawText.isNotBlank()) {
                        appendLine("\nمتن جزوه:\n$rawText")
                    }
                }
            )
            images.take(8).forEach { bmp ->
                image(bmp)
            }
            if (pdfBytes != null && pdfBytes.size <= 15 * 1024 * 1024) {
                inlineData(pdfBytes, "application/pdf")
            }
        }

        val jsonString = runWithFallback(primarySummaryModel, fallbackSummaryModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamingChars(buffer.length)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("مدل هوش مصنوعی پاسخی برنگرداند.")
        }

        return parseSummarizedResult(jsonString)
    }

    suspend fun generateLearningTables(
        sourceSummary: String,
        tableType: LearningTableType,
        customFocus: String
    ): List<LearningTable> {
        val prompt = buildString {
            appendLine("بر اساس متن علمی زیر، ۱ یا ۲ جدول یادگیری از نوع ${tableType.name} (${tableType.persianLabel}) بساز.")
            if (customFocus.isNotBlank()) {
                appendLine("تمرکز ویژه کاربر: $customFocus")
            }
            appendLine("\nمتن منبع:\n$sourceSummary")
        }

        val jsonString = runWithFallback(primaryTableModel, fallbackTableModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("پاسخی برای ساخت جدول دریافت نشد.")
        }

        val json = JSONObject(jsonString)
        return parseTablesArray(json)
    }

    suspend fun enhanceOrFixImage(
        inputBitmap: Bitmap,
        editInstruction: String
    ): Bitmap {
        val prompt = content {
            image(inputBitmap)
            text(
                "Enhance and repair this scientific/academic handout diagram according to the instruction. " +
                    "Make lines crisp, background clean white or light academic paper, remove camera shadows/blur/skew, " +
                    "and keep scientific accuracy. User instruction: $editInstruction"
            )
        }
        return withTimeout(IMAGE_TIMEOUT_MS) {
            val response = imageModel(aspectRatio = null).generateContent(prompt)
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            imagePart?.image ?: throw IllegalStateException("تصویری از مدل دریافت نشد.")
        }
    }

    suspend fun generateEducationalImage(
        topicPrompt: String,
        styleLabel: String,
        aspectRatio: AspectRatio?
    ): Bitmap {
        val fullPrompt =
            "Create a clear, accurate, textbook-quality scientific educational diagram or illustration. " +
                "Style: $styleLabel. Clean composition, crisp vector-like scientific labeling or clean visual clarity, " +
                "high contrast on clean background. Topic: $topicPrompt"

        return withTimeout(IMAGE_TIMEOUT_MS) {
            val response = imageModel(aspectRatio = aspectRatio).generateContent(fullPrompt)
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            imagePart?.image ?: throw IllegalStateException("تصویر آموزشی تولید نشد.")
        }
    }

    private fun parseSummarizedResult(jsonString: String): SummarizedHandoutResult {
        val json = JSONObject(jsonString)
        val title = json.optString("title", "خلاصه جزوه علمی")
        val subject = json.optString("subject", "علوم")
        val summaryText = json.optString("summaryText", "")

        val keyPoints = mutableListOf<String>()
        val kpArray = json.optJSONArray("keyPoints")
        if (kpArray != null) {
            for (i in 0 until kpArray.length()) {
                val pt = kpArray.optString(i).trim()
                if (pt.isNotEmpty()) keyPoints.add(pt)
            }
        }

        val glossary = mutableListOf<GlossaryItem>()
        val glArray = json.optJSONArray("glossaryItems")
        if (glArray != null) {
            for (i in 0 until glArray.length()) {
                val obj = glArray.optJSONObject(i) ?: continue
                val term = obj.optString("term").trim()
                val def = obj.optString("definition").trim()
                if (term.isNotEmpty() && def.isNotEmpty()) {
                    glossary.add(GlossaryItem(term = term, definition = def))
                }
            }
        }

        val tables = parseTablesArray(json)

        val suggestions = mutableListOf<String>()
        val sugArray = json.optJSONArray("imageSuggestions")
        if (sugArray != null) {
            for (i in 0 until sugArray.length()) {
                val s = sugArray.optString(i).trim()
                if (s.isNotEmpty()) suggestions.add(s)
            }
        }

        return SummarizedHandoutResult(
            title = title,
            subject = subject,
            summaryText = summaryText,
            keyPoints = keyPoints,
            glossaryItems = glossary,
            tables = tables,
            imageSuggestions = suggestions
        )
    }

    private fun parseTablesArray(json: JSONObject): List<LearningTable> {
        val result = mutableListOf<LearningTable>()
        val tablesArray = json.optJSONArray("tables") ?: return result
        for (i in 0 until tablesArray.length()) {
            val tObj = tablesArray.optJSONObject(i) ?: continue
            val tTitle = tObj.optString("title", "جدول یادگیری")
            val tType = LearningTableType.safeFrom(tObj.optString("tableType")).name
            val headersArr = tObj.optJSONArray("headers") ?: continue
            val headers = (0 until headersArr.length()).map { headersArr.optString(it) }
            if (headers.isEmpty()) continue

            val rowsArr = tObj.optJSONArray("rows")
            val rows = mutableListOf<TableRowData>()
            if (rowsArr != null) {
                for (r in 0 until rowsArr.length()) {
                    val rowArr = rowsArr.optJSONArray(r) ?: continue
                    val cells = (0 until headers.size).map { c ->
                        if (c < rowArr.length()) rowArr.optString(c) else ""
                    }
                    rows.add(TableRowData(cells = cells))
                }
            }
            result.add(
                LearningTable(
                    title = tTitle,
                    tableType = tType,
                    headers = headers,
                    rows = rows
                )
            )
        }
        return result
    }
}
