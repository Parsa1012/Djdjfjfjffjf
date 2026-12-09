package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class NoteSourceType(val persianLabel: String) {
    PDF("فایل PDF"),
    IMAGE("تصویر جزوه"),
    TEXT("متن علمی");

    companion object {
        fun safeFrom(raw: String?): NoteSourceType =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class ImageEntryKind(val persianLabel: String) {
    ORIGINAL("تصویر اصلی جزوه"),
    EDITED("اصلاح‌شده با هوش مصنوعی"),
    GENERATED("تولید‌شده با هوش مصنوعی");

    companion object {
        fun safeFrom(raw: String?): ImageEntryKind =
            entries.firstOrNull { it.name == raw } ?: ORIGINAL
    }
}

enum class LearningTableType(val persianLabel: String, val description: String) {
    COMPARISON("جدول مقایسه‌ای", "مقایسه مفاهیم، روش‌ها یا پدیده‌ها کنار هم"),
    CONCEPT_MATRIX("ماتریس مفاهیم", "دسته‌بندی ویژگی‌ها، کاربردها و مثال‌ها"),
    QA_STUDY("پرسش و پاسخ امتحانی", "سؤالات کلیدی به همراه پاسخ دقیق و نکته"),
    FORMULA_SHEET("برگه فرمول و روابط", "فرمول‌ها، متغیرها، واحدها و شرط کاربرد"),
    SUMMARY_GRID("جدول جمع‌بندی سریع", "مرور فشرده نکات طلایی هر بخش");

    companion object {
        fun safeFrom(raw: String?): LearningTableType =
            entries.firstOrNull { it.name == raw } ?: SUMMARY_GRID
    }
}

enum class PdfOperationKind(val persianLabel: String) {
    EXPORTED("خروجی جزوه"),
    COMPRESSED("فشرده‌شده"),
    REORDERED("جابه‌جایی صفحات"),
    MERGED("ادغام‌شده"),
    IMPORTED("واردشده");

    companion object {
        fun safeFrom(raw: String?): PdfOperationKind =
            entries.firstOrNull { it.name == raw } ?: IMPORTED
    }
}

@Keep
@IgnoreExtraProperties
data class GlossaryItem(
    val term: String = "",
    val definition: String = ""
)

@Keep
@IgnoreExtraProperties
data class StudyImageEntry(
    val id: String = "",
    val localPath: String = "",
    val caption: String = "",
    val kind: String = ImageEntryKind.ORIGINAL.name
)

@Keep
@IgnoreExtraProperties
data class StudyNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val subject: String = "",
    val folderName: String = "عمومی",
    val sourceType: String = NoteSourceType.TEXT.name,
    val summaryText: String = "",
    val keyPoints: List<String> = emptyList(),
    val glossaryItems: List<GlossaryItem> = emptyList(),
    val imageEntries: List<StudyImageEntry> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TableRowData(
    val cells: List<String> = emptyList()
)

@Keep
@IgnoreExtraProperties
data class LearningTable(
    @DocumentId val id: String = "",
    val userId: String = "",
    val noteId: String = "",
    val title: String = "",
    val tableType: String = LearningTableType.COMPARISON.name,
    val headers: List<String> = emptyList(),
    val rows: List<TableRowData> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PdfDocumentRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val folderName: String = "عمومی",
    val localPath: String = "",
    val pageCount: Long = 0L,
    val sizeBytes: Long = 0L,
    val originalSizeBytes: Long = 0L,
    val operationKind: String = PdfOperationKind.IMPORTED.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
