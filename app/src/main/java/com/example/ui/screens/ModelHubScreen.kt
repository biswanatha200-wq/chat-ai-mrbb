package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ai.LocalEndpointProbeResult
import com.example.data.ai.NativeModelLoadState
import com.example.data.local.DownloadedGgufEntity
import com.example.data.model.AcceleratorType
import com.example.data.model.ActiveGgufDownload
import com.example.data.model.LocalModelConfig
import com.example.data.model.Persona
import com.example.data.model.RepoGgufOption
import com.example.ui.theme.LocalChatPalette
import com.example.ui.viewmodel.UiState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelHubScreen(
    modelsState: UiState<List<LocalModelConfig>>,
    personas: List<Persona>,
    downloadedFiles: List<DownloadedGgufEntity>,
    activeDownloads: Map<String, ActiveGgufDownload>,
    repoFileChoices: Pair<String, List<RepoGgufOption>>?,
    isResolvingLink: Boolean,
    nativeLoadState: NativeModelLoadState,
    endpointUrl: String,
    defaultAccelerator: AcceleratorType,
    autoCloudFallback: Boolean,
    probeResult: LocalEndpointProbeResult?,
    onUpdateEndpoint: (String) -> Unit,
    onUpdateDefaultAccelerator: (AcceleratorType) -> Unit,
    onToggleAutoCloudFallback: (Boolean) -> Unit,
    onProbeServer: (String) -> Unit,
    onImportGgufUri: (android.net.Uri) -> Unit,
    onDownloadGgufFromLink: (url: String, customName: String) -> Unit,
    onStartDirectDownload: (url: String, displayName: String, fileName: String) -> Unit,
    onDismissRepoChoices: () -> Unit,
    onCancelDownload: (String) -> Unit,
    onLoadLocalModel: (LocalModelConfig, String) -> Unit,
    onUnloadLocalModel: () -> Unit,
    onDeleteDownloadedFile: (DownloadedGgufEntity) -> Unit,
    onAssignModelToPersona: (Persona, LocalModelConfig) -> Unit,
    onCreatePersonaWithModel: (LocalModelConfig) -> Unit,
    onUpdateModelHardware: (
        modelId: String,
        endpointUrl: String,
        accelerator: AcceleratorType,
        gpuLayers: Int,
        threads: Int,
        contextLength: Int,
        active: Boolean
    ) -> Unit,
    onDeleteModel: (String) -> Unit
) {
    val context = LocalContext.current
    val chatPalette = LocalChatPalette.current
    var draftEndpoint by remember(endpointUrl) { mutableStateOf(endpointUrl) }
    var modelForPersonaPicker by remember { mutableStateOf<LocalModelConfig?>(null) }
    var serverSectionExpanded by remember { mutableStateOf(false) }

    val ggufPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportGgufUri(uri)
        }
    }

    val downloadedFileNames = remember(downloadedFiles) {
        downloadedFiles.map { it.fileName }.toSet()
    }
    val activeUrls = remember(activeDownloads) {
        activeDownloads.values.map { it.sourceUrl }.toSet()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("GGUF Hub", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = { ggufPicker.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("import_gguf_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import .gguf")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "add_link_card", contentType = "link_card") {
                AddCustomGgufLinkCard(
                    isResolvingLink = isResolvingLink,
                    downloadedFileNames = downloadedFileNames,
                    activeDownloadUrls = activeUrls,
                    onDownloadFromLink = onDownloadGgufFromLink,
                    onDownloadPreset = { preset ->
                        onStartDirectDownload(preset.downloadUrl, preset.name, preset.fileName)
                    }
                )
            }

            if (nativeLoadState !is NativeModelLoadState.Unloaded) {
                item(key = "native_runtime_status", contentType = "runtime_banner") {
                    NativeGgufRuntimeBanner(
                        state = nativeLoadState,
                        onUnload = onUnloadLocalModel
                    )
                }
            }

            items(
                items = activeDownloads.values.toList(),
                key = { it.downloadId },
                contentType = { "active_download" }
            ) { dl ->
                ActiveDownloadCard(
                    download = dl,
                    onCancel = { onCancelDownload(dl.downloadId) }
                )
            }

            item(key = "server_settings_card", contentType = "server_card") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = chatPalette.elevatedCard),
                    border = BorderStroke(1.dp, chatPalette.hairlineBorder),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { serverSectionExpanded = !serverSectionExpanded },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Speed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "Accelerator & Local Server Fallback",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${defaultAccelerator.badge} • Cloud Fallback ${if (autoCloudFallback) "ON" else "OFF"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (serverSectionExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (serverSectionExpanded) "Collapse settings" else "Expand settings"
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Auto-fallback to Gemini Cloud",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Reply via Gemini if local model is not loaded",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoCloudFallback,
                                onCheckedChange = onToggleAutoCloudFallback,
                                modifier = Modifier.testTag("auto_cloud_fallback_switch")
                            )
                        }

                        AnimatedVisibility(visible = serverSectionExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HorizontalDivider(color = chatPalette.hairlineBorder)
                                Text("Hardware Acceleration Backend", style = MaterialTheme.typography.labelMedium)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AcceleratorType.entries.forEach { acc ->
                                        FilterChip(
                                            selected = defaultAccelerator == acc,
                                            onClick = { onUpdateDefaultAccelerator(acc) },
                                            label = { Text(acc.badge) }
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = draftEndpoint,
                                    onValueChange = { draftEndpoint = it },
                                    label = { Text("OpenAI-Compatible Local GGUF Endpoint") },
                                    placeholder = { Text("http://127.0.0.1:8080/v1/chat/completions") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("gguf_endpoint_input")
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            onUpdateEndpoint(draftEndpoint)
                                            onProbeServer(draftEndpoint)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("probe_gguf_button")
                                    ) {
                                        Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Ping Local API")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            draftEndpoint = "http://127.0.0.1:11434/v1/chat/completions"
                                            onUpdateEndpoint(draftEndpoint)
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Ollama :11434")
                                    }
                                }

                                if (probeResult != null) {
                                    Surface(
                                        color = if (probeResult.reachable) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = probeResult.statusMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (probeResult.reachable) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.error,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            when (modelsState) {
                is UiState.Loading -> {
                    item(key = "models_loading") { Text("Loading registered GGUF models…") }
                }
                is UiState.Error -> {
                    item(key = "models_error") { Text(modelsState.message, color = MaterialTheme.colorScheme.error) }
                }
                is UiState.Success -> {
                    items(
                        items = modelsState.data,
                        key = { it.id },
                        contentType = { "gguf_model_card" }
                    ) { model ->
                        val downloadedRecord = downloadedFiles.firstOrNull {
                            it.modelId == model.id || it.fileName.equals(model.fileName, ignoreCase = true)
                        }
                        val isLoadedInRam = nativeLoadState is NativeModelLoadState.Loaded &&
                            (nativeLoadState.modelId == model.id || nativeLoadState.fileName.equals(model.fileName, ignoreCase = true))
                        val isLoadingInRam = nativeLoadState is NativeModelLoadState.Loading &&
                            nativeLoadState.modelId == model.id
                        GgufModelCard(
                            model = model,
                            downloadedRecord = downloadedRecord,
                            isLoadedInRam = isLoadedInRam,
                            isLoadingInRam = isLoadingInRam,
                            onLoadModel = {
                                if (downloadedRecord != null) {
                                    onLoadLocalModel(model, downloadedRecord.localFilePath)
                                }
                            },
                            onUnloadModel = onUnloadLocalModel,
                            onUseModel = { modelForPersonaPicker = model },
                            onDeleteDownloadedFile = {
                                if (downloadedRecord != null) {
                                    onDeleteDownloadedFile(downloadedRecord)
                                }
                            },
                            onCopyServeCmd = {
                                val path = downloadedRecord?.localFilePath ?: model.fileName
                                val cmd = "llama-server -m \"$path\" --port 8080 -ngl ${model.gpuLayers} -t ${model.threads}"
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("llama-server command", cmd))
                            },
                            onSaveHardware = { acc, layers, threads, ctx, active ->
                                onUpdateModelHardware(
                                    model.id,
                                    draftEndpoint,
                                    acc,
                                    layers,
                                    threads,
                                    ctx,
                                    active
                                )
                            },
                            onDelete = { onDeleteModel(model.id) }
                        )
                    }
                }
            }
        }
    }

    if (repoFileChoices != null) {
        RepoGgufPickerSheet(
            repoId = repoFileChoices.first,
            options = repoFileChoices.second,
            onSelectOption = { opt ->
                onStartDirectDownload(
                    opt.downloadUrl,
                    opt.fileName.substringBeforeLast('.'),
                    opt.fileName
                )
            },
            onDismiss = onDismissRepoChoices
        )
    }

    modelForPersonaPicker?.let { pickedModel ->
        UseModelWithPersonaSheet(
            model = pickedModel,
            personas = personas,
            onAssignToPersona = { persona ->
                onAssignModelToPersona(persona, pickedModel)
            },
            onCreatePersonaWithModel = {
                onCreatePersonaWithModel(pickedModel)
            },
            onDismiss = { modelForPersonaPicker = null }
        )
    }
}

@Composable
private fun NativeGgufRuntimeBanner(
    state: NativeModelLoadState,
    onUnload: () -> Unit
) {
    val bgColor = when (state) {
        is NativeModelLoadState.Loaded -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        is NativeModelLoadState.Loading -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        is NativeModelLoadState.Error -> MaterialTheme.colorScheme.errorContainer
        NativeModelLoadState.Unloaded -> MaterialTheme.colorScheme.surfaceVariant
    }
    Surface(
        color = bgColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("native_gguf_runtime_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (state) {
                is NativeModelLoadState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Loading ${state.modelName} into RAM…",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Mapping GGUF weights & initializing llama.cpp context",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                is NativeModelLoadState.Loaded -> {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Active in RAM: ${state.modelName}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Offline ready • ctx ${state.contextLength} • ${state.gpuLayers} GPU layers • ${state.threads} threads",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    TextButton(onClick = onUnload) {
                        Text("Unload")
                    }
                }
                is NativeModelLoadState.Error -> {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Failed to load ${state.modelName ?: "GGUF model"}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
                NativeModelLoadState.Unloaded -> Unit
            }
        }
    }
}

