package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.DecryptedChatMessage
import com.example.data.model.EngineUsedType
import com.example.data.model.LocalModelConfig
import com.example.data.model.MessageSender
import com.example.data.model.ModelEngineType
import com.example.data.model.Persona
import com.example.ui.components.ChatTimeFormatter
import com.example.ui.components.ModelSwitcherSheet
import com.example.ui.components.MoodChip
import com.example.ui.components.PersonaAvatar
import com.example.ui.theme.LocalChatPalette
import com.example.ui.viewmodel.UiState
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailScreen(
    persona: Persona,
    messagesState: UiState<List<DecryptedChatMessage>>,
    localModels: List<LocalModelConfig>,
    downloadedFileNames: Set<String> = emptySet(),
    streamingText: String,
    streamingTps: Double,
    isGenerating: Boolean,
    isLoadingNativeModel: Boolean = false,
    chatError: String?,
    e2eeFingerprint: String,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onSendMessage: (String) -> Unit,
    onStopGeneration: () -> Unit = {},
    onRetryLastMessage: () -> Unit,
    onDismissError: () -> Unit,
    onSwitchModel: (ModelEngineType, String) -> Unit,
    onOpenGgufHub: () -> Unit = {},
    onExportPersonaJson: () -> Unit,
    onEditPersona: () -> Unit,
    onDeletePersona: () -> Unit
) {
    if (showBackButton) {
        BackHandler(onBack = onBack)
    }

    val chatPalette = LocalChatPalette.current
    val scope = rememberCoroutineScope()
    var draftText by remember(persona.id) { mutableStateOf("") }
    var showModelSwitcher by remember { mutableStateOf(false) }
    var showPersonaInspector by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val messages = (messagesState as? UiState.Success)?.data.orEmpty()
    val extraItem = if (streamingText.isNotEmpty() || isGenerating) 1 else 0
    val totalListCount = 1 + messages.size + extraItem

    val isNearBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            layoutInfo.totalItemsCount <= 2 || lastVisible >= layoutInfo.totalItemsCount - 3
        }
    }

    LaunchedEffect(persona.id, messages.size, isGenerating) {
        if (messages.isNotEmpty() || isGenerating) {
            val target = (totalListCount - 1).coerceAtLeast(0)
            listState.animateScrollToItem(target)
        }
    }

    LaunchedEffect(streamingText) {
        if (streamingText.isNotEmpty() && isNearBottom) {
            val target = (totalListCount - 1).coerceAtLeast(0)
            listState.scrollToItem(target)
        }
    }

    val isLocalEngine = persona.modelEngine == ModelEngineType.LOCAL_GGUF.name

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("chat_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to chats")
                        }
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clickable { showPersonaInspector = true }
                            .padding(vertical = 4.dp)
                    ) {
                        PersonaAvatar(persona = persona, size = 40.dp, showEngineBadge = true)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = persona.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            AnimatedContent(
                                targetState = Triple(isGenerating, isLoadingNativeModel, streamingTps),
                                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) },
                                label = "chat_status_subtitle"
                            ) { (gen, loadingNative, tps) ->
                                Text(
                                    text = when {
                                        loadingNative -> "loading GGUF into RAM…"
                                        gen && tps > 0.1 -> "typing • ${String.format(Locale.US, "%.1f", tps)} tok/s"
                                        gen -> "thinking…"
                                        else -> "${persona.age}y • ${persona.gender} • ${persona.currentMood}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (gen) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                },
                actions = {
                    Surface(
                        color = if (isLocalEngine) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                        border = BorderStroke(
                            0.75.dp,
                            if (isLocalEngine) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                        ),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { showModelSwitcher = true }
                            .testTag("chat_model_switcher_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isLocalEngine) Icons.Default.Memory else Icons.Default.Cloud,
                                contentDescription = "Switch model",
                                tint = if (isLocalEngine) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isLocalEngine) "GGUF" else "Gemini",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isLocalEngine) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.secondary
                            )
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = null,
                                tint = if (isLocalEngine) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onExportPersonaJson,
                        modifier = Modifier.testTag("chat_export_json_button")
                    ) {
                        Icon(Icons.Default.Code, contentDescription = "Export conversation to JSON")
                    }
                    IconButton(
                        onClick = { showPersonaInspector = true },
                        modifier = Modifier.testTag("chat_persona_info_button")
                    ) {
                        Icon(Icons.Default.Info, contentDescription = "Persona adaptive state & E2EE info")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = chatPalette.hairlineBorder.copy(alpha = 0.6f))
                    if (!chatError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("chat_error_banner")
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = chatError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = onDismissError,
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Dismiss error",
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 2.dp)
                                ) {
                                    TextButton(
                                        onClick = onRetryLastMessage,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("chat_retry_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Retry")
                                    }
                                    if (isLocalEngine) {
                                        TextButton(
                                            onClick = {
                                                onSwitchModel(ModelEngineType.GEMINI_CLOUD, "gemini-3.8-flash")
                                                onDismissError()
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            modifier = Modifier.testTag("chat_switch_gemini_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Cloud,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Use Gemini")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        OutlinedTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            placeholder = { Text("Message ${persona.name} (E2EE)…") },
                            maxLines = 4,
                            shape = RoundedCornerShape(26.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                unfocusedBorderColor = chatPalette.hairlineBorder,
                                focusedBorderColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chat_message_input")
                        )
                        Spacer(modifier = Modifier.width(8.dp))

                        val canSend = draftText.isNotBlank() && !isGenerating
                        val actionBgColor by animateColorAsState(
                            targetValue = when {
                                isGenerating -> MaterialTheme.colorScheme.error
                                canSend -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            animationSpec = tween(160),
                            label = "send_btn_color"
                        )

                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(actionBgColor)
                                .clickable(enabled = isGenerating || canSend) {
                                    if (isGenerating) {
                                        onStopGeneration()
                                    } else {
                                        val out = draftText
                                        draftText = ""
                                        onSendMessage(out)
                                    }
                                }
                                .testTag(if (isGenerating) "stop_generation_button" else "send_message_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isGenerating) Icons.Default.Stop else Icons.AutoMirrored.Filled.Send,
                                contentDescription = if (isGenerating) "Stop generating reply" else "Send encrypted message",
                                tint = when {
                                    isGenerating -> MaterialTheme.colorScheme.onError
                                    canSend -> MaterialTheme.colorScheme.onPrimary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(chatPalette.chatCanvas)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_chat_wallpaper),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (chatPalette.isDark) 0.08f else 0.14f)
            )

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(key = "e2ee_chat_banner", contentType = "banner") {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = chatPalette.e2eeBannerBg,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(0.5.dp, chatPalette.e2eeBannerText.copy(alpha = 0.2f)),
                            modifier = Modifier.widthIn(max = 460.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = chatPalette.e2eeBannerText,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "AES-256-GCM encrypted. ${persona.name} adapts memory & mood in real time.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chatPalette.e2eeBannerText
                                )
                            }
                        }
                    }
                }

                if (messages.isEmpty() && !isGenerating && messagesState is UiState.Success) {
                    item(key = "starter_prompts", contentType = "starter") {
                        StarterPromptsBar(
                            personaName = persona.name,
                            onPickPrompt = onSendMessage
                        )
                    }
                }

                items(
                    items = messages,
                    key = { it.id },
                    contentType = { if (it.sender == MessageSender.USER) "user_msg" else "persona_msg" }
                ) { msg ->
                    WhatsAppMessageBubble(msg = msg)
                }

                if (streamingText.isNotEmpty()) {
                    item(key = "streaming_bubble", contentType = "streaming") {
                        WhatsAppStreamingBubble(
                            text = streamingText,
                            tps = streamingTps,
                            mood = persona.currentMood
                        )
                    }
                } else if (isGenerating) {
                    item(key = "thinking_bubble", contentType = "thinking") {
                        WhatsAppThinkingBubble(
                            personaName = persona.name,
                            isLocalEngine = isLocalEngine,
                            isLoadingNativeModel = isLoadingNativeModel
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = !isNearBottom && messages.size > 4,
                enter = fadeIn(tween(150)) + scaleIn(tween(150)),
                exit = fadeOut(tween(150)) + scaleOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        scope.launch {
                            listState.animateScrollToItem((totalListCount - 1).coerceAtLeast(0))
                        }
                    },
                    containerColor = chatPalette.elevatedCard,
                    contentColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Scroll to latest message"
                    )
                }
            }
        }
    }

    if (showModelSwitcher) {
        ModelSwitcherSheet(
            persona = persona,
            localModels = localModels,
            downloadedFileNames = downloadedFileNames,
            onSelectModel = onSwitchModel,
            onOpenGgufHub = onOpenGgufHub,
            onDismiss = { showModelSwitcher = false }
        )
    }

    if (showPersonaInspector) {
        ModalBottomSheet(onDismissRequest = { showPersonaInspector = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PersonaAvatar(persona = persona, size = 56.dp, showEngineBadge = true)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(persona.name, style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${persona.age} yrs • ${persona.gender} • ${persona.modelId}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    MoodChip(mood = persona.currentMood)
                }

                Text(
                    text = persona.bio.ifBlank { persona.systemTrait },
                    style = MaterialTheme.typography.bodyMedium
                )

                HorizontalDivider()

                Text("REAL-TIME ADAPTIVE NPC STATE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                AdaptiveMeter("Emotional Bond", persona.bondScore)
                AdaptiveMeter("Trust Level", persona.trustScore)
                AdaptiveMeter("Social Energy", persona.energyScore)

                if (persona.memorySummary.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Remembered Context", style = MaterialTheme.typography.labelMedium)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(persona.memorySummary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("E2EE Safety Number", style = MaterialTheme.typography.labelMedium)
                            Text(e2eeFingerprint, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            showPersonaInspector = false
                            onEditPersona()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Edit Persona")
                    }
                    OutlinedButton(
                        onClick = {
                            showPersonaInspector = false
                            onDeletePersona()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete")
                    }
                }
            }
        }
    }
}

@Composable
private fun StarterPromptsBar(
    personaName: String,
    onPickPrompt: (String) -> Unit
) {
    val chatPalette = LocalChatPalette.current
    val suggestions = remember(personaName) {
        listOf(
            "Hey $personaName! Kaise ho?",
            "Tell me something interesting about yourself",
            "Let's brainstorm a cool project together"
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Say hello to start an encrypted conversation",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            suggestions.forEach { prompt ->
                Surface(
                    color = chatPalette.elevatedCard,
                    border = BorderStroke(1.dp, chatPalette.hairlineBorder),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onPickPrompt(prompt) }
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WhatsAppMessageBubble(msg: DecryptedChatMessage) {
    val chatPalette = LocalChatPalette.current
    val isUser = msg.sender == MessageSender.USER
    val timeLabel = remember(msg.timestampMillis) {
        ChatTimeFormatter.formatTime(msg.timestampMillis)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isUser) chatPalette.outgoingBubble else chatPalette.incomingBubble,
            border = if (!isUser) BorderStroke(0.5.dp, chatPalette.hairlineBorder) else null,
            shape = RoundedCornerShape(
                topStart = if (isUser) 18.dp else 4.dp,
                topEnd = if (isUser) 4.dp else 18.dp,
                bottomStart = 18.dp,
                bottomEnd = 18.dp
            ),
            shadowElevation = 1.dp,
            modifier = Modifier.widthIn(max = 324.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (!isUser) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 3.dp)
                    ) {
                        Text(
                            text = if (msg.engineUsed == EngineUsedType.LOCAL_GGUF) "GGUF • ${msg.modelUsed.take(18)}"
                            else msg.modelUsed,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (msg.latencyMs > 0) {
                            Text(
                                text = "${msg.latencyMs}ms • ${String.format(Locale.US, "%.1f", msg.tokensPerSec)} t/s",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Text(
                    text = msg.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isUser) chatPalette.onOutgoingBubble else chatPalette.onIncomingBubble
                )

                Spacer(modifier = Modifier.height(3.dp))

                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (msg.isPendingSync) {
                        Text(
                            text = "Offline queued",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isUser) {
                        Icon(
                            imageVector = Icons.Default.DoneAll,
                            contentDescription = "Read",
                            tint = chatPalette.readReceiptBlue,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WhatsAppStreamingBubble(text: String, tps: Double, mood: String) {
    val chatPalette = LocalChatPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            color = chatPalette.incomingBubble,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
            shadowElevation = 1.dp,
            modifier = Modifier.widthIn(max = 324.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(
                    text = "Streaming • $mood • ${String.format(Locale.US, "%.1f", tps)} tok/s",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = chatPalette.onIncomingBubble
                )
            }
        }
    }
}

@Composable
private fun WhatsAppThinkingBubble(
    personaName: String,
    isLocalEngine: Boolean,
    isLoadingNativeModel: Boolean
) {
    val chatPalette = LocalChatPalette.current
    val infiniteTransition = rememberInfiniteTransition(label = "typing_dots")

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            color = chatPalette.incomingBubble,
            border = BorderStroke(0.5.dp, chatPalette.hairlineBorder),
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
            shadowElevation = 1.dp,
            modifier = Modifier.widthIn(max = 290.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(3) { idx ->
                        val alpha by infiniteTransition.animateFloat(
                            initialValue = 0.3f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(520, delayMillis = idx * 140, easing = LinearEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "dot_$idx"
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .graphicsLayer { this.alpha = alpha }
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                Text(
                    text = when {
                        isLoadingNativeModel -> "Loading GGUF into RAM…"
                        isLocalEngine -> "$personaName is thinking locally…"
                        else -> "$personaName is typing…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = chatPalette.onIncomingBubble
                )
            }
        }
    }
}

@Composable
private fun AdaptiveMeter(label: String, value: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text("$value%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        LinearProgressIndicator(
            progress = { (value / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(50))
        )
    }
}
