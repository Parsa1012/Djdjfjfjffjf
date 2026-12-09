package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.StudyMediaStorage
import com.example.data.model.ImageEntryKind
import com.example.data.model.LearningTable
import com.example.data.model.StudyNote
import com.example.data.model.UiState
import com.example.ui.ExportUiState
import com.example.ui.components.EditLearningTableDialog
import com.example.ui.components.ExportReadyCard
import com.example.ui.components.LearningTableCard
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteDetailScreen(
    note: StudyNote,
    tablesState: UiState<List<LearningTable>>,
    exportState: ExportUiState,
    mediaStorage: StudyMediaStorage,
    onBack: () -> Unit,
    onUpdateNote: (String, String, String, String, List<String>) -> Unit,
    onAddManualTable: (LearningTable) -> Unit,
    onUpdateTable: (LearningTable) -> Unit,
    onDeleteTable: (String) -> Unit,
    onOpenInTableStudio: () -> Unit,
    onOpenImageInStudio: (String) -> Unit,
    onExportPdf: (List<LearningTable>) -> Unit,
    onExportDocx: (List<LearningTable>) -> Unit,
    onSaveExportedFileToUri: (File, android.net.Uri) -> Unit,
    onShareFile: (File, String, String) -> Unit,
    onDismissExport: () -> Unit
) {
    BackHandler { onBack() }

    val tables = (tablesState as? UiState.Success)?.data.orEmpty()
    var showEditNoteDialog by remember { mutableStateOf(false) }
    var editingTable by remember { mutableStateOf<LearningTable?>(null) }
    var showNewTableDialog by remember { mutableStateOf(false) }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val file = pendingSaveFile
        if (uri != null && file != null) {
            onSaveExportedFileToUri(file, uri)
        }
        pendingSaveFile = null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = note.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1
                        )
                        Text(
                            text = "${note.subject.ifBlank { "عمومی" }} • پوشه: ${note.folderName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "بازگشت")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showEditNoteDialog = true },
                        modifier = Modifier.testTag("edit_note_button")
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "ویرایش جزوه")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Export Bar
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(18.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "خروجی کامل جزوه (همراه با جداول و تصاویر)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { onExportPdf(tables) },
                                    enabled = exportState !is ExportUiState.Exporting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_pdf_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary
                                    )
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("خروجی PDF")
                                }
                                Button(
                                    onClick = { onExportDocx(tables) },
                                    enabled = exportState !is ExportUiState.Exporting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_docx_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.secondary
                                    )
                                ) {
                                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("خروجی Word")
                                }
                            }
                        }
                    }
                }

                // Export status
                when (exportState) {
                    is ExportUiState.Exporting -> {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("در حال ساخت فایل ${exportState.formatLabel}...")
                            }
                        }
                    }
                    is ExportUiState.Ready -> {
                        item {
                            ExportReadyCard(
                                title = "فایل خروجی آماده است",
                                fileName = exportState.displayName,
                                sizeBytes = exportState.file.length(),
                                onSaveToDevice = {
                                    pendingSaveFile = exportState.file
                                    createDocLauncher.launch(exportState.displayName)
                                },
                                onShare = {
                                    onShareFile(exportState.file, exportState.mimeType, exportState.displayName)
                                },
                                onDismiss = onDismissExport
                            )
                        }
                    }
                    is ExportUiState.Error -> {
                        item {
                            Text(
                                text = exportState.message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    ExportUiState.Idle -> Unit
                }

                // Summary Card
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "خلاصه جامع علمی",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = note.summaryText,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }

                // Key Points
                if (note.keyPoints.isNotEmpty()) {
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
                                    text = "نکات کلیدی و امتحانی",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                note.keyPoints.forEachIndexed { idx, pt ->
                                    Text(
                                        text = "${idx + 1}. $pt",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                }

                // Glossary
                if (note.glossaryItems.isNotEmpty()) {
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
                                    text = "واژه‌نامه اصطلاحات",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                note.glossaryItems.forEach { item ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(
                                                text = item.term,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = item.definition,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Images Gallery
                if (note.imageEntries.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "تصاویر و نمودارهای جزوه",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(note.imageEntries) { entry ->
                                    val bmp = remember(entry.localPath) {
                                        mediaStorage.loadBitmap(entry.localPath)
                                    }
                                    Card(
                                        modifier = Modifier.width(230.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        shape = RoundedCornerShape(16.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            if (bmp != null) {
                                                Image(
                                                    bitmap = bmp.asImageBitmap(),
                                                    contentDescription = entry.caption,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(145.dp)
                                                        .clip(RoundedCornerShape(12.dp)),
                                                    contentScale = ContentScale.Crop
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = ImageEntryKind.safeFrom(entry.kind).persianLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                            Text(
                                                text = entry.caption,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            OutlinedButton(
                                                onClick = { onOpenImageInStudio(entry.localPath) },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(
                                                    Icons.Rounded.AutoFixHigh,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("اصلاح در استودیو")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Learning Tables Section Header
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "جداول یادگیری (${tables.size})",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { showNewTableDialog = true }) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("دستی")
                            }
                            Button(onClick = onOpenInTableStudio) {
                                Text("ساخت با AI")
                            }
                        }
                    }
                }

                when (tablesState) {
                    is UiState.Loading -> {
                        item {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                    is UiState.Error -> {
                        item {
                            Text(tablesState.message, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    is UiState.Success -> {
                        items(tables, key = { it.id }) { table ->
                            LearningTableCard(
                                table = table,
                                onEditClick = { editingTable = table },
                                onDeleteClick = { onDeleteTable(table.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditNoteDialog) {
        EditNoteDialog(
            note = note,
            onSave = { t, s, f, sum, kp ->
                onUpdateNote(t, s, f, sum, kp)
                showEditNoteDialog = false
            },
            onDismiss = { showEditNoteDialog = false }
        )
    }

    editingTable?.let { tbl ->
        EditLearningTableDialog(
            initialTable = tbl,
            onSave = { updated ->
                onUpdateTable(updated)
                editingTable = null
            },
            onDismiss = { editingTable = null }
        )
    }

    if (showNewTableDialog) {
        EditLearningTableDialog(
            initialTable = null,
            onSave = { created ->
                onAddManualTable(created)
                showNewTableDialog = false
            },
            onDismiss = { showNewTableDialog = false }
        )
    }
}

@Composable
private fun EditNoteDialog(
    note: StudyNote,
    onSave: (String, String, String, String, List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(note.title) }
    var subject by remember { mutableStateOf(note.subject) }
    var folder by remember { mutableStateOf(note.folderName) }
    var summary by remember { mutableStateOf(note.summaryText) }
    var keyPointsText by remember { mutableStateOf(note.keyPoints.joinToString("\n")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ویرایش جزوه خلاصه‌شده") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("عنوان") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = subject,
                        onValueChange = { subject = it },
                        label = { Text("درس") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = folder,
                        onValueChange = { folder = it },
                        label = { Text("پوشه") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("متن خلاصه") },
                    minLines = 4,
                    maxLines = 7,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = keyPointsText,
                    onValueChange = { keyPointsText = it },
                    label = { Text("نکات کلیدی (هر خط یک نکته)") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val points = keyPointsText.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                    onSave(title, subject, folder, summary, points)
                }
            ) {
                Text("ذخیره")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
