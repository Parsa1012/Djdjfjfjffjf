package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.StudyMediaStorage
import com.example.data.model.PdfDocumentRecord
import com.example.data.model.PdfOperationKind
import com.example.data.model.UiState
import com.example.data.pdf.PdfCompressionPreset
import com.example.data.pdf.PdfPageItem
import com.example.ui.PdfToolUiState
import com.example.ui.components.ExportReadyCard
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.components.formatBytes
import java.io.File

@Composable
fun PdfToolsScreen(
    pdfDocsState: UiState<List<PdfDocumentRecord>>,
    compressSource: Pair<File, String>?,
    organizerPages: List<PdfPageItem>,
    pdfToolState: PdfToolUiState,
    mediaStorage: StudyMediaStorage,
    onSelectPdfForCompress: (Uri, String) -> Unit,
    onSelectRecordForCompress: (PdfDocumentRecord) -> Unit,
    onCompressPdf: (PdfCompressionPreset, String) -> Unit,
    onLoadPdfForOrganizer: (Uri, String, Boolean) -> Unit,
    onLoadRecordForOrganizer: (PdfDocumentRecord, Boolean) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onRotatePage: (Int) -> Unit,
    onRemovePage: (Int) -> Unit,
    onClearOrganizer: () -> Unit,
    onBuildOrganizerPdf: (String, String) -> Unit,
    onMoveRecordFolder: (String, String) -> Unit,
    onDeleteRecord: (String) -> Unit,
    onSaveFileToUri: (File, Uri) -> Unit,
    onShareFile: (File, String, String) -> Unit,
    onResetToolState: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val records = (pdfDocsState as? UiState.Success)?.data.orEmpty()

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0; onResetToolState() },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3)
                ) {
                    Text("فشرده‌سازی", maxLines = 1)
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1; onResetToolState() },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3)
                ) {
                    Text("جابه‌جایی صفحات", maxLines = 1)
                }
                SegmentedButton(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2; onResetToolState() },
                    shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3)
                ) {
                    Text("پوشه و فایل‌ها", maxLines = 1)
                }
            }

            when (selectedTab) {
                0 -> PdfCompressTab(
                    records = records,
                    compressSource = compressSource,
                    pdfToolState = pdfToolState,
                    onSelectPdf = onSelectPdfForCompress,
                    onSelectRecord = onSelectRecordForCompress,
                    onCompress = onCompressPdf,
                    onSaveFileToUri = onSaveFileToUri,
                    onShareFile = onShareFile,
                    onReset = onResetToolState
                )
                1 -> PdfOrganizerTab(
                    records = records,
                    pages = organizerPages,
                    pdfToolState = pdfToolState,
                    onLoadPdf = onLoadPdfForOrganizer,
                    onLoadRecord = onLoadRecordForOrganizer,
                    onMovePage = onMovePage,
                    onRotatePage = onRotatePage,
                    onRemovePage = onRemovePage,
                    onClear = onClearOrganizer,
                    onBuildPdf = onBuildOrganizerPdf,
                    onSaveFileToUri = onSaveFileToUri,
                    onShareFile = onShareFile,
                    onReset = onResetToolState
                )
                else -> PdfFilesManagerTab(
                    records = records,
                    mediaStorage = mediaStorage,
                    onMoveFolder = onMoveRecordFolder,
                    onDeleteRecord = onDeleteRecord,
                    onSaveFileToUri = onSaveFileToUri,
                    onShareFile = onShareFile
                )
            }
        }
    }
}

