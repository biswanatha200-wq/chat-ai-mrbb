package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AcceleratorType(val label: String, val badge: String) {
    VULKAN_GPU("Vulkan GPU Offload", "Vulkan GPU"),
    NNAPI_NPU("Android NNAPI NPU", "NNAPI NPU"),
    OPENCL_GPU("OpenCL Adreno/Mali", "OpenCL"),
    CPU_NEON("ARM64 NEON SIMD", "CPU NEON");

    companion object {
        fun fromRaw(raw: String?): AcceleratorType =
            entries.firstOrNull { it.name == raw } ?: VULKAN_GPU
    }
}

enum class ModelEngineType(val label: String) {
    GEMINI_CLOUD("Gemini Cloud"),
    LOCAL_GGUF("Local GGUF");

    companion object {
        fun fromRaw(raw: String?): ModelEngineType =
            entries.firstOrNull { it.name == raw } ?: GEMINI_CLOUD
    }
}

enum class EngineUsedType {
    GEMINI_CLOUD, LOCAL_GGUF, OFFLINE_CACHE;

    companion object {
        fun fromRaw(raw: String?): EngineUsedType =
            entries.firstOrNull { it.name == raw } ?: GEMINI_CLOUD
    }
}

enum class MessageSender {
    USER, PERSONA, SYSTEM;

    companion object {
        fun fromRaw(raw: String?): MessageSender =
            entries.firstOrNull { it.name == raw } ?: USER
    }
}

enum class ReadStatus {
    SENT, DELIVERED, READ;

    companion object {
        fun fromRaw(raw: String?): ReadStatus =
            entries.firstOrNull { it.name == raw } ?: READ
    }
}

enum class FeedbackCategory(val label: String) {
    BUG("Bug Report"),
    SUGGESTION("Feature Suggestion"),
    PERFORMANCE("Latency / GGUF Speed"),
    AI_QUALITY("Persona & AI Quality")
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val onboardingCompleted: Boolean = false,
    val preferredAcceleration: String = AcceleratorType.VULKAN_GPU.name,
    val e2eeFingerprint: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Persona(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val gender: String = "Female",
    val age: Int = 24,
    val bio: String = "",
    val systemTrait: String = "",
    val avatarKey: String = "maya",
    val accentHex: String = "#008069",
    val modelEngine: String = ModelEngineType.GEMINI_CLOUD.name,
    val modelId: String = "gemini-3.8-flash",
    val currentMood: String = "Warm",
    val bondScore: Int = 35,
    val trustScore: Int = 45,
    val energyScore: Int = 82,
    val memorySummary: String = "",
    val lastMessagePreview: String = "",
    val unreadCount: Int = 0,
    val pinned: Boolean = false,
    val avgLatencyMs: Int = 0,
    val messageCount: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class EncryptedMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val personaId: String = "",
    val sender: String = MessageSender.USER.name,
    val cipherText: String = "",
    val iv: String = "",
    val encryptionVersion: String = "AES-256-GCM-v1",
    val modelUsed: String = "gemini-3.8-flash",
    val engineUsed: String = EngineUsedType.GEMINI_CLOUD.name,
    val latencyMs: Int = 0,
    val tokensPerSec: Double = 0.0,
    val moodTag: String = "Warm",
    val readStatus: String = ReadStatus.READ.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DecryptedChatMessage(
    val id: String,
    val personaId: String,
    val sender: MessageSender,
    val text: String,
    val modelUsed: String,
    val engineUsed: EngineUsedType,
    val latencyMs: Int,
    val tokensPerSec: Double,
    val moodTag: String,
    val readStatus: ReadStatus,
    val timestampMillis: Long,
    val isPendingSync: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class LocalModelConfig(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val fileName: String = "",
    val architecture: String = "llama",
    val quantization: String = "Q4_K_M",
    val parameterSize: String = "3B",
    val contextLength: Int = 8192,
    val fileSizeMb: Int = 0,
    val endpointUrl: String = "http://127.0.0.1:8080/v1/chat/completions",
    val accelerator: String = AcceleratorType.VULKAN_GPU.name,
    val gpuLayers: Int = 28,
    val threads: Int = 6,
    val active: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FeedbackReport(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = FeedbackCategory.SUGGESTION.name,
    val title: String = "",
    val description: String = "",
    val appVersion: String = "1.0",
    val deviceInfo: String = "",
    val status: String = "SUBMITTED",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DeepInsightSummary(
    val headline: String,
    val emotionalTrend: String,
    val topPersonaInsight: String,
    val latencyRecommendation: String,
    val engagementScore: Int
)

data class CuratedGgufPreset(
    val id: String,
    val name: String,
    val fileName: String,
    val downloadUrl: String,
    val parameterSize: String,
    val quantization: String,
    val approxSizeMb: Int,
    val description: String
)

data class RepoGgufOption(
    val fileName: String,
    val downloadUrl: String,
    val quantization: String
)

data class ActiveGgufDownload(
    val downloadId: String,
    val displayName: String,
    val fileName: String,
    val sourceUrl: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val phase: String
)

