package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.JarvisAiService
import com.example.data.JarvisRepository
import com.example.data.PreferencesRepository
import com.example.firebase.authStateFlow
import com.example.firebase.configureAppCheck
import com.example.firebase.signOutUser
import com.example.system.DeviceActionExecutor
import com.example.system.DeviceDiagnosticsEngine
import com.example.system.VoiceController
import com.example.ui.components.HudGridBackground
import com.example.ui.screens.AuditScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CoreScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.RoutinesScreen
import com.example.ui.screens.SettingsSheet
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanContainer
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.StarkAmber
import com.example.viewmodel.JarvisTab
import com.example.viewmodel.JarvisViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Step 1: Configure App Check with launch intent before rendering UI or creating ViewModels.
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            JarvisTheme {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            JarvisShell(
                currentUserId = user.uid,
                userEmail = user.email
            )
        }
    }
}

private data class NavTabSpec(
    val tab: JarvisTab,
    val labelRes: Int,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector,
    val testTag: String
)

@Composable
fun JarvisShell(
    currentUserId: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: JarvisViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                JarvisViewModel(
                    currentUserId = currentUserId,
                    repository = JarvisRepository(db),
                    preferencesRepository = PreferencesRepository(app),
                    aiService = JarvisAiService(),
                    diagnosticsEngine = DeviceDiagnosticsEngine(app),
                    actionExecutor = DeviceActionExecutor(app)
                )
            }
        }
    )

    val voiceController = remember(context) { VoiceController(context) }
    DisposableEffect(voiceController) {
        onDispose { voiceController.release() }
    }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val tasksState by viewModel.tasksState.collectAsStateWithLifecycle()
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val routinesState by viewModel.routinesState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isThinking by viewModel.isThinking.collectAsStateWithLifecycle()
    val streamingResponse by viewModel.streamingResponse.collectAsStateWithLifecycle()
    val aiError by viewModel.aiError.collectAsStateWithLifecycle()
    val statusEvent by viewModel.statusEvent.collectAsStateWithLifecycle()
    val speakQueue by viewModel.speakQueue.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val networkSweep by viewModel.networkSweep.collectAsStateWithLifecycle()
    val isScanningNetwork by viewModel.isScanningNetwork.collectAsStateWithLifecycle()
    val isGeneratingRoutine by viewModel.isGeneratingRoutine.collectAsStateWithLifecycle()

    val listenState by voiceController.listenState.collectAsStateWithLifecycle()
    val isSpeaking by voiceController.isSpeaking.collectAsStateWithLifecycle()

    var showSettings by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(speakQueue) {
        val item = speakQueue ?: return@LaunchedEffect
        voiceController.speak(item.second, respectAcousticFocusGuard = settings.acousticFocusGuard)
        viewModel.clearSpeakEvent()
    }

    LaunchedEffect(statusEvent) {
        val msg = statusEvent ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissStatusEvent()
    }

    // Back from secondary tabs returns to Core screen
    BackHandler(enabled = selectedTab != JarvisTab.CORE && !showSettings) {
        viewModel.selectTab(JarvisTab.CORE)
    }

    val navTabs = remember {
        listOf(
            NavTabSpec(JarvisTab.CORE, R.string.tab_core, Icons.Filled.Hub, Icons.Outlined.Hub, "nav_core"),
            NavTabSpec(JarvisTab.MEMORY, R.string.tab_memory, Icons.Filled.Memory, Icons.Outlined.Memory, "nav_memory"),
            NavTabSpec(JarvisTab.ROUTINES, R.string.tab_routines, Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_routines"),
            NavTabSpec(JarvisTab.AUDIT, R.string.tab_audit, Icons.Filled.Security, Icons.Outlined.Security, "nav_audit")
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
    ) {
        val useRail = maxWidth >= 600.dp

        HudGridBackground(visible = settings.hudGridVisible)

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail) {
                NavigationRail(
                    containerColor = DeepSlate,
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                ) {
                    Spacer(Modifier.size(12.dp))
                    navTabs.forEach { spec ->
                        val selected = selectedTab == spec.tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { viewModel.selectTab(spec.tab) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) spec.activeIcon else spec.inactiveIcon,
                                    contentDescription = stringResource(spec.labelRes)
                                )
                            },
                            label = { Text(stringResource(spec.labelRes)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = ArcCyan,
                                selectedTextColor = ArcCyan,
                                indicatorColor = ArcCyanContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.testTag(spec.testTag)
                        )
                    }
                }
            }

            Scaffold(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                contentWindowInsets = WindowInsets.navigationBars,
                topBar = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "J.A.R.V.I.S.",
                                style = MaterialTheme.typography.titleLarge,
                                color = ArcCyan
                            )
                            Text(
                                text = "LINKED • ${settings.userCallsign.uppercase()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = StarkAmber
                            )
                        }
                        IconButton(
                            onClick = { showSettings = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = stringResource(R.string.cd_settings),
                                tint = ArcCyan
                            )
                        }
                    }
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = DeepSlate,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            navTabs.forEach { spec ->
                                val selected = selectedTab == spec.tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(spec.tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) spec.activeIcon else spec.inactiveIcon,
                                            contentDescription = stringResource(spec.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(spec.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = ArcCyan,
                                        selectedTextColor = ArcCyan,
                                        indicatorColor = ArcCyanContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(spec.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (selectedTab) {
                        JarvisTab.CORE -> CoreScreen(
                            messagesState = messagesState,
                            isThinking = isThinking,
                            streamingResponse = streamingResponse,
                            aiError = aiError,
                            listenState = listenState,
                            isSpeaking = isSpeaking,
                            callsign = settings.userCallsign,
                            onSendCommand = { prompt, bmp ->
                                viewModel.sendCommand(prompt, bmp)
                            },
                            onStartListening = {
                                voiceController.startListening { transcript ->
                                    viewModel.sendCommand(transcript)
                                }
                            },
                            onStopListening = { voiceController.stopListening() },
                            onStopSpeaking = { voiceController.stopSpeaking() },
                            onDismissError = { viewModel.dismissAiError() },
                            onClearListenError = { voiceController.clearListenError() }
                        )
                        JarvisTab.MEMORY -> MemoryScreen(
                            tasksState = tasksState,
                            memoriesState = memoriesState,
                            onAddTask = viewModel::addTask,
                            onToggleTask = viewModel::toggleTask,
                            onDeleteTask = viewModel::deleteTask,
                            onAddMemory = viewModel::addMemory,
                            onToggleMemoryPin = viewModel::toggleMemoryPin,
                            onDeleteMemory = viewModel::deleteMemory
                        )
                        JarvisTab.ROUTINES -> RoutinesScreen(
                            routinesState = routinesState,
                            isGeneratingRoutine = isGeneratingRoutine,
                            onGenerateRoutine = viewModel::generateRoutineWithAi,
                            onAddRoutine = viewModel::addRoutine,
                            onRunRoutine = viewModel::runRoutine,
                            onDeleteRoutine = viewModel::deleteRoutine
                        )
                        JarvisTab.AUDIT -> AuditScreen(
                            telemetry = telemetry,
                            networkSweep = networkSweep,
                            isScanningNetwork = isScanningNetwork,
                            onRefreshTelemetry = viewModel::refreshTelemetry,
                            onRunSweep = viewModel::runNetworkSweep,
                            onToggleTorch = viewModel::toggleTorch,
                            onAnalyzeAudit = viewModel::analyzeAuditWithJarvis
                        )
                    }
                }
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            userEmail = userEmail,
            settings = settings,
            onDismiss = { showSettings = false },
            onSaveCallsign = viewModel::setUserCallsign,
            onToggleVoiceReply = viewModel::setVoiceReplyEnabled,
            onToggleAcousticGuard = viewModel::setAcousticFocusGuard,
            onToggleHudGrid = viewModel::setHudGridVisible,
            onClearChat = viewModel::clearChatHistory,
            onSignOut = {
                showSettings = false
                voiceController.stopSpeaking()
                voiceController.stopListening()
                signOutUser(credentialManager, scope)
            }
        )
    }
}
