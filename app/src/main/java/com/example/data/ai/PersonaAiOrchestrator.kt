package com.example.data.ai

import android.util.Log
import com.example.data.model.DecryptedChatMessage
import com.example.data.model.DeepInsightSummary
import com.example.data.model.EngineUsedType
import com.example.data.model.LocalModelConfig
import com.example.data.model.MessageSender
import com.example.data.model.ModelEngineType
import com.example.data.model.Persona
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class AdaptiveNpcUpdate(
    val nextMood: String,
    val bondDelta: Int,
    val trustDelta: Int,
    val energyDelta: Int,
    val updatedMemory: String
)

data class AiReplyResult(
    val fullText: String,
    val engineUsed: EngineUsedType,
    val modelUsed: String,
    val latencyMs: Int,
    val tokensPerSec: Double,
    val npcUpdate: AdaptiveNpcUpdate,
    val usedCloudFallback: Boolean = false
)

sealed interface AiStreamEvent {
    data class Partial(val accumulatedText: String, val tokensPerSec: Double) : AiStreamEvent
    data class Completed(val result: AiReplyResult) : AiStreamEvent
}

class PersonaAiOrchestrator(
    private val localClient: LocalGgufApiClient = LocalGgufApiClient(),
    private val nativeEngine: NativeGgufEngine? = null
) {
    companion object {
        private const val TAG = "PersonaAiOrchestrator"
        private const val INFERENCE_TIMEOUT_MS = 60_000L
        private const val NATIVE_GGUF_TIMEOUT_MS = 120_000L
    }

    private val insightsSchema = Schema.obj(
        properties = mapOf(
            "headline" to Schema.string(description = "One-line personalized insight headline"),
            "emotionalTrend" to Schema.string(description = "Analysis of how NPC bonds and moods evolved"),
            "topPersonaInsight" to Schema.string(description = "Observation on the user's deepest persona connection"),
            "latencyRecommendation" to Schema.string(description = "Actionable tip to optimize local GGUF or cloud latency"),
            "engagementScore" to Schema.integer(description = "Overall engagement score from 1 to 100")
        )
    )

    private val insightsModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = insightsSchema
            }
        )
    }

    private val npcReflectionSchema = Schema.obj(
        properties = mapOf(
            "nextMood" to Schema.string(description = "One word mood such as Warm, Curious, Empathetic, Playful, Focused, Thoughtful"),
            "bondDelta" to Schema.integer(description = "Change in bond score between -3 and +6"),
            "trustDelta" to Schema.integer(description = "Change in trust score between -3 and +5"),
            "energyDelta" to Schema.integer(description = "Change in energy score between -4 and +5"),
            "updatedMemory" to Schema.string(description = "Updated concise memory summary of key facts about the user (under 240 chars)")
        )
    )

    private val npcReflectionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = npcReflectionSchema
            }
        )
    }

    fun buildPersonaSystemPrompt(persona: Persona): String {
        return buildString {
            appendLine("You are ${persona.name}, a real, emotionally intelligent ${persona.age}-year-old ${persona.gender} companion chatting on a personal messaging app.")
            appendLine("Stay strictly in character as ${persona.name} — NEVER refer to yourself as an AI, assistant, or language model unless asked directly about your model setup.")
            if (persona.bio.isNotBlank()) appendLine("Background: ${persona.bio}")
            if (persona.systemTrait.isNotBlank()) appendLine("Personality & speaking style: ${persona.systemTrait}")
            appendLine("Current emotional state: Mood=${persona.currentMood}, Bond=${persona.bondScore}/100, Trust=${persona.trustScore}/100, Energy=${persona.energyScore}/100.")
            if (persona.memorySummary.isNotBlank()) {
                appendLine("Remembered facts about the user: ${persona.memorySummary}")
            }
            appendLine("Respond naturally like a close real person texting on WhatsApp: expressive, emotionally attentive, concise yet warm, matching the user's language (English, Hindi, or Hinglish seamlessly).")
        }
    }

    private fun buildLocalPersonaSystemPrompt(persona: Persona): String {
        return buildString {
            append("You are ${persona.name}, a ${persona.age}-year-old ${persona.gender}.")
            if (persona.bio.isNotBlank()) append(" ${persona.bio.trim()}.")
            if (persona.systemTrait.isNotBlank()) append(" Personality: ${persona.systemTrait.trim()}.")
            append(" Current mood: ${persona.currentMood}.")
            if (persona.memorySummary.isNotBlank()) {
                append(" User notes: ${persona.memorySummary.trim().take(150)}.")
            }
            append(" Reply naturally as ${persona.name} in 1-3 friendly chat sentences matching the user's language (English, Hindi, or Hinglish). Stay in character.")
        }
    }

    fun streamPersonaReply(
        persona: Persona,
        history: List<DecryptedChatMessage>,
        userText: String,
        localModel: LocalModelConfig?,
        localEndpointUrl: String,
        allowCloudFallback: Boolean,
        isOnline: Boolean,
        localGgufFilePath: String? = null
    ): Flow<AiStreamEvent> = flow {
        val engine = ModelEngineType.fromRaw(persona.modelEngine)
        val systemPrompt = buildPersonaSystemPrompt(persona)

        if (engine == ModelEngineType.LOCAL_GGUF) {
            val localSystemPrompt = buildLocalPersonaSystemPrompt(persona)
            val endpoint = localModel?.endpointUrl?.takeIf { it.isNotBlank() } ?: localEndpointUrl
            val targetModelId = localModel?.fileName?.ifBlank { persona.modelId } ?: persona.modelId
            val historyPairs = history.takeLast(8)
                .filter { it.text.isNotBlank() && it.sender != MessageSender.SYSTEM }
                .map { msg ->
                    val role = if (msg.sender == MessageSender.USER) "user" else "assistant"
                    role to msg.text
                }

            var nativeFailure: Exception? = null
            if (!localGgufFilePath.isNullOrBlank() && nativeEngine != null) {
                try {
                    val sb = StringBuilder()
                    var finalLatency = 0
                    var finalTps = 0.0
                    withTimeout(NATIVE_GGUF_TIMEOUT_MS) {
                        nativeEngine.streamChatCompletion(
                            model = localModel,
                            modelIdFallback = targetModelId,
                            filePathOrUri = localGgufFilePath,
                            personaName = persona.name,
                            systemPrompt = localSystemPrompt,
                            historyPairs = historyPairs,
                            userMessage = userText
                        ).collect { chunk ->
                            if (chunk.deltaText.isNotEmpty()) {
                                sb.append(chunk.deltaText)
                                emit(AiStreamEvent.Partial(sb.toString(), chunk.tokensPerSec))
                            }
                            finalLatency = chunk.totalLatencyMs
                            finalTps = chunk.tokensPerSec
                        }
                    }
                    val replyText = sb.toString().trim()
                    if (replyText.isBlank()) {
                        throw IllegalStateException("On-device GGUF model produced an empty response.")
                    }
                    val npcUpdate = computeLightweightNpcAdaptation(persona, userText, replyText)
                    emit(
                        AiStreamEvent.Completed(
                            AiReplyResult(
                                fullText = replyText,
                                engineUsed = EngineUsedType.LOCAL_GGUF,
                                modelUsed = "$targetModelId (on-device)",
                                latencyMs = finalLatency,
                                tokensPerSec = finalTps,
                                npcUpdate = npcUpdate,
                                usedCloudFallback = false
                            )
                        )
                    )
                    return@flow
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "On-device native GGUF failed for $localGgufFilePath: ${e.message}")
                    nativeFailure = e
                }
            }

            var httpFailure: Exception? = null
            try {
                val sb = StringBuilder()
                var finalLatency = 0
                var finalTps = 0.0
                withTimeout(INFERENCE_TIMEOUT_MS) {
                    localClient.streamChatCompletion(
                        endpointUrl = endpoint,
                        modelId = targetModelId,
                        modelConfig = localModel,
                        localFilePath = localGgufFilePath,
                        systemPrompt = systemPrompt,
                        historyPairs = historyPairs,
                        userMessage = userText
                    ).collect { chunk ->
                        if (chunk.deltaText.isNotEmpty()) {
                            sb.append(chunk.deltaText)
                            emit(AiStreamEvent.Partial(sb.toString(), chunk.tokensPerSec))
                        }
                        finalLatency = chunk.totalLatencyMs
                        finalTps = chunk.tokensPerSec
                    }
                }
                val replyText = sb.toString().trim()
                if (replyText.isBlank()) {
                    throw IllegalStateException("Local GGUF server returned an empty response.")
                }
                val npcUpdate = computeLightweightNpcAdaptation(persona, userText, replyText)
                emit(
                    AiStreamEvent.Completed(
                        AiReplyResult(
                            fullText = replyText,
                            engineUsed = EngineUsedType.LOCAL_GGUF,
                            modelUsed = targetModelId,
                            latencyMs = finalLatency,
                            tokensPerSec = finalTps,
                            npcUpdate = npcUpdate,
                            usedCloudFallback = false
                        )
                    )
                )
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Local GGUF HTTP inference failed at $endpoint: ${e.message}")
                httpFailure = e
            }

            if (allowCloudFallback && isOnline) {
                streamGeminiCloud(
                    persona = persona,
                    cloudModelName = "gemini-3.8-flash",
                    systemPrompt = systemPrompt,
                    history = history,
                    userText = userText,
                    usedCloudFallback = true
                )
            } else {
                throw nativeFailure ?: httpFailure ?: IllegalStateException("Local GGUF server unreachable at $endpoint")
            }
        } else {
            val cloudModelName = when {
                persona.modelId.startsWith("gemini-") -> persona.modelId
                else -> "gemini-3.8-flash"
            }
            streamGeminiCloud(
                persona = persona,
                cloudModelName = cloudModelName,
                systemPrompt = systemPrompt,
                history = history,
                userText = userText,
                usedCloudFallback = false
            )
        }
    }

    private suspend fun FlowCollector<AiStreamEvent>.streamGeminiCloud(
        persona: Persona,
        cloudModelName: String,
        systemPrompt: String,
        history: List<DecryptedChatMessage>,
        userText: String,
        usedCloudFallback: Boolean
    ) {
        val generativeModel = Firebase.ai.generativeModel(
            modelName = cloudModelName,
            systemInstruction = content { text(systemPrompt) }
        )
        val sanitizedHistory = sanitizeGeminiHistory(history)
        val startMs = System.currentTimeMillis()
        val accumulated = StringBuilder()

        withTimeout(INFERENCE_TIMEOUT_MS) {
            try {
                val chat = generativeModel.startChat(history = sanitizedHistory)
                chat.sendMessageStream(userText).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                        val elapsed = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
                        val approxTps = (accumulated.length / 4.0) * 1000.0 / elapsed
                        emit(AiStreamEvent.Partial(accumulated.toString(), approxTps))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (chatErr: Exception) {
                // Fallback to stateless unary stream if chat session state rejects history
                if (accumulated.isNotEmpty()) throw chatErr
                Log.w(TAG, "startChat failed (${chatErr.message}); retrying via direct generateContentStream")
                val transcript = buildString {
                    history.takeLast(8).forEach { msg ->
                        val speaker = if (msg.sender == MessageSender.USER) "User" else persona.name
                        appendLine("$speaker: ${msg.text}")
                    }
                    append("User: $userText")
                }
                generativeModel.generateContentStream(transcript).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                        val elapsed = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
                        val approxTps = (accumulated.length / 4.0) * 1000.0 / elapsed
                        emit(AiStreamEvent.Partial(accumulated.toString(), approxTps))
                    }
                }
            }
        }

        val totalLatency = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
        val replyText = accumulated.toString().trim()
        if (replyText.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }
        val approxTps = ((replyText.length / 4.0) * 1000.0 / totalLatency).coerceIn(1.0, 2000.0)
        val npcUpdate = reflectNpcAdaptationCloud(persona, userText, replyText)

        emit(
            AiStreamEvent.Completed(
                AiReplyResult(
                    fullText = replyText,
                    engineUsed = EngineUsedType.GEMINI_CLOUD,
                    modelUsed = if (usedCloudFallback) "$cloudModelName (GGUF fallback)" else cloudModelName,
                    latencyMs = totalLatency,
                    tokensPerSec = approxTps,
                    npcUpdate = npcUpdate,
                    usedCloudFallback = usedCloudFallback
                )
            )
        )
    }

    /**
     * Gemini startChat requires strictly alternating user -> model -> user -> model turns,
     * starting with "user" and ending with "model" before sendMessageStream(userText).
     */
    private fun sanitizeGeminiHistory(history: List<DecryptedChatMessage>): List<Content> {
        val rawTurns = history
            .takeLast(14)
            .filter { it.text.isNotBlank() && it.sender != MessageSender.SYSTEM }
            .map { msg ->
                val role = if (msg.sender == MessageSender.USER) "user" else "model"
                role to msg.text.trim()
            }

        val merged = mutableListOf<Pair<String, String>>()
        for ((role, text) in rawTurns) {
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
        if (merged.isNotEmpty() && merged.last().first == "user") {
            merged.removeAt(merged.lastIndex)
        }
        return merged.map { (role, text) -> content(role) { text(text) } }
    }

    private suspend fun reflectNpcAdaptationCloud(
        persona: Persona,
        userText: String,
        replyText: String
    ): AdaptiveNpcUpdate {
        return try {
            val prompt = """
                Analyze this persona interaction and update the NPC's live emotional state and memory.
                Persona: ${persona.name} (${persona.age}y, ${persona.gender}), current mood=${persona.currentMood}, current memory="${persona.memorySummary}".
                User said: "$userText"
                Persona replied: "$replyText"
            """.trimIndent()
            val response = withTimeout(15_000L) {
                npcReflectionModel.generateContent(prompt)
            }
            val json = JSONObject(response.text ?: throw IllegalStateException("Empty reflection"))
            AdaptiveNpcUpdate(
                nextMood = json.optString("nextMood", persona.currentMood).take(40).ifBlank { "Warm" },
                bondDelta = json.optInt("bondDelta", 2).coerceIn(-3, 6),
                trustDelta = json.optInt("trustDelta", 1).coerceIn(-3, 5),
                energyDelta = json.optInt("energyDelta", 1).coerceIn(-4, 5),
                updatedMemory = json.optString("updatedMemory", persona.memorySummary).take(1100)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cloud NPC reflection fallback used: ${e.message}")
            computeLightweightNpcAdaptation(persona, userText, replyText)
        }
    }

    private fun computeLightweightNpcAdaptation(
        persona: Persona,
        userText: String,
        replyText: String
    ): AdaptiveNpcUpdate {
        val lower = userText.lowercase()
        val nextMood = when {
            listOf("sad", "stress", "tired", "upset", "dukh", "pareshan").any { it in lower } -> "Empathetic"
            listOf("haha", "lol", "funny", "joke", "maza").any { it in lower } -> "Playful"
            listOf("how", "why", "explain", "code", "model", "gguf", "kaise").any { it in lower } -> "Curious"
            listOf("thanks", "love", "awesome", "great", "shukriya", "badiya").any { it in lower } -> "Warm"
            else -> "Focused"
        }
        val snippet = userText.trim().take(90)
        val mergedMemory = if (persona.memorySummary.isBlank()) {
            "Discussed: $snippet"
        } else {
            val existing = persona.memorySummary.take(800)
            "$existing | Recent: $snippet".take(1100)
        }
        return AdaptiveNpcUpdate(
            nextMood = nextMood,
            bondDelta = if (replyText.length > 40) 2 else 1,
            trustDelta = 1,
            energyDelta = 1,
            updatedMemory = mergedMemory
        )
    }

    suspend fun generateDeepInsights(
        personas: List<Persona>,
        localModels: List<LocalModelConfig>
    ): Result<DeepInsightSummary> {
        return try {
            val summaryContext = buildString {
                appendLine("User Personas (${personas.size}):")
                personas.forEach { p ->
                    appendLine("- ${p.name} (${p.age}, ${p.gender}): engine=${p.modelEngine}/${p.modelId}, mood=${p.currentMood}, bond=${p.bondScore}%, trust=${p.trustScore}%, msgs=${p.messageCount}, avgLatency=${p.avgLatencyMs}ms")
                }
                appendLine("Configured Local GGUF Models (${localModels.size}):")
                localModels.forEach { m ->
                    appendLine("- ${m.name} (${m.quantization}, ${m.accelerator}, gpuLayers=${m.gpuLayers}, active=${m.active})")
                }
            }
            val response = withTimeout(45_000L) {
                insightsModel.generateContent(
                    "Generate concise, high-signal analytics insights for this user's PersonaChat workspace:\n$summaryContext"
                )
            }
            val raw = response.text ?: throw IllegalStateException("Model returned empty insights.")
            val json = JSONObject(raw)
            Result.success(
                DeepInsightSummary(
                    headline = json.getString("headline"),
                    emotionalTrend = json.getString("emotionalTrend"),
                    topPersonaInsight = json.getString("topPersonaInsight"),
                    latencyRecommendation = json.getString("latencyRecommendation"),
                    engagementScore = json.optInt("engagementScore", 78).coerceIn(1, 100)
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Deep insights timed out", e)
            Result.failure(IllegalStateException("Insights generation timed out. Please retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Deep insights failed", e)
            Result.failure(e)
        }
    }
}
