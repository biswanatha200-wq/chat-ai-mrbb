package com.example.data.ai

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import com.example.data.model.AcceleratorType
import com.example.data.model.LocalModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.nehuatl.llamacpp.LlamaAndroid
import java.io.File

sealed interface NativeModelLoadState {
    data object Unloaded : NativeModelLoadState
    data class Loading(val modelId: String, val modelName: String) : NativeModelLoadState
    data class Loaded(
        val modelId: String,
        val modelName: String,
        val fileName: String,
        val resolvedUri: String,
        val contextLength: Int,
        val gpuLayers: Int,
        val threads: Int
    ) : NativeModelLoadState

    data class Error(
        val modelId: String?,
        val modelName: String?,
        val message: String
    ) : NativeModelLoadState
}

class NativeGgufEngine(context: Context) {

    companion object {
        private const val TAG = "NativeGgufEngine"
        private const val MAX_SAFE_MOBILE_CTX = 2048
        private const val RETRY_LOW_MEM_CTX = 1024
        private const val MAX_HISTORY_CHARS = 1800

        private val NATIVE_STOP_SEQUENCES = listOf(
            "</s>",
            "<|im_end|>",
            "<|im_start|>",
            "<|eot_id|>",
            "<|eom_id|>",
            "<end_of_turn>",
            "<start_of_turn>",
            "<|end|>",
            "<|endoftext|>",
            "\nUser:",
            "\nuser:",
            "\nHuman:",
            "\n<|user|>"
        )

        private val CUTOFF_MARKERS = listOf(
            "</s>",
            "<|im_end|>",
            "<|im_start|>",
            "<|eot_id|>",
            "<|eom_id|>",
            "<end_of_turn>",
            "<start_of_turn>",
            "<|end|>",
            "<|endoftext|>",
            "\nUser:",
            "\nuser:",
            "\nHuman:",
            "\n### User",
            "\n### Human",
            "\n<|user|>"
        )

        private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>\\s*", RegexOption.IGNORE_CASE)
    }

    private val contentResolver: ContentResolver = context.applicationContext.contentResolver
    private val engineMutex = Mutex()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeContextId: Int? = null

    @Volatile
    private var activeUriString: String? = null

    @Volatile
    private var activeContextLength: Int = 0

    @Volatile
    private var activeThreads: Int = 4

    @Volatile
    private var activeTokenListener: ((String) -> Unit)? = null

    private var llamaAndroidInstance: LlamaAndroid? = null

    private val _loadState = MutableStateFlow<NativeModelLoadState>(NativeModelLoadState.Unloaded)
    val loadState: StateFlow<NativeModelLoadState> = _loadState.asStateFlow()

    private fun getOrCreateLlama(): LlamaAndroid {
        if (Build.SUPPORTED_64_BIT_ABIS.isEmpty()) {
            throw IllegalStateException(
                "On-device GGUF engine requires a 64-bit CPU (arm64-v8a or x86_64). Switch to Local API endpoint or Gemini Cloud."
            )
        }
        return llamaAndroidInstance ?: try {
            LlamaAndroid(contentResolver).apply {
                setContextLimit(4)
            }.also { llamaAndroidInstance = it }
        } catch (t: Throwable) {
            throw IllegalStateException("Native GGUF runtime unavailable on this device: ${t.localizedMessage}", t)
        }
    }

