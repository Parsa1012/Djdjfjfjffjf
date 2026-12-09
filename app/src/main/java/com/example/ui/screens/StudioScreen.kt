package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.StudyMediaStorage
import com.example.data.model.LearningTable
import com.example.data.model.LearningTableType
import com.example.data.model.StudyNote
import com.example.data.model.UiState
import com.example.ui.ImageStudioUiState
import com.example.ui.TableStudioUiState
import com.example.ui.components.LearningTableCard
import com.google.firebase.ai.type.AspectRatio
import java.io.File

@Composable
fun StudioScreen(
    initialSubTab: Int,
    notesState: UiState<List<StudyNote>>,
    sourceImage: Pair<Bitmap, String>?,
    imageStudioState: ImageStudioUiState,
    tableStudioState: TableStudioUiState,
    mediaStorage: StudyMediaStorage,
    onPickSourceImage: (Uri) -> Unit,
    onEnhanceImage: (String) -> Unit,
    onGenerateNewImage: (String, String, AspectRatio?) -> Unit,
    onAttachImageToNote: (StudyNote, String) -> Unit,
    onGenerateTables: (String, LearningTableType, String) -> Unit,
    onSaveTableToNote: (String, LearningTable) -> Unit,
    onSaveImageFileToUri: (File, Uri) -> Unit,
    onShareFile: (File, String, String) -> Unit
) {
    var selectedSubTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }
    val notes = (notesState as? UiState.Success)?.data.orEmpty()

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
                    selected = selectedSubTab == 0,
                    onClick = { selectedSubTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Text("اصلاح و ساخت تصویر")
                }
                SegmentedButton(
                    selected = selectedSubTab == 1,
                    onClick = { selectedSubTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Text("جدول‌ساز یادگیری")
                }
            }

            if (selectedSubTab == 0) {
                ImageStudioContent(
                    notes = notes,
                    sourceImage = sourceImage,
                    imageStudioState = imageStudioState,
                    mediaStorage = mediaStorage,
                    onPickSourceImage = onPickSourceImage,
                    onEnhanceImage = onEnhanceImage,
                    onGenerateNewImage = onGenerateNewImage,
                    onAttachImageToNote = onAttachImageToNote,
                    onSaveImageFileToUri = onSaveImageFileToUri,
                    onShareFile = onShareFile
                )
            } else {
                TableStudioContent(
                    notes = notes,
                    tableStudioState = tableStudioState,
                    onGenerateTables = onGenerateTables,
                    onSaveTableToNote = onSaveTableToNote
                )
            }
        }
    }
}

