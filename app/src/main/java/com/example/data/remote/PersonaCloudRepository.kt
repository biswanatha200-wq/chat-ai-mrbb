package com.example.data.remote

import android.content.Context
import android.os.Build
import com.example.R
import com.example.data.local.AppLocalDatabase
import com.example.data.local.CachedMessageEntity
import com.example.data.local.CachedModelEntity
import com.example.data.local.CachedPersonaEntity
import com.example.data.local.DownloadedGgufEntity
import com.example.data.model.AcceleratorType
import com.example.data.model.DecryptedChatMessage
import com.example.data.model.EncryptedMessage
import com.example.data.model.EngineUsedType
import com.example.data.model.FeedbackCategory
import com.example.data.model.LocalModelConfig
import com.example.data.model.MessageSender
import com.example.data.model.ModelEngineType
import com.example.data.model.Persona
import com.example.data.model.ReadStatus
import com.example.data.model.UserProfile
import com.example.security.E2eeCryptoManager
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class PersonaCloudRepository(
    private val db: FirebaseFirestore,
    private val localDb: AppLocalDatabase,
    private val crypto: E2eeCryptoManager,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        localDb = AppLocalDatabase.getInstance(context.applicationContext),
        crypto = E2eeCryptoManager()
    )

    private val dao = localDb.personaCacheDao()

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing cloud sync.")
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        val docRef = db.collection("users").document(userId)
        emitAll(
            docRef.snapshots()
                .map { snap -> snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    handleListenerError(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    suspend fun ensureUserProfileAndDefaults(
        userId: String,
        displayName: String,
        email: String,
        passphrase: String,
        accelerator: AcceleratorType
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val docRef = db.collection("users").document(uid)
            val snap = docRef.get().await()
            val fingerprint = crypto.computeSafetyFingerprint(uid, passphrase)
            if (!snap.exists()) {
                val safeName = displayName.ifBlank { "Persona User" }.take(80)
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to email.take(120),
                    "onboardingCompleted" to true,
                    "preferredAcceleration" to accelerator.name,
                    "e2eeFingerprint" to fingerprint,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
                seedStarterPersonasAndModels(uid)
            } else {
                docRef.update(
                    mapOf(
                        "onboardingCompleted" to true,
                        "e2eeFingerprint" to fingerprint,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun seedStarterPersonasAndModels(uid: String) {
        val existingPersonas = db.collection("users").document(uid).collection("personas").limit(1).get().await()
        if (existingPersonas.isEmpty) {
            val mayaId = "persona_maya"
            val vikramId = "persona_vikram"
            val starterPersonas = listOf(
                mayaId to mapOf(
                    "userId" to uid,
                    "name" to "Maya Sharma",
                    "gender" to "Female",
                    "age" to 24,
                    "bio" to "Indie product designer & nocturnal coffee conversationalist.",
                    "systemTrait" to "Warm, witty, emotionally perceptive, blends English & Hinglish effortlessly.",
                    "avatarKey" to "maya",
                    "accentHex" to "#008069",
                    "modelEngine" to ModelEngineType.GEMINI_CLOUD.name,
                    "modelId" to "gemini-3.8-flash",
                    "currentMood" to "Warm",
                    "bondScore" to 45,
                    "trustScore" to 52,
                    "energyScore" to 85,
                    "memorySummary" to "Loves expressive design & thoughtful late-night chats.",
                    "lastMessagePreview" to "Hey! Ready when you are.",
                    "unreadCount" to 1,
                    "pinned" to true,
                    "avgLatencyMs" to 310,
                    "messageCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                vikramId to mapOf(
                    "userId" to uid,
                    "name" to "Vikram Rao",
                    "gender" to "Male",
                    "age" to 31,
                    "bio" to "Systems architect obsessed with quantized local LLMs & low-latency kernels.",
                    "systemTrait" to "Calm, sharp, grounded mentor; speaks directly and concisely.",
                    "avatarKey" to "vikram",
                    "accentHex" to "#027EB5",
                    "modelEngine" to ModelEngineType.GEMINI_CLOUD.name,
                    "modelId" to "gemini-3.5-flash-lite",
                    "currentMood" to "Focused",
                    "bondScore" to 38,
                    "trustScore" to 60,
                    "energyScore" to 80,
                    "memorySummary" to "Focuses on Vulkan/NNAPI offload and GGUF tuning.",
                    "lastMessagePreview" to "Vulkan offload profiles are ready.",
                    "unreadCount" to 0,
                    "pinned" to false,
                    "avgLatencyMs" to 240,
                    "messageCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            starterPersonas.forEach { (docId, map) ->
                db.collection("users").document(uid).collection("personas").document(docId).set(map).await()
            }
        }

        val existingModels = db.collection("users").document(uid).collection("models").limit(1).get().await()
        if (existingModels.isEmpty) {
            val starterModels = listOf(
                "gguf_llama32_3b" to mapOf(
                    "userId" to uid,
                    "name" to "Llama 3.2 3B Instruct",
                    "fileName" to "llama-3.2-3b-instruct-q4_k_m.gguf",
                    "architecture" to "llama",
                    "quantization" to "Q4_K_M",
                    "parameterSize" to "3B",
                    "contextLength" to 8192,
                    "fileSizeMb" to 2048,
                    "endpointUrl" to "http://127.0.0.1:8080/v1/chat/completions",
                    "accelerator" to AcceleratorType.VULKAN_GPU.name,
                    "gpuLayers" to 28,
                    "threads" to 6,
                    "active" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                "gguf_gemma_2b" to mapOf(
                    "userId" to uid,
                    "name" to "Gemma 2B Instruct",
                    "fileName" to "gemma-2-2b-it-q5_k_m.gguf",
                    "architecture" to "gemma2",
                    "quantization" to "Q5_K_M",
                    "parameterSize" to "2B",
                    "contextLength" to 8192,
                    "fileSizeMb" to 1760,
                    "endpointUrl" to "http://127.0.0.1:8080/v1/chat/completions",
                    "accelerator" to AcceleratorType.NNAPI_NPU.name,
                    "gpuLayers" to 24,
                    "threads" to 4,
                    "active" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            starterModels.forEach { (docId, map) ->
                db.collection("users").document(uid).collection("models").document(docId).set(map).await()
            }
        }
    }

    fun observePersonas(userId: String): Flow<List<Persona>> = flow {
        val path = "users/$userId/personas"
        emitAll(
            db.collection("users").document(userId).collection("personas")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    val list = snapshot.toObjects(Persona::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    dao.upsertPersonas(list.map { it.toCacheEntity() })
                    list.sortedWith(compareByDescending<Persona> { it.pinned }.thenByDescending { it.updatedAt?.seconds ?: 0L })
                }
                .flowOn(Dispatchers.IO)
                .catch { error ->
                    handleListenerError(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeCachedPersonas(userId: String): Flow<List<Persona>> =
        dao.observePersonas(userId)
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    fun observeMessages(userId: String, personaId: String, passphrase: String): Flow<List<DecryptedChatMessage>> = flow {
        val path = "users/$userId/personas/$personaId/messages"
        emitAll(
            db.collection("users").document(userId)
                .collection("personas").document(personaId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    val encryptedList = snapshot.toObjects(EncryptedMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    dao.upsertMessages(encryptedList.map { it.toCacheEntity(pendingSync = false) })
                    encryptedList.map { msg ->
                        val plain = crypto.decrypt(msg.cipherText, msg.iv, userId, passphrase)
                        DecryptedChatMessage(
                            id = msg.id,
                            personaId = msg.personaId,
                            sender = MessageSender.fromRaw(msg.sender),
                            text = plain,
                            modelUsed = msg.modelUsed,
                            engineUsed = EngineUsedType.fromRaw(msg.engineUsed),
                            latencyMs = msg.latencyMs,
                            tokensPerSec = msg.tokensPerSec,
                            moodTag = msg.moodTag,
                            readStatus = ReadStatus.fromRaw(msg.readStatus),
                            timestampMillis = (msg.createdAt ?: Timestamp.now()).toDate().time
                        )
                    }
                }
                .flowOn(Dispatchers.Default)
                .catch { error ->
                    handleListenerError(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeCachedMessages(userId: String, personaId: String, passphrase: String): Flow<List<DecryptedChatMessage>> =
        dao.observeMessages(userId, personaId).map { entities ->
            entities.map { entity ->
                DecryptedChatMessage(
                    id = entity.id,
                    personaId = entity.personaId,
                    sender = MessageSender.fromRaw(entity.sender),
                    text = crypto.decrypt(entity.cipherText, entity.iv, userId, passphrase),
                    modelUsed = entity.modelUsed,
                    engineUsed = EngineUsedType.fromRaw(entity.engineUsed),
                    latencyMs = entity.latencyMs,
                    tokensPerSec = entity.tokensPerSec,
                    moodTag = entity.moodTag,
                    readStatus = ReadStatus.fromRaw(entity.readStatus),
                    timestampMillis = entity.createdAtMillis,
                    isPendingSync = entity.pendingCloudSync
                )
            }
        }.flowOn(Dispatchers.Default)

    fun observeModels(userId: String): Flow<List<LocalModelConfig>> = flow {
        val path = "users/$userId/models"
        emitAll(
            db.collection("users").document(userId).collection("models")
                .snapshots()
                .map { snapshot ->
                    val models = snapshot.toObjects(LocalModelConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    dao.upsertModels(models.map { it.toCacheEntity() })
                    models.sortedWith(compareByDescending<LocalModelConfig> { it.active }.thenBy { it.name })
                }
                .flowOn(Dispatchers.IO)
                .catch { error ->
                    handleListenerError(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeCachedModels(userId: String): Flow<List<LocalModelConfig>> =
        dao.observeModels(userId)
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    fun observeDownloadedFiles(userId: String): Flow<List<DownloadedGgufEntity>> =
        dao.observeDownloadedFiles(userId)

    suspend fun saveDownloadedFileRecord(record: DownloadedGgufEntity) {
        dao.upsertDownloadedFile(record)
    }

    suspend fun deleteDownloadedFileRecord(modelId: String) {
        dao.deleteDownloadedFileByModelId(modelId)
    }

    suspend fun createOrUpdatePersona(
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
    ): Result<String> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val safeName = name.trim().take(50)
        require(safeName.isNotEmpty()) { "Persona name is required" }
        val safeAge = age.coerceIn(13, 120)
        val docId = existingId?.takeIf { it.isNotBlank() } ?: "p_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val path = "users/$uid/personas/$docId"
        return try {
            val docRef = db.collection("users").document(uid).collection("personas").document(docId)
            if (existingId.isNullOrBlank()) {
                val payload = mapOf(
                    "userId" to uid,
                    "name" to safeName,
                    "gender" to gender.trim().take(30).ifBlank { "Female" },
                    "age" to safeAge,
                    "bio" to bio.trim().take(400),
                    "systemTrait" to systemTrait.trim().take(600),
                    "avatarKey" to avatarKey.take(40).ifBlank { "default" },
                    "accentHex" to accentHex.take(12).ifBlank { "#008069" },
                    "modelEngine" to modelEngine.name,
                    "modelId" to modelId.trim().take(120).ifBlank { "gemini-3.8-flash" },
                    "currentMood" to "Warm",
                    "bondScore" to 30,
                    "trustScore" to 40,
                    "energyScore" to 85,
                    "memorySummary" to "",
                    "lastMessagePreview" to "Tap to start encrypted chat",
                    "unreadCount" to 0,
                    "pinned" to pinned,
                    "avgLatencyMs" to 0,
                    "messageCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "name" to safeName,
                        "gender" to gender.trim().take(30).ifBlank { "Female" },
                        "age" to safeAge,
                        "bio" to bio.trim().take(400),
                        "systemTrait" to systemTrait.trim().take(600),
                        "avatarKey" to avatarKey.take(40).ifBlank { "default" },
                        "accentHex" to accentHex.take(12).ifBlank { "#008069" },
                        "pinned" to pinned,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun switchPersonaModel(
        personaId: String,
        engine: ModelEngineType,
        modelId: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/personas/$personaId"
        val cleanModelId = modelId.trim().take(120)
        return try {
            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                db.collection("users").document(uid)
                    .collection("personas").document(personaId)
                    .update(
                        mapOf(
                            "modelEngine" to engine.name,
                            "modelId" to cleanModelId,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePersona(personaId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/personas/$personaId"
        return try {
            db.collection("users").document(uid)
                .collection("personas").document(personaId)
                .delete().await()
            dao.deletePersona(personaId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun appendEncryptedMessage(
        personaId: String,
        sender: MessageSender,
        plainText: String,
        passphrase: String,
        modelUsed: String,
        engineUsed: EngineUsedType,
        latencyMs: Int,
        tokensPerSec: Double,
        moodTag: String
    ): Result<String> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val msgId = "m_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val encrypted = crypto.encrypt(plainText.take(6_000), uid, passphrase)
        val path = "users/$uid/personas/$personaId/messages/$msgId"

        val cacheEntity = CachedMessageEntity(
            id = msgId,
            userId = uid,
            personaId = personaId,
            sender = sender.name,
            cipherText = encrypted.cipherText,
            iv = encrypted.iv,
            encryptionVersion = encrypted.version,
            modelUsed = modelUsed.take(120),
            engineUsed = engineUsed.name,
            latencyMs = latencyMs.coerceIn(0, 600000),
            tokensPerSec = tokensPerSec.coerceIn(0.0, 2000.0),
            moodTag = moodTag.take(40),
            readStatus = ReadStatus.READ.name,
            createdAtMillis = System.currentTimeMillis(),
            pendingCloudSync = true
        )
        dao.upsertMessage(cacheEntity)

        return try {
            val payload = mapOf(
                "userId" to uid,
                "personaId" to personaId,
                "sender" to sender.name,
                "cipherText" to encrypted.cipherText,
                "iv" to encrypted.iv,
                "encryptionVersion" to encrypted.version,
                "modelUsed" to modelUsed.take(120),
                "engineUsed" to engineUsed.name,
                "latencyMs" to latencyMs.coerceIn(0, 600000),
                "tokensPerSec" to tokensPerSec.coerceIn(0.0, 2000.0),
                "moodTag" to moodTag.take(40),
                "readStatus" to ReadStatus.READ.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            // Do not block AI reply generation indefinitely if offline or Firestore ACK is delayed
            val synced = kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                db.collection("users").document(uid)
                    .collection("personas").document(personaId)
                    .collection("messages").document(msgId)
                    .set(payload).await()
                true
            } ?: false

            if (synced) {
                dao.upsertMessage(cacheEntity.copy(pendingCloudSync = false))
            }
            Result.success(msgId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePersonaAdaptiveState(
        persona: Persona,
        nextMood: String,
        bondDelta: Int,
        trustDelta: Int,
        energyDelta: Int,
        updatedMemory: String,
        lastLatencyMs: Int,
        unreadCount: Int = 0
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/personas/${persona.id}"
        val nextCount = (persona.messageCount + 1).coerceIn(0, 1000000)
        val nextAvgLatency = if (persona.avgLatencyMs <= 0) {
            lastLatencyMs.coerceIn(0, 600000)
        } else {
            ((persona.avgLatencyMs * 3 + lastLatencyMs) / 4).coerceIn(0, 600000)
        }
        val safeMood = nextMood.take(40).ifBlank { "Warm" }
        val nextBond = (persona.bondScore + bondDelta).coerceIn(0, 100)
        val nextTrust = (persona.trustScore + trustDelta).coerceIn(0, 100)
        val nextEnergy = (persona.energyScore + energyDelta).coerceIn(0, 100)
        val safeMemory = updatedMemory.take(1200)
        val preview = "Encrypted • Mood: ${safeMood.take(24)}"

        dao.upsertPersona(
            persona.copy(
                currentMood = safeMood,
                bondScore = nextBond,
                trustScore = nextTrust,
                energyScore = nextEnergy,
                memorySummary = safeMemory,
                lastMessagePreview = preview,
                unreadCount = unreadCount.coerceIn(0, 9999),
                avgLatencyMs = nextAvgLatency,
                messageCount = nextCount
            ).toCacheEntity()
        )

        return try {
            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                db.collection("users").document(uid)
                    .collection("personas").document(persona.id)
                    .update(
                        mapOf(
                            "currentMood" to safeMood,
                            "bondScore" to nextBond,
                            "trustScore" to nextTrust,
                            "energyScore" to nextEnergy,
                            "memorySummary" to safeMemory,
                            "lastMessagePreview" to preview,
                            "unreadCount" to unreadCount.coerceIn(0, 9999),
                            "avgLatencyMs" to nextAvgLatency,
                            "messageCount" to nextCount,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markPersonaRead(persona: Persona): Result<Unit> {
        if (persona.unreadCount == 0) return Result.success(Unit)
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/personas/${persona.id}"
        return try {
            db.collection("users").document(uid)
                .collection("personas").document(persona.id)
                .update(
                    mapOf(
                        "currentMood" to persona.currentMood,
                        "bondScore" to persona.bondScore,
                        "trustScore" to persona.trustScore,
                        "energyScore" to persona.energyScore,
                        "memorySummary" to persona.memorySummary,
                        "lastMessagePreview" to persona.lastMessagePreview,
                        "unreadCount" to 0,
                        "avgLatencyMs" to persona.avgLatencyMs,
                        "messageCount" to persona.messageCount,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveLocalModelConfig(model: LocalModelConfig): Result<String> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val modelId = model.id.takeIf { it.isNotBlank() }
            ?: "gguf_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val path = "users/$uid/models/$modelId"
        val normalized = model.copy(
            id = modelId,
            userId = uid,
            name = model.name.take(80).ifBlank { "Custom GGUF" },
            fileName = model.fileName.take(160).ifBlank { "model.gguf" },
            architecture = model.architecture.take(40).ifBlank { "llama" },
            quantization = model.quantization.take(32).ifBlank { "Q4_K_M" },
            parameterSize = model.parameterSize.take(32).ifBlank { "3B" },
            contextLength = model.contextLength.coerceIn(256, 131072),
            fileSizeMb = model.fileSizeMb.coerceIn(0, 100000),
            endpointUrl = model.endpointUrl.take(300),
            accelerator = AcceleratorType.fromRaw(model.accelerator).name,
            gpuLayers = model.gpuLayers.coerceIn(0, 200),
            threads = model.threads.coerceIn(1, 32)
        )
        dao.upsertModel(normalized.toCacheEntity())
        return try {
            val payload = mapOf(
                "userId" to uid,
                "name" to normalized.name,
                "fileName" to normalized.fileName,
                "architecture" to normalized.architecture,
                "quantization" to normalized.quantization,
                "parameterSize" to normalized.parameterSize,
                "contextLength" to normalized.contextLength,
                "fileSizeMb" to normalized.fileSizeMb,
                "endpointUrl" to normalized.endpointUrl,
                "accelerator" to normalized.accelerator,
                "gpuLayers" to normalized.gpuLayers,
                "threads" to normalized.threads,
                "active" to normalized.active,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                db.collection("users").document(uid)
                    .collection("models").document(modelId)
                    .set(payload).await()
            }
            Result.success(modelId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateLocalModelHardware(
        modelId: String,
        endpointUrl: String,
        accelerator: AcceleratorType,
        gpuLayers: Int,
        threads: Int,
        contextLength: Int,
        active: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/models/$modelId"
        return try {
            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                db.collection("users").document(uid)
                    .collection("models").document(modelId)
                    .update(
                        mapOf(
                            "endpointUrl" to endpointUrl.trim().take(300),
                            "accelerator" to accelerator.name,
                            "gpuLayers" to gpuLayers.coerceIn(0, 200),
                            "threads" to threads.coerceIn(1, 32),
                            "contextLength" to contextLength.coerceIn(256, 131072),
                            "active" to active,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteLocalModel(modelId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/models/$modelId"
        return try {
            dao.deleteModel(modelId)
            dao.deleteDownloadedFileByModelId(modelId)
            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                db.collection("users").document(uid).collection("models").document(modelId).delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun submitFeedback(
        category: FeedbackCategory,
        title: String,
        description: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val safeTitle = title.trim()
        val safeDesc = description.trim()
        if (safeTitle.length < 3 || safeDesc.length < 10) {
            return Result.failure(IllegalArgumentException("Please enter a title (3+ chars) and description (10+ chars)."))
        }
        val fbId = "fb_${System.currentTimeMillis()}"
        val path = "users/$uid/feedback/$fbId"
        return try {
            val payload = mapOf(
                "userId" to uid,
                "category" to category.name,
                "title" to safeTitle.take(100),
                "description" to safeDesc.take(2000),
                "appVersion" to "1.0",
                "deviceInfo" to "${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})".take(120),
                "status" to "SUBMITTED",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(uid).collection("feedback").document(fbId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun flushPendingMessages(userId: String): Int {
        val pending = dao.getPendingSyncMessages(userId)
        var synced = 0
        for (entity in pending) {
            try {
                val payload = mapOf(
                    "userId" to entity.userId,
                    "personaId" to entity.personaId,
                    "sender" to entity.sender,
                    "cipherText" to entity.cipherText,
                    "iv" to entity.iv,
                    "encryptionVersion" to entity.encryptionVersion,
                    "modelUsed" to entity.modelUsed,
                    "engineUsed" to entity.engineUsed,
                    "latencyMs" to entity.latencyMs,
                    "tokensPerSec" to entity.tokensPerSec,
                    "moodTag" to entity.moodTag,
                    "readStatus" to entity.readStatus,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection("users").document(userId)
                    .collection("personas").document(entity.personaId)
                    .collection("messages").document(entity.id)
                    .set(payload).await()
                dao.upsertMessage(entity.copy(pendingCloudSync = false))
                synced++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep queued for next reconnect
            }
        }
        return synced
    }

    suspend fun buildJsonExport(
        userId: String,
        passphrase: String,
        personas: List<Persona>,
        onlyPersonaId: String? = null
    ): String {
        val cachedMessages = dao.getAllMessagesForUser(userId)
        val filteredPersonas = if (onlyPersonaId != null) {
            personas.filter { it.id == onlyPersonaId }
        } else {
            personas
        }

        val root = JSONObject().apply {
            put("app", "PersonaChat")
            put("exportedAtMillis", System.currentTimeMillis())
            put("encryptionStandard", E2eeCryptoManager.ENCRYPTION_VERSION)
            put("e2eeFingerprint", crypto.computeSafetyFingerprint(userId, passphrase))
            put("personaCount", filteredPersonas.size)
        }

        val personasJson = JSONArray()
        for (p in filteredPersonas) {
            val msgArray = JSONArray()
            cachedMessages.filter { it.personaId == p.id }.forEach { m ->
                msgArray.put(JSONObject().apply {
                    put("messageId", m.id)
                    put("sender", m.sender)
                    put("text", crypto.decrypt(m.cipherText, m.iv, userId, passphrase))
                    put("modelUsed", m.modelUsed)
                    put("engineUsed", m.engineUsed)
                    put("latencyMs", m.latencyMs)
                    put("tokensPerSec", m.tokensPerSec)
                    put("moodTag", m.moodTag)
                    put("timestampMillis", m.createdAtMillis)
                })
            }
            personasJson.put(JSONObject().apply {
                put("personaId", p.id)
                put("name", p.name)
                put("gender", p.gender)
                put("age", p.age)
                put("bio", p.bio)
                put("currentMood", p.currentMood)
                put("bondScore", p.bondScore)
                put("trustScore", p.trustScore)
                put("memorySummary", p.memorySummary)
                put("modelEngine", p.modelEngine)
                put("modelId", p.modelId)
                put("messages", msgArray)
            })
        }
        root.put("conversations", personasJson)
        return root.toString(2)
    }

    private fun handleListenerError(
        error: Throwable,
        operationType: OperationType,
        path: String,
        userId: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val ex = firestoreError ?: (error as? Exception)
        if (ex != null && auth.currentUser?.uid == userId) {
            handleFirestoreError(ex, operationType, path)
        }
    }
}

private fun Persona.toCacheEntity() = CachedPersonaEntity(
    id = id,
    userId = userId,
    name = name,
    gender = gender,
    age = age,
    bio = bio,
    systemTrait = systemTrait,
    avatarKey = avatarKey,
    accentHex = accentHex,
    modelEngine = modelEngine,
    modelId = modelId,
    currentMood = currentMood,
    bondScore = bondScore,
    trustScore = trustScore,
    energyScore = energyScore,
    memorySummary = memorySummary,
    lastMessagePreview = lastMessagePreview,
    unreadCount = unreadCount,
    pinned = pinned,
    avgLatencyMs = avgLatencyMs,
    messageCount = messageCount,
    updatedAtMillis = (updatedAt ?: createdAt ?: Timestamp.now()).toDate().time
)

private fun CachedPersonaEntity.toDomain() = Persona(
    id = id,
    userId = userId,
    name = name,
    gender = gender,
    age = age,
    bio = bio,
    systemTrait = systemTrait,
    avatarKey = avatarKey,
    accentHex = accentHex,
    modelEngine = modelEngine,
    modelId = modelId,
    currentMood = currentMood,
    bondScore = bondScore,
    trustScore = trustScore,
    energyScore = energyScore,
    memorySummary = memorySummary,
    lastMessagePreview = lastMessagePreview,
    unreadCount = unreadCount,
    pinned = pinned,
    avgLatencyMs = avgLatencyMs,
    messageCount = messageCount
)

private fun EncryptedMessage.toCacheEntity(pendingSync: Boolean) = CachedMessageEntity(
    id = id,
    userId = userId,
    personaId = personaId,
    sender = sender,
    cipherText = cipherText,
    iv = iv,
    encryptionVersion = encryptionVersion,
    modelUsed = modelUsed,
    engineUsed = engineUsed,
    latencyMs = latencyMs,
    tokensPerSec = tokensPerSec,
    moodTag = moodTag,
    readStatus = readStatus,
    createdAtMillis = (createdAt ?: Timestamp.now()).toDate().time,
    pendingCloudSync = pendingSync
)

private fun LocalModelConfig.toCacheEntity() = CachedModelEntity(
    id = id,
    userId = userId,
    name = name,
    fileName = fileName,
    architecture = architecture,
    quantization = quantization,
    parameterSize = parameterSize,
    contextLength = contextLength,
    fileSizeMb = fileSizeMb,
    endpointUrl = endpointUrl,
    accelerator = accelerator,
    gpuLayers = gpuLayers,
    threads = threads,
    active = active,
    updatedAtMillis = (updatedAt ?: createdAt ?: Timestamp.now()).toDate().time
)

private fun CachedModelEntity.toDomain() = LocalModelConfig(
    id = id,
    userId = userId,
    name = name,
    fileName = fileName,
    architecture = architecture,
    quantization = quantization,
    parameterSize = parameterSize,
    contextLength = contextLength,
    fileSizeMb = fileSizeMb,
    endpointUrl = endpointUrl,
    accelerator = accelerator,
    gpuLayers = gpuLayers,
    threads = threads,
    active = active
)
