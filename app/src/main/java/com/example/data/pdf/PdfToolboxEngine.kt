package com.example.data.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import com.example.data.local.StudyMediaStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

enum class PdfCompressionPreset(
    val persianLabel: String,
    val description: String,
    val renderScale: Float,
    val jpegQuality: Int
) {
    HIGH_COMPRESSION("فشرده‌سازی حداکثری", "کمترین حجم فایل برای ارسال سریع", 1.1f, 42),
    BALANCED("متعادل (پیشنهادی)", "تعادل عالی بین وضوح متن و کاهش حجم", 1.5f, 68),
    HIGH_QUALITY("کیفیت بالا", "حفظ جزئیات نمودارها و فرمول‌ها با حجم کمتر", 2.0f, 84)
}

data class PdfPageItem(
    val id: String,
    val sourceFile: File,
    val sourceFileName: String,
    val originalPageIndex: Int,
    val rotationDegrees: Int = 0,
    val thumbnail: Bitmap
)

data class PdfCompressionResult(
    val outputFile: File,
    val pageCount: Int,
    val originalBytes: Long,
    val compressedBytes: Long
) {
    val savedPercent: Int
        get() = if (originalBytes <= 0L) 0 else (((originalBytes - compressedBytes) * 100.0) / originalBytes).toInt().coerceIn(0, 99)
}

data class PdfBuildResult(
    val outputFile: File,
    val pageCount: Int,
    val sizeBytes: Long
)

