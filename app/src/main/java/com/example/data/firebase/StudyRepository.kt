package com.example.data.firebase

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.model.LearningTable
import com.example.data.model.LearningTableType
import com.example.data.model.NoteSourceType
import com.example.data.model.PdfDocumentRecord
import com.example.data.model.PdfOperationKind
import com.example.data.model.StudyImageEntry
import com.example.data.model.StudyNote
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

private const val TAG = "StudyRepository"

class StudyRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("برای دسترسی به داده‌ها باید با حساب گوگل وارد شوید.")
    }

    fun observeStudyNotes(userId: String): Flow<List<StudyNote>> = flow {
        require(userId.isNotBlank()) { "شناسه کاربر نامعتبر است." }
        val path = "users/$userId/studyNotes"
        emitAll(
            db.collection("users").document(userId).collection("studyNotes")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        StudyNote::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeTablesForNote(userId: String, noteId: String): Flow<List<LearningTable>> = flow {
        require(userId.isNotBlank() && noteId.isNotBlank()) { "شناسه جزوه نامعتبر است." }
        val path = "users/$userId/studyNotes/$noteId/tables"
        emitAll(
            db.collection("users").document(userId)
                .collection("studyNotes").document(noteId)
                .collection("tables")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LearningTable::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePdfDocuments(userId: String): Flow<List<PdfDocumentRecord>> = flow {
        require(userId.isNotBlank()) { "شناسه کاربر نامعتبر است." }
        val path = "users/$userId/pdfDocuments"
        emitAll(
            db.collection("users").document(userId).collection("pdfDocuments")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PdfDocumentRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveStudyNoteWithTables(
        userId: String,
        note: StudyNote,
        tables: List<LearningTable>
    ): Result<String> {
        var docPath = "users/$userId/studyNotes"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "کاربر فعلی با شناسه درخواست هم‌خوانی ندارد." }

            val noteRef = db.collection("users").document(uid).collection("studyNotes").document()
            docPath = noteRef.path

            val safeTitle = note.title.trim().ifEmpty { "جزوه علمی" }.take(200)
            val safeSubject = note.subject.trim().take(100)
            val safeFolder = note.folderName.trim().ifEmpty { "عمومی" }.take(80)
            val safeSummary = note.summaryText.trim().ifEmpty { "خلاصه آماده شده است." }.take(60000)
            val safeSourceType = NoteSourceType.safeFrom(note.sourceType).name

            val notePayload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "subject" to safeSubject,
                "folderName" to safeFolder,
                "sourceType" to safeSourceType,
                "summaryText" to safeSummary,
                "keyPoints" to note.keyPoints.take(40).map { it.take(500) },
                "glossaryItems" to note.glossaryItems.take(50).map {
                    mapOf("term" to it.term.take(150), "definition" to it.definition.take(600))
                },
                "imageEntries" to note.imageEntries.take(20).map {
                    mapOf(
                        "id" to it.id.take(64),
                        "localPath" to it.localPath.take(400),
                        "caption" to it.caption.take(300),
                        "kind" to it.kind
                    )
                },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val batch = db.batch()
            batch.set(noteRef, notePayload)

            tables.take(10).forEach { table ->
                val tableRef = noteRef.collection("tables").document()
                val safeHeaders = table.headers.take(12).ifEmpty { listOf("مفهوم", "توضیح") }
                val tablePayload = mapOf(
                    "userId" to uid,
                    "noteId" to noteRef.id,
                    "title" to table.title.trim().ifEmpty { "جدول یادگیری" }.take(150),
                    "tableType" to LearningTableType.safeFrom(table.tableType).name,
                    "headers" to safeHeaders,
                    "rows" to table.rows.take(100).map { row ->
                        mapOf("cells" to row.cells.take(12))
                    },
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(tableRef, tablePayload)
            }

            batch.commit().await()
            Result.success(noteRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "saveStudyNoteWithTables failed", e)
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateStudyNote(
        userId: String,
        noteId: String,
        title: String,
        subject: String,
        folderName: String,
        summaryText: String,
        keyPoints: List<String>,
        imageEntries: List<StudyImageEntry>
    ): Result<Unit> {
        val docPath = "users/$userId/studyNotes/$noteId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "کاربر فعلی با شناسه درخواست هم‌خوانی ندارد." }
            require(noteId.isNotBlank()) { "شناسه جزوه نامعتبر است." }

            db.collection("users").document(uid)
                .collection("studyNotes").document(noteId)
                .update(
                    mapOf(
                        "title" to title.trim().ifEmpty { "جزوه علمی" }.take(200),
                        "subject" to subject.trim().take(100),
                        "folderName" to folderName.trim().ifEmpty { "عمومی" }.take(80),
                        "summaryText" to summaryText.trim().ifEmpty { "بدون متن" }.take(60000),
                        "keyPoints" to keyPoints.take(40),
                        "imageEntries" to imageEntries.take(20).map {
                            mapOf(
                                "id" to it.id.take(64),
                                "localPath" to it.localPath.take(400),
                                "caption" to it.caption.take(300),
                                "kind" to it.kind
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun moveStudyNoteToFolder(userId: String, noteId: String, newFolder: String): Result<Unit> {
        val docPath = "users/$userId/studyNotes/$noteId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid)
                .collection("studyNotes").document(noteId)
                .update(
                    mapOf(
                        "folderName" to newFolder.trim().ifEmpty { "عمومی" }.take(80),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateNoteImages(
        userId: String,
        noteId: String,
        imageEntries: List<StudyImageEntry>
    ): Result<Unit> {
        val docPath = "users/$userId/studyNotes/$noteId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid)
                .collection("studyNotes").document(noteId)
                .update(
                    mapOf(
                        "imageEntries" to imageEntries.take(20).map {
                            mapOf(
                                "id" to it.id.take(64),
                                "localPath" to it.localPath.take(400),
                                "caption" to it.caption.take(300),
                                "kind" to it.kind
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteStudyNote(userId: String, noteId: String): Result<Unit> {
        val docPath = "users/$userId/studyNotes/$noteId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val noteRef = db.collection("users").document(uid)
                .collection("studyNotes").document(noteId)
            val tablesSnap = noteRef.collection("tables").get().await()
            val batch = db.batch()
            tablesSnap.documents.forEach { batch.delete(it.reference) }
            batch.delete(noteRef)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addLearningTable(
        userId: String,
        noteId: String,
        table: LearningTable
    ): Result<String> {
        val path = "users/$userId/studyNotes/$noteId/tables"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val tableRef = db.collection("users").document(uid)
                .collection("studyNotes").document(noteId)
                .collection("tables").document()

            val safeHeaders = table.headers.take(12).ifEmpty { listOf("مورد", "توضیح") }
            tableRef.set(
                mapOf(
                    "userId" to uid,
                    "noteId" to noteId,
                    "title" to table.title.trim().ifEmpty { "جدول یادگیری" }.take(150),
                    "tableType" to LearningTableType.safeFrom(table.tableType).name,
                    "headers" to safeHeaders,
                    "rows" to table.rows.take(100).map { mapOf("cells" to it.cells.take(12)) },
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(tableRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateLearningTable(
        userId: String,
        noteId: String,
        table: LearningTable
    ): Result<Unit> {
        val path = "users/$userId/studyNotes/$noteId/tables/${table.id}"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(table.id.isNotBlank())
            val safeHeaders = table.headers.take(12).ifEmpty { listOf("مورد", "توضیح") }
            db.collection("users").document(uid)
                .collection("studyNotes").document(noteId)
                .collection("tables").document(table.id)
                .update(
                    mapOf(
                        "title" to table.title.trim().ifEmpty { "جدول یادگیری" }.take(150),
                        "tableType" to LearningTableType.safeFrom(table.tableType).name,
                        "headers" to safeHeaders,
                        "rows" to table.rows.take(100).map { mapOf("cells" to it.cells.take(12)) },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteLearningTable(userId: String, noteId: String, tableId: String): Result<Unit> {
        val path = "users/$userId/studyNotes/$noteId/tables/$tableId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid)
                .collection("studyNotes").document(noteId)
                .collection("tables").document(tableId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun savePdfDocumentRecord(
        userId: String,
        displayName: String,
        folderName: String,
        localPath: String,
        pageCount: Int,
        sizeBytes: Long,
        originalSizeBytes: Long,
        operationKind: PdfOperationKind
    ): Result<String> {
        val path = "users/$userId/pdfDocuments"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val ref = db.collection("users").document(uid).collection("pdfDocuments").document()
            ref.set(
                mapOf(
                    "userId" to uid,
                    "displayName" to displayName.trim().ifEmpty { "document.pdf" }.take(200),
                    "folderName" to folderName.trim().ifEmpty { "عمومی" }.take(80),
                    "localPath" to localPath.take(500),
                    "pageCount" to pageCount.coerceIn(0, 5000),
                    "sizeBytes" to sizeBytes.coerceAtLeast(0L),
                    "originalSizeBytes" to originalSizeBytes.coerceAtLeast(0L),
                    "operationKind" to operationKind.name,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun movePdfDocumentToFolder(
        userId: String,
        docId: String,
        newFolderName: String
    ): Result<Unit> {
        val path = "users/$userId/pdfDocuments/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid)
                .collection("pdfDocuments").document(docId)
                .update(
                    mapOf(
                        "folderName" to newFolderName.trim().ifEmpty { "عمومی" }.take(80),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePdfDocumentRecord(userId: String, docId: String): Result<Unit> {
        val path = "users/$userId/pdfDocuments/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid)
                .collection("pdfDocuments").document(docId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
