package com.example.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.StudyAiRepository
import com.example.data.firebase.StudyRepository
import com.example.data.local.StudyMediaStorage
import com.example.data.model.ImageEntryKind
import com.example.data.model.LearningTable
import com.example.data.model.LearningTableType
import com.example.data.model.NoteSourceType
import com.example.data.model.PdfDocumentRecord
import com.example.data.model.PdfOperationKind
import com.example.data.model.StudyImageEntry
import com.example.data.model.StudyNote
import com.example.data.model.UiState
import com.example.data.pdf.DocumentExporter
import com.example.data.pdf.PdfBuildResult
import com.example.data.pdf.PdfCompressionPreset
import com.example.data.pdf.PdfCompressionResult
import com.example.data.pdf.PdfPageItem
import com.example.data.pdf.PdfToolboxEngine
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

private const val TAG = "JozveYarVM"
private const val STOP_TIMEOUT_MS = 5000L

sealed interface SummarizerUiState {
    data object Idle : SummarizerUiState
    data class Loading(val statusText: String, val streamedChars: Int = 0) : SummarizerUiState
    data class Completed(val noteId: String, val title: String) : SummarizerUiState
    data class Error(val message: String) : SummarizerUiState
}

sealed interface ImageStudioUiState {
    data object Idle : ImageStudioUiState
    data class Loading(val statusText: String) : ImageStudioUiState
    data class Success(
        val resultBitmap: Bitmap,
        val savedLocalPath: String,
        val kind: ImageEntryKind,
        val caption: String
    ) : ImageStudioUiState
    data class Error(val message: String) : ImageStudioUiState
}

sealed interface TableStudioUiState {
    data object Idle : TableStudioUiState
    data object Loading : TableStudioUiState
    data class Success(val tables: List<LearningTable>) : TableStudioUiState
    data class Error(val message: String) : TableStudioUiState
}

sealed interface PdfToolUiState {
    data object Idle : PdfToolUiState
    data class Loading(val statusText: String) : PdfToolUiState
    data class Compressed(val result: PdfCompressionResult) : PdfToolUiState
    data class Built(val result: PdfBuildResult, val kind: PdfOperationKind) : PdfToolUiState
    data class Error(val message: String) : PdfToolUiState
}

sealed interface ExportUiState {
    data object Idle : ExportUiState
    data class Exporting(val formatLabel: String) : ExportUiState
    data class Ready(val file: File, val mimeType: String, val displayName: String) : ExportUiState
    data class Error(val message: String) : ExportUiState
}

data class StagedImage(
    val id: String,
    val bitmap: Bitmap,
    val localPath: String,
    val caption: String
)

