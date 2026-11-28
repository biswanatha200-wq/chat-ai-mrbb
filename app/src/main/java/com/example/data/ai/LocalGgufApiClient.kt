package com.example.data.ai

import com.example.data.model.LocalModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class LocalEndpointProbeResult(
    val reachable: Boolean,
    val latencyMs: Int,
    val detectedModels: List<String>,
    val statusMessage: String
)

data class StreamChunk(
    val deltaText: String,
    val finished: Boolean,
    val totalLatencyMs: Int,
    val tokensPerSec: Double
)

class LocalGgufApiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    fun probeEndpoint(endpointUrl: String): LocalEndpointProbeResult {
        val start = System.currentTimeMillis()
        val modelsUrl = deriveModelsUrl(endpointUrl)
        return try {
            val request = Request.Builder().url(modelsUrl).get().build()
            client.newCall(request).execute().use { response ->
                val elapsed = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                if (!response.isSuccessful) {
                    return LocalEndpointProbeResult(
                        reachable = false,
                        latencyMs = elapsed,
                        detectedModels = emptyList(),
                        statusMessage = "Server responded HTTP ${response.code}"
                    )
                }
                val bodyStr = response.body?.string().orEmpty()
                val models = parseModelsList(bodyStr)
                LocalEndpointProbeResult(
                    reachable = true,
                    latencyMs = elapsed,
                    detectedModels = models,
                    statusMessage = if (models.isEmpty()) "Online (${elapsed}ms)" else "Online • ${models.size} GGUF loaded (${elapsed}ms)"
                )
            }
        } catch (e: Exception) {
            val elapsed = (System.currentTimeMillis() - start).toInt()
            LocalEndpointProbeResult(
                reachable = false,
                latencyMs = elapsed,
                detectedModels = emptyList(),
                statusMessage = "Local GGUF daemon not detected at $modelsUrl (${e.localizedMessage ?: "offline"})"
            )
        }
    }

    fun streamChatCompletion(
        endpointUrl: String,
        modelId: String,
        modelConfig: LocalModelConfig?,
        localFilePath: String?,
        systemPrompt: String,
        historyPairs: List<Pair<String, String>>,
        userMessage: String
    ): Flow<StreamChunk> = flow {
        val startMs = System.currentTimeMillis()
        val messagesArray = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            historyPairs.takeLast(12).forEach { (role, content) ->
                put(JSONObject().apply {
                    put("role", role)
                    put("content", content)
                })
            }
            put(JSONObject().apply {
                put("role", "user")
                put("content", userMessage)
            })
        }

        val payload = JSONObject().apply {
            put("model", modelId)
            if (!localFilePath.isNullOrBlank()) {
                put("model_path", localFilePath)
            }
            put("messages", messagesArray)
            put("stream", true)
            put("temperature", 0.78)
            put("max_tokens", 512)
            if (modelConfig != null) {
                put("n_gpu_layers", modelConfig.gpuLayers)
                put("n_threads", modelConfig.threads)
                put("n_ctx", modelConfig.contextLength)
                put("hw_accelerator", modelConfig.accelerator)
            }
        }

        val request = Request.Builder()
            .url(endpointUrl)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .header("Accept", "text/event-stream")
            .build()

        var approxTokenCount = 0
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Local GGUF API returned HTTP ${response.code}: ${response.message}")
            }
            val body = response.body ?: throw IllegalStateException("Empty response stream from GGUF server")
            val reader = BufferedReader(InputStreamReader(body.byteStream()))
            var line: String?
            while (currentCoroutineContext().isActive) {
                line = reader.readLine() ?: break
                val trimmed = line.trim()
                if (trimmed.isEmpty() || !trimmed.startsWith("data:")) continue
                val data = trimmed.removePrefix("data:").trim()
                if (data == "[DONE]") {
                    val elapsed = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
                    val tps = (approxTokenCount * 1000.0 / elapsed).coerceAtLeast(0.1)
                    emit(StreamChunk(deltaText = "", finished = true, totalLatencyMs = elapsed, tokensPerSec = tps))
                    return@flow
                }
                val json = JSONObject(data)
                val choices = json.optJSONArray("choices") ?: continue
                if (choices.length() == 0) continue
                val delta = choices.getJSONObject(0).optJSONObject("delta")
                val tokenText = delta?.optString("content", "") ?: ""
                if (tokenText.isNotEmpty()) {
                    approxTokenCount++
                    val elapsed = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
                    val tps = approxTokenCount * 1000.0 / elapsed
                    emit(StreamChunk(deltaText = tokenText, finished = false, totalLatencyMs = elapsed, tokensPerSec = tps))
                }
            }
        }
        val totalElapsed = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
        val finalTps = if (approxTokenCount > 0) approxTokenCount * 1000.0 / totalElapsed else 0.0
        emit(StreamChunk(deltaText = "", finished = true, totalLatencyMs = totalElapsed, tokensPerSec = finalTps))
    }.flowOn(Dispatchers.IO)

    private fun deriveModelsUrl(chatUrl: String): String {
        val normalized = chatUrl.trim().trimEnd('/')
        return when {
            normalized.endsWith("/chat/completions") -> normalized.removeSuffix("/chat/completions") + "/models"
            normalized.endsWith("/v1") -> "$normalized/models"
            else -> "$normalized/v1/models"
        }
    }

    private fun parseModelsList(raw: String): List<String> {
        return try {
            val root = JSONObject(raw)
            val data = root.optJSONArray("data") ?: root.optJSONArray("models") ?: return emptyList()
            (0 until data.length()).mapNotNull { idx ->
                val obj = data.optJSONObject(idx)
                obj?.optString("id")?.takeIf { it.isNotBlank() }
                    ?: obj?.optString("name")?.takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
