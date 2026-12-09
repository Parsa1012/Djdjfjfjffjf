package com.example.ui.editor

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.SubtitleCue
import com.example.data.model.SubtitleSourceType
import com.example.data.subtitle.SrtExporter
import com.example.data.subtitle.SubtitleParser
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidGlassPill
import com.example.ui.components.NeumorphicIconOrb
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubtitleEditorScreen(
    viewModel: SubtitleEditorViewModel,
    showBackButton: Boolean = false,
    hasBottomBar: Boolean = false,
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onApplyToPlayer: ((List<SubtitleCue>, SubtitleSourceType?) -> Unit)? = null
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var editingCueIndex by remember { mutableStateOf<Int?>(null) }
    var showShiftDialog by remember { mutableStateOf(false) }
    var shiftAnchorIndex by remember { mutableIntStateOf(0) }
    var showAiSourceDialog by remember { mutableStateOf(false) }

    val openSubLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.loadFromUri(it) }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip")
    ) { uri: Uri? ->
        uri?.let { viewModel.saveToUri(it) }
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            viewModel.clearStatusMessage()
        }
    }

    val filteredCues = remember(uiState.cues, uiState.searchQuery) {
        val q = uiState.searchQuery.trim().lowercase()
        uiState.cues.mapIndexed { idx, cue -> idx to cue }.filter { (_, cue) ->
            q.isEmpty() || cue.text.lowercase().contains(q)
        }
    }

    Scaffold(
        contentWindowInsets = if (hasBottomBar) WindowInsets.statusBars else ScaffoldDefaults.contentWindowInsets,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (showBackButton && onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("editor_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = strings.back)
                        }
                    }
                },
                title = {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = strings.subtitleEditorTitle,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (uiState.hasUnsavedChanges) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFFF59E0B).copy(alpha = 0.22f)
                                ) {
                                    Text(
                                        text = strings.unsavedChangesLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(color = Color(0xFFF59E0B)),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (uiState.sourceLabel.isNotBlank()) {
                            Text(
                                text = uiState.sourceLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        if (onApplyToPlayer != null && uiState.fromPlayerMode && uiState.cues.isNotEmpty()) {
                            LiquidGlassPill(
                                text = strings.applyToPlayer,
                                icon = Icons.Rounded.Check,
                                onClick = {
                                    onApplyToPlayer(uiState.cues, uiState.linkedPlayerSlot)
                                    viewModel.markAppliedToPlayer()
                                },
                                isActive = true,
                                modifier = Modifier.testTag("editor_top_apply_button")
                            )
                        }
                        if (onOpenSettings != null && !showBackButton) {
                            NeumorphicIconOrb(
                                icon = Icons.Rounded.Settings,
                                contentDescription = strings.settings,
                                onClick = onOpenSettings,
                                size = 38.dp,
                                iconSize = 19.dp,
                                modifier = Modifier.testTag("editor_settings_button")
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. File / Import / Export Header Card
                item {
                    LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = strings.subtitleEditorSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            OutlinedTextField(
                                value = uiState.fileName,
                                onValueChange = viewModel::updateFileName,
                                label = { Text(strings.exportFileNameLabel) },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("editor_filename_input")
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LiquidGlassPill(
                                    text = strings.importSubtitleFile,
                                    icon = Icons.Rounded.FolderOpen,
                                    onClick = { openSubLauncher.launch(arrayOf("*/*")) },
                                    modifier = Modifier.testTag("editor_import_file")
                                )
                                LiquidGlassPill(
                                    text = strings.importFromAiOrRecent,
                                    icon = Icons.Rounded.Movie,
                                    onClick = { showAiSourceDialog = true },
                                    modifier = Modifier.testTag("editor_import_ai")
                                )
                                LiquidGlassPill(
                                    text = strings.newEmptySubtitle,
                                    icon = Icons.Rounded.NoteAdd,
                                    onClick = viewModel::createNewEmpty,
                                    modifier = Modifier.testTag("editor_new_empty")
                                )
                                if (uiState.cues.isNotEmpty()) {
                                    LiquidGlassPill(
                                        text = strings.saveSrtToDownloads,
                                        icon = Icons.Rounded.Download,
                                        onClick = viewModel::saveToDownloads,
                                        isActive = true,
                                        modifier = Modifier.testTag("editor_save_downloads")
                                    )
                                    LiquidGlassPill(
                                        text = strings.saveSrtAs,
                                        icon = Icons.Rounded.SaveAs,
                                        onClick = {
                                            val name = if (uiState.fileName.lowercase().endsWith(".srt")) {
                                                uiState.fileName
                                            } else {
                                                "${uiState.fileName}.srt"
                                            }
                                            saveAsLauncher.launch(name)
                                        },
                                        modifier = Modifier.testTag("editor_save_as")
                                    )
                                }
                            }

                            if (onApplyToPlayer != null && uiState.cues.isNotEmpty()) {
                                Button(
                                    onClick = {
                                        onApplyToPlayer(uiState.cues, uiState.linkedPlayerSlot)
                                        viewModel.markAppliedToPlayer()
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("editor_apply_to_player")
                                ) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(strings.applyToPlayer, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }

                // 2. Search & Batch Timing Tools
                item {
                    LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = uiState.searchQuery,
                                onValueChange = viewModel::setSearchQuery,
                                placeholder = { Text(strings.searchCuesHint) },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (uiState.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                            Icon(Icons.Rounded.Close, contentDescription = strings.cancel)
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("editor_search_input")
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LiquidGlassPill(
                                    text = strings.addCue,
                                    icon = Icons.Rounded.Add,
                                    onClick = { viewModel.addCue() },
                                    modifier = Modifier.testTag("editor_add_cue")
                                )
                                if (uiState.cues.isNotEmpty()) {
                                    LiquidGlassPill(
                                        text = strings.shiftTimingTitle,
                                        icon = Icons.Rounded.Schedule,
                                        onClick = {
                                            shiftAnchorIndex = 0
                                            showShiftDialog = true
                                        },
                                        modifier = Modifier.testTag("editor_shift_timing")
                                    )
                                    LiquidGlassPill(
                                        text = strings.sortAndFixOverlaps,
                                        icon = Icons.Rounded.AutoFixHigh,
                                        onClick = viewModel::sortAndFixOverlaps,
                                        modifier = Modifier.testTag("editor_fix_overlaps")
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = strings.cuesReadyCount(uiState.cues.size),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Empty state or Cue cards
                if (uiState.cues.isEmpty()) {
                    item {
                        LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Subtitles,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(38.dp)
                                )
                                Text(
                                    text = strings.noCuesInEditor,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = filteredCues,
                        key = { _, pair -> "${pair.first}_${pair.second.id}" }
                    ) { _, (origIndex, cue) ->
                        val nextCue = uiState.cues.getOrNull(origIndex + 1)
                        val hasTimingWarning = cue.endMs <= cue.startMs ||
                            (nextCue != null && cue.endMs > nextCue.startMs)
                        val durationSec = ((cue.endMs - cue.startMs).coerceAtLeast(0L) / 1000f)

                        LiquidGlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_cue_card_$origIndex"),
                            onClick = { editingCueIndex = origIndex }
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = "#${origIndex + 1}",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        Text(
                                            text = "${SrtExporter.formatSrtTimestamp(cue.startMs)} → ${SrtExporter.formatSrtTimestamp(cue.endMs)}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMonoFontFamily
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Text(
                                        text = "${String.format(Locale.US, "%.2f", durationSec)}s",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily
                                        ),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                if (hasTimingWarning) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = strings.invalidTimingWarning,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }

                                Text(
                                    text = cue.text,
                                    style = MaterialTheme.typography.bodyLarge
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = { editingCueIndex = origIndex },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Edit,
                                            contentDescription = strings.editCueTitle,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.splitCue(origIndex) },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.CallSplit,
                                            contentDescription = strings.splitCue,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.duplicateCue(origIndex) },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.ContentCopy,
                                            contentDescription = strings.duplicateCue,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.deleteCue(origIndex) },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = strings.delete,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialog: Edit Single Cue
    val targetIdx = editingCueIndex
    val targetCue = targetIdx?.let { uiState.cues.getOrNull(it) }
    if (targetIdx != null && targetCue != null) {
        EditCueDialog(
            cue = targetCue,
            onDismiss = { editingCueIndex = null },
            onSave = { startMs, endMs, text ->
                viewModel.saveCueEdit(targetIdx, startMs, endMs, text)
                editingCueIndex = null
            }
        )
    }

    // Dialog: Shift Timing
    if (showShiftDialog) {
        ShiftTimingDialog(
            totalCues = uiState.cues.size,
            anchorIndex = shiftAnchorIndex,
            onDismiss = { showShiftDialog = false },
            onApplyShift = { deltaMs, fromIdx ->
                viewModel.shiftCues(deltaMs, fromIdx)
                showShiftDialog = false
            }
        )
    }

    // Dialog: Import from AI Studio / Recent Videos
    if (showAiSourceDialog) {
        AlertDialog(
            onDismissRequest = { showAiSourceDialog = false },
            title = { Text(strings.pickAiOrVideoSourceTitle) },
            text = {
                if (uiState.availableSources.isEmpty()) {
                    Text(strings.noAiSubtitlesFound)
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(uiState.availableSources) { _, cand ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.loadCandidate(cand)
                                        showAiSourceDialog = false
                                    }
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = cand.videoTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${cand.title} • ${strings.cuesReadyCount(cand.cuesCount)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAiSourceDialog = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }
}

@Composable
private fun EditCueDialog(
    cue: SubtitleCue,
    onDismiss: () -> Unit,
    onSave: (startMs: Long, endMs: Long, text: String) -> Unit
) {
    val strings = LocalAppStrings.current
    var startText by remember(cue.id) { mutableStateOf(SrtExporter.formatSrtTimestamp(cue.startMs)) }
    var endText by remember(cue.id) { mutableStateOf(SrtExporter.formatSrtTimestamp(cue.endMs)) }
    var bodyText by remember(cue.id) { mutableStateOf(cue.text) }

    val parsedStart = SubtitleParser.parseTimestampInputMs(startText)
    val parsedEnd = SubtitleParser.parseTimestampInputMs(endText)
    val validTiming = parsedStart != null && parsedEnd != null && parsedEnd > parsedStart

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.editCueTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = startText,
                    onValueChange = { startText = it },
                    label = { Text(strings.startTimeLabel) },
                    isError = parsedStart == null,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    modifier = Modifier.fillMaxWidth()
                )
                NudgeMsRow(
                    currentMs = parsedStart ?: cue.startMs,
                    onUpdate = { newMs -> startText = SrtExporter.formatSrtTimestamp(newMs.coerceAtLeast(0L)) }
                )

                OutlinedTextField(
                    value = endText,
                    onValueChange = { endText = it },
                    label = { Text(strings.endTimeLabel) },
                    isError = parsedEnd == null || (parsedStart != null && parsedEnd <= parsedStart),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    modifier = Modifier.fillMaxWidth()
                )
                NudgeMsRow(
                    currentMs = parsedEnd ?: cue.endMs,
                    onUpdate = { newMs ->
                        val minEnd = (parsedStart ?: 0L) + 200L
                        endText = SrtExporter.formatSrtTimestamp(newMs.coerceAtLeast(minEnd))
                    }
                )

                if (!validTiming) {
                    Text(
                        text = strings.invalidTimingWarning,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                OutlinedTextField(
                    value = bodyText,
                    onValueChange = { bodyText = it },
                    label = { Text(strings.cueTextLabel) },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = validTiming && bodyText.isNotBlank(),
                onClick = {
                    if (parsedStart != null && parsedEnd != null) {
                        onSave(parsedStart, parsedEnd, bodyText)
                    }
                }
            ) {
                Text(strings.ok)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}

@Composable
private fun NudgeMsRow(
    currentMs: Long,
    onUpdate: (Long) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(-500L to "-500ms", -100L to "-100ms", 100L to "+100ms", 500L to "+500ms").forEach { (delta, label) ->
            LiquidGlassPill(
                text = label,
                onClick = { onUpdate(currentMs + delta) }
            )
        }
    }
}

@Composable
private fun ShiftTimingDialog(
    totalCues: Int,
    anchorIndex: Int,
    onDismiss: () -> Unit,
    onApplyShift: (deltaMs: Long, fromIndex: Int) -> Unit
) {
    val strings = LocalAppStrings.current
    var deltaInput by remember { mutableStateOf("500") }
    var shiftAll by remember { mutableStateOf(true) }

    val parsedDelta = deltaInput.trim().toLongOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.shiftTimingTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = deltaInput,
                    onValueChange = { deltaInput = it },
                    label = { Text(strings.shiftAmountMsLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("-2000", "-500", "-100", "100", "500", "2000").forEach { preset ->
                        LiquidGlassPill(
                            text = if (preset.startsWith("-")) "${preset}ms" else "+${preset}ms",
                            onClick = { deltaInput = preset },
                            isActive = deltaInput.trim() == preset
                        )
                    }
                }

                if (totalCues > 1 && anchorIndex > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LiquidGlassPill(
                            text = strings.shiftAllLabel,
                            onClick = { shiftAll = true },
                            isActive = shiftAll
                        )
                        LiquidGlassPill(
                            text = strings.shiftFromIndexLabel(anchorIndex + 1),
                            onClick = { shiftAll = false },
                            isActive = !shiftAll
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = parsedDelta != null && parsedDelta != 0L,
                onClick = {
                    parsedDelta?.let {
                        onApplyShift(it, if (shiftAll) 0 else anchorIndex)
                    }
                }
            ) {
                Text(strings.applyShift)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}