class PdfToolboxEngine(
    private val context: Context,
    private val mediaStorage: StudyMediaStorage
) {

    suspend fun loadPdfPages(
        pdfFile: File,
        displayName: String,
        thumbWidthPx: Int = 260
    ): List<PdfPageItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<PdfPageItem>()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (i in 0 until renderer.pageCount) {
                    renderer.openPage(i).use { page ->
                        val ratio = page.height.toFloat() / page.width.toFloat().coerceAtLeast(1f)
                        val w = thumbWidthPx
                        val h = (w * ratio).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        result.add(
                            PdfPageItem(
                                id = "${pdfFile.name}_${i}_${System.nanoTime()}",
                                sourceFile = pdfFile,
                                sourceFileName = displayName,
                                originalPageIndex = i,
                                rotationDegrees = 0,
                                thumbnail = bmp
                            )
                        )
                    }
                }
            }
        }
        result
    }

    suspend fun extractPagesAsImages(
        pdfFile: File,
        maxPages: Int = 6,
        targetWidthPx: Int = 1200
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val bitmaps = mutableListOf<Bitmap>()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val count = minOf(renderer.pageCount, maxPages)
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val ratio = page.height.toFloat() / page.width.toFloat().coerceAtLeast(1f)
                        val w = targetWidthPx
                        val h = (w * ratio).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmaps.add(bmp)
                    }
                }
            }
        }
        bitmaps
    }

    suspend fun compressPdf(
        sourceFile: File,
        preset: PdfCompressionPreset,
        outputFileName: String
    ): PdfCompressionResult = withContext(Dispatchers.IO) {
        val originalBytes = sourceFile.length()
        val outDoc = PdfDocument()
        var pageCount = 0

        ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                pageCount = renderer.pageCount
                for (i in 0 until renderer.pageCount) {
                    renderer.openPage(i).use { srcPage ->
                        val pageW = srcPage.width.coerceAtLeast(1)
                        val pageH = srcPage.height.coerceAtLeast(1)
                        val renderW = (pageW * preset.renderScale).toInt().coerceIn(200, 2200)
                        val renderH = (pageH * preset.renderScale).toInt().coerceIn(200, 3000)

                        val rawBmp = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
                        rawBmp.eraseColor(Color.WHITE)
                        srcPage.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        val jpegStream = ByteArrayOutputStream()
                        rawBmp.compress(Bitmap.CompressFormat.JPEG, preset.jpegQuality, jpegStream)
                        rawBmp.recycle()

                        val compressedBytes = jpegStream.toByteArray()
                        val compressedBmp = BitmapFactory.decodeByteArray(compressedBytes, 0, compressedBytes.size)

                        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, i + 1).create()
                        val destPage = outDoc.startPage(pageInfo)
                        val destCanvas = destPage.canvas
                        destCanvas.drawColor(Color.WHITE)
                        val matrix = Matrix().apply {
                            setScale(
                                pageW.toFloat() / compressedBmp.width.toFloat(),
                                pageH.toFloat() / compressedBmp.height.toFloat()
                            )
                        }
                        destCanvas.drawBitmap(compressedBmp, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
                        outDoc.finishPage(destPage)
                        compressedBmp.recycle()
                    }
                }
            }
        }

        val safeName = ensurePdfExtension(outputFileName)
        val outFile = mediaStorage.createPdfWorkspaceFile("compressed_${System.currentTimeMillis()}_$safeName")
        FileOutputStream(outFile).use { out ->
            outDoc.writeTo(out)
        }
        outDoc.close()

        PdfCompressionResult(
            outputFile = outFile,
            pageCount = pageCount,
            originalBytes = originalBytes,
            compressedBytes = outFile.length()
        )
    }

    suspend fun reorderAndMergePdf(
        pages: List<PdfPageItem>,
        outputFileName: String
    ): PdfBuildResult = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "حداقل یک صفحه برای ساخت PDF لازم است." }

        val outDoc = PdfDocument()
        val renderers = mutableMapOf<String, Pair<ParcelFileDescriptor, PdfRenderer>>()

        try {
            pages.forEachIndexed { newIndex, item ->
                val (_, renderer) = renderers.getOrPut(item.sourceFile.absolutePath) {
                    val pfd = ParcelFileDescriptor.open(item.sourceFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    pfd to PdfRenderer(pfd)
                }
                renderer.openPage(item.originalPageIndex).use { srcPage ->
                    val rot = ((item.rotationDegrees % 360) + 360) % 360
                    val swapDims = rot == 90 || rot == 270
                    val outW = if (swapDims) srcPage.height else srcPage.width
                    val outH = if (swapDims) srcPage.width else srcPage.height

                    val renderScale = 2.0f
                    val bmpW = (srcPage.width * renderScale).toInt().coerceIn(200, 2200)
                    val bmpH = (srcPage.height * renderScale).toInt().coerceIn(200, 2800)
                    val rawBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    rawBmp.eraseColor(Color.WHITE)
                    srcPage.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    val rotatedBmp = if (rot != 0) {
                        val m = Matrix().apply { postRotate(rot.toFloat()) }
                        Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true).also {
                            rawBmp.recycle()
                        }
                    } else {
                        rawBmp
                    }

                    val pageInfo = PdfDocument.PageInfo.Builder(outW.coerceAtLeast(1), outH.coerceAtLeast(1), newIndex + 1).create()
                    val destPage = outDoc.startPage(pageInfo)
                    val canvas: Canvas = destPage.canvas
                    canvas.drawColor(Color.WHITE)
                    val drawMatrix = Matrix().apply {
                        setScale(
                            outW.toFloat() / rotatedBmp.width.toFloat(),
                            outH.toFloat() / rotatedBmp.height.toFloat()
                        )
                    }
                    canvas.drawBitmap(rotatedBmp, drawMatrix, Paint(Paint.FILTER_BITMAP_FLAG))
                    outDoc.finishPage(destPage)
                    rotatedBmp.recycle()
                }
            }
        } finally {
            renderers.values.forEach { (pfd, renderer) ->
                runCatching { renderer.close() }
                runCatching { pfd.close() }
            }
        }

        val safeName = ensurePdfExtension(outputFileName)
        val outFile = mediaStorage.createPdfWorkspaceFile("reordered_${System.currentTimeMillis()}_$safeName")
        FileOutputStream(outFile).use { out ->
            outDoc.writeTo(out)
        }
        outDoc.close()

        PdfBuildResult(
            outputFile = outFile,
            pageCount = pages.size,
            sizeBytes = outFile.length()
        )
    }

    suspend fun copyFileToDestinationUri(sourceFile: File, destUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(destUri)?.use { output ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(output)
                }
            } ?: return@withContext Result.failure(IllegalStateException("امکان نوشتن در مسیر انتخاب‌شده وجود ندارد."))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun buildShareIntent(file: File, mimeType: String, chooserTitle: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(shareIntent, chooserTitle)
    }

    private fun ensurePdfExtension(name: String): String {
        val clean = name.trim().ifEmpty { "document" }.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF._\\-]"), "_")
        return if (clean.endsWith(".pdf", ignoreCase = true)) clean else "$clean.pdf"
    }
}