@Composable
private fun PdfCompressTab(
    records: List<PdfDocumentRecord>,
    compressSource: Pair<File, String>?,
    pdfToolState: PdfToolUiState,
    onSelectPdf: (Uri, String) -> Unit,
    onSelectRecord: (PdfDocumentRecord) -> Unit,
    onCompress: (PdfCompressionPreset, String) -> Unit,
    onSaveFileToUri: (File, Uri) -> Unit,
    onShareFile: (File, String, String) -> Unit,
    onReset: () -> Unit
) {
    val context = LocalContext.current
    var preset by remember { mutableStateOf(PdfCompressionPreset.BALANCED) }
    var folderName by remember { mutableStateOf("فشرده‌شده") }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }

    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = queryDisplayName(context, uri) ?: "document.pdf"
            onSelectPdf(uri, name)
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val f = pendingSaveFile
        if (uri != null && f != null) onSaveFileToUri(f, uri)
        pendingSaveFile = null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "انتخاب فایل PDF برای کاهش حجم",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedButton(
                        onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("compress_pick_pdf_button")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("انتخاب فایل PDF از حافظه")
                    }

                    if (records.isNotEmpty()) {
                        Text(
                            text = "یا انتخاب از جزوه‌های خروجی گرفته‌شده:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        records.take(3).forEach { rec ->
                            OutlinedButton(
                                onClick = { onSelectRecord(rec) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("${rec.displayName} (${formatBytes(rec.sizeBytes)})", maxLines = 1)
                            }
                        }
                    }

                    if (compressSource != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(compressSource.second, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "حجم فعلی: ${formatBytes(compressSource.first.length())}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "سطح فشرده‌سازی",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    PdfCompressionPreset.entries.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = preset == option,
                                onClick = { preset = option }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(option.persianLabel, fontWeight = FontWeight.Medium)
                                Text(
                                    option.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = folderName,
                        onValueChange = { folderName = it },
                        label = { Text("ذخیره در پوشه") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onCompress(preset, folderName) },
                        enabled = pdfToolState !is PdfToolUiState.Loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("start_compress_button")
                    ) {
                        Icon(Icons.Rounded.Compress, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("شروع فشرده‌سازی PDF")
                    }
                }
            }
        }

        item {
            when (pdfToolState) {
                is PdfToolUiState.Loading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(pdfToolState.statusText)
                    }
                }
                is PdfToolUiState.Compressed -> {
                    val r = pdfToolState.result
                    ExportReadyCard(
                        title = "فشرده‌سازی کامل شد (${r.savedPercent}% کاهش حجم)",
                        fileName = "${formatBytes(r.originalBytes)} ← ${formatBytes(r.compressedBytes)} (${r.pageCount} صفحه)",
                        sizeBytes = r.compressedBytes,
                        onSaveToDevice = {
                            pendingSaveFile = r.outputFile
                            saveLauncher.launch(r.outputFile.name)
                        },
                        onShare = {
                            onShareFile(r.outputFile, "application/pdf", "اشتراک PDF فشرده‌شده")
                        },
                        onDismiss = onReset
                    )
                }
                is PdfToolUiState.Error -> {
                    Text(pdfToolState.message, color = MaterialTheme.colorScheme.error)
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun PdfOrganizerTab(
    records: List<PdfDocumentRecord>,
    pages: List<PdfPageItem>,
    pdfToolState: PdfToolUiState,
    onLoadPdf: (Uri, String, Boolean) -> Unit,
    onLoadRecord: (PdfDocumentRecord, Boolean) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onRotatePage: (Int) -> Unit,
    onRemovePage: (Int) -> Unit,
    onClear: () -> Unit,
    onBuildPdf: (String, String) -> Unit,
    onSaveFileToUri: (File, Uri) -> Unit,
    onShareFile: (File, String, String) -> Unit,
    onReset: () -> Unit
) {
    val context = LocalContext.current
    var outputName by remember { mutableStateOf("جزوه_مرتب_شده.pdf") }
    var folderName by remember { mutableStateOf("عمومی") }
    var appendNext by remember { mutableStateOf(false) }
    var moveIndexTarget by remember { mutableStateOf<Int?>(null) }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }

    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = queryDisplayName(context, uri) ?: "document.pdf"
            onLoadPdf(uri, name, appendNext)
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val f = pendingSaveFile
        if (uri != null && f != null) onSaveFileToUri(f, uri)
        pendingSaveFile = null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "جابه‌جایی، چرخش، حذف و ادغام صفحات PDF",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                appendNext = false
                                pdfPicker.launch(arrayOf("application/pdf"))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("organizer_open_pdf_button")
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("باز کردن PDF")
                        }
                        OutlinedButton(
                            onClick = {
                                appendNext = true
                                pdfPicker.launch(arrayOf("application/pdf"))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("افزودن PDF دیگر")
                        }
                    }

                    if (records.isNotEmpty() && pages.isEmpty()) {
                        Text(
                            text = "یا بارگذاری از فایل‌های ذخیره‌شده:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        records.take(3).forEach { rec ->
                            OutlinedButton(
                                onClick = { onLoadRecord(rec, false) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("${rec.displayName} (${rec.pageCount} صفحه)", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        if (pdfToolState is PdfToolUiState.Loading) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(pdfToolState.statusText)
                }
            }
        }

        if (pdfToolState is PdfToolUiState.Built) {
            item {
                val r = pdfToolState.result
                ExportReadyCard(
                    title = "فایل PDF جدید ساخته شد (${r.pageCount} صفحه)",
                    fileName = r.outputFile.name,
                    sizeBytes = r.sizeBytes,
                    onSaveToDevice = {
                        pendingSaveFile = r.outputFile
                        saveLauncher.launch(r.outputFile.name)
                    },
                    onShare = {
                        onShareFile(r.outputFile, "application/pdf", "اشتراک PDF مرتب‌شده")
                    },
                    onDismiss = onReset
                )
            }
        }

        if (pdfToolState is PdfToolUiState.Error) {
            item {
                Text(pdfToolState.message, color = MaterialTheme.colorScheme.error)
            }
        }

        itemsIndexed(pages, key = { _, item -> item.id }) { idx, page ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        bitmap = page.thumbnail.asImageBitmap(),
                        contentDescription = "صفحه ${idx + 1}",
                        modifier = Modifier
                            .size(width = 68.dp, height = 92.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .rotate(page.rotationDegrees.toFloat()),
                        contentScale = ContentScale.Fit
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "صفحه ${idx + 1} از ${pages.size}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${page.sourceFileName} • صفحه اصلی ${page.originalPageIndex + 1}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = { onMovePage(idx, idx - 1) },
                                enabled = idx > 0
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "انتقال به بالا")
                            }
                            IconButton(
                                onClick = { onMovePage(idx, idx + 1) },
                                enabled = idx < pages.lastIndex
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "انتقال به پایین")
                            }
                            IconButton(onClick = { moveIndexTarget = idx }) {
                                Icon(Icons.Rounded.SwapVert, contentDescription = "انتقال به شماره صفحه")
                            }
                            IconButton(onClick = { onRotatePage(idx) }) {
                                Icon(Icons.Rounded.RotateRight, contentDescription = "چرخش ۹۰ درجه")
                            }
                            IconButton(onClick = { onRemovePage(idx) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "حذف صفحه",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        if (pages.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = outputName,
                                onValueChange = { outputName = it },
                                label = { Text("نام فایل نهایی") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = folderName,
                                onValueChange = { folderName = it },
                                label = { Text("پوشه") },
                                singleLine = true,
                                modifier = Modifier.weight(0.8f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onClear,
                                modifier = Modifier.weight(0.6f)
                            ) {
                                Text("پاک کردن")
                            }
                            Button(
                                onClick = { onBuildPdf(outputName, folderName) },
                                enabled = pdfToolState !is PdfToolUiState.Loading,
                                modifier = Modifier
                                    .weight(1.4f)
                                    .testTag("build_reordered_pdf_button")
                            ) {
                                Text("ساخت PDF نهایی (${pages.size} صفحه)")
                            }
                        }
                    }
                }
            }
        }
    }

    moveIndexTarget?.let { fromIdx ->
        var targetPageStr by remember { mutableStateOf((fromIdx + 1).toString()) }
        AlertDialog(
            onDismissRequest = { moveIndexTarget = null },
            title = { Text("انتقال صفحه ${fromIdx + 1} به موقعیت دلخواه") },
            text = {
                OutlinedTextField(
                    value = targetPageStr,
                    onValueChange = { targetPageStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text("شماره صفحه مقصد (۱ تا ${pages.size})") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val dest = (targetPageStr.toIntOrNull() ?: (fromIdx + 1)).coerceIn(1, pages.size) - 1
                        onMovePage(fromIdx, dest)
                        moveIndexTarget = null
                    }
                ) {
                    Text("جابه‌جا کن")
                }
            },
            dismissButton = {
                TextButton(onClick = { moveIndexTarget = null }) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun PdfFilesManagerTab(
    records: List<PdfDocumentRecord>,
    mediaStorage: StudyMediaStorage,
    onMoveFolder: (String, String) -> Unit,
    onDeleteRecord: (String) -> Unit,
    onSaveFileToUri: (File, Uri) -> Unit,
    onShareFile: (File, String, String) -> Unit
) {
    var recordToMove by remember { mutableStateOf<PdfDocumentRecord?>(null) }
    var pendingSaveRecord by remember { mutableStateOf<PdfDocumentRecord?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val rec = pendingSaveRecord
        if (uri != null && rec != null) {
            val file = mediaStorage.resolveFile(rec.localPath)
            if (file.exists()) {
                onSaveFileToUri(file, uri)
            }
        }
        pendingSaveRecord = null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (records.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            modifier = Modifier.size(44.dp),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "فایل PDF ذخیره‌شده‌ای در این بخش نیست",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "جزوه‌های خروجی، فایل‌های فشرده‌شده و PDFهای مرتب‌شده اینجا نمایش داده می‌شوند تا بین پوشه‌ها یا حافظه گوشی جابه‌جا کنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(records, key = { it.id }) { rec ->
                val opKind = PdfOperationKind.safeFrom(rec.operationKind)
                val file = mediaStorage.resolveFile(rec.localPath)
                val existsOnDevice = file.exists()

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = rec.folderName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = opKind.persianLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = "${rec.pageCount} صفحه • ${formatBytes(rec.sizeBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = rec.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = { recordToMove = rec },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("انتقال پوشه", maxLines = 1)
                            }
                            if (existsOnDevice) {
                                OutlinedButton(
                                    onClick = {
                                        pendingSaveRecord = rec
                                        saveLauncher.launch(rec.displayName)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("ذخیره", maxLines = 1)
                                }
                                IconButton(
                                    onClick = { onShareFile(file, "application/pdf", rec.displayName) }
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = "اشتراک‌گذاری")
                                }
                            }
                            IconButton(onClick = { onDeleteRecord(rec.id) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "حذف",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    recordToMove?.let { target ->
        MoveToFolderDialog(
            currentFolder = target.folderName,
            suggestedFolders = records.map { it.folderName }.distinct(),
            onConfirm = { newFolder ->
                onMoveFolder(target.id, newFolder)
                recordToMove = null
            },
            onDismiss = { recordToMove = null }
        )
    }
}
