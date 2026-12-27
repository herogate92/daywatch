package io.daywatch.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.daywatch.app.ui.DaywatchViewModel
import io.daywatch.app.ui.screens.AskScreen
import io.daywatch.app.ui.screens.ConversationDetailScreen
import io.daywatch.app.ui.screens.HomeScreen
import io.daywatch.app.ui.screens.McpConnectScreen
import io.daywatch.app.ui.screens.NotesScreen
import io.daywatch.app.ui.screens.OnboardingScreen
import io.daywatch.app.ui.screens.RecordingsScreen
import io.daywatch.app.ui.screens.SettingsScreen
import io.daywatch.app.ui.theme.DaywatchColors
import io.daywatch.app.ui.theme.DaywatchTheme

private enum class MainTab(val label: String, val icon: ImageVector) {
    HOME("정리", Icons.Rounded.Home),
    RECORDINGS("기록", Icons.Rounded.GraphicEq),
    ASK("질문", Icons.Rounded.AutoAwesome),
    NOTES("노트", Icons.Rounded.Checklist)
}

private sealed interface SubRoute {
    data class ConversationDetail(val id: String) : SubRoute
    data object McpConnect : SubRoute
    data object Settings : SubRoute
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the system icons must stay light in the phone's light theme too
        val darkBars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = darkBars, navigationBarStyle = darkBars)
        setContent {
            DaywatchTheme {
                DaywatchRoot()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaywatchRoot(vm: DaywatchViewModel = viewModel()) {
    val context = LocalContext.current
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val notes by vm.notes.collectAsStateWithLifecycle()
    val dailySummaries by vm.dailySummaries.collectAsStateWithLifecycle()
    val isRefreshingBriefing by vm.isRefreshingBriefing.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val selectedDayKey by vm.selectedDayKey.collectAsStateWithLifecycle()
    val connectedWatch by vm.connectedWatch.collectAsStateWithLifecycle()
    val watchStatus by vm.watchStatus.collectAsStateWithLifecycle()
    val playbackState by vm.playbackState.collectAsStateWithLifecycle()
    val isPhoneRecording by vm.isPhoneRecording.collectAsStateWithLifecycle()
    val phoneRecordingMs by vm.phoneRecordingMs.collectAsStateWithLifecycle()
    val processing by vm.processing.collectAsStateWithLifecycle()
    val askFilter by vm.askFilter.collectAsStateWithLifecycle()
    val askCustomDayKey by vm.askCustomDayKey.collectAsStateWithLifecycle()
    val askPending by vm.askPending.collectAsStateWithLifecycle()
    val askTurns by vm.askTurns.collectAsStateWithLifecycle()
    val mcpState by vm.mcpState.collectAsStateWithLifecycle()
    val banner by vm.statusBanner.collectAsStateWithLifecycle()
    val installedModels by vm.installedModels.collectAsStateWithLifecycle()
    val modelDownloadState by vm.modelDownloadState.collectAsStateWithLifecycle()
    val sttPack by vm.sttPack.collectAsStateWithLifecycle()
    val sttDownloadState by vm.sttDownloadState.collectAsStateWithLifecycle()
    val isTestingLocalAi by vm.localAiTesting.collectAsStateWithLifecycle()
    val localAiTestResult by vm.localAiTestResult.collectAsStateWithLifecycle()
    val onboardingDone by vm.onboardingDone.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(MainTab.HOME) }
    var subRoute by remember { mutableStateOf<SubRoute?>(null) }
    var guideReopened by rememberSaveable { mutableStateOf(false) }

    // Enforce Daywatch's local MCP privacy guarantee: stop server when leaving MCP screen or backgrounding app
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestMcpRunning by rememberUpdatedState(mcpState.isRunning)
    LaunchedEffect(subRoute) {
        if (subRoute != SubRoute.McpConnect && latestMcpRunning) {
            vm.setMcpEnabled(false)
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && latestMcpRunning) {
                vm.setMcpEnabled(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = subRoute != null) {
        subRoute = null
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(banner) {
        val msg = banner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearBanner()
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            vm.phoneRecorder.start()
        }
    }

    if (onboardingDone != true || guideReopened) {
        Scaffold(
            containerColor = DaywatchColors.Bg,
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            // Stay blank for the moment it takes to learn whether this is a first run
            if (onboardingDone != null) {
                OnboardingScreen(
                    isFirstRun = onboardingDone == false,
                    settings = settings,
                    connectedWatch = connectedWatch,
                    installedModels = installedModels,
                    modelDownloadState = modelDownloadState,
                    sttPack = sttPack,
                    sttDownloadState = sttDownloadState,
                    onCheckWatch = vm::checkWatch,
                    onDownloadSttPack = vm::downloadSttPack,
                    onCancelSttDownload = vm::cancelSttDownload,
                    onDownloadPreset = vm::downloadLocalModel,
                    onCancelModelDownload = vm::cancelModelDownload,
                    onSelectInstalledModel = vm::selectInstalledModel,
                    onFinish = {
                        guideReopened = false
                        vm.completeOnboarding()
                    },
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }
        return
    }

    Scaffold(
        containerColor = DaywatchColors.Bg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (subRoute == null) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = DaywatchColors.Bg,
                        titleContentColor = DaywatchColors.Cream
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "하루지기",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 20.sp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Android · Watch",
                                color = DaywatchColors.Peach,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DaywatchColors.Surface)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { subRoute = SubRoute.McpConnect }) {
                            Icon(
                                imageVector = Icons.Rounded.Hub,
                                contentDescription = "MCP 연결",
                                tint = if (mcpState.isRunning) DaywatchColors.Success else DaywatchColors.Sub
                            )
                        }
                        IconButton(onClick = { subRoute = SubRoute.Settings }) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "설정",
                                tint = DaywatchColors.Sub
                            )
                        }
                    }
                )
            }
        },
        bottomBar = {
            Column {
                if (playbackState.activeFilePath != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DaywatchColors.SurfaceElevated)
                            .border(1.dp, DaywatchColors.Border)
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = DaywatchColors.Peach,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "녹음 재생 중 · ${playbackState.positionMs / 1000L}초",
                            color = DaywatchColors.Cream,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.audioPlayer.togglePlayPause() }) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "재생/일시정지",
                                tint = DaywatchColors.Peach
                            )
                        }
                        IconButton(onClick = { vm.audioPlayer.stop() }) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "정지",
                                tint = DaywatchColors.Sub
                            )
                        }
                    }
                }

                if (subRoute == null) {
                    NavigationBar(
                        containerColor = DaywatchColors.Surface,
                        tonalElevation = 0.dp
                    ) {
                        MainTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, fontSize = 11.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = DaywatchColors.Bg,
                                    selectedTextColor = DaywatchColors.Peach,
                                    indicatorColor = DaywatchColors.Peach,
                                    unselectedIconColor = DaywatchColors.Faint,
                                    unselectedTextColor = DaywatchColors.Faint
                                )
                            )
                        }
                    }
                } else {
                    // Sub screens have no tab bar to keep the player above the system buttons
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (playbackState.activeFilePath != null) DaywatchColors.SurfaceElevated else DaywatchColors.Bg
                            )
                            .windowInsetsBottomHeight(WindowInsets.navigationBars)
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (val route = subRoute) {
                is SubRoute.ConversationDetail -> {
                    val item = conversations.firstOrNull { it.conversation.id == route.id }
                    ConversationDetailScreen(
                        item = item,
                        playbackState = playbackState,
                        onBack = { subRoute = null },
                        onPlaySegment = vm::playSegment,
                        onDeleteAudioOnly = vm::deleteConversationAudioOnly,
                        onDeleteConversation = vm::deleteConversation,
                        onReprocess = vm::reprocessConversation
                    )
                }

                SubRoute.McpConnect -> {
                    McpConnectScreen(
                        mcpState = mcpState,
                        passcode = settings.mcpPasscode,
                        onBack = { subRoute = null },
                        onToggleServer = vm::setMcpEnabled,
                        onRotatePasscode = vm::rotateMcpPasscode
                    )
                }

                SubRoute.Settings -> {
                    SettingsScreen(
                        settings = settings,
                        installedModels = installedModels,
                        downloadState = modelDownloadState,
                        sttPack = sttPack,
                        sttDownloadState = sttDownloadState,
                        isTestingLocalAi = isTestingLocalAi,
                        localAiTestResult = localAiTestResult,
                        onBack = { subRoute = null },
                        onSelectMode = vm::setProcessingMode,
                        onDownloadSttPack = vm::downloadSttPack,
                        onCancelSttDownload = vm::cancelSttDownload,
                        onDeleteSttPack = vm::deleteSttPack,
                        onDownloadPreset = vm::downloadLocalModel,
                        onCancelDownload = vm::cancelModelDownload,
                        onImportLocalModel = vm::importLocalModel,
                        onSelectInstalledModel = vm::selectInstalledModel,
                        onDeleteInstalledModel = vm::deleteInstalledModel,
                        onToggleLocalGpu = vm::setLocalModelUseGpu,
                        onToggleLocalAudio = vm::setLocalModelSupportsAudio,
                        onTestLocalAi = vm::testLocalModel,
                        onSaveApiConfig = vm::saveApiConfig,
                        onSelectRetention = vm::setAudioRetentionDays,
                        onToggleHealth = vm::setHealthContextEnabled,
                        onOpenGuide = { guideReopened = true },
                        onLoadSample = vm::loadSampleData,
                        onDeleteAll = vm::deleteAllData
                    )
                }

                null -> {
                    when (currentTab) {
                        MainTab.HOME -> {
                            val recentTopics = remember(conversations) { vm.buildRecentTopics(conversations) }
                            HomeScreen(
                                conversations = conversations,
                                notes = notes,
                                dailySummaries = dailySummaries,
                                recentTopics = recentTopics,
                                isRefreshingBriefing = isRefreshingBriefing,
                                selectedDayKey = selectedDayKey,
                                connectedWatch = connectedWatch,
                                watchStatus = watchStatus,
                                isPhoneRecording = isPhoneRecording,
                                phoneRecordingMs = phoneRecordingMs,
                                processing = processing,
                                onSelectDay = vm::selectDay,
                                onRefreshDailyBriefing = vm::refreshDailyBriefing,
                                onRefreshWatch = vm::refreshWatchConnection,
                                onWatchCommand = vm::sendWatchCommand,
                                onTogglePhoneRecord = {
                                    if (isPhoneRecording) {
                                        vm.phoneRecorder.stop()
                                    } else {
                                        val hasMic = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasMic) {
                                            vm.phoneRecorder.start()
                                        } else {
                                            val perms = buildList {
                                                add(Manifest.permission.RECORD_AUDIO)
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                    add(Manifest.permission.POST_NOTIFICATIONS)
                                                }
                                            }.toTypedArray()
                                            micPermLauncher.launch(perms)
                                        }
                                    }
                                },
                                onOpenConversation = { subRoute = SubRoute.ConversationDetail(it) }
                            )
                        }

                        MainTab.RECORDINGS -> RecordingsScreen(
                            conversations = conversations,
                            onOpenConversation = { subRoute = SubRoute.ConversationDetail(it) }
                        )

                        MainTab.ASK -> AskScreen(
                            selectedFilter = askFilter,
                            customDayKey = askCustomDayKey,
                            pendingQuestion = askPending,
                            turns = askTurns,
                            onSelectFilter = vm::setAskFilter,
                            onSelectCustomDay = vm::setAskCustomDay,
                            onAsk = vm::askQuestion,
                            onStartNew = vm::startNewQuestions,
                            onOpenConversation = { subRoute = SubRoute.ConversationDetail(it) },
                            onPlayCitation = vm::playSegment
                        )

                        MainTab.NOTES -> NotesScreen(
                            notes = notes,
                            onToggleTodo = vm::toggleTodo,
                            onEditNote = vm::editNote,
                            onAddTodo = vm::addTodo,
                            onEditTodo = vm::editTodo,
                            onDeleteTodo = vm::deleteTodo,
                            onSaveOpenTodos = vm::saveOpenTodos,
                            onMessage = vm::showMessage,
                            onOpenConversation = { subRoute = SubRoute.ConversationDetail(it) }
                        )
                    }
                }
            }
        }
    }
}
