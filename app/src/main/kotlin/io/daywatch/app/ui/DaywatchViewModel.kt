package io.daywatch.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.daywatch.app.DaywatchApp
import io.daywatch.app.audio.PhoneQuickRecorder
import io.daywatch.app.data.SampleDataSeeder
import io.daywatch.app.data.db.ConversationWithSegments
import io.daywatch.app.data.db.DailySummaryEntity
import io.daywatch.app.data.db.NoteEntity
import io.daywatch.app.data.db.NoteWithTodos
import io.daywatch.app.data.db.TodoItemEntity
import io.daywatch.app.data.db.SegmentEmbeddingEntity
import io.daywatch.app.data.db.TranscriptSegmentEntity
import io.daywatch.app.data.settings.DaywatchSettings
import io.daywatch.app.data.settings.ProcessingMode
import io.daywatch.app.domain.AskTurn
import io.daywatch.app.domain.IntelligenceEngine
import io.daywatch.app.domain.NoteEdits
import io.daywatch.app.domain.NoteMarkdown
import io.daywatch.app.domain.LocalSemanticIndex
import io.daywatch.app.domain.ProcessRecordingWorker
import io.daywatch.app.domain.ProcessingOverview
import io.daywatch.app.domain.RecentTopicsBriefing
import io.daywatch.app.domain.local.LocalLiteRtEngine
import io.daywatch.app.domain.local.LocalModelManager
import io.daywatch.app.domain.local.LocalModelPreset
import io.daywatch.app.domain.local.LocalSherpaSttEngine
import io.daywatch.app.domain.local.LocalSttManager
import io.daywatch.app.domain.local.ModelDownloadState
import io.daywatch.app.domain.local.SttDownloadState
import io.daywatch.app.domain.local.SttPackFiles
import kotlinx.coroutines.Job
import io.daywatch.app.mcp.DaywatchMcpServer
import io.daywatch.app.mcp.McpServerState
import io.daywatch.app.media.AudioClipPlayer
import io.daywatch.app.media.PlaybackState
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.shared.WatchStatusSnapshot
import io.daywatch.app.wear.ConnectedWatchInfo
import io.daywatch.app.wear.WatchBridgeClient
import io.daywatch.app.wear.WatchCommandResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val MAX_ASK_TURNS = 20

enum class AskDateFilter(val label: String) {
    TODAY("오늘"),
    WEEK("이번 주"),
    CUSTOM("날짜 선택"),
    ALL("전체")
}

class DaywatchViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DaywatchApp
    private val dao = app.database.dao()
    private val settingsRepo = app.settingsRepository
    private val intelligence = IntelligenceEngine(app)
    private val modelManager = LocalModelManager(app)
    private val sttManager = LocalSttManager(app)
    private var modelDownloadJob: Job? = null
    private var sttDownloadJob: Job? = null

    val modelDownloadState: StateFlow<ModelDownloadState> = modelManager.downloadState
    val sttDownloadState: StateFlow<SttDownloadState> = sttManager.downloadState

    private val _sttPack = MutableStateFlow(sttManager.packFiles())
    val sttPack: StateFlow<SttPackFiles> = _sttPack.asStateFlow()

    private val _installedModels = MutableStateFlow<List<File>>(emptyList())
    val installedModels: StateFlow<List<File>> = _installedModels.asStateFlow()

    private val _localAiTesting = MutableStateFlow(false)
    val localAiTesting: StateFlow<Boolean> = _localAiTesting.asStateFlow()

    private val _localAiTestResult = MutableStateFlow<String?>(null)
    val localAiTestResult: StateFlow<String?> = _localAiTestResult.asStateFlow()

    val conversations: StateFlow<List<ConversationWithSegments>> =
        dao.observeConversationsWithSegments()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<NoteWithTodos>> =
        dao.observeNotesWithTodos()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dailySummaries: StateFlow<List<DailySummaryEntity>> =
        dao.observeDailySummaries()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Null when no recording is being processed. */
    val processing: StateFlow<ProcessingOverview?> =
        ProcessRecordingWorker.observeProgress(app)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _isRefreshingBriefing = MutableStateFlow(false)
    val isRefreshingBriefing: StateFlow<Boolean> = _isRefreshingBriefing.asStateFlow()

    private val _askCustomDayKey = MutableStateFlow(
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    )
    val askCustomDayKey: StateFlow<String> = _askCustomDayKey.asStateFlow()

    val settings: StateFlow<DaywatchSettings> =
        settingsRepo.settings
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DaywatchSettings())

    /** Null while it is not known yet whether this is a first run. */
    val onboardingDone: StateFlow<Boolean?> =
        settingsRepo.onboardingDone
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val connectedWatch: StateFlow<ConnectedWatchInfo?> = WatchBridgeClient.connectedWatch
    val watchStatus: StateFlow<WatchStatusSnapshot> = WatchBridgeClient.watchStatus

    val audioPlayer = AudioClipPlayer(viewModelScope)
    val playbackState: StateFlow<PlaybackState> = audioPlayer.state

    val phoneRecorder = PhoneQuickRecorder(application, viewModelScope)
    val isPhoneRecording: StateFlow<Boolean> = phoneRecorder.isRecording
    val phoneRecordingMs: StateFlow<Long> = phoneRecorder.elapsedMs

    private val mcpServer = DaywatchMcpServer(application, dao, viewModelScope)
    val mcpState: StateFlow<McpServerState> = mcpServer.state

    private val _selectedDayKey = MutableStateFlow(
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    )
    val selectedDayKey: StateFlow<String> = _selectedDayKey.asStateFlow()

    private val _askFilter = MutableStateFlow(AskDateFilter.TODAY)
    val askFilter: StateFlow<AskDateFilter> = _askFilter.asStateFlow()

    /** The question being answered right now. */
    private val _askPending = MutableStateFlow<String?>(null)
    val askPending: StateFlow<String?> = _askPending.asStateFlow()

    /** Questions and answers so far, oldest first. Kept in memory only. */
    private val _askTurns = MutableStateFlow<List<AskTurn>>(emptyList())
    val askTurns: StateFlow<List<AskTurn>> = _askTurns.asStateFlow()
    private var askJob: Job? = null

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            // Samples belong to the first run only, so records someone deleted stay deleted
            val onboarded = settingsRepo.prepareOnboarding(hasRecords = dao.countConversations() > 0)
            if (!onboarded) SampleDataSeeder.seedIfEmpty(dao)
            WatchBridgeClient.refresh(app)
            val models = modelManager.listInstalledModels()
            _installedModels.value = models
            _sttPack.value = sttManager.packFiles()
            val recovered = ProcessRecordingWorker.recoverOrphanRecordings(app)
            if (recovered > 0) {
                _statusBanner.value = "미처리 워치 녹음 ${recovered}건을 글로 정리하고 있어요."
            }
            backfillSemanticEmbeddings()
        }
    }

    private suspend fun backfillSemanticEmbeddings() {
        val allConvs = dao.getAllConversations()
        val existingIds = dao.getAllEmbeddings().map { it.segmentId }.toSet()
        val missing = allConvs.flatMap { c ->
            c.segments.filter { it.id !in existingIds }
                .map { embed(it, c.conversation.title, c.conversation.dayKey) }
        }
        if (missing.isNotEmpty()) {
            dao.upsertEmbeddings(missing)
        }
    }

    private fun embed(segment: TranscriptSegmentEntity, title: String, dayKey: String) = SegmentEmbeddingEntity(
        segmentId = segment.id,
        conversationId = segment.conversationId,
        dayKey = dayKey,
        vectorBlob = LocalSemanticIndex.embedToBlob("$title ${segment.text}"),
        updatedAtMs = System.currentTimeMillis()
    )

    fun buildRecentTopics(convs: List<ConversationWithSegments>): RecentTopicsBriefing? =
        intelligence.buildRecentTopicsBriefing(convs)

    fun refreshDailyBriefing(dayKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _isRefreshingBriefing.value = true
            try {
                val convs = dao.getByDay(dayKey)
                val currentSettings = settingsRepo.current()
                val summary = intelligence.generateDailyBriefing(dayKey, convs, currentSettings)
                if (summary != null) {
                    dao.upsertDailySummary(summary)
                    _statusBanner.value = "하루 돌아보기를 새로 정리했어요."
                } else {
                    _statusBanner.value = "선택한 날짜에 정리할 대화가 없어요."
                }
            } finally {
                _isRefreshingBriefing.value = false
            }
        }
    }

    fun showMessage(message: String) {
        _statusBanner.value = message
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun selectDay(dayKey: String) {
        _selectedDayKey.value = dayKey
    }

    fun completeOnboarding() {
        viewModelScope.launch { settingsRepo.completeOnboarding() }
    }

    suspend fun checkWatch() = WatchBridgeClient.refresh(app)

    fun refreshWatchConnection() {
        viewModelScope.launch(Dispatchers.IO) {
            WatchBridgeClient.refresh(app)
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            _selectedDayKey.value = today
            val recovered = ProcessRecordingWorker.recoverOrphanRecordings(app)
            if (recovered > 0) {
                _statusBanner.value = "미처리 녹음 ${recovered}건을 정리하기 시작했어요."
            }
        }
    }

    fun sendWatchCommand(command: String) {
        viewModelScope.launch(Dispatchers.IO) {
            when (val result = WatchBridgeClient.sendCommand(app, command)) {
                WatchCommandResult.NoWatchConnected -> {
                    _statusBanner.value = "연결된 갤럭시 워치를 찾지 못했어요. 폰 테스트 버튼으로 바로 녹음해 볼 수 있어요."
                }
                is WatchCommandResult.WatchAppMissing -> {
                    _statusBanner.value = "${result.watchName}에 하루지기 워치 앱(wear-debug.apk)이 아직 설치되지 않았어요."
                }
                WatchCommandResult.SendFailed -> {
                    _statusBanner.value = "워치에 명령을 보내지 못했어요. 블루투스 연결을 확인해 주세요."
                }
                WatchCommandResult.Sent -> {
                    _statusBanner.value = when (command) {
                        DaywatchProtocol.CMD_START -> "워치에서 녹음을 시작하도록 요청했어요."
                        DaywatchProtocol.CMD_STOP -> "워치 녹음을 종료했어요. 곧 글로 정리됩니다."
                        DaywatchProtocol.CMD_PAUSE -> "워치 녹음을 일시 정지했어요."
                        DaywatchProtocol.CMD_RESUME -> "워치 녹음을 다시 시작했어요."
                        else -> null
                    }
                }
            }
        }
    }

    fun playSegment(filePath: String?, startMs: Long, segmentId: String? = null) {
        if (filePath.isNullOrBlank() || !File(filePath).exists()) {
            _statusBanner.value = "이 대화는 음성 파일이 삭제되었거나 샘플 기록이에요."
            return
        }
        val started = audioPlayer.playSegment(filePath, startMs, segmentId)
        if (!started) {
            _statusBanner.value = "음성 파일을 재생할 수 없어요."
        }
    }

    fun toggleTodo(todoId: String, completed: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.setTodoCompleted(todoId, completed)
        }
    }

    fun editNote(note: NoteEntity, title: String, summary: String, keyPoints: String) {
        if (title.isBlank()) return
        val edited = note.copy(
            title = title.trim(),
            summary = summary.trim(),
            keyPointsJoined = NoteEdits.cleanKeyPoints(keyPoints)
        )
        viewModelScope.launch(Dispatchers.IO) {
            // Search matches titles too, so it has to learn the new one
            val embeddings = dao.getConversation(note.conversationId)?.segments.orEmpty()
                .map { embed(it, edited.title, note.dayKey) }
            _statusBanner.value = if (dao.saveEditedNote(edited, embeddings)) {
                "노트를 고쳤어요."
            } else {
                "그사이 노트가 새로 정리되어 고치지 못했어요. 다시 시도해 주세요."
            }
        }
    }

    fun addTodo(note: NoteEntity, content: String) {
        val text = content.trim()
        if (text.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            // The note may have been replaced while the dialog was open
            if (dao.getNoteWithTodos(note.id) == null) {
                _statusBanner.value = "노트가 바뀌어 추가하지 못했어요. 다시 시도해 주세요."
                return@launch
            }
            dao.insertTodos(
                listOf(
                    TodoItemEntity(
                        id = "todo_${UUID.randomUUID()}",
                        noteId = note.id,
                        conversationId = note.conversationId,
                        content = text,
                        createdAtMs = System.currentTimeMillis(),
                        isUserEdited = true
                    )
                )
            )
        }
    }

    fun editTodo(todoId: String, content: String) {
        val text = content.trim()
        if (text.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            dao.updateTodoContent(todoId, text)
        }
    }

    fun deleteTodo(todoId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteTodo(todoId)
            _statusBanner.value = "할 일을 삭제했어요."
        }
    }

    fun saveOpenTodos(target: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val markdown = NoteMarkdown.openTodos(dao.getAllNotesWithTodos())
            _statusBanner.value = if (markdown == null) {
                "남은 할 일이 없어요."
            } else {
                runCatching {
                    val stream = app.contentResolver.openOutputStream(target, "wt") ?: error("No output stream")
                    stream.use { it.write(markdown.toByteArray(Charsets.UTF_8)) }
                }.fold({ "할 일을 파일로 저장했어요." }, { "파일을 저장하지 못했어요." })
            }
        }
    }

    fun reprocessConversation(conversationId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val item = dao.getConversation(conversationId)?.conversation ?: return@launch
            val path = item.audioFilePath ?: return@launch
            val audioFile = File(path)
            if (!audioFile.exists()) {
                _statusBanner.value = "원본 음성 파일이 없어 다시 정리할 수 없어요."
                return@launch
            }
            val meta = io.daywatch.app.shared.RecordingChunkMeta(
                chunkId = item.id,
                sessionId = item.id.substringBeforeLast('_'),
                chunkIndex = 0,
                startedAtEpochMs = item.startedAtMs,
                endedAtEpochMs = item.endedAtMs,
                durationMs = item.durationMs,
                watchModel = item.sourceDevice,
                avgHeartRateBpm = item.avgHeartRateBpm
            )
            ProcessRecordingWorker.enqueue(
                context = app,
                audioFile = audioFile,
                meta = meta,
                sourceDevice = item.sourceDevice
            )
            _statusBanner.value = "현재 AI 모드로 다시 전사·정리하고 있어요."
        }
    }

    fun deleteConversationAudioOnly(conversationId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val conv = dao.getConversation(conversationId)?.conversation ?: return@launch
            conv.audioFilePath?.let { File(it).delete() }
            dao.clearAudioPath(conversationId)
            _statusBanner.value = "음성 파일만 삭제했고 텍스트 기록은 유지했어요."
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val conv = dao.getConversation(conversationId)?.conversation
            conv?.audioFilePath?.let { File(it).delete() }
            dao.deleteConversation(conversationId)
            // Answers quote the conversation, so they go with it
            _askTurns.update { turns ->
                turns.filter { turn -> turn.answer.citations.none { it.conversationId == conversationId } }
            }
            _statusBanner.value = "대화를 삭제했어요."
        }
    }

    fun deleteAllData() {
        viewModelScope.launch(Dispatchers.IO) {
            audioPlayer.stop()
            File(app.filesDir, "recordings").listFiles()?.forEach { it.delete() }
            dao.deleteAllConversations()
            dao.deleteAllDailySummaries()
            startNewQuestions()
            _statusBanner.value = "모든 대화와 녹음을 삭제했어요."
        }
    }

    fun loadSampleData() {
        viewModelScope.launch(Dispatchers.IO) {
            SampleDataSeeder.seedForce(dao)
            backfillSemanticEmbeddings()
            _statusBanner.value = "샘플 하루 기록을 불러왔어요."
        }
    }

    fun setAskFilter(filter: AskDateFilter) {
        _askFilter.value = filter
    }

    fun setAskCustomDay(dayKey: String) {
        _askCustomDayKey.value = dayKey
        _askFilter.value = AskDateFilter.CUSTOM
    }

    /** Forgets the questions so far, so the next one stands on its own. */
    fun startNewQuestions() {
        askJob?.cancel()
        _askPending.value = null
        _askTurns.value = emptyList()
    }

    fun askQuestion(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || _askPending.value != null) return
        _askPending.value = trimmed
        askJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val now = System.currentTimeMillis()
                val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val candidates = when (_askFilter.value) {
                    AskDateFilter.TODAY -> {
                        val todayKey = dayFmt.format(Date(now))
                        dao.getSegmentsInDateRange(todayKey, todayKey, limit = 400)
                    }
                    AskDateFilter.WEEK -> {
                        val weekAgoKey = dayFmt.format(Date(now - 7L * 86_400_000L))
                        val todayKey = dayFmt.format(Date(now))
                        dao.getSegmentsInDateRange(weekAgoKey, todayKey, limit = 600)
                    }
                    AskDateFilter.CUSTOM -> {
                        val target = _askCustomDayKey.value
                        dao.getSegmentsInDateRange(target, target, limit = 400)
                    }
                    AskDateFilter.ALL -> dao.getSegmentsSince(0L, limit = 800)
                }

                // Load cached semantic vectors for candidate segments
                val vectorMap = dao.getAllEmbeddings()
                    .filter { emb -> candidates.any { it.segmentId == emb.segmentId } }
                    .associate { it.segmentId to LocalSemanticIndex.blobToFloatArray(it.vectorBlob) }

                val currentSettings = settingsRepo.current()
                val answer = intelligence.answerQuestion(
                    question = trimmed,
                    candidates = candidates,
                    settings = currentSettings,
                    precomputedVectors = vectorMap,
                    history = _askTurns.value
                )
                ensureActive()
                _askTurns.update { (it + AskTurn(now, trimmed, answer)).takeLast(MAX_ASK_TURNS) }
            } finally {
                _askPending.compareAndSet(trimmed, null)
            }
        }
    }

    fun setProcessingMode(mode: ProcessingMode) {
        viewModelScope.launch { settingsRepo.setProcessingMode(mode) }
    }

    fun downloadLocalModel(preset: LocalModelPreset) {
        modelDownloadJob?.cancel()
        modelDownloadJob = viewModelScope.launch {
            modelManager.downloadPreset(preset) { file, supportsAudio ->
                _installedModels.value = modelManager.listInstalledModels()
                settingsRepo.setLocalModel(file.absolutePath, supportsAudio)
                _statusBanner.value = "${preset.displayName} 다운로드 및 적용 완료!"
            }
        }
    }

    fun cancelModelDownload() {
        modelDownloadJob?.cancel()
        modelDownloadJob = null
    }

    fun downloadSttPack() {
        sttDownloadJob?.cancel()
        sttDownloadJob = viewModelScope.launch {
            sttManager.downloadPack {
                _sttPack.value = sttManager.packFiles()
                _statusBanner.value = "전용 한국어 로컬 STT(Whisper Small + Silero VAD) 준비 완료!"
            }
        }
    }

    fun cancelSttDownload() {
        sttDownloadJob?.cancel()
        sttDownloadJob = null
    }

    fun deleteSttPack() {
        viewModelScope.launch(Dispatchers.IO) {
            LocalSherpaSttEngine.release()
            sttManager.deletePack()
            _sttPack.value = sttManager.packFiles()
            _statusBanner.value = "로컬 STT 모델 파일을 삭제했어요."
        }
    }

    fun importLocalModel(uri: Uri) {
        viewModelScope.launch {
            _statusBanner.value = "로컬 AI 모델 파일을 가져오는 중..."
            val imported = modelManager.importFromUri(uri)
            if (imported != null) {
                val (file, isAudio) = imported
                _installedModels.value = modelManager.listInstalledModels()
                settingsRepo.setLocalModel(file.absolutePath, isAudio)
                _statusBanner.value = "${file.name} 적용 완료!"
            } else {
                _statusBanner.value = "모델 파일을 가져오지 못했어요."
            }
        }
    }

    fun selectInstalledModel(file: File) {
        viewModelScope.launch {
            val isAudio = file.name.contains("gemma-4", ignoreCase = true) ||
                file.name.contains("gemma-3n", ignoreCase = true)
            settingsRepo.setLocalModel(file.absolutePath, isAudio)
            _statusBanner.value = "${file.name} 모델을 선택했어요."
        }
    }

    fun deleteInstalledModel(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = settingsRepo.current()
            if (current.localModelPath == file.absolutePath) {
                LocalLiteRtEngine.release()
                settingsRepo.setLocalModel("", false)
            }
            modelManager.deleteModel(file)
            _installedModels.value = modelManager.listInstalledModels()
        }
    }

    fun setLocalModelUseGpu(useGpu: Boolean) {
        viewModelScope.launch { settingsRepo.setLocalModelUseGpu(useGpu) }
    }

    fun setLocalModelSupportsAudio(supportsAudio: Boolean) {
        viewModelScope.launch { settingsRepo.setLocalModelSupportsAudio(supportsAudio) }
    }

    fun testLocalModel() {
        viewModelScope.launch {
            val current = settingsRepo.current()
            if (current.localModelPath.isBlank()) {
                _statusBanner.value = "먼저 .litertlm 모델 파일을 선택하거나 다운로드해 주세요."
                return@launch
            }
            _localAiTesting.value = true
            _localAiTestResult.value = null
            try {
                val res = LocalLiteRtEngine.runSanityCheck(
                    context = app,
                    modelPath = current.localModelPath,
                    useGpu = current.localModelUseGpu,
                    enableAudio = current.localModelSupportsAudio
                )
                val msg = res.fold(
                    onSuccess = { reply ->
                        if (reply.isBlank()) "로컬 AI 응답 성공 (빈 문자열)" else "로컬 AI 응답 성공: ${reply.take(80)}"
                    },
                    onFailure = { err -> "로컬 AI 실행 실패: ${err.message ?: err.javaClass.simpleName}" }
                )
                _localAiTestResult.value = msg
                _statusBanner.value = msg
            } finally {
                _localAiTesting.value = false
            }
        }
    }

    fun saveApiConfig(
        sttBaseUrl: String,
        sttModel: String,
        sttApiKey: String,
        llmBaseUrl: String,
        llmModel: String,
        llmApiKey: String
    ) {
        viewModelScope.launch {
            settingsRepo.updateApiConfig(sttBaseUrl, sttModel, sttApiKey, llmBaseUrl, llmModel, llmApiKey)
            _statusBanner.value = "AI API 설정을 저장했어요."
        }
    }

    fun setAudioRetentionDays(days: Int) {
        viewModelScope.launch { settingsRepo.setAudioRetentionDays(days) }
    }

    fun setHealthContextEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setHealthContextEnabled(enabled) }
    }

    fun setMcpEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                val pass = settingsRepo.ensureMcpPasscode()
                mcpServer.start(pass)
            } else {
                mcpServer.stop()
            }
        }
    }

    fun rotateMcpPasscode() {
        viewModelScope.launch {
            val newCode = settingsRepo.rotateMcpPasscode()
            mcpServer.updatePasscode(newCode)
            _statusBanner.value = "새 연결 암호를 발급했고 기존 연결을 차단했어요."
        }
    }

    override fun onCleared() {
        mcpServer.stop()
        audioPlayer.stop()
        phoneRecorder.stop()
        LocalLiteRtEngine.release()
        LocalSherpaSttEngine.release()
        super.onCleared()
    }
}
