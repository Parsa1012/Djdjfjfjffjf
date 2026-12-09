package com.example.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.GeminiFailoverClient
import com.example.data.local.SettingsRepository
import com.example.data.model.AiTaskType
import com.example.data.model.ApiKeyEntry
import com.example.data.model.AppSettings
import com.example.data.model.KeyHealthStatus
import com.example.data.model.ModelPriorityConfig
import com.example.data.model.SubtitleStyleConfig
import com.example.data.model.ThemeMode
import com.example.service.SubtitleAutoResumeScheduler
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.stringsFor
import com.example.ui.theme.AccentPalette
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val repository = SettingsRepository(appContext)

    val settings: StateFlow<AppSettings> = repository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = AppSettings()
        )

    private val _testingKeyId = MutableStateFlow<String?>(null)
    val testingKeyId: StateFlow<String?> = _testingKeyId.asStateFlow()

    private val _testResultMessage = MutableStateFlow<String?>(null)
    val testResultMessage: StateFlow<String?> = _testResultMessage.asStateFlow()

    private val geminiTestClient = GeminiFailoverClient { keyId, status, err ->
        viewModelScope.launch {
            repository.updateApiKeyStatus(keyId, status, err)
        }
    }

    fun setUiLanguage(language: AppLanguage) {
        viewModelScope.launch { repository.setUiLanguage(language) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setAccentPalette(palette: AccentPalette) {
        viewModelScope.launch { repository.setAccentPalette(palette) }
    }

    fun updateSubtitleStyle(style: SubtitleStyleConfig) {
        viewModelScope.launch { repository.updateSubtitleStyle(style) }
    }

    fun addApiKey(label: String, key: String) {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty()) return
        val cleanLabel = label.trim().ifBlank { "Key ${settings.value.apiKeys.size + 1}" }
        val entry = ApiKeyEntry(
            id = UUID.randomUUID().toString(),
            label = cleanLabel,
            key = cleanKey,
            enabled = true,
            lastStatus = KeyHealthStatus.READY
        )
        viewModelScope.launch {
            repository.saveApiKeys(settings.value.apiKeys + entry)
            SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(appContext, 2_000L)
        }
    }

    fun updateApiKey(id: String, label: String, key: String) {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty()) return
        val updated = settings.value.apiKeys.map { entry ->
            if (entry.id == id) {
                entry.copy(
                    label = label.trim().ifBlank { entry.label },
                    key = cleanKey,
                    lastStatus = if (cleanKey != entry.key) KeyHealthStatus.READY else entry.lastStatus,
                    lastError = if (cleanKey != entry.key) null else entry.lastError
                )
            } else {
                entry
            }
        }
        viewModelScope.launch {
            repository.saveApiKeys(updated)
            SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(appContext, 2_000L)
        }
    }

    fun toggleApiKeyEnabled(id: String) {
        viewModelScope.launch {
            val updated = settings.value.apiKeys.map {
                if (it.id == id) it.copy(enabled = !it.enabled) else it
            }
            repository.saveApiKeys(updated)
            if (updated.any { it.enabled && it.key.isNotBlank() }) {
                SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(appContext, 2_000L)
            }
        }
    }

    fun moveApiKey(index: Int, delta: Int) {
        val list = settings.value.apiKeys.toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        viewModelScope.launch { repository.saveApiKeys(list) }
    }

    fun deleteApiKey(id: String) {
        viewModelScope.launch {
            repository.saveApiKeys(settings.value.apiKeys.filterNot { it.id == id })
        }
    }

    fun testApiKey(entry: ApiKeyEntry) {
        viewModelScope.launch {
            _testingKeyId.value = entry.id
            _testResultMessage.value = null
            val strings = stringsFor(settings.value.uiLanguage)
            val model = settings.value.modelPriorities.subtitleTranslateModels
                .firstOrNull { !it.contains("live", ignoreCase = true) && !it.contains("transcribe", ignoreCase = true) }
                ?: "gemini-3.5-flash-lite"
            val result = geminiTestClient.testApiKey(entry.key, model)
            if (result.isSuccess) {
                repository.updateApiKeyStatus(entry.id, KeyHealthStatus.ACTIVE, null)
            } else {
                repository.updateApiKeyStatus(
                    entry.id,
                    KeyHealthStatus.INVALID,
                    result.exceptionOrNull()?.localizedMessage
                )
            }
            _testResultMessage.value = if (result.isSuccess) {
                strings.successTestKey(entry.label, model)
            } else {
                strings.errorTestKey(entry.label, result.exceptionOrNull()?.localizedMessage ?: "Error")
            }
            _testingKeyId.value = null
        }
    }

    fun addModelToTask(task: AiTaskType, modelName: String) {
        val clean = modelName.trim()
        if (clean.isEmpty()) return
        val current = settings.value.modelPriorities
        val list = current.modelsFor(task).toMutableList()
        if (!list.contains(clean)) {
            list.add(clean)
            saveTaskModels(task, list)
        }
    }

    fun editModelInTask(task: AiTaskType, index: Int, newModelName: String) {
        val clean = newModelName.trim()
        if (clean.isEmpty()) return
        val currentList = settings.value.modelPriorities.modelsFor(task).toMutableList()
        val updated = applyModelEdit(currentList, index, clean)
        if (updated != currentList) {
            saveTaskModels(task, updated)
        }
    }

    fun togglePresetModelInTask(task: AiTaskType, modelId: String) {
        val clean = modelId.trim()
        if (clean.isEmpty()) return
        val currentList = settings.value.modelPriorities.modelsFor(task)
        val updated = toggleModelSelection(currentList, clean)
        if (updated != currentList) {
            saveTaskModels(task, updated)
        }
    }

    fun moveModelPriority(task: AiTaskType, index: Int, delta: Int) {
        val list = settings.value.modelPriorities.modelsFor(task).toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        saveTaskModels(task, list)
    }

    fun removeModelFromTask(task: AiTaskType, modelName: String) {
        val list = settings.value.modelPriorities.modelsFor(task).filterNot { it == modelName }
        if (list.isNotEmpty()) {
            saveTaskModels(task, list)
        }
    }

    fun resetDefaultModels() {
        viewModelScope.launch {
            repository.updateModelPriorities(ModelPriorityConfig())
        }
    }

    fun setDefaultTargetLanguage(lang: String) {
        viewModelScope.launch { repository.setDefaultTargetLanguage(lang) }
    }

    fun setChunkDurationSec(sec: Int) {
        viewModelScope.launch { repository.setChunkDurationSec(sec) }
    }

    private fun saveTaskModels(task: AiTaskType, list: List<String>) {
        val current = settings.value.modelPriorities
        val updated = when (task) {
            AiTaskType.TRANSCRIBE -> current.copy(transcribeModels = list)
            AiTaskType.SUBTITLE_TRANSLATE -> current.copy(subtitleTranslateModels = list)
        }
        viewModelScope.launch { repository.updateModelPriorities(updated) }
    }

    companion object {
        fun applyModelEdit(models: List<String>, index: Int, newModelName: String): List<String> {
            val clean = newModelName.trim()
            if (clean.isEmpty() || index !in models.indices) return models
            val duplicateIdx = models.indexOf(clean)
            if (duplicateIdx >= 0 && duplicateIdx != index) {
                return models.toMutableList().apply { removeAt(index) }
            }
            return models.toMutableList().apply { set(index, clean) }
        }

        fun toggleModelSelection(models: List<String>, presetModelId: String): List<String> {
            val clean = presetModelId.trim()
            if (clean.isEmpty()) return models
            return if (clean in models) {
                if (models.size > 1) models.filterNot { it == clean } else models
            } else {
                models + clean
            }
        }
    }
}
