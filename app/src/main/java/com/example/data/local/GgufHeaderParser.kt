package com.example.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

data class ParsedGgufMetadata(
    val fileName: String,
    val fileSizeMb: Int,
    val validGgufMagic: Boolean,
    val formatVersion: Int,
    val tensorCount: Long,
    val architecture: String,
    val modelName: String,
    val quantization: String,
    val parameterSize: String,
    val contextLength: Int
)

object GgufHeaderParser {

    private const val GGUF_MAGIC_LE = 0x46554747 // "GGUF" little-endian

    fun parseFromFile(file: java.io.File): ParsedGgufMetadata {
        val fileName = file.name.ifBlank { "local-model.gguf" }
        val fileSizeBytes = file.length()
        return try {
            file.inputStream().use { rawStream ->
                parseFromInputStream(rawStream, fileName, fileSizeBytes)
            }
        } catch (_: Exception) {
            fallbackMetadata(fileName, fileSizeBytes)
        }
    }

    fun parseFromUri(context: Context, uri: Uri): ParsedGgufMetadata {
        val (fileName, fileSizeBytes) = queryDisplayNameAndSize(context, uri)
        context.contentResolver.openInputStream(uri)?.use { rawStream ->
            return parseFromInputStream(rawStream, fileName, fileSizeBytes)
        }
        return fallbackMetadata(fileName, fileSizeBytes)
    }

    private fun parseFromInputStream(
        rawStream: InputStream,
        fileName: String,
        fileSizeBytes: Long
    ): ParsedGgufMetadata {
        val fileSizeMb = ((fileSizeBytes / (1024L * 1024L)).toInt()).coerceAtLeast(1)
        val inferredQuant = inferQuantFromFileName(fileName)
        val inferredParams = inferParamSizeFromFileName(fileName)

        val stream = DataInputStream(BufferedInputStream(rawStream, 64 * 1024))
        var formatVersion = 0
        var tensorCount = 0L
        var validHeader = false
        var arch = inferArchFromName(fileName)
        var name = fileName.substringBeforeLast('.')
        var ctxLen = 8192

        try {
            val magic = readIntLE(stream)
            if (magic != GGUF_MAGIC_LE) {
                return fallbackMetadata(fileName, fileSizeBytes)
            }

            formatVersion = readIntLE(stream)
            if (formatVersion !in 1..10) {
                return fallbackMetadata(fileName, fileSizeBytes)
            }
            tensorCount = if (formatVersion >= 2) readLongLE(stream) else readIntLE(stream).toLong()
            val kvCount = if (formatVersion >= 2) readLongLE(stream) else readIntLE(stream).toLong()
            validHeader = tensorCount >= 0L && kvCount >= 0L

            try {
                val maxKvToScan = kvCount.coerceAtMost(96L).toInt()
                for (i in 0 until maxKvToScan) {
                    val key = readGgufString(stream)
                    val valueType = readIntLE(stream)
                    when (key) {
                        "general.architecture" -> if (valueType == 8) {
                            arch = readGgufString(stream).take(40).ifBlank { arch }
                        } else skipValue(stream, valueType)

                        "general.name" -> if (valueType == 8) {
                            name = readGgufString(stream).take(80).ifBlank { name }
                        } else skipValue(stream, valueType)

                        "$arch.context_length", "llama.context_length", "qwen2.context_length", "gemma2.context_length", "phi3.context_length" -> {
                            val parsed = readIntLike(stream, valueType)
                            if (parsed != null && parsed in 256..131072) {
                                ctxLen = parsed
                            }
                        }

                        else -> skipValue(stream, valueType)
                    }
                }
            } catch (_: Exception) {
                // Header magic/version/tensorCount already validated; keep inferred/partial metadata cleanly
            }

            return ParsedGgufMetadata(
                fileName = fileName,
                fileSizeMb = fileSizeMb,
                validGgufMagic = validHeader,
                formatVersion = formatVersion,
                tensorCount = tensorCount,
                architecture = arch,
                modelName = name,
                quantization = inferredQuant,
                parameterSize = inferredParams,
                contextLength = ctxLen
            )
        } catch (_: EOFException) {
            // Fall back cleanly if file header ends before magic/version
        } catch (_: Exception) {
            // Fall back to filename inference if header is unreadable
        }

        if (validHeader) {
            return ParsedGgufMetadata(
                fileName = fileName,
                fileSizeMb = fileSizeMb,
                validGgufMagic = true,
                formatVersion = formatVersion,
                tensorCount = tensorCount,
                architecture = arch,
                modelName = name,
                quantization = inferredQuant,
                parameterSize = inferredParams,
                contextLength = ctxLen
            )
        }

        return fallbackMetadata(fileName, fileSizeBytes)
    }