class JozveYarViewModel(
    private val studyRepository: StudyRepository,
    private val aiRepository: StudyAiRepository,
    val mediaStorage: StudyMediaStorage,
    private val documentExporter: DocumentExporter,
    val pdfToolboxEngine: PdfToolboxEngine,
    val currentUserId: String
) : ViewModel() {

    val notesState: StateFlow<UiState<List<StudyNote>>> = studyRepository.observeStudyNotes(currentUserId)
        .map<List<StudyNote>, UiState<List<StudyNote>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Error observing notes", root)
            emit(UiState.Error(root.localizedMessage ?: "خطا در دریافت جزوه‌ها"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val pdfDocsState: StateFlow<UiState<List<PdfDocumentRecord>>> = studyRepository.observePdfDocuments(currentUserId)
        .map<List<PdfDocumentRecord>, UiState<List<PdfDocumentRecord>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Error observing pdf documents", root)
            emit(UiState.Error(root.localizedMessage ?: "خطا در دریافت لیست فایل‌های PDF"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    private val _selectedNoteId = MutableStateFlow<String?>(null)
    val selectedNoteId: StateFlow<String?> = _selectedNoteId.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val selectedNoteTablesState: StateFlow<UiState<List<LearningTable>>> = _selectedNoteId
        .flatMapLatest { noteId ->
            if (noteId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                studyRepository.observeTablesForNote(currentUserId, noteId)
                    .map<List<LearningTable>, UiState<List<LearningTable>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val root = firestoreError ?: error
                        Log.w(TAG, "Error observing tables", root)
                        emit(UiState.Error(root.localizedMessage ?: "خطا در دریافت جداول"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    private val _summarizerState = MutableStateFlow<SummarizerUiState>(SummarizerUiState.Idle)
    val summarizerState: StateFlow<SummarizerUiState> = _summarizerState.asStateFlow()

    private val _stagedImages = MutableStateFlow<List<StagedImage>>(emptyList())
    val stagedImages: StateFlow<List<StagedImage>> = _stagedImages.asStateFlow()

    private val _stagedPdfFile = MutableStateFlow<Pair<File, String>?>(null)
    val stagedPdfFile: StateFlow<Pair<File, String>?> = _stagedPdfFile.asStateFlow()

    private val _imageStudioState = MutableStateFlow<ImageStudioUiState>(ImageStudioUiState.Idle)
    val imageStudioState: StateFlow<ImageStudioUiState> = _imageStudioState.asStateFlow()

    private val _studioSourceImage = MutableStateFlow<Pair<Bitmap, String>?>(null)
    val studioSourceImage: StateFlow<Pair<Bitmap, String>?> = _studioSourceImage.asStateFlow()

    private val _tableStudioState = MutableStateFlow<TableStudioUiState>(TableStudioUiState.Idle)
    val tableStudioState: StateFlow<TableStudioUiState> = _tableStudioState.asStateFlow()

    private val _pdfToolState = MutableStateFlow<PdfToolUiState>(PdfToolUiState.Idle)
    val pdfToolState: StateFlow<PdfToolUiState> = _pdfToolState.asStateFlow()

    private val _organizerPages = MutableStateFlow<List<PdfPageItem>>(emptyList())
    val organizerPages: StateFlow<List<PdfPageItem>> = _organizerPages.asStateFlow()

    private val _compressSourcePdf = MutableStateFlow<Pair<File, String>?>(null)
    val compressSourcePdf: StateFlow<Pair<File, String>?> = _compressSourcePdf.asStateFlow()

    private val _exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    fun clearToast() {
        _toastMessage.value = null
    }

    fun selectNote(noteId: String?) {
        _selectedNoteId.value = noteId
    }

    fun resetSummarizerState() {
        _summarizerState.value = SummarizerUiState.Idle
    }

    fun resetExportState() {
        _exportState.value = ExportUiState.Idle
    }

    fun resetPdfToolState() {
        _pdfToolState.value = PdfToolUiState.Idle
    }

    fun addSummarizerImages(uris: List<Uri>) {
        viewModelScope.launch {
            val current = _stagedImages.value.toMutableList()
            uris.forEach { uri ->
                if (current.size < 12) {
                    val (path, bmp) = mediaStorage.importImageUri(uri, maxDimension = 1400)
                    if (bmp != null && path.isNotBlank()) {
                        current.add(
                            StagedImage(
                                id = UUID.randomUUID().toString().take(8),
                                bitmap = bmp,
                                localPath = path,
                                caption = "تصویر جزوه ${current.size + 1}"
                            )
                        )
                    }
                }
            }
            _stagedImages.value = current
        }
    }

    fun removeStagedImage(id: String) {
        _stagedImages.value = _stagedImages.value.filterNot { it.id == id }
    }

    fun clearStagedInputs() {
        _stagedImages.value = emptyList()
        _stagedPdfFile.value = null
    }

    fun attachPdfForSummarizer(uri: Uri, displayName: String) {
        viewModelScope.launch {
            val copied = mediaStorage.copyUriToPdfWorkspace(uri, displayName)
            if (copied != null) {
                _stagedPdfFile.value = copied to displayName
                // Also extract up to 4 page images so user sees handout pages & can edit/include them
                try {
                    val pageBitmaps = pdfToolboxEngine.extractPagesAsImages(copied, maxPages = 4, targetWidthPx = 1100)
                    val existing = _stagedImages.value.toMutableList()
                    pageBitmaps.forEachIndexed { idx, bmp ->
                        if (existing.size < 12) {
                            val savedPath = mediaStorage.saveBitmap(bmp, "pdfpg")
                            existing.add(
                                StagedImage(
                                    id = UUID.randomUUID().toString().take(8),
                                    bitmap = bmp,
                                    localPath = savedPath,
                                    caption = "صفحه ${idx + 1} فایل PDF"
                                )
                            )
                        }
                    }
                    _stagedImages.value = existing
                } catch (e: Exception) {
                    Log.w(TAG, "Could not preview PDF pages as images", e)
                }
            } else {
                _toastMessage.value = "خواندن فایل PDF ناموفق بود."
            }
        }
    }

    fun clearStagedPdf() {
        _stagedPdfFile.value = null
    }

    fun summarizeHandout(
        customTitle: String,
        subject: String,
        folderName: String,
        rawText: String,
        detailLevel: String,
        preferredTableType: LearningTableType
    ) {
        val images = _stagedImages.value
        val pdfPair = _stagedPdfFile.value
        if (rawText.isBlank() && images.isEmpty() && pdfPair == null) {
            _summarizerState.value = SummarizerUiState.Error("لطفاً متن، تصویر یا فایل PDF جزوه را وارد کنید.")
            return
        }

        viewModelScope.launch {
            _summarizerState.value = SummarizerUiState.Loading("در حال تحلیل علمی جزوه و تصاویر با هوش مصنوعی...")
            try {
                val pdfBytes = pdfPair?.first?.let { file ->
                    if (file.length() <= 15 * 1024 * 1024) file.readBytes() else null
                }
                val result = aiRepository.summarizeHandout(
                    rawText = rawText,
                    images = images.map { it.bitmap },
                    pdfBytes = pdfBytes,
                    detailLevel = detailLevel,
                    preferredTableType = preferredTableType,
                    onStreamingChars = { chars ->
                        _summarizerState.value = SummarizerUiState.Loading(
                            statusText = "در حال نگارش خلاصه و طراحی جداول آموزشی...",
                            streamedChars = chars
                        )
                    }
                )

                val sourceType = when {
                    pdfPair != null -> NoteSourceType.PDF.name
                    images.isNotEmpty() -> NoteSourceType.IMAGE.name
                    else -> NoteSourceType.TEXT.name
                }

                val imageEntries = images.map {
                    StudyImageEntry(
                        id = it.id,
                        localPath = it.localPath,
                        caption = it.caption,
                        kind = ImageEntryKind.ORIGINAL.name
                    )
                }

                val note = StudyNote(
                    userId = currentUserId,
                    title = customTitle.trim().ifEmpty { result.title },
                    subject = subject.trim().ifEmpty { result.subject },
                    folderName = folderName.trim().ifEmpty { "عمومی" },
                    sourceType = sourceType,
                    summaryText = result.summaryText,
                    keyPoints = result.keyPoints,
                    glossaryItems = result.glossaryItems,
                    imageEntries = imageEntries
                )

                val saveResult = studyRepository.saveStudyNoteWithTables(
                    userId = currentUserId,
                    note = note,
                    tables = result.tables
                )

                saveResult.fold(
                    onSuccess = { noteId ->
                        clearStagedInputs()
                        _selectedNoteId.value = noteId
                        _summarizerState.value = SummarizerUiState.Completed(noteId, note.title)
                    },
                    onFailure = { err ->
                        _summarizerState.value = SummarizerUiState.Error(
                            err.localizedMessage ?: "ذخیره‌سازی خلاصه در پایگاه داده ناموفق بود."
                        )
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Summarization timed out", e)
                _summarizerState.value = SummarizerUiState.Error("زمان پردازش به پایان رسید. لطفاً دوباره تلاش کنید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Summarization failed", e)
                _summarizerState.value = SummarizerUiState.Error(
                    e.localizedMessage ?: "خطا در خلاصه‌سازی جزوه."
                )
            }
        }
    }

    fun loadSourceImageForStudio(uri: Uri) {
        viewModelScope.launch {
            val (path, bmp) = mediaStorage.importImageUri(uri, maxDimension = 1600)
            if (bmp != null && path.isNotBlank()) {
                _studioSourceImage.value = bmp to path
                _imageStudioState.value = ImageStudioUiState.Idle
            } else {
                _toastMessage.value = "بارگذاری تصویر ناموفق بود."
            }
        }
    }

    fun loadLocalPathForStudio(localPath: String) {
        val bmp = mediaStorage.loadBitmap(localPath)
        if (bmp != null) {
            _studioSourceImage.value = bmp to localPath
            _imageStudioState.value = ImageStudioUiState.Idle
        } else {
            _toastMessage.value = "تصویر روی دستگاه یافت نشد."
        }
    }

    fun enhanceStudioImage(instruction: String) {
        val src = _studioSourceImage.value?.first
        if (src == null) {
            _imageStudioState.value = ImageStudioUiState.Error("ابتدا یک تصویر از جزوه انتخاب کنید.")
            return
        }
        viewModelScope.launch {
            _imageStudioState.value = ImageStudioUiState.Loading("در حال اصلاح، پاک‌سازی و بازسازی تصویر علمی (ممکن است ۳۰ تا ۶۰ ثانیه زمان ببرد)...")
            try {
                val resultBmp = aiRepository.enhanceOrFixImage(src, instruction)
                val savedPath = mediaStorage.saveBitmap(resultBmp, "edited")
                _imageStudioState.value = ImageStudioUiState.Success(
                    resultBitmap = resultBmp,
                    savedLocalPath = savedPath,
                    kind = ImageEntryKind.EDITED,
                    caption = instruction.take(120).ifBlank { "تصویر اصلاح‌شده" }
                )
            } catch (e: TimeoutCancellationException) {
                _imageStudioState.value = ImageStudioUiState.Error("زمان پردازش تصویر به پایان رسید. دوباره تلاش کنید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image enhancement failed", e)
                _imageStudioState.value = ImageStudioUiState.Error(
                    e.localizedMessage ?: "اصلاح تصویر ناموفق بود."
                )
            }
        }
    }

    fun generateNewEducationalImage(
        topicPrompt: String,
        styleLabel: String,
        aspectRatio: AspectRatio?
    ) {
        if (topicPrompt.isBlank()) {
            _imageStudioState.value = ImageStudioUiState.Error("لطفاً موضوع نمودار یا تصویر علمی را وارد کنید.")
            return
        }
        viewModelScope.launch {
            _imageStudioState.value = ImageStudioUiState.Loading("در حال طراحی تصویر علمی جدید با هوش مصنوعی (۳۰ تا ۶۰ ثانیه)...")
            try {
                val resultBmp = aiRepository.generateEducationalImage(topicPrompt, styleLabel, aspectRatio)
                val savedPath = mediaStorage.saveBitmap(resultBmp, "gen")
                _imageStudioState.value = ImageStudioUiState.Success(
                    resultBitmap = resultBmp,
                    savedLocalPath = savedPath,
                    kind = ImageEntryKind.GENERATED,
                    caption = topicPrompt.take(120)
                )
            } catch (e: TimeoutCancellationException) {
                _imageStudioState.value = ImageStudioUiState.Error("زمان تولید تصویر به پایان رسید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image generation failed", e)
                _imageStudioState.value = ImageStudioUiState.Error(
                    e.localizedMessage ?: "تولید تصویر علمی ناموفق بود."
                )
            }
        }
    }

    fun attachStudioImageToNote(note: StudyNote, caption: String) {
        val state = _imageStudioState.value as? ImageStudioUiState.Success ?: return
        viewModelScope.launch {
            val updatedImages = note.imageEntries + StudyImageEntry(
                id = UUID.randomUUID().toString().take(8),
                localPath = state.savedLocalPath,
                caption = caption.trim().ifEmpty { state.caption },
                kind = state.kind.name
            )
            studyRepository.updateNoteImages(currentUserId, note.id, updatedImages).fold(
                onSuccess = { _toastMessage.value = "تصویر به جزوه «${note.title}» اضافه شد." },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در افزودن تصویر به جزوه" }
            )
        }
    }

    fun generateTablesInStudio(
        sourceText: String,
        tableType: LearningTableType,
        customFocus: String
    ) {
        if (sourceText.isBlank()) {
            _tableStudioState.value = TableStudioUiState.Error("لطفاً متن منبع یا یکی از جزوه‌ها را انتخاب کنید.")
            return
        }
        viewModelScope.launch {
            _tableStudioState.value = TableStudioUiState.Loading
            try {
                val tables = aiRepository.generateLearningTables(sourceText, tableType, customFocus)
                _tableStudioState.value = TableStudioUiState.Success(tables)
            } catch (e: TimeoutCancellationException) {
                _tableStudioState.value = TableStudioUiState.Error("زمان ساخت جدول به پایان رسید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Table generation failed", e)
                _tableStudioState.value = TableStudioUiState.Error(
                    e.localizedMessage ?: "خطا در ساخت جدول آموزشی"
                )
            }
        }
    }

    fun saveGeneratedTableToNote(noteId: String, table: LearningTable) {
        viewModelScope.launch {
            studyRepository.addLearningTable(currentUserId, noteId, table).fold(
                onSuccess = { _toastMessage.value = "جدول «${table.title}» به جزوه اضافه شد." },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در ذخیره جدول" }
            )
        }
    }

    fun updateLearningTable(noteId: String, table: LearningTable) {
        viewModelScope.launch {
            studyRepository.updateLearningTable(currentUserId, noteId, table).fold(
                onSuccess = { _toastMessage.value = "تغییرات جدول ذخیره شد." },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در ویرایش جدول" }
            )
        }
    }

    fun deleteLearningTable(noteId: String, tableId: String) {
        viewModelScope.launch {
            studyRepository.deleteLearningTable(currentUserId, noteId, tableId).fold(
                onSuccess = { _toastMessage.value = "جدول حذف شد." },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در حذف جدول" }
            )
        }
    }

    fun updateNoteDetails(
        note: StudyNote,
        newTitle: String,
        newSubject: String,
        newFolder: String,
        newSummary: String,
        newKeyPoints: List<String>
    ) {
        viewModelScope.launch {
            studyRepository.updateStudyNote(
                userId = currentUserId,
                noteId = note.id,
                title = newTitle,
                subject = newSubject,
                folderName = newFolder,
                summaryText = newSummary,
                keyPoints = newKeyPoints,
                imageEntries = note.imageEntries
            ).fold(
                onSuccess = { _toastMessage.value = "تغییرات جزوه ذخیره شد." },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در ویرایش جزوه" }
            )
        }
    }

    fun moveNoteToFolder(noteId: String, newFolder: String) {
        viewModelScope.launch {
            studyRepository.moveStudyNoteToFolder(currentUserId, noteId, newFolder).fold(
                onSuccess = { _toastMessage.value = "جزوه به پوشه «$newFolder» منتقل شد." },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در جابه‌جایی جزوه" }
            )
        }
    }

    fun deleteNote(noteId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            studyRepository.deleteStudyNote(currentUserId, noteId).fold(
                onSuccess = {
                    _toastMessage.value = "جزوه حذف شد."
                    onDeleted()
                },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در حذف جزوه" }
            )
        }
    }

    fun exportNoteToPdf(note: StudyNote, tables: List<LearningTable>) {
        viewModelScope.launch {
            _exportState.value = ExportUiState.Exporting("PDF")
            try {
                val safeName = note.title.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF._\\-]"), "_").take(50)
                val outFile = documentExporter.exportNoteToPdf(note, tables, "${safeName}_${System.currentTimeMillis()}.pdf")
                val pages = runCatching { pdfToolboxEngine.loadPdfPages(outFile, outFile.name, thumbWidthPx = 120).size }.getOrDefault(1)
                studyRepository.savePdfDocumentRecord(
                    userId = currentUserId,
                    displayName = "${note.title}.pdf",
                    folderName = note.folderName,
                    localPath = outFile.absolutePath,
                    pageCount = pages,
                    sizeBytes = outFile.length(),
                    originalSizeBytes = outFile.length(),
                    operationKind = PdfOperationKind.EXPORTED
                )
                _exportState.value = ExportUiState.Ready(
                    file = outFile,
                    mimeType = "application/pdf",
                    displayName = "${note.title}.pdf"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "PDF export failed", e)
                _exportState.value = ExportUiState.Error(e.localizedMessage ?: "خطا در تولید خروجی PDF")
            }
        }
    }

    fun exportNoteToDocx(note: StudyNote, tables: List<LearningTable>) {
        viewModelScope.launch {
            _exportState.value = ExportUiState.Exporting("Word (DOCX)")
            try {
                val safeName = note.title.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF._\\-]"), "_").take(50)
                val outFile = documentExporter.exportNoteToDocx(note, tables, "${safeName}_${System.currentTimeMillis()}.docx")
                _exportState.value = ExportUiState.Ready(
                    file = outFile,
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    displayName = "${note.title}.docx"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "DOCX export failed", e)
                _exportState.value = ExportUiState.Error(e.localizedMessage ?: "خطا در تولید خروجی Word")
            }
        }
    }

    // --- PDF Tools: Compression & Page Moving / Merging ---

    fun selectPdfForCompression(uri: Uri, displayName: String) {
        viewModelScope.launch {
            val copied = mediaStorage.copyUriToPdfWorkspace(uri, displayName)
            if (copied != null) {
                _compressSourcePdf.value = copied to displayName
                _pdfToolState.value = PdfToolUiState.Idle
            } else {
                _toastMessage.value = "خطا در باز کردن فایل PDF"
            }
        }
    }

    fun selectExistingRecordForCompression(record: PdfDocumentRecord) {
        val file = mediaStorage.resolveFile(record.localPath)
        if (file.exists()) {
            _compressSourcePdf.value = file to record.displayName
            _pdfToolState.value = PdfToolUiState.Idle
        } else {
            _toastMessage.value = "فایل PDF روی این دستگاه موجود نیست."
        }
    }

    fun compressSelectedPdf(preset: PdfCompressionPreset, folderName: String) {
        val source = _compressSourcePdf.value
        if (source == null) {
            _pdfToolState.value = PdfToolUiState.Error("ابتدا یک فایل PDF انتخاب کنید.")
            return
        }
        viewModelScope.launch {
            _pdfToolState.value = PdfToolUiState.Loading("در حال فشرده‌سازی صفحات PDF...")
            try {
                val result = pdfToolboxEngine.compressPdf(source.first, preset, source.second)
                studyRepository.savePdfDocumentRecord(
                    userId = currentUserId,
                    displayName = "فشرده_${source.second}",
                    folderName = folderName.ifBlank { "عمومی" },
                    localPath = result.outputFile.absolutePath,
                    pageCount = result.pageCount,
                    sizeBytes = result.compressedBytes,
                    originalSizeBytes = result.originalBytes,
                    operationKind = PdfOperationKind.COMPRESSED
                )
                _pdfToolState.value = PdfToolUiState.Compressed(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Compression failed", e)
                _pdfToolState.value = PdfToolUiState.Error(e.localizedMessage ?: "خطا در فشرده‌سازی PDF")
            }
        }
    }

    fun loadPdfIntoOrganizer(uri: Uri, displayName: String, append: Boolean) {
        viewModelScope.launch {
            _pdfToolState.value = PdfToolUiState.Loading("در حال خواندن صفحات PDF...")
            try {
                val copied = mediaStorage.copyUriToPdfWorkspace(uri, displayName)
                    ?: throw IllegalStateException("خطا در کپی کردن فایل PDF")
                val pages = pdfToolboxEngine.loadPdfPages(copied, displayName)
                _organizerPages.value = if (append) _organizerPages.value + pages else pages
                _pdfToolState.value = PdfToolUiState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Load PDF pages failed", e)
                _pdfToolState.value = PdfToolUiState.Error(e.localizedMessage ?: "خطا در بارگذاری صفحات PDF")
            }
        }
    }

    fun loadRecordIntoOrganizer(record: PdfDocumentRecord, append: Boolean) {
        val file = mediaStorage.resolveFile(record.localPath)
        if (!file.exists()) {
            _toastMessage.value = "فایل PDF روی این دستگاه یافت نشد."
            return
        }
        viewModelScope.launch {
            _pdfToolState.value = PdfToolUiState.Loading("در حال بارگذاری صفحات...")
            try {
                val pages = pdfToolboxEngine.loadPdfPages(file, record.displayName)
                _organizerPages.value = if (append) _organizerPages.value + pages else pages
                _pdfToolState.value = PdfToolUiState.Idle
            } catch (e: Exception) {
                _pdfToolState.value = PdfToolUiState.Error(e.localizedMessage ?: "خطا در بارگذاری صفحات")
            }
        }
    }

    fun moveOrganizerPage(fromIndex: Int, toIndex: Int) {
        val list = _organizerPages.value.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        _organizerPages.value = list
    }

    fun rotateOrganizerPage(index: Int) {
        val list = _organizerPages.value.toMutableList()
        if (index !in list.indices) return
        val current = list[index]
        list[index] = current.copy(rotationDegrees = (current.rotationDegrees + 90) % 360)
        _organizerPages.value = list
    }

    fun removeOrganizerPage(index: Int) {
        val list = _organizerPages.value.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        _organizerPages.value = list
    }

    fun clearOrganizerPages() {
        _organizerPages.value = emptyList()
    }

    fun buildReorderedOrMergedPdf(outputName: String, folderName: String) {
        val pages = _organizerPages.value
        if (pages.isEmpty()) {
            _pdfToolState.value = PdfToolUiState.Error("صفحه‌ای برای ساخت PDF وجود ندارد.")
            return
        }
        viewModelScope.launch {
            _pdfToolState.value = PdfToolUiState.Loading("در حال ساخت فایل PDF نهایی...")
            try {
                val distinctFiles = pages.map { it.sourceFile.absolutePath }.distinct().size
                val kind = if (distinctFiles > 1) PdfOperationKind.MERGED else PdfOperationKind.REORDERED
                val result = pdfToolboxEngine.reorderAndMergePdf(pages, outputName)
                studyRepository.savePdfDocumentRecord(
                    userId = currentUserId,
                    displayName = if (outputName.endsWith(".pdf", true)) outputName else "$outputName.pdf",
                    folderName = folderName.ifBlank { "عمومی" },
                    localPath = result.outputFile.absolutePath,
                    pageCount = result.pageCount,
                    sizeBytes = result.sizeBytes,
                    originalSizeBytes = result.sizeBytes,
                    operationKind = kind
                )
                _pdfToolState.value = PdfToolUiState.Built(result, kind)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Build PDF failed", e)
                _pdfToolState.value = PdfToolUiState.Error(e.localizedMessage ?: "خطا در ساخت فایل PDF")
            }
        }
    }

    fun movePdfRecordToFolder(docId: String, newFolder: String) {
        viewModelScope.launch {
            studyRepository.movePdfDocumentToFolder(currentUserId, docId, newFolder).fold(
                onSuccess = { _toastMessage.value = "فایل PDF به پوشه «$newFolder» منتقل شد." },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در جابه‌جایی PDF" }
            )
        }
    }

    fun deletePdfRecord(docId: String) {
        viewModelScope.launch {
            studyRepository.deletePdfDocumentRecord(currentUserId, docId).fold(
                onSuccess = { _toastMessage.value = "فایل از فهرست حذف شد." },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در حذف فایل" }
            )
        }
    }

    fun saveFileToUri(sourceFile: File, destUri: Uri) {
        viewModelScope.launch {
            pdfToolboxEngine.copyFileToDestinationUri(sourceFile, destUri).fold(
                onSuccess = { _toastMessage.value = "فایل با موفقیت در حافظه دستگاه ذخیره شد." },
                onFailure = { _toastMessage.value = it.localizedMessage ?: "خطا در ذخیره فایل" }
            )
        }
    }

    fun buildShareIntent(file: File, mimeType: String, title: String): Intent {
        return pdfToolboxEngine.buildShareIntent(file, mimeType, title)
    }
}