@Composable
private fun ImageStudioContent(
    notes: List<StudyNote>,
    sourceImage: Pair<Bitmap, String>?,
    imageStudioState: ImageStudioUiState,
    mediaStorage: StudyMediaStorage,
    onPickSourceImage: (Uri) -> Unit,
    onEnhanceImage: (String) -> Unit,
    onGenerateNewImage: (String, String, AspectRatio?) -> Unit,
    onAttachImageToNote: (StudyNote, String) -> Unit,
    onSaveImageFileToUri: (File, Uri) -> Unit,
    onShareFile: (File, String, String) -> Unit
) {
    var mode by remember { mutableIntStateOf(if (sourceImage != null) 0 else 1) } // 0 = Fix, 1 = Generate
    var editInstruction by remember {
        mutableStateOf("حذف سایه و خط‌خوردگی، سفید کردن پس‌زمینه، افزایش وضوح خطوط و تبدیل به نمودار تمیز کتاب درسی")
    }
    var topicPrompt by remember { mutableStateOf("") }
    var selectedStyle by remember { mutableStateOf("نمودار شماتیک علمی تمیز") }
    var selectedAspect by remember { mutableStateOf<AspectRatio?>(AspectRatio.LANDSCAPE_16x9) }
    var showNotePickerDialog by remember { mutableStateOf(false) }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickSourceImage(uri)
            mode = 0
        }
    }

    val saveImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        val file = pendingSaveFile
        if (uri != null && file != null) {
            onSaveImageFileToUri(file, uri)
        }
        pendingSaveFile = null
    }

    val fixPresets = listOf(
        "حذف سایه و پس‌زمینه سفید کاغذی",
        "تبدیل عکس تخته به نمودار تمیز برداری",
        "افزایش وضوح فرمول‌ها و برچسب‌ها",
        "رنگ‌آمیزی آموزشی بخش‌های مختلف شکل"
    )
    val stylePresets = listOf(
        "نمودار شماتیک علمی تمیز",
        "تصویرسازی زیستی و آناتومی",
        "نمودار فیزیکی و برداری",
        "فلوچارت و اینفوگرافیک آموزشی"
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == 0,
                    onClick = { mode = 0 },
                    label = { Text("اصلاح تصویر جزوه") },
                    leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                FilterChip(
                    selected = mode == 1,
                    onClick = { mode = 1 },
                    label = { Text("ساخت تصویر جدید") },
                    leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
        }

        if (mode == 0) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "تصویر اصلی جزوه یا تخته",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (sourceImage != null) {
                            Image(
                                bitmap = sourceImage.first.asImageBitmap(),
                                contentDescription = "تصویر انتخاب‌شده برای اصلاح",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                                contentScale = ContentScale.Fit
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                imagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("studio_pick_image_button")
                        ) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (sourceImage == null) "انتخاب تصویر از گالری" else "تغییر تصویر")
                        }

                        Text(
                            text = "پیشنهادهای سریع اصلاح:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            fixPresets.forEach { preset ->
                                FilterChip(
                                    selected = editInstruction == preset,
                                    onClick = { editInstruction = preset },
                                    label = { Text(preset) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = editInstruction,
                            onValueChange = { editInstruction = it },
                            label = { Text("دستور اصلاح تصویر") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = { onEnhanceImage(editInstruction) },
                            enabled = imageStudioState !is ImageStudioUiState.Loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("enhance_image_button")
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("اصلاح و بازسازی با هوش مصنوعی")
                        }
                    }
                }
            }
        } else {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "طراحی تصویر یا نمودار علمی جدید",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = topicPrompt,
                            onValueChange = { topicPrompt = it },
                            label = { Text("توضیح تصویر علمی (مثلاً ساختار میتوکندری یا چرخه کربس)") },
                            minLines = 3,
                            maxLines = 5,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("generate_image_prompt_input")
                        )
                        Text(
                            text = "سبک تصویرسازی:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            stylePresets.forEach { style ->
                                FilterChip(
                                    selected = selectedStyle == style,
                                    onClick = { selectedStyle = style },
                                    label = { Text(style) }
                                )
                            }
                        }
                        Text(
                            text = "نسبت ابعاد:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "16:9 عریض" to AspectRatio.LANDSCAPE_16x9,
                                "4:3 استاندارد" to AspectRatio.LANDSCAPE_4x3,
                                "1:1 مربع" to null
                            ).forEach { (label, ratio) ->
                                FilterChip(
                                    selected = selectedAspect == ratio,
                                    onClick = { selectedAspect = ratio },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Button(
                            onClick = { onGenerateNewImage(topicPrompt, selectedStyle, selectedAspect) },
                            enabled = imageStudioState !is ImageStudioUiState.Loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("generate_image_button")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("ساخت تصویر علمی")
                        }
                    }
                }
            }
        }

        // Result card
        item {
            when (imageStudioState) {
                is ImageStudioUiState.Loading -> {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(imageStudioState.statusText)
                        }
                    }
                }
                is ImageStudioUiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = imageStudioState.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
                is ImageStudioUiState.Success -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(18.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "نتیجه آماده شد (${imageStudioState.kind.persianLabel})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Image(
                                bitmap = imageStudioState.resultBitmap.asImageBitmap(),
                                contentDescription = imageStudioState.caption,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(250.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                                contentScale = ContentScale.Fit
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { showNotePickerDialog = true },
                                    enabled = notes.isNotEmpty(),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("افزودن به جزوه")
                                }
                                OutlinedButton(
                                    onClick = {
                                        val f = mediaStorage.resolveFile(imageStudioState.savedLocalPath)
                                        pendingSaveFile = f
                                        saveImageLauncher.launch("jozveyar_${System.currentTimeMillis()}.png")
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("ذخیره تصویر")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    val f = mediaStorage.resolveFile(imageStudioState.savedLocalPath)
                                    onShareFile(f, "image/png", "اشتراک تصویر علمی")
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("اشتراک‌گذاری تصویر")
                            }
                        }
                    }
                }
                ImageStudioUiState.Idle -> Unit
            }
        }
    }

    if (showNotePickerDialog && imageStudioState is ImageStudioUiState.Success) {
        AlertDialog(
            onDismissRequest = { showNotePickerDialog = false },
            title = { Text("انتخاب جزوه مقصد") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    notes.take(12).forEach { note ->
                        OutlinedButton(
                            onClick = {
                                onAttachImageToNote(note, imageStudioState.caption)
                                showNotePickerDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(note.title, maxLines = 1)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showNotePickerDialog = false }) { Text("بستن") }
            }
        )
    }
}

