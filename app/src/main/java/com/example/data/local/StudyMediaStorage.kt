package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "StudyMediaStorage"

class StudyMediaStorage(private val context: Context) {

    private val imagesDir: File
        get() = File(context.filesDir, "images").apply { mkdirs() }

    private val exportsDir: File
        get() = File(context.filesDir, "exports").apply { mkdirs() }

    private val pdfsDir: File
        get() = File(context.filesDir, "pdfs").apply { mkdirs() }

    suspend fun saveBitmap(bitmap: Bitmap, prefix: String = "img"): String = withContext(Dispatchers.IO) {
        val fileName = "${prefix}_${UUID.randomUUID().toString().take(8)}.png"
        val file = File(imagesDir, fileName)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        "images/$fileName"
    }

    suspend fun importImageUri(uri: Uri, maxDimension: Int = 1600): Pair<String, Bitmap?> = withContext(Dispatchers.IO) {
        val bitmap = decodeScaledBitmapFromUri(uri, maxDimension)
        if (bitmap == null) {
            return@withContext "" to null
        }
        val path = saveBitmap(bitmap, "orig")
        path to bitmap
    }

    fun loadBitmap(relativeOrAbsolutePath: String): Bitmap? {
        if (relativeOrAbsolutePath.isBlank()) return null
        val file = resolveFile(relativeOrAbsolutePath)
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode bitmap at $relativeOrAbsolutePath", e)
            null
        }
    }

    fun resolveFile(relativeOrAbsolutePath: String): File {
        val f = File(relativeOrAbsolutePath)
        return if (f.isAbsolute) f else File(context.filesDir, relativeOrAbsolutePath)
    }

    fun createExportFile(fileName: String): File = File(exportsDir, fileName)

    fun createPdfWorkspaceFile(fileName: String): File = File(pdfsDir, fileName)

    suspend fun copyUriToPdfWorkspace(uri: Uri, targetName: String): File? = withContext(Dispatchers.IO) {
        try {
            val safeName = targetName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            val dest = File(pdfsDir, "${System.currentTimeMillis()}_$safeName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext null
            dest
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy PDF from Uri", e)
            null
        }
    }

    fun decodeScaledBitmapFromUri(uri: Uri, maxDimension: Int = 1600): Bitmap? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            val origW = boundsOpts.outWidth
            val origH = boundsOpts.outHeight
            if (origW <= 0 || origH <= 0) return null

            var sampleSize = 1
            while (origW / sampleSize > maxDimension || origH / sampleSize > maxDimension) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode bitmap from Uri", e)
            null
        }
    }
}
