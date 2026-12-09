package com.example.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.SubtitleJobEntity
import com.example.data.local.SubtitleJobRepository
import com.example.data.media.DeviceVideoItem
import com.example.data.model.AppSettings
import com.example.data.model.SubtitleJobPhase
import com.example.data.model.SubtitleJobStatus
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidGlassPill
import com.example.ui.components.NeumorphicIconOrb
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.player.formatTime
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.roundToInt

@Composable
fun SubtitleStudioSection(
    uiState: HomeUiState,
    settings: AppSettings,
    jobs: List<SubtitleJobEntity>,
    onPickVideoFile: () -> Unit,
    onSelectDeviceVideo: (DeviceVideoItem) -> Unit,
    onToggleTranslate: (Boolean) -> Unit,
    onTargetLanguageChange: (String) -> Unit,
    onStartGeneration: () -> Unit,
    onPauseJob: (String) -> Unit,
    onResumeOrRetryJob: (String) -> Unit,
    onDeleteJob: (String) -> Unit,
    onDownloadJobSrt: (SubtitleJobEntity, Boolean) -> Unit,
    onPlayWithSubtitle: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val strings = LocalAppStrings.current
    var expanded by rememberSaveable { mutableStateOf(true) }
    var showDevicePickerDialog by remember { mutableStateOf(false) }

    val enabledKeysCount = settings.apiKeys.count { it.enabled && it.key.isNotBlank() }
    val hasApiKey = enabledKeysCount > 0
    val activeRunningCount = jobs.count {
        it.status == SubtitleJobStatus.RUNNING.name || it.status == SubtitleJobStatus.QUEUED.name
    }

    LiquidGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("subtitle_studio_section")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    NeumorphicIconOrb(
                        icon = Icons.Rounded.AutoAwesome,
                        contentDescription = strings.subStudioTitle,
                        onClick = { expanded = !expanded },
                        size = 42.dp,
                        iconSize = 21.dp,
                        isActive = activeRunningCount > 0 || expanded
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = strings.subStudioTitle,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (jobs.isNotEmpty()) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (activeRunningCount > 0) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                ) {
                                    Text(
                                        text = "${jobs.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = if (activeRunningCount > 0) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        ),
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = strings.subStudioSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (enabledKeysCount >= 2) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
                        ) {
                            Text(
                                text = strings.parallelKeysBadge(enabledKeysCount),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    } else if (!hasApiKey) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = strings.noApiKeyBody,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onOpenSettings) {
                                    Text(strings.goToSettings, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }

                    Text(
                        text = strings.autoResumeEnabledNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Video source picker buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickVideoFile,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("studio_pick_file_button")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.pickVideoForSubtitle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        if (uiState.allVideos.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showDevicePickerDialog = true },
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("studio_pick_device_button")
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.pickFromDeviceVideos, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    // Selected video summary + translation controls
                    if (!uiState.studioVideoUri.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = strings.selectedVideoLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = uiState.studioVideoTitle.orEmpty(),
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (uiState.studioVideoDurationMs > 0L) {
                                        Text(
                                            text = formatTime(uiState.studioVideoDurationMs),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = strings.translateToLanguageToggle,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = uiState.studioTranslateEnabled,
                                        onCheckedChange = onToggleTranslate
                                    )
                                }

                                if (uiState.studioTranslateEnabled) {
                                    val quickLanguages = listOf(
                                        strings.colloquialFaPreset,
                                        "English",
                                        "العربية",
                                        "Français",
                                        "Español"
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        quickLanguages.forEach { lang ->
                                            LiquidGlassPill(
                                                text = lang,
                                                onClick = { onTargetLanguageChange(lang) },
                                                isActive = uiState.studioTargetLanguage == lang
                                            )
                                        }
                                    }

                                    OutlinedTextField(
                                        value = uiState.studioTargetLanguage,
                                        onValueChange = onTargetLanguageChange,
                                        label = { Text(strings.targetLanguageLabel) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                Button(
                                    onClick = onStartGeneration,
                                    enabled = hasApiKey,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("studio_start_generation_button")
                                ) {
                                    Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(strings.startFullGeneration, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }

                    // Active & History Jobs List
                    if (jobs.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            jobs.forEach { job ->
                                SubtitleJobCard(
                                    job = job,
                                    onPause = { onPauseJob(job.id) },
                                    onResumeOrRetry = { onResumeOrRetryJob(job.id) },
                                    onDelete = { onDeleteJob(job.id) },
                                    onDownloadSrt = { preferTranslated -> onDownloadJobSrt(job, preferTranslated) },
                                    onPlayWithSubtitle = { onPlayWithSubtitle(job.videoUri) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDevicePickerDialog) {
        AlertDialog(
            onDismissRequest = { showDevicePickerDialog = false },
            title = { Text(strings.chooseDeviceVideoTitle) },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(uiState.allVideos, key = { it.mediaStoreId }) { video ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSelectDeviceVideo(video)
                                    showDevicePickerDialog = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = video.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = formatTime(video.durationMs),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDevicePickerDialog = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }
}

@Composable
private fun SubtitleJobCard(
    job: SubtitleJobEntity,
    onPause: () -> Unit,
    onResumeOrRetry: () -> Unit,
    onDelete: () -> Unit,
    onDownloadSrt: (preferTranslated: Boolean) -> Unit,
    onPlayWithSubtitle: () -> Unit
) {
    val strings = LocalAppStrings.current
    val status = SubtitleJobStatus.fromString(job.status)
    val phase = SubtitleJobPhase.fromString(job.phase)
    val progress = SubtitleJobRepository.computeProgressFraction(job)
    val pct = (progress * 100f).roundToInt().coerceIn(0, 100)

    val transcribedCount = if (job.transcribedCueCount > 0) {
        job.transcribedCueCount
    } else if (job.transcribedCuesJson.length > 4) {
        1
    } else 0
    val translatedCount = if (job.translatedCueCount > 0) {
        job.translatedCueCount
    } else if (job.translatedCuesJson.length > 4) {
        1
    } else 0

    val statusColor = when (status) {
        SubtitleJobStatus.RUNNING, SubtitleJobStatus.QUEUED -> MaterialTheme.colorScheme.primary
        SubtitleJobStatus.COMPLETED -> Color(0xFF10B981)
        SubtitleJobStatus.ERROR -> if (job.autoRetryable && !job.pausedByUser) Color(0xFFF59E0B) else MaterialTheme.colorScheme.error
        SubtitleJobStatus.PAUSED -> Color(0xFFF59E0B)
    }

    val statusLabel = when (status) {
        SubtitleJobStatus.QUEUED -> strings.statusQueued
        SubtitleJobStatus.RUNNING -> if (job.activeKeyCount > 1) "${strings.statusRunning} (${job.activeKeyCount}x)" else strings.statusRunning
        SubtitleJobStatus.PAUSED -> strings.statusPaused
        SubtitleJobStatus.ERROR -> if (job.autoRetryable && !job.pausedByUser) strings.statusAutoRetrying else strings.statusError
        SubtitleJobStatus.COMPLETED -> strings.statusCompleted
    }

    val detailText = when {
        status == SubtitleJobStatus.COMPLETED -> {
            val count = if (translatedCount > 0) translatedCount else transcribedCount
            strings.cuesReadyCount(count)
        }
        phase == SubtitleJobPhase.TRANSLATING -> {
            strings.phaseTranslatingProgress(translatedCount, transcribedCount.coerceAtLeast(1))
        }
        job.totalChunks > 0 -> {
            strings.phaseTranscribingProgress(job.completedTranscribedChunks, job.totalChunks)
        }
        else -> ""
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("subtitle_job_card_${job.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when (status) {
                            SubtitleJobStatus.COMPLETED -> Icons.Rounded.CheckCircle
                            SubtitleJobStatus.ERROR -> Icons.Rounded.ErrorOutline
                            else -> Icons.Rounded.Subtitles
                        },
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = job.videoTitle,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (detailText.isNotBlank()) "$statusLabel • $detailText" else statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                    )
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = strings.delete,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = statusColor,
                trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
            )

            if (!job.lastModelUsed.isNullOrBlank()) {
                Text(
                    text = listOfNotNull(job.lastModelUsed, job.lastKeyLabelUsed).joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (status == SubtitleJobStatus.ERROR && !job.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                ) {
                    Text(
                        text = job.errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                    )
                }
            }

            // Action row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (status) {
                    SubtitleJobStatus.RUNNING, SubtitleJobStatus.QUEUED -> {
                        OutlinedButton(
                            onClick = onPause,
                            shape = CircleShape,
                            modifier = Modifier.testTag("job_pause_button")
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.pauseGeneration, maxLines = 1, softWrap = false)
                        }
                    }
                    SubtitleJobStatus.ERROR -> {
                        Button(
                            onClick = onResumeOrRetry,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("job_retry_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.retryFromHere, maxLines = 1, softWrap = false)
                        }
                    }
                    SubtitleJobStatus.PAUSED -> {
                        Button(
                            onClick = onResumeOrRetry,
                            shape = CircleShape,
                            modifier = Modifier.testTag("job_resume_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.resumeGeneration, maxLines = 1, softWrap = false)
                        }
                    }
                    SubtitleJobStatus.COMPLETED -> {
                        Button(
                            onClick = onPlayWithSubtitle,
                            shape = CircleShape,
                            modifier = Modifier.testTag("job_play_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.playWithSubtitle, maxLines = 1, softWrap = false)
                        }
                    }
                }

                // Download .srt buttons (available once completed OR even partial if any cues exist!)
                if (translatedCount > 0) {
                    OutlinedButton(
                        onClick = { onDownloadSrt(true) },
                        shape = CircleShape,
                        modifier = Modifier.testTag("job_download_translated_srt")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (transcribedCount > 0) strings.downloadTranslatedSrt else strings.downloadSrt,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (transcribedCount > 0) {
                    OutlinedButton(
                        onClick = { onDownloadSrt(false) },
                        shape = CircleShape,
                        modifier = Modifier.testTag("job_download_original_srt")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (translatedCount > 0) strings.downloadOriginalSrt else strings.downloadSrt,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}