    private fun fallbackMetadata(fileName: String, fileSizeBytes: Long): ParsedGgufMetadata {
        val fileSizeMb = ((fileSizeBytes / (1024L * 1024L)).toInt()).coerceAtLeast(1)
        return ParsedGgufMetadata(
            fileName = fileName,
            fileSizeMb = fileSizeMb,
            validGgufMagic = false,
            formatVersion = 0,
            tensorCount = 0L,
            architecture = inferArchFromName(fileName),
            modelName = fileName.substringBeforeLast('.'),
            quantization = inferQuantFromFileName(fileName),
            parameterSize = inferParamSizeFromFileName(fileName),
            contextLength = 8192
        )
    }

    private fun queryDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        var name = "local-model.gguf"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }

    private fun readIntLE(input: InputStream): Int {
        val bytes = ByteArray(4)
        readFully(input, bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun readLongLE(input: InputStream): Long {
        val bytes = ByteArray(8)
        readFully(input, bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).long
    }

    private fun readGgufString(input: InputStream): String {
        val len = readLongLE(input).coerceIn(0L, 4096L).toInt()
        if (len == 0) return ""
        val bytes = ByteArray(len)
        readFully(input, bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun readIntLike(input: InputStream, valueType: Int): Int? {
        return when (valueType) {
            4, 5 -> readIntLE(input) // uint32 / int32
            10, 11 -> readLongLE(input).toInt() // uint64 / int64
            else -> {
                skipValue(input, valueType)
                null
            }
        }
    }

    private fun skipValue(input: InputStream, valueType: Int) {
        when (valueType) {
            0, 1, 7 -> skipBytes(input, 1) // uint8, int8, bool
            2, 3 -> skipBytes(input, 2) // uint16, int16
            4, 5, 6 -> skipBytes(input, 4) // uint32, int32, float32
            8 -> {
                val len = readLongLE(input).coerceAtLeast(0L)
                skipBytes(input, len)
            }
            9 -> {
                val elemType = readIntLE(input)
                val count = readLongLE(input).coerceAtLeast(0L)
                val fixedElemSize = when (elemType) {
                    0, 1, 7 -> 1L
                    2, 3 -> 2L
                    4, 5, 6 -> 4L
                    10, 11, 12 -> 8L
                    else -> -1L
                }
                if (fixedElemSize > 0L) {
                    skipBytes(input, count * fixedElemSize)
                } else {
                    for (j in 0L until count) {
                        skipValue(input, elemType)
                    }
                }
            }
            10, 11, 12 -> skipBytes(input, 8) // uint64, int64, float64
            else -> throw IllegalStateException("Unsupported GGUF value type: $valueType")
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read == -1) throw EOFException("Unexpected EOF while reading GGUF header")
            offset += read
        }
    }

    private fun skipBytes(input: InputStream, count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped <= 0) {
                if (input.read() == -1) throw EOFException("Unexpected EOF skipping GGUF bytes")
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }

    private fun inferQuantFromFileName(name: String): String {
        val upper = name.uppercase()
        val known = listOf("Q4_K_M", "Q4_K_S", "Q5_K_M", "Q6_K", "Q8_0", "IQ4_XS", "Q3_K_M", "FP16")
        return known.firstOrNull { upper.contains(it) } ?: "Q4_K_M"
    }

    private fun inferParamSizeFromFileName(name: String): String {
        val regex = Regex("(\\d+(?:\\.\\d+)?[bBmM])")
        return regex.find(name)?.value?.uppercase() ?: "3B"
    }

    private fun inferArchFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.contains("llama") -> "llama"
            lower.contains("qwen") -> "qwen2"
            lower.contains("gemma") -> "gemma2"
            lower.contains("phi") -> "phi3"
            lower.contains("mistral") -> "mistral"
            else -> "llama"
        }
    }
}
