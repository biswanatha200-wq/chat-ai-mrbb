package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.LocalModelConfig
import com.example.data.model.ModelEngineType
import com.example.data.model.Persona
import com.example.ui.components.parseHexColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonaEditorSheet(
    editingPersona: Persona?,
    localModels: List<LocalModelConfig>,
    downloadedFileNames: Set<String> = emptySet(),
    initialEngine: ModelEngineType? = null,
    initialModelId: String? = null,
    onOpenGgufHub: () -> Unit = {},
    onSave: (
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
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(editingPersona?.name ?: "") }
    var gender by remember { mutableStateOf(editingPersona?.gender ?: "Female") }
    var ageText by remember { mutableStateOf((editingPersona?.age ?: 24).toString()) }
    var bio by remember { mutableStateOf(editingPersona?.bio ?: "") }
    var systemTrait by remember { mutableStateOf(editingPersona?.systemTrait ?: "") }
    var avatarKey by remember { mutableStateOf(editingPersona?.avatarKey ?: "default") }
    var accentHex by remember { mutableStateOf(editingPersona?.accentHex ?: "#008069") }
    var modelEngine by remember {
        mutableStateOf(
            initialEngine ?: ModelEngineType.fromRaw(editingPersona?.modelEngine)
        )
    }
    var modelId by remember {
        mutableStateOf(
            initialModelId ?: editingPersona?.modelId ?: "gemini-3.8-flash"
        )
    }
    var pinned by remember { mutableStateOf(editingPersona?.pinned ?: false) }

    val genderOptions = listOf("Female", "Male", "Non-Binary", "Custom")
    val avatarOptions = listOf("default" to "Monogram", "maya" to "Maya Art", "vikram" to "Vikram Art")
    val accentSwatches = listOf("#008069", "#027EB5", "#7B1FA2", "#D84315", "#2E7D32")

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (editingPersona == null) "Create Dynamic AI Persona" else "Edit ${editingPersona.name}",
                style = MaterialTheme.typography.titleLarge
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Persona Name *") },
                placeholder = { Text("e.g., Aarav, Priya, Nova") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("persona_name_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = ageText,
                    onValueChange = { ageText = it.filter { ch -> ch.isDigit() }.take(3) },
                    label = { Text("Age (13-120)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("persona_age_input")
                )
                OutlinedTextField(
                    value = gender,
                    onValueChange = { gender = it },
                    label = { Text("Gender") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("persona_gender_input")
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                genderOptions.forEach { opt ->
                    FilterChip(
                        selected = gender.equals(opt, ignoreCase = true),
                        onClick = { gender = opt },
                        label = { Text(opt) }
                    )
                }
            }

            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it },
                label = { Text("Role / Life Story") },
                placeholder = { Text("e.g., Late-night indie musician & close confidant") },
                maxLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("persona_bio_input")
            )

            OutlinedTextField(
                value = systemTrait,
                onValueChange = { systemTrait = it },
                label = { Text("Personality & Speaking Style") },
                placeholder = { Text("e.g., Witty, empathetic, mixes Hindi & English naturally") },
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("persona_trait_input")
            )

            Text("Avatar & Accent", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                avatarOptions.forEach { (key, label) ->
                    FilterChip(
                        selected = avatarKey == key,
                        onClick = { avatarKey = key },
                        label = { Text(label) }
                    )
                }
                accentSwatches.forEach { hex ->
                    val swatch = parseHexColor(hex)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .then(
                                if (accentHex == hex) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                else Modifier
                            )
                            .clickable { accentHex = hex }
                    )
                }
            }

            Text("AI Inference Engine", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = modelEngine == ModelEngineType.GEMINI_CLOUD,
                    onClick = {
                        modelEngine = ModelEngineType.GEMINI_CLOUD
                        if (!modelId.startsWith("gemini-")) {
                            modelId = "gemini-3.8-flash"
                        }
                    },
                    label = { Text("Gemini Cloud") }
                )
                FilterChip(
                    selected = modelEngine == ModelEngineType.LOCAL_GGUF,
                    onClick = {
                        modelEngine = ModelEngineType.LOCAL_GGUF
                        if (modelId.startsWith("gemini-")) {
                            modelId = localModels.firstOrNull { m ->
                                downloadedFileNames.any { it.equals(m.fileName, ignoreCase = true) }
                            }?.fileName ?: localModels.firstOrNull()?.fileName ?: "llama-3.2-3b-instruct-q4_k_m.gguf"
                        }
                    },
                    label = { Text("Local GGUF Model") }
                )
            }

            if (modelEngine == ModelEngineType.LOCAL_GGUF) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    localModels.forEach { m ->
                        val isDownloaded = downloadedFileNames.any { it.equals(m.fileName, ignoreCase = true) }
                        FilterChip(
                            selected = modelId.equals(m.fileName, ignoreCase = true) || modelId == m.name,
                            onClick = { modelId = m.fileName },
                            label = {
                                Text(if (isDownloaded) "✓ ${m.name}" else m.name)
                            }
                        )
                    }
                    FilterChip(
                        selected = false,
                        onClick = {
                            onDismiss()
                            onOpenGgufHub()
                        },
                        label = { Text("+ Add GGUF Link") }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Pin conversation to top", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = pinned, onCheckedChange = { pinned = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        val safeAge = (ageText.toIntOrNull() ?: 24).coerceIn(13, 120)
                        onSave(
                            editingPersona?.id,
                            name,
                            gender,
                            safeAge,
                            bio,
                            systemTrait,
                            avatarKey,
                            accentHex,
                            modelEngine,
                            modelId,
                            pinned
                        )
                        onDismiss()
                    },
                    enabled = name.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("save_persona_button")
                ) {
                    Text(if (editingPersona == null) "Create Persona" else "Save Changes")
                }
            }
        }
    }
}