@Composable
private fun GgufModelCard(
    model: LocalModelConfig,
    downloadedRecord: DownloadedGgufEntity?,
    isLoadedInRam: Boolean,
    isLoadingInRam: Boolean,
    onLoadModel: () -> Unit,
    onUnloadModel: () -> Unit,
    onUseModel: () -> Unit,
    onDeleteDownloadedFile: () -> Unit,
    onCopyServeCmd: () -> Unit,
    onSaveHardware: (AcceleratorType, Int, Int, Int, Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val chatPalette = LocalChatPalette.current
    var selectedAcc by remember(model.id, model.accelerator) {
        mutableStateOf(AcceleratorType.fromRaw(model.accelerator))
    }
    var gpuLayers by remember(model.id, model.gpuLayers) { mutableIntStateOf(model.gpuLayers) }
    var threads by remember(model.id, model.threads) { mutableIntStateOf(model.threads) }
    var isActive by remember(model.id, model.active) { mutableStateOf(model.active) }
    var tuningExpanded by remember(model.id) { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = chatPalette.elevatedCard),
        border = BorderStroke(
            width = if (isLoadedInRam) 1.5.dp else 1.dp,
            color = if (isLoadedInRam) MaterialTheme.colorScheme.primary else chatPalette.hairlineBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(model.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = "${model.architecture} • ${model.quantization} • ${model.fileSizeMb} MB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = isActive,
                    onCheckedChange = { checked ->
                        isActive = checked
                        onSaveHardware(selectedAcc, gpuLayers, threads, model.contextLength, checked)
                    }
                )
            }

            if (downloadedRecord != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.11f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isLoadedInRam) {
                                    "Loaded in RAM • Ready offline"
                                } else {
                                    "On device • ${(downloadedRecord.fileSizeBytes / (1024L * 1024L)).coerceAtLeast(1)} MB"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (isLoadingInRam) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else if (isLoadedInRam) {
                            TextButton(
                                onClick = onUnloadModel,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Unload", style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            TextButton(
                                onClick = onLoadModel,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("load_gguf_button_${model.id}")
                            ) {
                                Text("Load in RAM", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                        IconButton(onClick = onCopyServeCmd, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy llama-server command",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(onClick = onDeleteDownloadedFile, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete downloaded .gguf file",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = tuningExpanded) {
                HardwareSlidersSection(
                    selectedAcc = selectedAcc,
                    gpuLayers = gpuLayers,
                    threads = threads,
                    contextLength = model.contextLength,
                    onSelectAcc = { selectedAcc = it },
                    onGpuLayersChange = { gpuLayers = it },
                    onThreadsChange = { threads = it },
                    onSave = {
                        onSaveHardware(selectedAcc, gpuLayers, threads, model.contextLength, isActive)
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete model profile", tint = MaterialTheme.colorScheme.error)
                }
                OutlinedButton(
                    onClick = { tuningExpanded = !tuningExpanded },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (tuningExpanded) "Hide Tuning" else "Tune Hardware")
                }
                Button(
                    onClick = onUseModel,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("use_model_button_${model.id}")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Use Model")
                }
            }
        }
    }
}

@Composable
private fun HardwareSlidersSection(
    selectedAcc: AcceleratorType,
    gpuLayers: Int,
    threads: Int,
    contextLength: Int,
    onSelectAcc: (AcceleratorType) -> Unit,
    onGpuLayersChange: (Int) -> Unit,
    onThreadsChange: (Int) -> Unit,
    onSave: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AcceleratorType.entries.forEach { acc ->
                FilterChip(
                    selected = selectedAcc == acc,
                    onClick = { onSelectAcc(acc) },
                    label = { Text(acc.badge) }
                )
            }
        }
        Text(
            text = "GPU Offload Layers: $gpuLayers • Threads: $threads • Context: $contextLength",
            style = MaterialTheme.typography.labelMedium
        )
        Slider(
            value = gpuLayers.toFloat(),
            onValueChange = { onGpuLayersChange(it.roundToInt()) },
            valueRange = 0f..64f
        )
        Slider(
            value = threads.toFloat(),
            onValueChange = { onThreadsChange(it.roundToInt().coerceAtLeast(1)) },
            valueRange = 1f..16f
        )
        OutlinedButton(
            onClick = onSave,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save Hardware Config")
        }
    }
}
