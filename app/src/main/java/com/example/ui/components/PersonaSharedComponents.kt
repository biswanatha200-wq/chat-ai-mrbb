package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.LocalModelConfig
import com.example.data.model.ModelEngineType
import com.example.data.model.Persona
import com.example.ui.theme.MoodCurious
import com.example.ui.theme.MoodEmpathetic
import com.example.ui.theme.MoodFocused
import com.example.ui.theme.MoodPlayful
import com.example.ui.theme.MoodWarm
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ChatTimeFormatter {
    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("hh:mm a", Locale.getDefault())
    }

    fun formatTime(millis: Long): String {
        val formatter = timeFormat.get() ?: SimpleDateFormat("hh:mm a", Locale.getDefault())
        return formatter.format(Date(millis))
    }
}

fun parseHexColor(hex: String, fallback: Color = Color(0xFF008069)): Color {
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Exception) {
        fallback
    }
}

fun moodColor(mood: String): Color {
    return when (mood.lowercase()) {
        "warm" -> MoodWarm
        "curious" -> MoodCurious
        "empathetic" -> MoodEmpathetic
        "playful" -> MoodPlayful
        "focused" -> MoodFocused
        else -> Color(0xFF26A69A)
    }
}

@Composable
fun PersonaAvatar(
    persona: Persona,
    size: Dp = 50.dp,
    showMoodRing: Boolean = true,
    showEngineBadge: Boolean = false
) {
    val ringColor = moodColor(persona.currentMood)
    val accentColor = remember(persona.accentHex) { parseHexColor(persona.accentHex) }
    val isLocal = persona.modelEngine == ModelEngineType.LOCAL_GGUF.name

    Box(modifier = Modifier.size(size)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(CircleShape)
                .then(
                    if (showMoodRing) {
                        Modifier
                            .border(2.dp, ringColor.copy(alpha = 0.88f), CircleShape)
                            .padding(3.dp)
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            when (persona.avatarKey) {
                "maya" -> Image(
                    painter = painterResource(id = R.drawable.img_avatar_maya),
                    contentDescription = "${persona.name} avatar",
                    modifier = Modifier
                        .matchParentSize()
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
                "vikram" -> Image(
                    painter = painterResource(id = R.drawable.img_avatar_vikram),
                    contentDescription = "${persona.name} avatar",
                    modifier = Modifier
                        .matchParentSize()
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
                else -> Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = 0.28f),
                                    accentColor.copy(alpha = 0.14f)
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val initials = remember(persona.name) {
                        persona.name
                            .split(" ")
                            .filter { it.isNotBlank() }
                            .take(2)
                            .joinToString("") { it.first().uppercase() }
                            .ifBlank { "AI" }
                    }
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                }
            }
        }

        if (showEngineBadge) {
            Surface(
                shape = CircleShape,
                color = if (isLocal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.background),
                modifier = Modifier
                    .size(16.dp)
                    .align(Alignment.BottomEnd)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isLocal) Icons.Default.Memory else Icons.Default.Cloud,
                        contentDescription = if (isLocal) "Local GGUF" else "Gemini Cloud",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(9.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun MoodChip(mood: String, modifier: Modifier = Modifier) {
    val color = moodColor(mood)
    Surface(
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(0.75.dp, color.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(50),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = mood,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSwitcherSheet(
    persona: Persona,
    localModels: List<LocalModelConfig>,
    downloadedFileNames: Set<String> = emptySet(),
    onSelectModel: (ModelEngineType, String) -> Unit,
    onOpenGgufHub: () -> Unit = {},
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Switch AI Engine for ${persona.name}",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Hot-swap between downloaded/local GGUF models and low-latency Gemini Cloud mid-chat.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LOCAL GGUF MODELS",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenGgufHub()
                    }
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add / Download Link")
                }
            }

            if (localModels.isEmpty()) {
                Text(
                    text = "No GGUF models registered yet. Tap 'Add / Download Link' to download one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                localModels.forEach { model ->
                    val isSelected = persona.modelEngine == ModelEngineType.LOCAL_GGUF.name &&
                        (persona.modelId == model.fileName || persona.modelId == model.name)
                    val isDownloaded = downloadedFileNames.any { it.equals(model.fileName, ignoreCase = true) }
                    val statusTag = if (isDownloaded) "On Device (${model.fileSizeMb} MB)" else "Local API Profile"
                    ModelOptionRow(
                        title = model.name,
                        subtitle = "$statusTag • ${model.architecture} • ${model.quantization} • ${model.accelerator}",
                        selected = isSelected,
                        isLocal = true,
                        onClick = {
                            onSelectModel(ModelEngineType.LOCAL_GGUF, model.fileName)
                            onDismiss()
                        }
                    )
                }
            }

            HorizontalDivider()

            Text(
                text = "CLOUD GEMINI STREAMING",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )

            val cloudPresets = listOf(
                "gemini-3.8-flash" to "Gemini 3.8 Flash • Balanced adaptive persona reasoning",
                "gemini-3.5-flash-lite" to "Gemini 3.5 Flash-Lite • Ultra-low latency fast replies"
            )
            cloudPresets.forEach { (id, desc) ->
                val isSelected = persona.modelEngine == ModelEngineType.GEMINI_CLOUD.name && persona.modelId == id
                ModelOptionRow(
                    title = id,
                    subtitle = desc,
                    selected = isSelected,
                    isLocal = false,
                    onClick = {
                        onSelectModel(ModelEngineType.GEMINI_CLOUD, id)
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun ModelOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    isLocal: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isLocal) Icons.Default.Memory else Icons.Default.Cloud,
                contentDescription = null,
                tint = if (isLocal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Active model",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun JsonExportDialog(
    jsonContent: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val saveDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(jsonContent.toByteArray(Charsets.UTF_8))
                }
            } catch (_: Exception) {
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("JSON Chat Log Export") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Decrypted locally for export. Save directly as a .json file or share.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    Text(
                        text = jsonContent,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    saveDocLauncher.launch("personachat_export_${System.currentTimeMillis()}.json")
                },
                modifier = Modifier.testTag("save_json_file_button")
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Save .json")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("PersonaChat JSON", jsonContent))
                    }
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy JSON", modifier = Modifier.size(16.dp))
                }
                OutlinedButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_TEXT, jsonContent)
                            putExtra(Intent.EXTRA_SUBJECT, "PersonaChat Conversation Export")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Export Chat Logs"))
                    }
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Share JSON", modifier = Modifier.size(16.dp))
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
    )
}
