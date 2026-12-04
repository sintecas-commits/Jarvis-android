package com.example.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.JarvisAction
import com.example.ai.JarvisAiService
import com.example.data.JarvisMemory
import com.example.data.JarvisMessage
import com.example.data.JarvisRepository
import com.example.data.JarvisRoutine
import com.example.data.JarvisSettings
import com.example.data.JarvisTask
import com.example.data.MemoryCategory
import com.example.data.PreferencesRepository
import com.example.data.RoutineCategory
import com.example.data.TaskPriority
import com.example.data.UiState
import com.example.system.DeviceActionExecutor
import com.example.system.DeviceDiagnosticsEngine
import com.example.system.DeviceTelemetry
import com.example.system.NetworkSweepResult
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "JarvisViewModel"
private const val STOP_TIMEOUT_MS = 5000L

enum class JarvisTab {
    CORE,
    MEMORY,
    ROUTINES,
    AUDIT
}

class JarvisViewModel(
    private val currentUserId: String,
    private val repository: JarvisRepository,
    private val preferencesRepository: PreferencesRepository,
    private val aiService: JarvisAiService,
    private val diagnosticsEngine: DeviceDiagnosticsEngine,
    private val actionExecutor: DeviceActionExecutor
) : ViewModel() {

    private fun <T> Flow<T>.toUiState(): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Stream error", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to sync data"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val messagesState: StateFlow<UiState<List<JarvisMessage>>> =
        repository.observeMessages(currentUserId).toUiState()

    val tasksState: StateFlow<UiState<List<JarvisTask>>> =
        repository.observeTasks(currentUserId).toUiState()

    val memoriesState: StateFlow<UiState<List<JarvisMemory>>> =
        repository.observeMemories(currentUserId).toUiState()

    val routinesState: StateFlow<UiState<List<JarvisRoutine>>> =
        repository.observeRoutines(currentUserId).toUiState()

    val settings: StateFlow<JarvisSettings> =
        preferencesRepository.settings.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = JarvisSettings()
        )

    private val _selectedTab = MutableStateFlow(JarvisTab.CORE)
    val selectedTab: StateFlow<JarvisTab> = _selectedTab.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _streamingResponse = MutableStateFlow<String?>(null)
    val streamingResponse: StateFlow<String?> = _streamingResponse.asStateFlow()

    private val _aiError = MutableStateFlow<String?>(null)
    val aiError: StateFlow<String?> = _aiError.asStateFlow()

    private val _statusEvent = MutableStateFlow<String?>(null)
    val statusEvent: StateFlow<String?> = _statusEvent.asStateFlow()

    private val _speakQueue = MutableStateFlow<Pair<Long, String>?>(null)
    val speakQueue: StateFlow<Pair<Long, String>?> = _speakQueue.asStateFlow()

    private val _telemetry = MutableStateFlow(diagnosticsEngine.collectTelemetry())
    val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

    private val _isScanningNetwork = MutableStateFlow(false)
    val isScanningNetwork: StateFlow<Boolean> = _isScanningNetwork.asStateFlow()

    private val _networkSweep = MutableStateFlow<NetworkSweepResult?>(null)
    val networkSweep: StateFlow<NetworkSweepResult?> = _networkSweep.asStateFlow()

    private val _isGeneratingRoutine = MutableStateFlow(false)
    val isGeneratingRoutine: StateFlow<Boolean> = _isGeneratingRoutine.asStateFlow()

    init {
        viewModelScope.launch {
            repository.seedStarterRoutinesIfEmpty(currentUserId)
        }
    }

    fun selectTab(tab: JarvisTab) {
        _selectedTab.value = tab
        if (tab == JarvisTab.AUDIT) {
            refreshTelemetry()
        }
    }

    fun dismissAiError() {
        _aiError.value = null
    }

    fun dismissStatusEvent() {
        _statusEvent.value = null
    }

    fun clearSpeakEvent() {
        _speakQueue.value = null
    }

    fun refreshTelemetry() {
        _telemetry.value = diagnosticsEngine.collectTelemetry()
    }

    fun sendCommand(
        prompt: String,
        attachment: Bitmap? = null,
        onComplete: () -> Unit = {}
    ) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty() || _isThinking.value) return

        viewModelScope.launch {
            _aiError.value = null
            _isThinking.value = true
            _streamingResponse.value = null

            val saveUserResult = repository.addMessage(
                userId = currentUserId,
                role = "user",
                text = cleanPrompt,
                hasAttachment = attachment != null
            )
            if (saveUserResult.isFailure) {
                _isThinking.value = false
                _aiError.value = saveUserResult.exceptionOrNull()?.localizedMessage
                    ?: "Failed to save message."
                return@launch
            }

            try {
                val currentTelemetry = diagnosticsEngine.collectTelemetry().also { _telemetry.value = it }
                val history = (messagesState.value as? UiState.Success)?.data.orEmpty()
                val memories = (memoriesState.value as? UiState.Success)?.data.orEmpty()
                val pendingTasks = (tasksState.value as? UiState.Success)?.data
                    .orEmpty()
                    .filter { !it.completed }

                val parsed = aiService.streamReply(
                    userPrompt = cleanPrompt,
                    callsign = settings.value.userCallsign,
                    history = history,
                    memories = memories,
                    pendingTasks = pendingTasks,
                    telemetrySummary = currentTelemetry.summaryLine(),
                    attachment = attachment,
                    onDelta = { partial ->
                        _streamingResponse.value = partial
                    }
                )

                val actionOutcome = parsed.action?.let { executeJarvisAction(it) }
                val finalReply = parsed.displayText.ifBlank {
                    actionOutcome?.second ?: "Directive acknowledged."
                }

                repository.addMessage(
                    userId = currentUserId,
                    role = "model",
                    text = finalReply,
                    actionTag = actionOutcome?.first,
                    actionDetail = actionOutcome?.second
                )

                if (settings.value.voiceReplyEnabled) {
                    _speakQueue.value = System.currentTimeMillis() to finalReply
                }
                onComplete()
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Jarvis inference timed out", e)
                _aiError.value = "Response timed out. Please try again."
            } catch (e: RequestTimeoutException) {
                Log.e(TAG, "Jarvis request timeout", e)
                _aiError.value = "Network request timed out. Please try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Jarvis inference failed", e)
                _aiError.value = e.localizedMessage ?: "Jarvis encountered an AI service error."
            } finally {
                _streamingResponse.value = null
                _isThinking.value = false
            }
        }
    }

    private suspend fun executeJarvisAction(action: JarvisAction): Pair<String, String> {
        return when (action) {
            is JarvisAction.SaveMemory -> {
                val res = repository.addMemory(currentUserId, action.content, action.category, pinned = true)
                if (res.isSuccess) "MEMORY_SAVED" to "${action.category.label}: ${action.content}"
                else "MEMORY_FAILED" to (res.exceptionOrNull()?.localizedMessage ?: "Could not save memory")
            }
            is JarvisAction.AddTask -> {
                val res = repository.addTask(currentUserId, action.title, priority = action.priority)
                if (res.isSuccess) "TASK_CREATED" to "${action.priority.label}: ${action.title}"
                else "TASK_FAILED" to (res.exceptionOrNull()?.localizedMessage ?: "Could not save directive")
            }
            is JarvisAction.SetAlarm -> {
                val res = actionExecutor.openAlarmSetup(action.hour, action.minute, action.label)
                if (res.isSuccess) "ALARM_INTENT" to res.getOrDefault("Alarm prepared")
                else "ALARM_FAILED" to (res.exceptionOrNull()?.localizedMessage ?: "Alarm app unavailable")
            }
            is JarvisAction.SetTimer -> {
                val res = actionExecutor.openTimerSetup(action.seconds, action.label)
                if (res.isSuccess) "TIMER_INTENT" to res.getOrDefault("Timer prepared")
                else "TIMER_FAILED" to (res.exceptionOrNull()?.localizedMessage ?: "Timer app unavailable")
            }
            is JarvisAction.ToggleTorch -> {
                val res = actionExecutor.toggleFlashlight(action.enable)
                if (res.isSuccess) "TORCH" to res.getOrDefault("Flashlight updated")
                else "TORCH_UNAVAILABLE" to (res.exceptionOrNull()?.localizedMessage ?: "Flashlight unavailable")
            }
            is JarvisAction.WebSearch -> {
                val res = actionExecutor.openSearch(action.query)
                if (res.isSuccess) "WEB_SEARCH" to "Searched: ${action.query}"
                else "SEARCH_FAILED" to (res.exceptionOrNull()?.localizedMessage ?: "Browser unavailable")
            }
            is JarvisAction.OpenUrl -> {
                val res = actionExecutor.openWebLink(action.url)
                if (res.isSuccess) "OPEN_URL" to action.url
                else "URL_FAILED" to (res.exceptionOrNull()?.localizedMessage ?: "Browser unavailable")
            }
            is JarvisAction.RunNetworkAudit -> {
                val host = _telemetry.value.gatewayIp.takeIf { it != "Unavailable" } ?: "127.0.0.1"
                runNetworkSweep(host)
                "NET_AUDIT" to "Audited $host"
            }
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            val res = repository.clearMessages(currentUserId)
            _statusEvent.value = if (res.isSuccess) "Command log cleared."
            else res.exceptionOrNull()?.localizedMessage ?: "Failed to clear log."
        }
    }

    // --- TASKS ---

    fun addTask(title: String, notes: String?, priority: TaskPriority) {
        viewModelScope.launch {
            val res = repository.addTask(currentUserId, title, notes, priority)
            if (res.isFailure) {
                _statusEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Could not add directive."
            }
        }
    }

    fun toggleTask(task: JarvisTask) {
        viewModelScope.launch {
            val res = repository.toggleTaskCompleted(currentUserId, task.id, !task.completed)
            if (res.isFailure) {
                _statusEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Could not update directive."
            }
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            val res = repository.deleteTask(currentUserId, taskId)
            if (res.isFailure) {
                _statusEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Could not delete directive."
            }
        }
    }

    // --- MEMORIES ---

    fun addMemory(content: String, category: MemoryCategory, pinned: Boolean) {
        viewModelScope.launch {
            val res = repository.addMemory(currentUserId, content, category, pinned)
            if (res.isFailure) {
                _statusEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Could not save memory."
            }
        }
    }

    fun toggleMemoryPin(memory: JarvisMemory) {
        viewModelScope.launch {
            val res = repository.toggleMemoryPinned(currentUserId, memory.id, !memory.pinned)
            if (res.isFailure) {
                _statusEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Could not update memory."
            }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            val res = repository.deleteMemory(currentUserId, memoryId)
            if (res.isFailure) {
                _statusEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Could not delete memory."
            }
        }
    }

    // --- ROUTINES ---

    fun addRoutine(name: String, triggerPhrase: String, category: RoutineCategory, steps: List<String>) {
        viewModelScope.launch {
            val res = repository.addRoutine(currentUserId, name, triggerPhrase, category, steps)
            _statusEvent.value = if (res.isSuccess) "Routine \"$name\" deployed."
            else res.exceptionOrNull()?.localizedMessage ?: "Could not save routine."
        }
    }

    fun generateRoutineWithAi(goal: String) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty() || _isGeneratingRoutine.value) return
        viewModelScope.launch {
            _isGeneratingRoutine.value = true
            try {
                val draft = aiService.generateRoutine(cleanGoal)
                val res = repository.addRoutine(
                    userId = currentUserId,
                    name = draft.name,
                    triggerPhrase = draft.triggerPhrase,
                    category = draft.category,
                    steps = draft.steps
                )
                _statusEvent.value = if (res.isSuccess) {
                    "Generated routine \"${draft.name}\"."
                } else {
                    res.exceptionOrNull()?.localizedMessage ?: "Failed to save generated routine."
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Routine generation timed out", e)
                _statusEvent.value = "Routine generation timed out. Please try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Routine generation failed", e)
                _statusEvent.value = e.localizedMessage ?: "Failed to generate routine."
            } finally {
                _isGeneratingRoutine.value = false
            }
        }
    }

    fun runRoutine(routine: JarvisRoutine) {
        viewModelScope.launch {
            repository.incrementRoutineRunCount(currentUserId, routine.id)
            _selectedTab.value = JarvisTab.CORE
            val stepsJoined = routine.steps.mapIndexed { idx, step -> "${idx + 1}. $step" }.joinToString("; ")
            sendCommand("Execute routine '${routine.name}' (${routine.triggerPhrase}): $stepsJoined")
        }
    }

    fun deleteRoutine(routineId: String) {
        viewModelScope.launch {
            val res = repository.deleteRoutine(currentUserId, routineId)
            if (res.isFailure) {
                _statusEvent.value = res.exceptionOrNull()?.localizedMessage ?: "Could not delete routine."
            }
        }
    }

    // --- AUDIT / TELEMETRY ---

    fun runNetworkSweep(targetHost: String) {
        if (_isScanningNetwork.value) return
        viewModelScope.launch {
            _isScanningNetwork.value = true
            refreshTelemetry()
            try {
                val sweep = diagnosticsEngine.runNetworkSweep(targetHost)
                _networkSweep.value = sweep
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusEvent.value = e.localizedMessage ?: "Network sweep failed."
            } finally {
                _isScanningNetwork.value = false
            }
        }
    }

    fun analyzeAuditWithJarvis() {
        val t = diagnosticsEngine.collectTelemetry().also { _telemetry.value = it }
        val sweep = _networkSweep.value
        val sweepDesc = if (sweep == null) {
            "No port sweep run yet."
        } else {
            val openPorts = sweep.probes.filter { it.open }.joinToString { "${it.port}/${it.serviceName}" }
                .ifEmpty { "none" }
            "Target ${sweep.targetHost} reachable=${sweep.reachable}, open ports=[$openPorts]."
        }
        _selectedTab.value = JarvisTab.CORE
        sendCommand(
            "Analyze my device and local network security snapshot and give concise recommendations: " +
                "${t.summaryLine()}, Gateway=${t.gatewayIp}, DNS=${t.dnsServers.joinToString()}. $sweepDesc"
        )
    }

    fun toggleTorch(enable: Boolean) {
        val res = actionExecutor.toggleFlashlight(enable)
        _statusEvent.value = res.getOrElse { it.localizedMessage ?: "Flashlight unavailable." }
    }

    // --- SETTINGS ---

    fun setVoiceReplyEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setVoiceReplyEnabled(enabled) }
    }

    fun setAcousticFocusGuard(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAcousticFocusGuard(enabled) }
    }

    fun setHudGridVisible(visible: Boolean) {
        viewModelScope.launch { preferencesRepository.setHudGridVisible(visible) }
    }

    fun setUserCallsign(callsign: String) {
        viewModelScope.launch { preferencesRepository.setUserCallsign(callsign) }
    }
}
