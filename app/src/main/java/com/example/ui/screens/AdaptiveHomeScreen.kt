package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ai.NativeModelLoadState
import com.example.data.model.ModelEngineType
import com.example.data.model.Persona
import com.example.ui.auth.signOutUser
import com.example.ui.components.JsonExportDialog
import com.example.ui.components.MoodChip
import com.example.ui.components.PersonaAvatar
import com.example.ui.theme.LocalChatPalette
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.UiState
import kotlinx.coroutines.launch

enum class HomeTab(val label: String, val icon: ImageVector) {
    CHATS("Chats", Icons.AutoMirrored.Filled.Chat),
    MODELS("GGUF Hub", Icons.Default.Memory),
    INSIGHTS("Insights", Icons.Default.Insights),
    SETTINGS("Settings", Icons.Default.Settings)
}

@Composable
fun AdaptiveHomeScreen(
    viewModel: MainViewModel,
    userDisplayName: String,
    userEmail: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val personasState by viewModel.personasState.collectAsStateWithLifecycle()
    val localModelsState by viewModel.localModelsState.collectAsStateWithLifecycle()
    val activeMessagesState by viewModel.activeMessagesState.collectAsStateWithLifecycle()
    val selectedPersonaId by viewModel.selectedPersonaId.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val activeFilter by viewModel.activeFilter.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val localEndpoint by viewModel.localEndpointUrl.collectAsStateWithLifecycle()
    val defaultAccelerator by viewModel.defaultAccelerator.collectAsStateWithLifecycle()
    val e2eePassphrase by viewModel.e2eePassphrase.collectAsStateWithLifecycle()
    val streamingText by viewModel.streamingText.collectAsStateWithLifecycle()
    val streamingTps by viewModel.streamingTps.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val autoCloudFallback by viewModel.autoCloudFallback.collectAsStateWithLifecycle()
    val downloadedFiles by viewModel.downloadedFiles.collectAsStateWithLifecycle()
    val nativeLoadState by viewModel.nativeLoadState.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val repoFileChoices by viewModel.repoFileChoices.collectAsStateWithLifecycle()
    val isResolvingLink by viewModel.isResolvingLink.collectAsStateWithLifecycle()
    val probeResult by viewModel.probeResult.collectAsStateWithLifecycle()
    val deepInsightsState by viewModel.deepInsightsState.collectAsStateWithLifecycle()
    val feedbackSubmitting by viewModel.feedbackSubmitting.collectAsStateWithLifecycle()
    val exportedJsonPreview by viewModel.exportedJsonPreview.collectAsStateWithLifecycle()

    val personas = (personasState as? UiState.Success)?.data.orEmpty()
    val localModels = (localModelsState as? UiState.Success)?.data.orEmpty()
    val downloadedFileNames = remember(downloadedFiles) {
        downloadedFiles.map { it.fileName }.toSet()
    }
    val selectedPersona = remember(personas, selectedPersonaId) {
        personas.firstOrNull { it.id == selectedPersonaId }
    }

    var activeTab by remember { mutableStateOf(HomeTab.CHATS) }
    var showPersonaEditor by remember { mutableStateOf(false) }
    var editingPersona by remember { mutableStateOf<Persona?>(null) }
    var prefillPersonaEngine by remember { mutableStateOf<ModelEngineType?>(null) }
    var prefillPersonaModelId by remember { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val chatPalette = LocalChatPalette.current
    val toggleThemeAction = {
        val next = if (chatPalette.isDark) ThemeMode.LIGHT else ThemeMode.DARK
        viewModel.setThemeMode(next)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedLayout = maxWidth >= 840.dp

        if (isExpandedLayout) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HomeTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    IconButton(onClick = toggleThemeAction) {
                        Icon(
                            imageVector = if (chatPalette.isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = "Toggle Theme"
                        )
                    }
                }

                VerticalDivider(color = chatPalette.hairlineBorder)

                HistorySidebarContent(
                    personas = personas,
                    selectedPersonaId = selectedPersonaId,
                    onSelectPersona = { p ->
                        activeTab = HomeTab.CHATS
                        viewModel.selectPersona(p)
                    },
                    onExportAllJson = { viewModel.prepareJsonExport(null) },
                    modifier = Modifier
                        .width(260.dp)
                        .fillMaxHeight()
                )

                VerticalDivider(color = chatPalette.hairlineBorder)

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { pad ->
                        AnimatedContent(
                            targetState = activeTab,
                            transitionSpec = {
                                fadeIn(tween(180)) togetherWith fadeOut(tween(150))
                            },
                            label = "expanded_tab_transition",
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(pad)
                        ) { tab ->
                            when (tab) {
                                HomeTab.CHATS -> {
                                    Row(modifier = Modifier.fillMaxSize()) {
                                        Box(modifier = Modifier.width(340.dp).fillMaxHeight()) {
                                            ChatsListPane(
                                                personasState = personasState,
                                                selectedPersonaId = selectedPersonaId,
                                                searchQuery = searchQuery,
                                                activeFilter = activeFilter,
                                                isOnline = isOnline,
                                                themeMode = themeMode,
                                                showDrawerButton = false,
                                                onOpenDrawer = {},
                                                onToggleTheme = toggleThemeAction,
                                                onSearchChange = viewModel::updateSearchQuery,
                                                onFilterChange = viewModel::updateFilter,
                                                onSelectPersona = viewModel::selectPersona,
                                                onCreatePersonaClick = {
                                                    editingPersona = null
                                                    showPersonaEditor = true
                                                }
                                            )
                                        }
                                        VerticalDivider(color = chatPalette.hairlineBorder)
                                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                            if (selectedPersona != null) {
                                                ChatDetailScreen(
                                                    persona = selectedPersona,
                                                    messagesState = activeMessagesState,
                                                    localModels = localModels,
                                                    downloadedFileNames = downloadedFileNames,
                                                    streamingText = streamingText,
                                                    streamingTps = streamingTps,
                                                    isGenerating = isGenerating,
                                                    isLoadingNativeModel = nativeLoadState is NativeModelLoadState.Loading,
                                                    chatError = chatError,
                                                    e2eeFingerprint = viewModel.getSafetyFingerprint(),
                                                    showBackButton = false,
                                                    onBack = { viewModel.selectPersona(null) },
                                                    onSendMessage = { txt -> viewModel.sendMessage(selectedPersona, txt) },
                                                    onStopGeneration = viewModel::stopGeneration,
                                                    onRetryLastMessage = { viewModel.retryLastMessage(selectedPersona) },
                                                    onDismissError = viewModel::clearChatError,
                                                    onSwitchModel = { eng, id -> viewModel.switchPersonaModel(selectedPersona.id, eng, id) },
                                                    onOpenGgufHub = { activeTab = HomeTab.MODELS },
                                                    onExportPersonaJson = { viewModel.prepareJsonExport(selectedPersona.id) },
                                                    onEditPersona = {
                                                        editingPersona = selectedPersona
                                                        prefillPersonaEngine = null
                                                        prefillPersonaModelId = null
                                                        showPersonaEditor = true
                                                    },
                                                    onDeletePersona = { viewModel.deletePersona(selectedPersona.id) }
                                                )
                                            } else {
                                                EmptyChatDetailPlaceholder()
                                            }
                                        }
                                    }
                                }
                                HomeTab.MODELS -> ModelHubScreen(
                                    modelsState = localModelsState,
                                    personas = personas,
                                    downloadedFiles = downloadedFiles,
                                    activeDownloads = activeDownloads,
                                    repoFileChoices = repoFileChoices,
                                    isResolvingLink = isResolvingLink,
                                    nativeLoadState = nativeLoadState,
                                    endpointUrl = localEndpoint,
                                    defaultAccelerator = defaultAccelerator,
                                    autoCloudFallback = autoCloudFallback,
                                    probeResult = probeResult,
                                    onUpdateEndpoint = viewModel::updateLocalEndpoint,
                                    onUpdateDefaultAccelerator = viewModel::updateDefaultAccelerator,
                                    onToggleAutoCloudFallback = viewModel::setAutoCloudFallback,
                                    onProbeServer = viewModel::probeLocalServer,
                                    onImportGgufUri = { uri -> viewModel.importGgufFile(context, uri) },
                                    onDownloadGgufFromLink = { url, name -> viewModel.downloadGgufFromLink(url, name) },
                                    onStartDirectDownload = { url, name, file -> viewModel.startDirectGgufDownload(url, name, file) },
                                    onDismissRepoChoices = viewModel::dismissRepoFileChoices,
                                    onCancelDownload = viewModel::cancelGgufDownload,
                                    onLoadLocalModel = { model, path -> viewModel.loadLocalModel(model, path) },
                                    onUnloadLocalModel = viewModel::unloadLocalModel,
                                    onDeleteDownloadedFile = viewModel::deleteDownloadedGgufFile,
                                    onAssignModelToPersona = { persona, model ->
                                        viewModel.assignModelToPersona(persona.id, model, openChat = true)
                                        activeTab = HomeTab.CHATS
                                    },
                                    onCreatePersonaWithModel = { model ->
                                        editingPersona = null
                                        prefillPersonaEngine = ModelEngineType.LOCAL_GGUF
                                        prefillPersonaModelId = model.fileName
                                        showPersonaEditor = true
                                    },
                                    onUpdateModelHardware = viewModel::updateModelHardware,
                                    onDeleteModel = viewModel::deleteLocalModel
                                )
                                HomeTab.INSIGHTS -> InsightsDashboardScreen(
                                    personasState = personasState,
                                    modelsState = localModelsState,
                                    deepInsightsState = deepInsightsState,
                                    onGenerateDeepInsights = viewModel::generateDeepInsights
                                )
                                HomeTab.SETTINGS -> SettingsAndFeedbackScreen(
                                    userDisplayName = userDisplayName,
                                    userEmail = userEmail,
                                    themeMode = themeMode,
                                    e2eeFingerprint = viewModel.getSafetyFingerprint(),
                                    initialPassphrase = e2eePassphrase,
                                    feedbackSubmitting = feedbackSubmitting,
                                    onSetThemeMode = viewModel::setThemeMode,
                                    onUpdatePassphrase = viewModel::updateE2eePassphrase,
                                    onExportAllJson = { viewModel.prepareJsonExport(null) },
                                    onSubmitFeedback = viewModel::submitFeedback,
                                    onSignOut = { signOutUser(credentialManager, scope) }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = selectedPersona == null || activeTab != HomeTab.CHATS,
                drawerContent = {
                    ModalDrawerSheet(modifier = Modifier.width(300.dp)) {
                        HistorySidebarContent(
                            personas = personas,
                            selectedPersonaId = selectedPersonaId,
                            onSelectPersona = { p ->
                                activeTab = HomeTab.CHATS
                                viewModel.selectPersona(p)
                                scope.launch { drawerState.close() }
                            },
                            onExportAllJson = {
                                viewModel.prepareJsonExport(null)
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier.fillMaxHeight()
                        )
                    }
                }
            ) {
                val showChatDetail = activeTab == HomeTab.CHATS && selectedPersona != null
                AnimatedContent(
                    targetState = showChatDetail,
                    transitionSpec = {
                        if (targetState) {
                            (slideInHorizontally(
                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                initialOffsetX = { fullWidth -> fullWidth / 3 }
                            ) + fadeIn(tween(180))) togetherWith
                                (slideOutHorizontally(
                                    animationSpec = tween(200),
                                    targetOffsetX = { fullWidth -> -fullWidth / 5 }
                                ) + fadeOut(tween(150)))
                        } else {
                            (slideInHorizontally(
                                animationSpec = tween(210, easing = FastOutSlowInEasing),
                                initialOffsetX = { fullWidth -> -fullWidth / 4 }
                            ) + fadeIn(tween(180))) togetherWith
                                (slideOutHorizontally(
                                    animationSpec = tween(200),
                                    targetOffsetX = { fullWidth -> fullWidth / 3 }
                                ) + fadeOut(tween(150)))
                        }
                    },
                    label = "compact_chat_transition"
                ) { inChat ->
                    if (inChat && selectedPersona != null) {
                        Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { pad ->
                            Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                                ChatDetailScreen(
                                    persona = selectedPersona,
                                    messagesState = activeMessagesState,
                                    localModels = localModels,
                                    downloadedFileNames = downloadedFileNames,
                                    streamingText = streamingText,
                                    streamingTps = streamingTps,
                                    isGenerating = isGenerating,
                                    isLoadingNativeModel = nativeLoadState is NativeModelLoadState.Loading,
                                    chatError = chatError,
                                    e2eeFingerprint = viewModel.getSafetyFingerprint(),
                                    showBackButton = true,
                                    onBack = { viewModel.selectPersona(null) },
                                    onSendMessage = { txt -> viewModel.sendMessage(selectedPersona, txt) },
                                    onStopGeneration = viewModel::stopGeneration,
                                    onRetryLastMessage = { viewModel.retryLastMessage(selectedPersona) },
                                    onDismissError = viewModel::clearChatError,
                                    onSwitchModel = { eng, id -> viewModel.switchPersonaModel(selectedPersona.id, eng, id) },
                                    onOpenGgufHub = {
                                        viewModel.selectPersona(null)
                                        activeTab = HomeTab.MODELS
                                    },
                                    onExportPersonaJson = { viewModel.prepareJsonExport(selectedPersona.id) },
                                    onEditPersona = {
                                        editingPersona = selectedPersona
                                        prefillPersonaEngine = null
                                        prefillPersonaModelId = null
                                        showPersonaEditor = true
                                    },
                                    onDeletePersona = { viewModel.deletePersona(selectedPersona.id) }
                                )
                            }
                        }
                    } else {
                        Scaffold(
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            bottomBar = {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    tonalElevation = 3.dp,
                                    modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                                ) {
                                    HomeTab.entries.forEach { tab ->
                                        NavigationBarItem(
                                            selected = activeTab == tab,
                                            onClick = { activeTab = tab },
                                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                                            label = { Text(tab.label, maxLines = 1) },
                                            modifier = Modifier.testTag("nav_tab_${tab.name}")
                                        )
                                    }
                                }
                            }
                        ) { innerPadding ->
                            AnimatedContent(
                                targetState = activeTab,
                                transitionSpec = {
                                    fadeIn(tween(170)) togetherWith fadeOut(tween(130))
                                },
                                label = "compact_tab_transition",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) { tab ->
                                when (tab) {
                                    HomeTab.CHATS -> ChatsListPane(
                                        personasState = personasState,
                                        selectedPersonaId = selectedPersonaId,
                                        searchQuery = searchQuery,
                                        activeFilter = activeFilter,
                                        isOnline = isOnline,
                                        themeMode = themeMode,
                                        showDrawerButton = true,
                                        onOpenDrawer = { scope.launch { drawerState.open() } },
                                        onToggleTheme = toggleThemeAction,
                                        onSearchChange = viewModel::updateSearchQuery,
                                        onFilterChange = viewModel::updateFilter,
                                        onSelectPersona = viewModel::selectPersona,
                                        onCreatePersonaClick = {
                                            editingPersona = null
                                            prefillPersonaEngine = null
                                            prefillPersonaModelId = null
                                            showPersonaEditor = true
                                        }
                                    )
                                    HomeTab.MODELS -> ModelHubScreen(
                                        modelsState = localModelsState,
                                        personas = personas,
                                        downloadedFiles = downloadedFiles,
                                        activeDownloads = activeDownloads,
                                        repoFileChoices = repoFileChoices,
                                        isResolvingLink = isResolvingLink,
                                        nativeLoadState = nativeLoadState,
                                        endpointUrl = localEndpoint,
                                        defaultAccelerator = defaultAccelerator,
                                        autoCloudFallback = autoCloudFallback,
                                        probeResult = probeResult,
                                        onUpdateEndpoint = viewModel::updateLocalEndpoint,
                                        onUpdateDefaultAccelerator = viewModel::updateDefaultAccelerator,
                                        onToggleAutoCloudFallback = viewModel::setAutoCloudFallback,
                                        onProbeServer = viewModel::probeLocalServer,
                                        onImportGgufUri = { uri -> viewModel.importGgufFile(context, uri) },
                                        onDownloadGgufFromLink = { url, name -> viewModel.downloadGgufFromLink(url, name) },
                                        onStartDirectDownload = { url, name, file -> viewModel.startDirectGgufDownload(url, name, file) },
                                        onDismissRepoChoices = viewModel::dismissRepoFileChoices,
                                        onCancelDownload = viewModel::cancelGgufDownload,
                                        onLoadLocalModel = { model, path -> viewModel.loadLocalModel(model, path) },
                                        onUnloadLocalModel = viewModel::unloadLocalModel,
                                        onDeleteDownloadedFile = viewModel::deleteDownloadedGgufFile,
                                        onAssignModelToPersona = { persona, model ->
                                            viewModel.assignModelToPersona(persona.id, model, openChat = true)
                                            activeTab = HomeTab.CHATS
                                        },
                                        onCreatePersonaWithModel = { model ->
                                            editingPersona = null
                                            prefillPersonaEngine = ModelEngineType.LOCAL_GGUF
                                            prefillPersonaModelId = model.fileName
                                            showPersonaEditor = true
                                        },
                                        onUpdateModelHardware = viewModel::updateModelHardware,
                                        onDeleteModel = viewModel::deleteLocalModel
                                    )
                                    HomeTab.INSIGHTS -> InsightsDashboardScreen(
                                        personasState = personasState,
                                        modelsState = localModelsState,
                                        deepInsightsState = deepInsightsState,
                                        onGenerateDeepInsights = viewModel::generateDeepInsights
                                    )
                                    HomeTab.SETTINGS -> SettingsAndFeedbackScreen(
                                        userDisplayName = userDisplayName,
                                        userEmail = userEmail,
                                        themeMode = themeMode,
                                        e2eeFingerprint = viewModel.getSafetyFingerprint(),
                                        initialPassphrase = e2eePassphrase,
                                        feedbackSubmitting = feedbackSubmitting,
                                        onSetThemeMode = viewModel::setThemeMode,
                                        onUpdatePassphrase = viewModel::updateE2eePassphrase,
                                        onExportAllJson = { viewModel.prepareJsonExport(null) },
                                        onSubmitFeedback = viewModel::submitFeedback,
                                        onSignOut = { signOutUser(credentialManager, scope) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPersonaEditor) {
        PersonaEditorSheet(
            editingPersona = editingPersona,
            localModels = localModels,
            downloadedFileNames = downloadedFileNames,
            initialEngine = prefillPersonaEngine,
            initialModelId = prefillPersonaModelId,
            onOpenGgufHub = {
                viewModel.selectPersona(null)
                activeTab = HomeTab.MODELS
            },
            onSave = { existingId, name, gender, age, bio, systemTrait, avatarKey, accentHex, modelEngine, modelId, pinned ->
                viewModel.savePersona(
                    existingId = existingId,
                    name = name,
                    gender = gender,
                    age = age,
                    bio = bio,
                    systemTrait = systemTrait,
                    avatarKey = avatarKey,
                    accentHex = accentHex,
                    modelEngine = modelEngine,
                    modelId = modelId,
                    pinned = pinned
                )
                if (prefillPersonaEngine != null) {
                    activeTab = HomeTab.CHATS
                }
            },
            onDismiss = {
                showPersonaEditor = false
                prefillPersonaEngine = null
                prefillPersonaModelId = null
            }
        )
    }

    if (exportedJsonPreview != null) {
        JsonExportDialog(
            jsonContent = exportedJsonPreview.orEmpty(),
            onDismiss = viewModel::clearExportPreview
        )
    }
}

@Composable
private fun HistorySidebarContent(
    personas: List<Persona>,
    selectedPersonaId: String?,
    onSelectPersona: (Persona) -> Unit,
    onExportAllJson: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chatPalette = LocalChatPalette.current
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .padding(14.dp)
    ) {
        Text(
            text = "Conversation History",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "${personas.size} active AI persona threads",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = chatPalette.hairlineBorder)
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                items = personas,
                key = { "sidebar_${it.id}" },
                contentType = { "sidebar_row" }
            ) { p ->
                val isSelected = p.id == selectedPersonaId
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    else chatPalette.elevatedCard,
                    border = BorderStroke(
                        0.75.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                        else chatPalette.hairlineBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectPersona(p) }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PersonaAvatar(persona = p, size = 38.dp, showEngineBadge = true)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = p.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (p.modelEngine == ModelEngineType.LOCAL_GGUF.name) "GGUF • ${p.currentMood}"
                                else "Gemini • ${p.currentMood}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        MoodChip(mood = p.currentMood)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onExportAllJson,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Export All Logs (JSON)")
        }
    }
}

@Composable
private fun EmptyChatDetailPlaceholder() {
    val chatPalette = LocalChatPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = chatPalette.elevatedCard,
            border = BorderStroke(1.dp, chatPalette.hairlineBorder),
            modifier = Modifier.padding(32.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(28.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Select a Persona Thread",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Choose any AI persona from the history sidebar or create a new companion with custom Name, Gender & Age.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