    suspend fun loadModel(
        model: LocalModelConfig,
        filePathOrUri: String
    ): Result<NativeModelLoadState.Loaded> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            try {
                val loaded = ensureLoadedInternal(model, filePathOrUri)
                Result.success(loaded)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val msg = t.localizedMessage?.ifBlank { null } ?: t.javaClass.simpleName
                Log.e(TAG, "Failed to load GGUF model ${model.fileName}: $msg", t)
                _loadState.value = NativeModelLoadState.Error(
                    modelId = model.id,
                    modelName = model.name,
                    message = msg
                )
                Result.failure(if (t is Exception) t else IllegalStateException(msg, t))
            }
        }
    }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            releaseActiveContextInternal()
            _loadState.value = NativeModelLoadState.Unloaded
        }
    }

    fun streamChatCompletion(
        model: LocalModelConfig?,
        modelIdFallback: String,
        filePathOrUri: String,
        personaName: String = "",
        systemPrompt: String,
        historyPairs: List<Pair<String, String>>,
        userMessage: String
    ): Flow<StreamChunk> = callbackFlow {
        val effectiveConfig = model ?: LocalModelConfig(
            id = modelIdFallback,
            name = modelIdFallback,
            fileName = modelIdFallback,
            contextLength = MAX_SAFE_MOBILE_CTX,
            gpuLayers = 0,
            threads = 4
        )
        val startMs = System.currentTimeMillis()
        var tokenCount = 0

        val completionJob = launch(Dispatchers.IO) {
            engineMutex.withLock {
                val loaded = try {
                    ensureLoadedInternal(effectiveConfig, filePathOrUri)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    val msg = t.localizedMessage?.ifBlank { null } ?: t.javaClass.simpleName
                    _loadState.value = NativeModelLoadState.Error(
                        modelId = effectiveConfig.id,
                        modelName = effectiveConfig.name,
                        message = msg
                    )
                    close(IllegalStateException(msg, t))
                    return@withLock
                }

                val llama = getOrCreateLlama()
                val ctxId = activeContextId
                if (ctxId == null) {
                    close(IllegalStateException("Model loaded state lost context ID."))
                    return@withLock
                }

                val formattedPrompt = buildFormattedPrompt(
                    llama = llama,
                    ctxId = ctxId,
                    model = effectiveConfig,
                    systemPrompt = systemPrompt,
                    historyPairs = historyPairs,
                    userMessage = userMessage
                )

                val rawAccumulator = StringBuilder()
                var emittedLength = 0
                var prefixResolved = false
                var resolvedHeaderOffset = 0
                val stopTriggered = booleanArrayOf(false)

                fun publishCleanUpdate(isFinal: Boolean) {
                    val rawNow = rawAccumulator.toString()
                    val (cleanFull, hitStopMarker) = sanitizeGeneratedText(
                        raw = rawNow,
                        personaName = personaName,
                        isFinal = isFinal
                    )
                    if (hitStopMarker && !stopTriggered[0]) {
                        stopTriggered[0] = true
                        cleanupScope.launch(NonCancellable) {
                            try {
                                llama.stopCompletion(ctxId)
                            } catch (_: Throwable) {
                            }
                        }
                    }

                    // Delay first emission briefly until any leading "Assistant:" / "PersonaName:" prefix is resolved
                    if (!prefixResolved) {
                        val readyForPrefixCheck = isFinal ||
                            cleanFull.length >= 24 ||
                            cleanFull.contains('\n') ||
                            (cleanFull.contains(':') && cleanFull.length > cleanFull.indexOf(':') + 1)
                        if (!readyForPrefixCheck) return
                        prefixResolved = true
                        resolvedHeaderOffset = computeLeadingRolePrefixLength(cleanFull, personaName)
                    }

                    val effectiveStart = resolvedHeaderOffset.coerceAtMost(cleanFull.length)
                    val trimmedBody = cleanFull.substring(effectiveStart).let {
                        if (emittedLength == 0) it.trimStart() else it
                    }
                    if (trimmedBody.length > emittedLength) {
                        val delta = trimmedBody.substring(emittedLength)
                        emittedLength = trimmedBody.length
                        val elapsed = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
                        val tps = (tokenCount.coerceAtLeast(1) * 1000.0) / elapsed
                        trySend(
                            StreamChunk(
                                deltaText = delta,
                                finished = false,
                                totalLatencyMs = elapsed,
                                tokensPerSec = tps
                            )
                        )
                    }
                }

                activeTokenListener = { rawToken ->
                    if (!stopTriggered[0] && rawToken.isNotEmpty()) {
                        rawAccumulator.append(rawToken)
                        tokenCount++
                        publishCleanUpdate(isFinal = false)
                    }
                }

                try {
                    val completionParams = mapOf(
                        "prompt" to formattedPrompt,
                        "emit_partial_completion" to true,
                        "n_threads" to activeThreads,
                        "n_predict" to 320,
                        "temperature" to 0.65,
                        "top_p" to 0.90,
                        "top_k" to 40,
                        "min_p" to 0.05,
                        "penalty_last_n" to 64,
                        "penalty_repeat" to 1.12,
                        "stop" to NATIVE_STOP_SEQUENCES
                    )
                    val result = llama.launchCompletion(ctxId, completionParams)
                    val errText = result?.get("error")?.toString()?.takeIf { it.isNotBlank() }
                    if (errText != null) {
                        throw IllegalStateException("GGUF inference error: $errText")
                    }

                    val finalRaw = result?.get("text")?.toString().orEmpty()
                    if (rawAccumulator.isEmpty() && finalRaw.isNotEmpty()) {
                        rawAccumulator.append(finalRaw)
                        tokenCount = (finalRaw.length / 4).coerceAtLeast(1)
                    }
                    publishCleanUpdate(isFinal = true)

                    val elapsed = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
                    val finalTps = if (tokenCount > 0) tokenCount * 1000.0 / elapsed else 0.0
                    trySend(
                        StreamChunk(
                            deltaText = "",
                            finished = true,
                            totalLatencyMs = elapsed,
                            tokensPerSec = finalTps
                        )
                    )
                    close()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.e(TAG, "launchCompletion failed for ${loaded.fileName}: ${t.message}", t)
                    close(IllegalStateException("GGUF inference failed: ${t.localizedMessage}", t))
                } finally {
                    activeTokenListener = null
                }
            }
        }

        awaitClose {
            activeTokenListener = null
            if (completionJob.isActive) {
                completionJob.cancel()
                val ctxId = activeContextId
                if (ctxId != null) {
                    cleanupScope.launch(NonCancellable) {
                        try {
                            llamaAndroidInstance?.stopCompletion(ctxId)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun buildFormattedPrompt(
        llama: LlamaAndroid,
        ctxId: Int,
        model: LocalModelConfig,
        systemPrompt: String,
        historyPairs: List<Pair<String, String>>,
        userMessage: String
    ): String {
        val cleanTurns = sanitizeAlternatingTurns(historyPairs, userMessage)
        val cleanSystem = systemPrompt.trim()

        // Attempt 1: Native GGUF Jinja/chat template with system role + strictly alternating turns
        val messagesWithSystem = buildList<Map<String, Any>> {
            if (cleanSystem.isNotBlank()) {
                add(mapOf("role" to "system", "content" to cleanSystem))
            }
            cleanTurns.forEach { (role, content) ->
                add(mapOf("role" to role, "content" to content))
            }
        }
        val attempt1 = try {
            llama.getFormattedChat(ctxId, messagesWithSystem, "").firstOrNull()
        } catch (t: Throwable) {
            Log.w(TAG, "getFormattedChat(with system) failed: ${t.message}")
            null
        }
        if (!attempt1.isNullOrBlank() && attempt1.contains(userMessage.trim().take(16))) {
            return attempt1
        }

        // Attempt 2: Fold system prompt into first user turn (required for Gemma 2, Mistral, etc.)
        val messagesFoldedSystem = cleanTurns.mapIndexed { idx, (role, content) ->
            val merged = if (idx == 0 && role == "user" && cleanSystem.isNotBlank()) {
                "Instructions: $cleanSystem\n\n$content"
            } else {
                content
            }
            mapOf<String, Any>("role" to role, "content" to merged)
        }
        val attempt2 = try {
            llama.getFormattedChat(ctxId, messagesFoldedSystem, "").firstOrNull()
        } catch (t: Throwable) {
            Log.w(TAG, "getFormattedChat(folded system) failed: ${t.message}")
            null
        }
        if (!attempt2.isNullOrBlank() && attempt2.contains(userMessage.trim().take(16))) {
            return attempt2
        }

        // Attempt 3: Architecture-specific chat template fallback
        return buildArchitectureFallbackPrompt(model, cleanSystem, cleanTurns)
    }

    private fun sanitizeAlternatingTurns(
        historyPairs: List<Pair<String, String>>,
        userMessage: String
    ): List<Pair<String, String>> {
        val trimmedHistory = historyPairs
            .filter { it.second.isNotBlank() }
            .takeLast(8)
            .toMutableList()
        trimmedHistory.add("user" to userMessage.trim())

        // Merge consecutive same-role turns so all chat templates stay valid
        val merged = mutableListOf<Pair<String, String>>()
        for ((rawRole, rawText) in trimmedHistory) {
            val role = if (rawRole.equals("assistant", ignoreCase = true) || rawRole.equals("model", ignoreCase = true)) {
                "assistant"
            } else {
                "user"
            }
            val text = rawText.trim()
            if (merged.isEmpty()) {
                if (role == "user") merged.add(role to text)
            } else {
                val last = merged.last()
                if (last.first == role) {
                    merged[merged.lastIndex] = role to "${last.second}\n$text"
                } else {
                    merged.add(role to text)
                }
            }
        }

        // Enforce history character budget while always preserving the latest user turn
        while (merged.size > 2 && merged.sumOf { it.second.length } > MAX_HISTORY_CHARS) {
            merged.removeAt(0)
            if (merged.isNotEmpty() && merged.first().first == "assistant") {
                merged.removeAt(0)
            }
        }

        if (merged.isEmpty()) {
            merged.add("user" to userMessage.trim())
        }
        return merged
    }

    private fun buildArchitectureFallbackPrompt(
        model: LocalModelConfig,
        systemPrompt: String,
        turns: List<Pair<String, String>>
    ): String {
        val hint = "${model.architecture} ${model.fileName} ${model.name}".lowercase()
        return when {
            hint.contains("gemma") -> buildString {
                turns.forEachIndexed { idx, (role, content) ->
                    val gemmaRole = if (role == "assistant") "model" else "user"
                    val body = if (idx == 0 && gemmaRole == "user" && systemPrompt.isNotBlank()) {
                        "Instructions: $systemPrompt\n\n$content"
                    } else {
                        content
                    }
                    append("<start_of_turn>$gemmaRole\n$body<end_of_turn>\n")
                }
                append("<start_of_turn>model\n")
            }

            hint.contains("llama-3") || hint.contains("llama3") || hint.contains("llama_3") ||
                hint.contains("llama-3.1") || hint.contains("llama-3.2") -> buildString {
                if (systemPrompt.isNotBlank()) {
                    append("<|start_header_id|>system<|end_header_id|>\n\n$systemPrompt<|eot_id|>")
                }
                turns.forEach { (role, content) ->
                    append("<|start_header_id|>$role<|end_header_id|>\n\n$content<|eot_id|>")
                }
                append("<|start_header_id|>assistant<|end_header_id|>\n\n")
            }

            hint.contains("phi-3") || hint.contains("phi3") || hint.contains("phi-4") || hint.contains("phi4") -> buildString {
                if (systemPrompt.isNotBlank()) {
                    append("<|system|>\n$systemPrompt<|end|>\n")
                }
                turns.forEach { (role, content) ->
                    val tag = if (role == "assistant") "<|assistant|>" else "<|user|>"
                    append("$tag\n$content<|end|>\n")
                }
                append("<|assistant|>\n")
            }

            hint.contains("mistral") || hint.contains("mixtral") -> buildString {
                var i = 0
                while (i < turns.size) {
                    val userText = turns[i].second
                    val prefix = if (i == 0 && systemPrompt.isNotBlank()) "$systemPrompt\n\n" else ""
                    append("[INST] $prefix$userText [/INST]")
                    if (i + 1 < turns.size && turns[i + 1].first == "assistant") {
                        append(" ${turns[i + 1].second}</s>")
                        i += 2
                    } else {
                        append(" ")
                        i++
                    }
                }
            }

            else -> buildString {
                if (systemPrompt.isNotBlank()) {
                    appendLine("<|im_start|>system")
                    appendLine(systemPrompt)
                    appendLine("<|im_end|>")
                }
                turns.forEach { (role, content) ->
                    appendLine("<|im_start|>$role")
                    appendLine(content)
                    appendLine("<|im_end|>")
                }
                append("<|im_start|>assistant\n")
            }
        }
    }

    private fun sanitizeGeneratedText(
        raw: String,
        personaName: String,
        isFinal: Boolean
    ): Pair<String, Boolean> {
        // 1. Strip complete <think>...</think> reasoning blocks
        var text = THINK_BLOCK_REGEX.replace(raw, "")

        // Handle unclosed <think> while streaming or if max tokens ended inside <think>
        val openThinkIdx = text.indexOf("<think>", ignoreCase = true)
        if (openThinkIdx != -1) {
            if (!isFinal) {
                text = text.substring(0, openThinkIdx)
            } else {
                val before = text.substring(0, openThinkIdx).trim()
                val after = text.substring(openThinkIdx + 7).trim()
                text = before.ifBlank { after }
            }
        }

        // 2. Cut off at any stop or simulated-next-turn marker (even if split across tokens)
        var earliestCutoff = text.length
        var hitStop = false
        val dynamicMarkers = if (personaName.isNotBlank()) {
            CUTOFF_MARKERS + listOf("\n${personaName.trim()}:")
        } else {
            CUTOFF_MARKERS
        }
        for (marker in dynamicMarkers) {
            val idx = text.indexOf(marker, ignoreCase = false)
            if (idx != -1 && idx < earliestCutoff) {
                earliestCutoff = idx
                hitStop = true
            }
        }
        text = text.substring(0, earliestCutoff)

        // 3. While streaming, hold back incomplete trailing partial control tags like "<|" or "<end_of"
        if (!isFinal && text.isNotEmpty()) {
            val tailWindowStart = (text.length - 18).coerceAtLeast(0)
            val tail = text.substring(tailWindowStart)
            val openBracket = tail.lastIndexOf('<')
            if (openBracket != -1) {
                val candidate = tail.substring(openBracket)
                val looksLikeControlTag = candidate.startsWith("<|") ||
                    "<end_of_turn>".startsWith(candidate, ignoreCase = true) ||
                    "<start_of_turn>".startsWith(candidate, ignoreCase = true) ||
                    "<think>".startsWith(candidate, ignoreCase = true) ||
                    "</think>".startsWith(candidate, ignoreCase = true) ||
                    "</s>".startsWith(candidate, ignoreCase = true)
                if (looksLikeControlTag) {
                    text = text.substring(0, tailWindowStart + openBracket)
                }
            } else {
                val nlIdx = tail.lastIndexOf('\n')
                if (nlIdx != -1) {
                    val afterNl = tail.substring(nlIdx)
                    if ("\nUser:".startsWith(afterNl, ignoreCase = true) ||
                        "\nHuman:".startsWith(afterNl, ignoreCase = true)
                    ) {
                        text = text.substring(0, tailWindowStart + nlIdx)
                    }
                }
            }
        }

        return text to hitStop
    }

    private fun computeLeadingRolePrefixLength(text: String, personaName: String): Int {
        val leadingWhitespace = text.indexOfFirst { !it.isWhitespace() }.let { if (it == -1) text.length else it }
        val trimmed = text.substring(leadingWhitespace)
        val prefixes = buildList {
            add("<|assistant|>")
            add("assistant:")
            if (personaName.isNotBlank()) {
                add("${personaName.trim()}:")
            }
        }
        for (prefix in prefixes) {
            if (trimmed.startsWith(prefix, ignoreCase = true)) {
                var offset = leadingWhitespace + prefix.length
                while (offset < text.length && text[offset].isWhitespace()) {
                    offset++
                }
                return offset
            }
        }
        return 0
    }

    private fun ensureLoadedInternal(
        model: LocalModelConfig,
        filePathOrUri: String
    ): NativeModelLoadState.Loaded {
        val uri = resolveAccessibleUri(filePathOrUri)
        val uriStr = uri.toString()
        val safeCtx = model.contextLength.coerceIn(512, MAX_SAFE_MOBILE_CTX)

        val currentState = _loadState.value
        if (currentState is NativeModelLoadState.Loaded &&
            activeContextId != null &&
            activeUriString == uriStr &&
            activeContextLength == safeCtx
        ) {
            return currentState
        }

        _loadState.value = NativeModelLoadState.Loading(
            modelId = model.id,
            modelName = model.name.ifBlank { model.fileName }
        )

        val llama = getOrCreateLlama()
        if (!llama.isGGUF(uri)) {
            throw IllegalStateException("File is not a readable GGUF binary (${model.fileName}). Try re-downloading or importing again.")
        }

        releaseActiveContextInternal()

        val isX86 = Build.SUPPORTED_ABIS.firstOrNull()?.contains("x86", ignoreCase = true) == true
        val acc = AcceleratorType.fromRaw(model.accelerator)
        val preferredGpuLayers = if (!isX86 && (acc == AcceleratorType.VULKAN_GPU || acc == AcceleratorType.OPENCL_GPU)) {
            model.gpuLayers.coerceIn(0, 64)
        } else {
            0
        }
        val safeThreads = model.threads.coerceIn(1, Runtime.getRuntime().availableProcessors().coerceIn(2, 6))

        val attempts = buildList {
            add(Triple(safeCtx, preferredGpuLayers, "primary"))
            if (preferredGpuLayers > 0) {
                add(Triple(safeCtx, 0, "cpu-fallback"))
            }
            if (safeCtx > RETRY_LOW_MEM_CTX) {
                add(Triple(RETRY_LOW_MEM_CTX, 0, "low-memory-ctx"))
            }
        }

        var lastError = "Unable to initialize llama context"
        for ((ctxLen, layers, profileTag) in attempts) {
            val fd = contentResolver.openFileDescriptor(uri, "r")?.detachFd()
                ?: throw IllegalStateException("Cannot open file descriptor for ${model.fileName}")

            val params = mapOf<String, Any>(
                "model" to uriStr,
                "model_fd" to fd,
                "use_mmap" to true,
                "use_mlock" to false,
                "n_ctx" to ctxLen,
                "embedding" to false,
                "n_batch" to 512,
                "n_threads" to safeThreads,
                "n_gpu_layers" to layers,
                "vocab_only" to false,
                "lora" to "",
                "lora_scaled" to 1.0,
                "rope_freq_base" to 0.0,
                "rope_freq_scale" to 0.0
            )

            try {
                Log.d(TAG, "Starting native GGUF engine [$profileTag]: uri=$uriStr ctx=$ctxLen ngl=$layers threads=$safeThreads")
                val result = llama.startEngine(params) { token ->
                    activeTokenListener?.invoke(token)
                }
                val errorMsg = result?.get("error")?.toString()?.takeIf { it.isNotBlank() }
                val ctxId = (result?.get("contextId") as? Number)?.toInt()
                if (errorMsg == null && ctxId != null) {
                    activeContextId = ctxId
                    activeUriString = uriStr
                    activeContextLength = ctxLen
                    activeThreads = safeThreads
                    val loaded = NativeModelLoadState.Loaded(
                        modelId = model.id,
                        modelName = model.name.ifBlank { model.fileName },
                        fileName = model.fileName,
                        resolvedUri = uriStr,
                        contextLength = ctxLen,
                        gpuLayers = layers,
                        threads = safeThreads
                    )
                    _loadState.value = loaded
                    return loaded
                }
                lastError = errorMsg ?: "Engine returned no contextId"
                Log.w(TAG, "GGUF engine attempt [$profileTag] returned error: $lastError")
            } catch (t: Throwable) {
                lastError = t.localizedMessage?.ifBlank { null } ?: t.javaClass.simpleName
                Log.w(TAG, "GGUF engine attempt [$profileTag] threw: $lastError", t)
            }
        }

        throw IllegalStateException(
            "Failed to load ${model.fileName} into memory ($lastError). Model may exceed available device RAM or use an unsupported quantization."
        )
    }

    private fun releaseActiveContextInternal() {
        val ctxId = activeContextId ?: return
        try {
            llamaAndroidInstance?.releaseContext(ctxId)
        } catch (t: Throwable) {
            Log.w(TAG, "Error releasing GGUF context $ctxId: ${t.message}")
        } finally {
            activeContextId = null
            activeUriString = null
            activeContextLength = 0
            activeTokenListener = null
        }
    }

    private fun resolveAccessibleUri(pathOrUri: String): Uri {
        val trimmed = pathOrUri.trim()
        require(trimmed.isNotBlank()) { "No local GGUF file path or URI provided." }

        return if (trimmed.startsWith("content://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true)
        ) {
            val uri = Uri.parse(trimmed)
            val canOpen = try {
                contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
            } catch (e: Exception) {
                throw IllegalStateException("Cannot access saved GGUF file URI (permission expired or file moved): ${e.localizedMessage}", e)
            }
            if (!canOpen) {
                throw IllegalStateException("Cannot read saved GGUF file URI.")
            }
            uri
        } else {
            val file = File(trimmed)
            if (!file.exists()) {
                throw IllegalStateException("Downloaded GGUF file is missing on device (${file.name}). Please re-download it.")
            }
            if (!file.canRead() || file.length() <= 0L) {
                throw IllegalStateException("GGUF file is empty or unreadable (${file.name}).")
            }
            Uri.fromFile(file)
        }
    }
}