@Composable
private fun TableStudioContent(
    notes: List<StudyNote>,
    tableStudioState: TableStudioUiState,
    onGenerateTables: (String, LearningTableType, String) -> Unit,
    onSaveTableToNote: (String, LearningTable) -> Unit
) {
    var selectedNote by remember { mutableStateOf<StudyNote?>(notes.firstOrNull()) }
    var customSourceText by remember { mutableStateOf("") }
    var selectedTableType by remember { mutableStateOf(LearningTableType.COMPARISON) }
    var customFocus by remember { mutableStateOf("") }
    var tableToAttach by remember { mutableStateOf<LearningTable?>(null) }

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
                        text = "جدول‌ساز هوشمند برای یادگیری بهتر",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (notes.isNotEmpty()) {
                        Text(
                            text = "انتخاب از جزوه‌های ذخیره‌شده:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            notes.take(10).forEach { note ->
                                FilterChip(
                                    selected = selectedNote?.id == note.id && customSourceText.isBlank(),
                                    onClick = {
                                        selectedNote = note
                                        customSourceText = ""
                                    },
                                    label = { Text(note.title, maxLines = 1) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = customSourceText,
                        onValueChange = { customSourceText = it },
                        label = { Text("یا متن/موضوع علمی دلخواه را اینجا بنویسید") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "نوع جدول آموزشی:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LearningTableType.entries.forEach { type ->
                            FilterChip(
                                selected = selectedTableType == type,
                                onClick = { selectedTableType = type },
                                label = { Text(type.persianLabel) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = customFocus,
                        onValueChange = { customFocus = it },
                        label = { Text("نکته یا ستون‌های خاص مدنظر (اختیاری)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            val source = customSourceText.ifBlank { selectedNote?.summaryText.orEmpty() }
                            onGenerateTables(source, selectedTableType, customFocus)
                        },
                        enabled = tableStudioState !is TableStudioUiState.Loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("generate_tables_button")
                    ) {
                        Icon(Icons.Rounded.TableChart, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("تولید جداول آموزشی")
                    }
                }
            }
        }

        when (tableStudioState) {
            is TableStudioUiState.Loading -> {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
            is TableStudioUiState.Error -> {
                item {
                    Text(tableStudioState.message, color = MaterialTheme.colorScheme.error)
                }
            }
            is TableStudioUiState.Success -> {
                items(tableStudioState.tables) { table ->
                    LearningTableCard(
                        table = table,
                        trailingAction = {
                            if (notes.isNotEmpty()) {
                                Button(
                                    onClick = { tableToAttach = table },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("افزودن این جدول به یک جزوه")
                                }
                            }
                        }
                    )
                }
            }
            TableStudioUiState.Idle -> Unit
        }
    }

    tableToAttach?.let { tbl ->
        AlertDialog(
            onDismissRequest = { tableToAttach = null },
            title = { Text("ذخیره جدول در جزوه") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    notes.take(12).forEach { note ->
                        OutlinedButton(
                            onClick = {
                                onSaveTableToNote(note.id, tbl)
                                tableToAttach = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(note.title, maxLines = 1)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { tableToAttach = null }) { Text("انصراف") }
            }
        )
    }
}
