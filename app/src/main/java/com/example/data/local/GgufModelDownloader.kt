package com.example.data.local

import android.content.Context
import android.net.Uri
import com.example.data.model.CuratedGgufPreset
import com.example.data.model.RepoGgufOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed interface LinkResolutionResult {
    data class DirectDownload(
        val directUrl: String,
        val suggestedFileName: String
    ) : LinkResolutionResult

    data class HuggingFaceRepoFiles(
        val repoId: String,
        val options: List<RepoGgufOption>
    ) : LinkResolutionResult
}

data class DownloadedGgufFileResult(
    val file: File,
    val parsed: ParsedGgufMetadata,
    val sourceUrl: String,
    val fileSizeBytes: Long
)

class GgufModelDownloader(
    private val context: Context
) {
    companion object {
        val CURATED_PRESETS = listOf(
            CuratedGgufPreset(
                id = "preset_smollm2_360m",
                name = "SmolLM2 360M Instruct",
                fileName = "SmolLM2-360M-Instruct-Q4_K_M.gguf",
                downloadUrl = "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q4_K_M.gguf",
                parameterSize = "360M",
                quantization = "Q4_K_M",
                approxSizeMb = 271,
                description = "Ultra-fast compact GGUF ideal for quick mobile downloads"
            ),
            CuratedGgufPreset(
                id = "preset_qwen25_05b",
                name = "Qwen 2.5 0.5B Instruct",
                fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
                downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
                parameterSize = "0.5B",
                quantization = "Q4_K_M",
                approxSizeMb = 491,
                description = "Strong multilingual & Hinglish persona chat support"
            ),
            CuratedGgufPreset(
                id = "preset_llama32_1b",
                name = "Llama 3.2 1B Instruct",
                fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
                downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
                parameterSize = "1B",
                quantization = "Q4_K_M",
                approxSizeMb = 808,
                description = "Balanced conversational memory & crisp mobile latency"
            ),
            CuratedGgufPreset(
                id = "preset_gemma2_2b",
                name = "Gemma 2 2B Instruct",
                fileName = "gemma-2-2b-it-Q4_K_M.gguf",
                downloadUrl = "https://huggingface.co/bartowski/gemma-2-2b-it-GGUF/resolve/main/gemma-2-2b-it-Q4_K_M.gguf",
                parameterSize = "2B",
                quantization = "Q4_K_M",
                approxSizeMb = 1710,
                description = "Expressive emotional persona depth & roleplay nuance"
            )
        )
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private fun modelsDirectory(): File {
        return File(context.applicationContext.filesDir, "gguf_models").apply {
            if (!exists()) mkdirs()
        }
    }

    suspend fun resolveUserLink(rawUrl: String): LinkResolutionResult = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotBlank()) { "Please enter a valid GGUF download URL." }

        val normalizedScheme = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> "https://$trimmed"
        }

        val parsedUri = Uri.parse(normalizedScheme)
        val host = parsedUri.host?.lowercase().orEmpty()
        require(host.isNotBlank()) { "Invalid URL host." }

        // If user pasted a HuggingFace /blob/ URL, rewrite to /resolve/ for direct binary download
        if (host.contains("huggingface.co") && normalizedScheme.contains("/blob/")) {
            val direct = normalizedScheme.replaceFirst("/blob/", "/resolve/")
            val fileName = extractFileNameFromUrl(direct)
            return@withContext LinkResolutionResult.DirectDownload(direct, fileName)
        }

        val pathSegments = parsedUri.pathSegments.orEmpty()
        val isDirectGguf = normalizedScheme.substringBefore('?').endsWith(".gguf", ignoreCase = true) ||
            normalizedScheme.contains("/resolve/", ignoreCase = true)

        // If user pasted a HuggingFace model repo page (e.g. https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF)
        if (host.contains("huggingface.co") && !isDirectGguf && pathSegments.size >= 2 &&
            pathSegments[0] !in listOf("spaces", "datasets", "docs", "models", "api")
        ) {
            val repoId = "${pathSegments[0]}/${pathSegments[1]}"
            val options = fetchHuggingFaceRepoGgufFiles(repoId)
            if (options.isNotEmpty()) {
                return@withContext LinkResolutionResult.HuggingFaceRepoFiles(repoId, options)
            }
        }

        val fileName = extractFileNameFromUrl(normalizedScheme)
        LinkResolutionResult.DirectDownload(normalizedScheme, fileName)
    }

    private fun fetchHuggingFaceRepoGgufFiles(repoId: String): List<RepoGgufOption> {
        val apiUrl = "https://huggingface.co/api/models/$repoId"
        val request = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/json")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val bodyStr = response.body?.string().orEmpty()
            val root = JSONObject(bodyStr)
            val siblings = root.optJSONArray("siblings") ?: return emptyList()
            val results = mutableListOf<RepoGgufOption>()
            for (i in 0 until siblings.length()) {
                val item = siblings.optJSONObject(i) ?: continue
                val rfilename = item.optString("rfilename", "")
                if (rfilename.endsWith(".gguf", ignoreCase = true)) {
                    val downloadUrl = "https://huggingface.co/$repoId/resolve/main/$rfilename"
                    results.add(
                        RepoGgufOption(
                            fileName = rfilename.substringAfterLast('/'),
                            downloadUrl = downloadUrl,
                            quantization = inferQuantBadge(rfilename)
                        )
                    )
                }
            }
            return results.sortedBy { it.fileName }
        }
    }

    suspend fun downloadGguf(
        directUrl: String,
        preferredFileName: String? = null,
        onProgress: (bytesDownloaded: Long, totalBytes: Long, speedBytesPerSec: Long, phase: String) -> Unit
    ): DownloadedGgufFileResult = withContext(Dispatchers.IO) {
        val safeUrl = if (directUrl.contains("huggingface.co") && directUrl.contains("/blob/")) {
            directUrl.replaceFirst("/blob/", "/resolve/")
        } else {
            directUrl
        }

        onProgress(0L, -1L, 0L, "Connecting to server…")

        val request = Request.Builder()
            .url(safeUrl)
            .header("User-Agent", "PersonaChat-Android/1.0")
            .get()
            .build()

        val dir = modelsDirectory()
        var tempFile: File? = null

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed with HTTP ${response.code}: ${response.message}")
                }

                val body = response.body ?: throw IllegalStateException("Server returned empty response body.")
                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                if (contentType.contains("text/html")) {
                    throw IllegalStateException("Link returned an HTML web page instead of a binary .gguf file. Paste a direct .gguf /resolve/ URL.")
                }

                val resolvedName = sanitizeFileName(
                    preferredFileName?.takeIf { it.isNotBlank() }
                        ?: parseContentDispositionFileName(response.header("Content-Disposition"))
                        ?: extractFileNameFromUrl(response.request.url.toString())
                )

                val totalBytes = body.contentLength()
                tempFile = File(dir, "$resolvedName.part")
                val finalFile = File(dir, resolvedName)

                if (tempFile!!.exists()) tempFile!!.delete()

                var downloaded = 0L
                val startMs = System.currentTimeMillis()
                var lastNotifyMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile!!).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var firstChunkChecked = false
                        while (currentCoroutineContext().isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            if (!firstChunkChecked && read >= 4) {
                                firstChunkChecked = true
                                val headPreview = String(buffer, 0, read.coerceAtMost(64), Charsets.UTF_8).trimStart()
                                if (headPreview.startsWith("<!DOCTYPE", ignoreCase = true) ||
                                    headPreview.startsWith("<html", ignoreCase = true)
                                ) {
                                    throw IllegalStateException("URL returned HTML instead of a .gguf model file.")
                                }
                            }
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastNotifyMs >= 160L) {
                                lastNotifyMs = now
                                val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                                val speed = (downloaded / elapsedSec).toLong()
                                onProgress(downloaded, totalBytes, speed, "Downloading .gguf…")
                            }
                        }
                    }
                }

                if (!currentCoroutineContext().isActive) {
                    throw CancellationException("Download cancelled by user")
                }

                if (downloaded <= 0L) {
                    throw IllegalStateException("Downloaded file was empty (0 bytes).")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!tempFile!!.renameTo(finalFile)) {
                    tempFile!!.copyTo(finalFile, overwrite = true)
                    tempFile!!.delete()
                }

                onProgress(downloaded, downloaded, 0L, "Verifying GGUF header…")
                val parsed = GgufHeaderParser.parseFromFile(finalFile)
                if (!parsed.validGgufMagic) {
                    finalFile.delete()
                    throw IllegalStateException("Downloaded file does not have a valid GGUF magic header. Ensure the URL points to a binary .gguf file.")
                }

                DownloadedGgufFileResult(
                    file = finalFile,
                    parsed = parsed,
                    sourceUrl = safeUrl,
                    fileSizeBytes = finalFile.length()
                )
            }
        } catch (e: CancellationException) {
            tempFile?.delete()
            throw e
        } catch (e: Exception) {
            tempFile?.delete()
            throw e
        }
    }

    suspend fun persistOrCopyImportedUri(uri: Uri, preferredFileName: String): String = withContext(Dispatchers.IO) {
        val resolver = context.applicationContext.contentResolver
        try {
            resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            resolver.openFileDescriptor(uri, "r")?.use { }
            return@withContext uri.toString()
        } catch (_: Exception) {
            // Fallback: copy to app internal gguf_models folder when provider doesn't support persistable URI grants
        }

        val safeName = sanitizeFileName(preferredFileName.ifBlank { "imported-model.gguf" })
        val targetFile = File(modelsDirectory(), safeName)
        val tempFile = File(modelsDirectory(), "$safeName.part")
        if (tempFile.exists()) tempFile.delete()

        resolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempFile).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (currentCoroutineContext().isActive) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                }
            }
        } ?: throw IllegalStateException("Cannot read selected GGUF file.")

        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
        targetFile.absolutePath
    }

    fun deleteDownloadedFile(localFilePath: String): Boolean {
        if (localFilePath.isBlank()) return false
        if (localFilePath.startsWith("content://", ignoreCase = true)) {
            return try {
                context.applicationContext.contentResolver.releasePersistableUriPermission(
                    Uri.parse(localFilePath),
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                true
            } catch (_: Exception) {
                false
            }
        }
        return try {
            val baseDir = modelsDirectory().canonicalFile
            val target = File(localFilePath).canonicalFile
            if (target.path.startsWith(baseDir.path) && target.exists()) {
                target.delete()
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun extractFileNameFromUrl(url: String): String {
        val clean = url.substringBefore('?').substringBefore('#').trimEnd('/')
        val segment = clean.substringAfterLast('/')
        return if (segment.endsWith(".gguf", ignoreCase = true)) {
            segment
        } else if (segment.isNotBlank()) {
            "$segment.gguf"
        } else {
            "custom-model-${System.currentTimeMillis()}.gguf"
        }
    }

    private fun parseContentDispositionFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
            .find(header)
        return match?.groupValues?.getOrNull(1)?.trim()
    }

    private fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            .take(140)
        return if (base.endsWith(".gguf", ignoreCase = true)) base else "$base.gguf"
    }

    private fun inferQuantBadge(name: String): String {
        val upper = name.uppercase()
        val known = listOf("Q4_K_M", "Q4_K_S", "Q5_K_M", "Q6_K", "Q8_0", "IQ4_XS", "Q3_K_M", "Q2_K", "FP16")
        return known.firstOrNull { upper.contains(it) } ?: "GGUF"
    }
}
