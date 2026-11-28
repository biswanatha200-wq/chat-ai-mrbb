package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiStreamEvent
import com.example.data.ai.LocalEndpointProbeResult
import com.example.data.ai.LocalGgufApiClient
import com.example.data.ai.NativeGgufEngine
import com.example.data.ai.NativeModelLoadState
import com.example.data.ai.PersonaAiOrchestrator
import com.example.data.local.DownloadedGgufEntity
import com.example.data.local.GgufHeaderParser
import com.example.data.local.GgufModelDownloader
import com.example.data.local.LinkResolutionResult
import com.example.data.local.NetworkConnectivityObserver
import com.example.data.local.ThemePreferencesRepository
import com.example.data.model.AcceleratorType
import com.example.data.model.ActiveGgufDownload
import com.example.data.model.DecryptedChatMessage
import com.example.data.model.DeepInsightSummary
import com.example.data.model.EngineUsedType
import com.example.data.model.FeedbackCategory
import com.example.data.model.LocalModelConfig
import com.example.data.model.MessageSender
import com.example.data.model.ModelEngineType
import com.example.data.model.Persona
import com.example.data.model.RepoGgufOption
import com.example.data.model.UserProfile
import com.example.data.remote.PersonaCloudRepository
import com.example.security.E2eeCryptoManager
import com.example.ui.theme.ThemeMode
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class ChatFilter(val label: String) {
    ALL("All"),
    PINNED("Pinned"),
    LOCAL_GGUF("Local GGUF"),
    GEMINI_CLOUD("Gemini Cloud")
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: PersonaCloudRepository,
    private val prefsRepo: ThemePreferencesRepository,
    private val connectivityObserver: NetworkConnectivityObserver,
    private val aiOrchestrator: PersonaAiOrchestrator,
    private val localGgufClient: LocalGgufApiClient,
    private val nativeEngine: NativeGgufEngine,
    private val ggufDownloader: GgufModelDownloader,
    private val cryptoManager: E2eeCryptoManager,
    private val currentUserId: String,
    private val currentUserName: String,
    private val currentUserEmail: String
) : ViewModel() {

    companion object {
        private const val TAG = "MainViewModel"
        private const val STOP_TIMEOUT_MS = 5000L
    }

    val isOnline: StateFlow<Boolean> = connectivityObserver.observeIsOnline()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), true)

    val themeMode: StateFlow<ThemeMode> = prefsRepo.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ThemeMode.SYSTEM)

    val localEndpointUrl: StateFlow<String> = prefsRepo.localEndpointFlow
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            "http://127.0.0.1:8080/v1/chat/completions"
        )

    val defaultAccelerator: StateFlow<AcceleratorType> = prefsRepo.defaultAcceleratorFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AcceleratorType.VULKAN_GPU)

    val e2eePassphrase: StateFlow<String> = prefsRepo.e2eePassphraseFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), "")

    val autoCloudFallback: StateFlow<Boolean> = prefsRepo.autoCloudFallbackFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), true)

    val userProfile: StateFlow<UserProfile?> = repository.observeUserProfile(currentUserId)
        .catch { error ->
            unwrapOrThrow(error, "observeUserProfile")
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val personasState: StateFlow<UiState<List<Persona>>> =
        combine(
            repository.observePersonas(currentUserId)
                .map<List<Persona>, UiState<List<Persona>>> { UiState.Success(it) }
                .catch { error ->
                    val msg = unwrapOrThrow(error, "observePersonas")
                    emit(UiState.Error(msg))
                },
            repository.observeCachedPersonas(currentUserId)
        ) { cloudState, cached ->
            when {
                cloudState is UiState.Success && cloudState.data.isNotEmpty() -> cloudState
                cached.isNotEmpty() -> UiState.Success(cached)
                else -> cloudState
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val localModelsState: StateFlow<UiState<List<LocalModelConfig>>> =
        combine(
            repository.observeModels(currentUserId)
                .map<List<LocalModelConfig>, UiState<List<LocalModelConfig>>> { UiState.Success(it) }
                .catch { error ->
                    val msg = unwrapOrThrow(error, "observeModels")
                    emit(UiState.Error(msg))
                },
            repository.observeCachedModels(currentUserId)
        ) { cloudState, cached ->
            when {
                cloudState is UiState.Success && cloudState.data.isNotEmpty() -> cloudState
                cached.isNotEmpty() -> UiState.Success(cached)
                else -> cloudState
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val downloadedFiles: StateFlow<List<DownloadedGgufEntity>> =
        repository.observeDownloadedFiles(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val nativeLoadState: StateFlow<NativeModelLoadState> = nativeEngine.loadState

    private val _activeDownloads = MutableStateFlow<Map<String, ActiveGgufDownload>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, ActiveGgufDownload>> = _activeDownloads.asStateFlow()

    private val _repoFileChoices = MutableStateFlow<Pair<String, List<RepoGgufOption>>?>(null)
    val repoFileChoices: StateFlow<Pair<String, List<RepoGgufOption>>?> = _repoFileChoices.asStateFlow()

    private val _isResolvingLink = MutableStateFlow(false)
    val isResolvingLink: StateFlow<Boolean> = _isResolvingLink.asStateFlow()

    private val downloadJobs = mutableMapOf<String, Job>()
    private var activeGenerationJob: Job? = null

    private val _selectedPersonaId = MutableStateFlow<String?>(null)
    val selectedPersonaId: StateFlow<String?> = _selectedPersonaId.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _activeFilter = MutableStateFlow(ChatFilter.ALL)
    val activeFilter: StateFlow<ChatFilter> = _activeFilter.asStateFlow()

    val activeMessagesState: StateFlow<UiState<List<DecryptedChatMessage>>> =
        combine(_selectedPersonaId, e2eePassphrase, isOnline) { pid, pass, online ->
            Triple(pid, pass, online)
        }.flatMapLatest { (pid, pass, online) ->
            if (pid.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else if (online) {
                combine(
                    repository.observeMessages(currentUserId, pid, pass)
                        .map<List<DecryptedChatMessage>, UiState<List<DecryptedChatMessage>>> { UiState.Success(it) }
                        .catch { error ->
                            val msg = unwrapOrThrow(error, "observeMessages")
                            emit(UiState.Error(msg))
                        },
                    repository.observeCachedMessages(currentUserId, pid, pass)
                ) { cloudState, cached ->
                    when {
                        cloudState is UiState.Success && cloudState.data.isNotEmpty() -> cloudState
                        cached.isNotEmpty() -> UiState.Success(cached)
                        else -> cloudState
                    }
                }
            } else {
                repository.observeCachedMessages(currentUserId, pid, pass)
                    .map<List<DecryptedChatMessage>, UiState<List<DecryptedChatMessage>>> { UiState.Success(it) }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _streamingTps = MutableStateFlow(0.0)
    val streamingTps: StateFlow<Double> = _streamingTps.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _lastFailedPrompt = MutableStateFlow<Pair<String, String>?>(null)

    private val _probeResult = MutableStateFlow<LocalEndpointProbeResult?>(null)
    val probeResult: StateFlow<LocalEndpointProbeResult?> = _probeResult.asStateFlow()

    private val _deepInsightsState = MutableStateFlow<UiState<DeepInsightSummary>?>(null)
    val deepInsightsState: StateFlow<UiState<DeepInsightSummary>?> = _deepInsightsState.asStateFlow()

    private val _feedbackSubmitting = MutableStateFlow(false)
    val feedbackSubmitting: StateFlow<Boolean> = _feedbackSubmitting.asStateFlow()

    private val _exportedJsonPreview = MutableStateFlow<String?>(null)
    val exportedJsonPreview: StateFlow<String?> = _exportedJsonPreview.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureUserProfileAndDefaults(
                userId = currentUserId,
                displayName = currentUserName,
                email = currentUserEmail,
                passphrase = e2eePassphrase.value,
                accelerator = defaultAccelerator.value
            )
        }
        viewModelScope.launch {
            isOnline.collect { online ->
                if (online) {
                    val flushed = repository.flushPendingMessages(currentUserId)
                    if (flushed > 0) {
                        _statusBanner.value = "Synced $flushed offline encrypted message(s) to cloud."
                    }
                }
            }
        }
    }

    fun getSafetyFingerprint(): String =
        cryptoManager.computeSafetyFingerprint(currentUserId, e2eePassphrase.value)

    fun selectPersona(persona: Persona?) {
        _selectedPersonaId.value = persona?.id
        _chatError.value = null
        if (persona != null && persona.unreadCount > 0) {
            viewModelScope.launch {
                repository.markPersonaRead(persona)
            }
        }
    }

    fun clearChatError() {
        _chatError.value = null
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateFilter(filter: ChatFilter) {
        _activeFilter.value = filter
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun updateLocalEndpoint(url: String) {
        viewModelScope.launch { prefsRepo.setLocalEndpoint(url) }
    }

    fun updateDefaultAccelerator(acc: AcceleratorType) {
        viewModelScope.launch { prefsRepo.setDefaultAccelerator(acc) }
    }

    fun setAutoCloudFallback(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoCloudFallback(enabled) }
    }

    fun updateE2eePassphrase(passphrase: String) {
        viewModelScope.launch {
            prefsRepo.setE2eePassphrase(passphrase)
            repository.ensureUserProfileAndDefaults(
                userId = currentUserId,
                displayName = currentUserName,
                email = currentUserEmail,
                passphrase = passphrase,
                accelerator = defaultAccelerator.value
            )
            _statusBanner.value = "Updated E2EE recovery key & safety fingerprint."
        }
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _isGenerating.value = false
        _streamingText.value = ""
        _streamingTps.value = 0.0
    }

    fun sendMessage(persona: Persona, rawInput: String) {
        val text = rawInput.trim()
        if (text.isEmpty() || _isGenerating.value) return

        val currentHistory = (activeMessagesState.value as? UiState.Success)?.data.orEmpty()
        val pass = e2eePassphrase.value
        val activeLocalModel = resolveLocalModelForPersona(persona)

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            _chatError.value = null
            _lastFailedPrompt.value = null

            val userSaveResult = repository.appendEncryptedMessage(
                personaId = persona.id,
                sender = MessageSender.USER,
                plainText = text,
                passphrase = pass,
                modelUsed = persona.modelId,
                engineUsed = if (isOnline.value) EngineUsedType.fromRaw(persona.modelEngine) else EngineUsedType.OFFLINE_CACHE,
                latencyMs = 0,
                tokensPerSec = 0.0,
                moodTag = persona.currentMood
            )
            if (userSaveResult.isFailure && isOnline.value) {
                _statusBanner.value = "Message cached locally; cloud sync queued."
            }

            runAiReplyGeneration(
                persona = persona,
                historyBeforeUserMessage = currentHistory,
                userText = text,
                passphrase = pass,
                activeLocalModel = activeLocalModel
            )
        }
    }

    fun retryLastMessage(persona: Persona) {
        if (_isGenerating.value) return
        val allMsgs = (activeMessagesState.value as? UiState.Success)?.data.orEmpty()
        val prompt = _lastFailedPrompt.value?.takeIf { it.first == persona.id }?.second
            ?: allMsgs.lastOrNull { it.sender == MessageSender.USER }?.text
            ?: return
        val historyBeforePrompt = if (allMsgs.lastOrNull()?.sender == MessageSender.USER) {
            allMsgs.dropLast(1)
        } else {
            allMsgs
        }
        val activeLocalModel = resolveLocalModelForPersona(persona)

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            runAiReplyGeneration(
                persona = persona,
                historyBeforeUserMessage = historyBeforePrompt,
                userText = prompt,
                passphrase = e2eePassphrase.value,
                activeLocalModel = activeLocalModel
            )
        }
    }

    private fun resolveLocalModelForPersona(persona: Persona): LocalModelConfig? {
        val allModels = (localModelsState.value as? UiState.Success)?.data.orEmpty()
        return allModels.firstOrNull {
            it.fileName.equals(persona.modelId, ignoreCase = true) ||
                it.name.equals(persona.modelId, ignoreCase = true) ||
                it.id == persona.modelId
        } ?: allModels.firstOrNull { it.active }
    }

    private suspend fun runAiReplyGeneration(
        persona: Persona,
        historyBeforeUserMessage: List<DecryptedChatMessage>,
        userText: String,
        passphrase: String,
        activeLocalModel: LocalModelConfig?
    ) {
        _isGenerating.value = true
        _streamingText.value = ""
        _streamingTps.value = 0.0
        _chatError.value = null

        val matchedDownloadedFile = downloadedFiles.value.firstOrNull { file ->
            file.fileName.equals(persona.modelId, ignoreCase = true)
        }?.localFilePath ?: downloadedFiles.value.firstOrNull { file ->
            activeLocalModel != null && (file.modelId == activeLocalModel.id || file.fileName.equals(activeLocalModel.fileName, ignoreCase = true))
        }?.localFilePath

        var lastUiEmitMs = 0L
        try {
            aiOrchestrator.streamPersonaReply(
                persona = persona,
                history = historyBeforeUserMessage,
                userText = userText,
                localModel = activeLocalModel,
                localEndpointUrl = localEndpointUrl.value,
                allowCloudFallback = autoCloudFallback.value,
                isOnline = isOnline.value,
                localGgufFilePath = matchedDownloadedFile
            ).collect { event ->
                when (event) {
                    is AiStreamEvent.Partial -> {
                        val now = System.currentTimeMillis()
                        if (lastUiEmitMs == 0L || now - lastUiEmitMs >= 38L) {
                            lastUiEmitMs = now
                            _streamingText.value = event.accumulatedText
                            _streamingTps.value = event.tokensPerSec
                        }
                    }
                    is AiStreamEvent.Completed -> {
                        val reply = event.result
                        _streamingText.value = reply.fullText
                        _streamingTps.value = reply.tokensPerSec
                        _lastFailedPrompt.value = null
                        repository.appendEncryptedMessage(
                            personaId = persona.id,
                            sender = MessageSender.PERSONA,
                            plainText = reply.fullText,
                            passphrase = passphrase,
                            modelUsed = reply.modelUsed,
                            engineUsed = reply.engineUsed,
                            latencyMs = reply.latencyMs,
                            tokensPerSec = reply.tokensPerSec,
                            moodTag = reply.npcUpdate.nextMood
                        )
                        repository.updatePersonaAdaptiveState(
                            persona = persona,
                            nextMood = reply.npcUpdate.nextMood,
                            bondDelta = reply.npcUpdate.bondDelta,
                            trustDelta = reply.npcUpdate.trustDelta,
                            energyDelta = reply.npcUpdate.energyDelta,
                            updatedMemory = reply.npcUpdate.updatedMemory,
                            lastLatencyMs = reply.latencyMs,
                            unreadCount = 0
                        )
                        if (reply.usedCloudFallback) {
                            _statusBanner.value = "Local GGUF offline — replied via Gemini Cloud fallback."
                        }
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI inference timed out", e)
            _lastFailedPrompt.value = persona.id to userText
            _chatError.value = "Response timed out after 60s. Check your network or local GGUF server and tap Retry."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI inference failed", e)
            _lastFailedPrompt.value = persona.id to userText
            val detail = e.localizedMessage?.take(160) ?: e.javaClass.simpleName
            _chatError.value = when {
                persona.modelEngine == ModelEngineType.LOCAL_GGUF.name && !matchedDownloadedFile.isNullOrBlank() ->
                    "On-device GGUF failed ($detail). Try smaller context in GGUF Hub or switch to Gemini Cloud."
                persona.modelEngine == ModelEngineType.LOCAL_GGUF.name ->
                    "Local GGUF unreachable ($detail). Download a .gguf model in GGUF Hub or use Gemini Cloud."
                !isOnline.value ->
                    "You appear offline. Reconnect or switch persona to an on-device downloaded GGUF model."
                else ->
                    "Reply failed ($detail). Tap Retry to try again."
            }
        } finally {
            _isGenerating.value = false
            _streamingText.value = ""
            _streamingTps.value = 0.0
        }
    }

    fun savePersona(
        existingId: String?,
        name: String,
        gender: String,
        age: Int,
        bio: String,
        systemTrait: String,
        avatarKey: String,
        accentHex: String,
        modelEngine: ModelEngineType,
        modelId: String,
        pinned: Boolean
    ) {
        viewModelScope.launch {
            val result = repository.createOrUpdatePersona(
                existingId = existingId,
                name = name,
                gender = gender,
                age = age,
                bio = bio,
                systemTrait = systemTrait,
                avatarKey = avatarKey,
                accentHex = accentHex,
                modelEngine = modelEngine,
                modelId = modelId,
                pinned = pinned
            )
            result.onSuccess {
                if (existingId != null) {
                    repository.switchPersonaModel(existingId, modelEngine, modelId)
                }
                _statusBanner.value = if (existingId == null) "Created persona $name" else "Updated $name"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Could not save persona"
            }
        }
    }

    fun switchPersonaModel(personaId: String, engine: ModelEngineType, modelId: String) {
        viewModelScope.launch {
            repository.switchPersonaModel(personaId, engine, modelId)
                .onSuccess { _statusBanner.value = "Switched model to $modelId" }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Failed to switch model" }
        }
    }

    fun deletePersona(personaId: String) {
        viewModelScope.launch {
            if (_selectedPersonaId.value == personaId) {
                _selectedPersonaId.value = null
            }
            repository.deletePersona(personaId)
                .onSuccess { _statusBanner.value = "Persona deleted" }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Delete failed" }
        }
    }

    fun importGgufFile(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    GgufHeaderParser.parseFromUri(context, uri)
                }
                if (!parsed.validGgufMagic) {
                    _statusBanner.value = "Selected file (${parsed.fileName}) is not a valid GGUF binary."
                    return@launch
                }
                val persistedPath = ggufDownloader.persistOrCopyImportedUri(uri, parsed.fileName)
                val newConfig = LocalModelConfig(
                    userId = currentUserId,
                    name = parsed.modelName,
                    fileName = parsed.fileName,
                    architecture = parsed.architecture,
                    quantization = parsed.quantization,
                    parameterSize = parsed.parameterSize,
                    contextLength = parsed.contextLength.coerceIn(512, 2048),
                    fileSizeMb = parsed.fileSizeMb,
                    endpointUrl = localEndpointUrl.value,
                    accelerator = defaultAccelerator.value.name,
                    gpuLayers = 16,
                    threads = 4,
                    active = true
                )
                val saveRes = repository.saveLocalModelConfig(newConfig)
                val savedId = saveRes.getOrElse {
                    "gguf_${UUID.randomUUID().toString().replace("-", "").take(10)}"
                }
                val resolvedConfig = newConfig.copy(id = savedId)
                repository.saveDownloadedFileRecord(
                    DownloadedGgufEntity(
                        modelId = savedId,
                        userId = currentUserId,
                        fileName = parsed.fileName,
                        localFilePath = persistedPath,
                        sourceUrl = "local://imported",
                        fileSizeBytes = parsed.fileSizeMb.toLong().coerceAtLeast(1L) * 1024L * 1024L,
                        validGgufHeader = parsed.validGgufMagic,
                        tensorCount = parsed.tensorCount,
                        downloadedAtMillis = System.currentTimeMillis()
                    )
                )
                val loadRes = nativeEngine.loadModel(resolvedConfig, persistedPath)
                _statusBanner.value = loadRes.fold(
                    onSuccess = { loaded ->
                        "Imported & loaded ${loaded.modelName} (${parsed.architecture} ${parsed.quantization}) in RAM!"
                    },
                    onFailure = { err ->
                        "Imported ${parsed.fileName}, but native load failed: ${err.localizedMessage}"
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusBanner.value = "Failed to import GGUF file: ${e.localizedMessage}"
            }
        }
    }

    fun loadLocalModel(model: LocalModelConfig, overridePath: String? = null) {
        val localPath = overridePath ?: downloadedFiles.value.firstOrNull {
            it.modelId == model.id || it.fileName.equals(model.fileName, ignoreCase = true)
        }?.localFilePath
        if (localPath.isNullOrBlank()) {
            _statusBanner.value = "No downloaded .gguf file found on device for ${model.name}."
            return
        }
        viewModelScope.launch {
            nativeEngine.loadModel(model, localPath)
                .onSuccess { loaded ->
                    _statusBanner.value = "Loaded ${loaded.modelName} into memory (${loaded.gpuLayers} GPU layers, ctx ${loaded.contextLength})."
                }
                .onFailure { err ->
                    _statusBanner.value = "Model load failed: ${err.localizedMessage ?: "Check RAM/file"}"
                }
        }
    }

    fun unloadLocalModel() {
        viewModelScope.launch {
            nativeEngine.unloadModel()
            _statusBanner.value = "Unloaded GGUF model from memory."
        }
    }

    fun updateModelHardware(
        modelId: String,
        endpointUrl: String,
        accelerator: AcceleratorType,
        gpuLayers: Int,
        threads: Int,
        contextLength: Int,
        active: Boolean
    ) {
        viewModelScope.launch {
            prefsRepo.setLocalEndpoint(endpointUrl)
            repository.updateLocalModelHardware(
                modelId = modelId,
                endpointUrl = endpointUrl,
                accelerator = accelerator,
                gpuLayers = gpuLayers,
                threads = threads,
                contextLength = contextLength,
                active = active
            ).onSuccess {
                _statusBanner.value = "Updated ${accelerator.badge} ($gpuLayers GPU layers, $threads threads)"
            }.onFailure {
                _statusBanner.value = it.localizedMessage ?: "Failed to update model hardware"
            }
        }
    }

    fun deleteLocalModel(modelId: String) {
        viewModelScope.launch {
            val loadedState = nativeLoadState.value
            if (loadedState is NativeModelLoadState.Loaded && loadedState.modelId == modelId) {
                nativeEngine.unloadModel()
            }
            downloadedFiles.value.firstOrNull { it.modelId == modelId }?.let { rec ->
                ggufDownloader.deleteDownloadedFile(rec.localFilePath)
            }
            repository.deleteLocalModel(modelId)
        }
    }

    fun deleteDownloadedGgufFile(record: DownloadedGgufEntity) {
        viewModelScope.launch {
            val loadedState = nativeLoadState.value
            if (loadedState is NativeModelLoadState.Loaded &&
                (loadedState.modelId == record.modelId || loadedState.fileName.equals(record.fileName, ignoreCase = true))
            ) {
                nativeEngine.unloadModel()
            }
            ggufDownloader.deleteDownloadedFile(record.localFilePath)
            repository.deleteDownloadedFileRecord(record.modelId)
            _statusBanner.value = "Removed downloaded file ${record.fileName}"
        }
    }

    fun downloadGgufFromLink(
        rawUrl: String,
        customName: String = "",
        accelerator: AcceleratorType = defaultAccelerator.value
    ) {
        val cleanInput = rawUrl.trim()
        if (cleanInput.isBlank()) {
            _statusBanner.value = "Paste a .gguf download URL or HuggingFace repo link first."
            return
        }
        viewModelScope.launch {
            _isResolvingLink.value = true
            try {
                when (val resolution = ggufDownloader.resolveUserLink(cleanInput)) {
                    is LinkResolutionResult.HuggingFaceRepoFiles -> {
                        _repoFileChoices.value = resolution.repoId to resolution.options
                    }
                    is LinkResolutionResult.DirectDownload -> {
                        val displayName = customName.trim()
                            .ifBlank { resolution.suggestedFileName.substringBeforeLast('.') }
                        startDirectGgufDownload(
                            directUrl = resolution.directUrl,
                            displayName = displayName,
                            fileNameHint = resolution.suggestedFileName,
                            accelerator = accelerator
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusBanner.value = "Invalid LLM link: ${e.localizedMessage ?: "Check URL format"}"
            } finally {
                _isResolvingLink.value = false
            }
        }
    }

    fun dismissRepoFileChoices() {
        _repoFileChoices.value = null
    }

    fun startDirectGgufDownload(
        directUrl: String,
        displayName: String,
        fileNameHint: String? = null,
        accelerator: AcceleratorType = defaultAccelerator.value
    ) {
        if (_activeDownloads.value.values.any { it.sourceUrl == directUrl }) {
            _statusBanner.value = "Already downloading $displayName"
            return
        }
        val downloadId = "dl_${UUID.randomUUID().toString().replace("-", "").take(8)}"
        val initialFileName = fileNameHint?.takeIf { it.isNotBlank() }
            ?: directUrl.substringBefore('?').substringAfterLast('/').ifBlank { "custom-model.gguf" }

        _activeDownloads.update { current ->
            current + (downloadId to ActiveGgufDownload(
                downloadId = downloadId,
                displayName = displayName.ifBlank { initialFileName.substringBeforeLast('.') },
                fileName = initialFileName,
                sourceUrl = directUrl,
                bytesDownloaded = 0L,
                totalBytes = -1L,
                speedBytesPerSec = 0L,
                phase = "Starting download…"
            ))
        }

        val job = viewModelScope.launch {
            try {
                val result = ggufDownloader.downloadGguf(
                    directUrl = directUrl,
                    preferredFileName = fileNameHint
                ) { downloaded, total, speed, phase ->
                    _activeDownloads.update { map ->
                        val existing = map[downloadId] ?: return@update map
                        map + (downloadId to existing.copy(
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            speedBytesPerSec = speed,
                            phase = phase
                        ))
                    }
                }

                val parsed = result.parsed
                val finalDisplayName = displayName.ifBlank { parsed.modelName }
                val newConfig = LocalModelConfig(
                    userId = currentUserId,
                    name = finalDisplayName.take(80),
                    fileName = parsed.fileName,
                    architecture = parsed.architecture,
                    quantization = parsed.quantization,
                    parameterSize = parsed.parameterSize,
                    contextLength = parsed.contextLength.coerceIn(512, 2048),
                    fileSizeMb = parsed.fileSizeMb,
                    endpointUrl = localEndpointUrl.value,
                    accelerator = accelerator.name,
                    gpuLayers = 16,
                    threads = 4,
                    active = true
                )

                val saveRes = repository.saveLocalModelConfig(newConfig)
                val savedId = saveRes.getOrElse {
                    "gguf_${UUID.randomUUID().toString().replace("-", "").take(10)}"
                }
                val savedConfig = newConfig.copy(id = savedId)
                repository.saveDownloadedFileRecord(
                    DownloadedGgufEntity(
                        modelId = savedId,
                        userId = currentUserId,
                        fileName = parsed.fileName,
                        localFilePath = result.file.absolutePath,
                        sourceUrl = result.sourceUrl,
                        fileSizeBytes = result.fileSizeBytes,
                        validGgufHeader = parsed.validGgufMagic,
                        tensorCount = parsed.tensorCount,
                        downloadedAtMillis = System.currentTimeMillis()
                    )
                )

                val loadRes = nativeEngine.loadModel(savedConfig, result.file.absolutePath)
                _statusBanner.value = loadRes.fold(
                    onSuccess = {
                        "Downloaded & loaded $finalDisplayName (${parsed.fileSizeMb} MB) into memory! Tap 'Use Model' to chat offline."
                    },
                    onFailure = { err ->
                        "Downloaded $finalDisplayName (${parsed.fileSizeMb} MB), but failed to load into RAM: ${err.localizedMessage}"
                    }
                )
            } catch (e: CancellationException) {
                _statusBanner.value = "Download cancelled"
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "GGUF download failed for $directUrl", e)
                val msg = e.localizedMessage.orEmpty()
                _statusBanner.value = if (msg.contains("CLEARTEXT", ignoreCase = true)) {
                    "Please use an https:// download link (HTTP is allowed only for 127.0.0.1/localhost)."
                } else {
                    "Download failed: ${msg.ifBlank { e.javaClass.simpleName }}"
                }
            } finally {
                _activeDownloads.update { it - downloadId }
                downloadJobs.remove(downloadId)
            }
        }
        downloadJobs[downloadId] = job
    }

    fun cancelGgufDownload(downloadId: String) {
        downloadJobs.remove(downloadId)?.cancel()
        _activeDownloads.update { it - downloadId }
    }

    fun assignModelToPersona(personaId: String, model: LocalModelConfig, openChat: Boolean = true) {
        viewModelScope.launch {
            repository.updateLocalModelHardware(
                modelId = model.id,
                endpointUrl = model.endpointUrl.ifBlank { localEndpointUrl.value },
                accelerator = AcceleratorType.fromRaw(model.accelerator),
                gpuLayers = model.gpuLayers,
                threads = model.threads,
                contextLength = model.contextLength,
                active = true
            )
            repository.switchPersonaModel(personaId, ModelEngineType.LOCAL_GGUF, model.fileName)
                .onSuccess {
                    if (openChat) {
                        _selectedPersonaId.value = personaId
                    }
                    val localPath = downloadedFiles.value.firstOrNull {
                        it.modelId == model.id || it.fileName.equals(model.fileName, ignoreCase = true)
                    }?.localFilePath
                    if (!localPath.isNullOrBlank()) {
                        nativeEngine.loadModel(model, localPath)
                            .onSuccess {
                                _statusBanner.value = "Loaded ${model.name} (${model.quantization}) — ready to chat!"
                            }
                            .onFailure { err ->
                                _statusBanner.value = "Assigned ${model.name}, load failed: ${err.localizedMessage}"
                            }
                    } else {
                        _statusBanner.value = "Now using ${model.name} (${model.quantization})"
                    }
                }
                .onFailure {
                    _statusBanner.value = it.localizedMessage ?: "Failed to assign model"
                }
        }
    }

    fun probeLocalServer(endpoint: String = localEndpointUrl.value) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                localGgufClient.probeEndpoint(endpoint)
            }
            _probeResult.value = res
        }
    }

    fun prepareJsonExport(onlyPersonaId: String? = null) {
        viewModelScope.launch {
            val personas = (personasState.value as? UiState.Success)?.data.orEmpty()
            val json = withContext(Dispatchers.Default) {
                repository.buildJsonExport(
                    userId = currentUserId,
                    passphrase = e2eePassphrase.value,
                    personas = personas,
                    onlyPersonaId = onlyPersonaId
                )
            }
            _exportedJsonPreview.value = json
        }
    }

    fun clearExportPreview() {
        _exportedJsonPreview.value = null
    }

    fun generateDeepInsights() {
        val personas = (personasState.value as? UiState.Success)?.data.orEmpty()
        val models = (localModelsState.value as? UiState.Success)?.data.orEmpty()
        viewModelScope.launch {
            _deepInsightsState.value = UiState.Loading
            val res = aiOrchestrator.generateDeepInsights(personas, models)
            _deepInsightsState.value = res.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(it.localizedMessage ?: "Insights unavailable offline") }
            )
        }
    }

    fun submitFeedback(category: FeedbackCategory, title: String, description: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _feedbackSubmitting.value = true
            repository.submitFeedback(category, title, description)
                .onSuccess {
                    _statusBanner.value = "Thank you! Feedback synced to your workspace."
                    onDone()
                }
                .onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Failed to submit feedback"
                }
            _feedbackSubmitting.value = false
        }
    }

    private fun unwrapOrThrow(error: Throwable, opName: String): String {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.w(TAG, "Error in $opName", root)
        return root.message ?: "Operation failed"
    }
}
