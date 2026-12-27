package io.daywatch.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.daywatch.app.data.settings.DaywatchSettings
import io.daywatch.app.data.settings.ProcessingMode
import io.daywatch.app.domain.local.LocalModelCatalog
import io.daywatch.app.domain.local.LocalModelPreset
import io.daywatch.app.domain.local.ModelDownloadState
import io.daywatch.app.domain.local.SttDownloadState
import io.daywatch.app.domain.local.SttPackFiles
import io.daywatch.app.ui.theme.DaywatchColors
import java.io.File
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: DaywatchSettings,
    installedModels: List<File>,
    downloadState: ModelDownloadState,
    sttPack: SttPackFiles,
    sttDownloadState: SttDownloadState,
    isTestingLocalAi: Boolean,
    localAiTestResult: String?,
    onBack: () -> Unit,
    onSelectMode: (ProcessingMode) -> Unit,
    onDownloadSttPack: () -> Unit,
    onCancelSttDownload: () -> Unit,
    onDeleteSttPack: () -> Unit,
    onDownloadPreset: (LocalModelPreset) -> Unit,
    onCancelDownload: () -> Unit,
    onImportLocalModel: (Uri) -> Unit,
    onSelectInstalledModel: (File) -> Unit,
    onDeleteInstalledModel: (File) -> Unit,
    onToggleLocalGpu: (Boolean) -> Unit,
    onToggleLocalAudio: (Boolean) -> Unit,
    onTestLocalAi: () -> Unit,
    onSaveApiConfig: (
        sttBaseUrl: String,
        sttModel: String,
        sttApiKey: String,
        llmBaseUrl: String,
        llmModel: String,
        llmApiKey: String
    ) -> Unit,
    onSelectRetention: (Int) -> Unit,
    onToggleHealth: (Boolean) -> Unit,
    onOpenGuide: () -> Unit,
    onLoadSample: () -> Unit,
    onDeleteAll: () -> Unit
) {
    var sttUrl by remember(settings.sttBaseUrl) { mutableStateOf(settings.sttBaseUrl) }
    var sttModel by remember(settings.sttModel) { mutableStateOf(settings.sttModel) }
    var sttKey by remember(settings.sttApiKey) { mutableStateOf(settings.sttApiKey) }
    var llmUrl by remember(settings.llmBaseUrl) { mutableStateOf(settings.llmBaseUrl) }
    var llmModel by remember(settings.llmModel) { mutableStateOf(settings.llmModel) }
    var llmKey by remember(settings.llmApiKey) { mutableStateOf(settings.llmApiKey) }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportLocalModel(uri)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DaywatchColors.Bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "뒤로",
                        tint = DaywatchColors.Cream
                    )
                }
                Text(
                    text = "설정 · 개인정보 및 처리 방식",
                    color = DaywatchColors.Peach,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(DaywatchColors.Surface)
                    .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "음성 및 AI 처리 위치",
                    color = DaywatchColors.Cream,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "로컬 AI(LiteRT-LM)를 선택하면 엣지갤러리와 동일한 엔진이 하루지기 앱 안에서 100% 오프라인으로 실행됩니다.",
                    color = DaywatchColors.Sub,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ModeChip(
                        selected = settings.processingMode == ProcessingMode.ON_DEVICE,
                        label = "이 폰에서 (기본)",
                        onClick = { onSelectMode(ProcessingMode.ON_DEVICE) }
                    )
                    ModeChip(
                        selected = settings.processingMode == ProcessingMode.LOCAL_LITERT,
                        label = "로컬 AI (LiteRT-LM)",
                        onClick = { onSelectMode(ProcessingMode.LOCAL_LITERT) }
                    )
                    ModeChip(
                        selected = settings.processingMode == ProcessingMode.SERVER_API,
                        label = "외부 AI API",
                        onClick = { onSelectMode(ProcessingMode.SERVER_API) }
                    )
                }

                if (settings.processingMode != ProcessingMode.SERVER_API) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LocalSttSection(
                        sttPack = sttPack,
                        sttDownloadState = sttDownloadState,
                        localModelName = settings.localModelPath.takeIf { it.isNotBlank() }?.let { File(it).name },
                        onDownload = onDownloadSttPack,
                        onCancel = onCancelSttDownload,
                        onDelete = onDeleteSttPack
                    )
                }

                if (settings.processingMode == ProcessingMode.LOCAL_LITERT) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LocalAiSection(
                        settings = settings,
                        installedModels = installedModels,
                        downloadState = downloadState,
                        isTestingLocalAi = isTestingLocalAi,
                        onDownloadPreset = onDownloadPreset,
                        onCancelDownload = onCancelDownload,
                        onPickFile = { modelPickerLauncher.launch(arrayOf("*/*")) },
                        onSelectInstalledModel = onSelectInstalledModel,
                        onDeleteInstalledModel = onDeleteInstalledModel,
                        onToggleLocalGpu = onToggleLocalGpu,
                        onToggleLocalAudio = onToggleLocalAudio,
                        onTestLocalAi = onTestLocalAi,
                        localAiTestResult = localAiTestResult
                    )
                }

                if (settings.processingMode == ProcessingMode.SERVER_API) {
                    Spacer(modifier = Modifier.height(4.dp))
                    SettingInput("STT Base URL (OpenAI / DeepInfra)", sttUrl) { sttUrl = it }
                    SettingInput("STT Model", sttModel) { sttModel = it }
                    SettingInput("STT API Key", sttKey, isSecret = true) { sttKey = it }
                    SettingInput("LLM Base URL", llmUrl) { llmUrl = it }
                    SettingInput("LLM Model", llmModel) { llmModel = it }
                    SettingInput("LLM API Key", llmKey, isSecret = true) { llmKey = it }

                    Button(
                        onClick = { onSaveApiConfig(sttUrl, sttModel, sttKey, llmUrl, llmModel, llmKey) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DaywatchColors.Cream,
                            contentColor = DaywatchColors.Bg
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("API 설정 저장", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(DaywatchColors.Surface)
                    .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "녹음 음성 보관 기간",
                    color = DaywatchColors.Cream,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "보관 기간이 지나면 녹음 파일만 지워지고 정리된 글과 노트는 남아요.",
                    color = DaywatchColors.Sub,
                    fontSize = 13.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val options = listOf(0 to "즉시 삭제", 7 to "7일", 30 to "30일", -1 to "계속")
                    options.forEach { (days, label) ->
                        ModeChip(
                            selected = settings.audioRetentionDays == days,
                            label = label,
                            onClick = { onSelectRetention(days) }
                        )
                    }
                }
            }
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(DaywatchColors.Surface)
                    .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
                    .padding(18.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "워치 착용·심박 맥락 읽기 (읽기 전용)",
                        color = DaywatchColors.Cream,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "착용 여부와 심박수 맥락만 기기 안에서 참조해요.",
                        color = DaywatchColors.Sub,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = settings.healthContextEnabled,
                    onCheckedChange = onToggleHealth,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = DaywatchColors.Bg,
                        checkedTrackColor = DaywatchColors.Peach
                    )
                )
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(DaywatchColors.Surface)
                    .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "처음 안내",
                    color = DaywatchColors.Cream,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "워치 연결, 권한, AI 모델이 준비됐는지 차례로 확인할 수 있어요.",
                    color = DaywatchColors.Sub,
                    fontSize = 13.sp
                )
                OutlinedButton(
                    onClick = onOpenGuide,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("처음 안내 다시 보기", color = DaywatchColors.Peach)
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(DaywatchColors.Surface)
                    .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "데이터 관리",
                    color = DaywatchColors.Cream,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedButton(
                    onClick = onLoadSample,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("샘플 하루 기록 다시 불러오기", color = DaywatchColors.Peach)
                }
                Button(
                    onClick = onDeleteAll,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DaywatchColors.Coral,
                        contentColor = DaywatchColors.Cream
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("전체 대화 및 녹음 삭제", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun LocalSttSection(
    sttPack: SttPackFiles,
    sttDownloadState: SttDownloadState,
    localModelName: String?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(DaywatchColors.SurfaceElevated)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "전용 한국어 로컬 STT (Whisper Small + Silero VAD)",
                    color = DaywatchColors.Cream,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (sttPack.isReady) {
                        val llmLabel = localModelName ?: "로컬 규칙 요약"
                        "준비됨 (${sttPack.totalSizeMb} MB) · 전사: Whisper Small · 요약: $llmLabel"
                    } else {
                        "한국어 전용 Whisper Small + 정확한 발화 타임스탬프 VAD (약 360 MB)"
                    },
                    color = if (sttPack.isReady) DaywatchColors.Success else DaywatchColors.Sub,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
            if (sttPack.isReady) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "STT 모델 삭제", tint = DaywatchColors.Coral, modifier = Modifier.size(18.dp))
                }
            }
        }

        if (sttDownloadState.isDownloading) {
            val total = sttDownloadState.totalBytes.coerceAtLeast(1L)
            val progress = (sttDownloadState.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            val dlMb = sttDownloadState.downloadedBytes / (1024L * 1024L)
            val totMb = sttDownloadState.totalBytes / (1024L * 1024L)
            Text(
                text = "${sttDownloadState.currentFileLabel} (${dlMb}MB / ${totMb}MB)",
                color = DaywatchColors.Cream,
                fontSize = 12.sp
            )
            LinearProgressIndicator(
                progress = { progress },
                color = DaywatchColors.Peach,
                trackColor = DaywatchColors.Bg,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(onClick = onCancel, shape = RoundedCornerShape(10.dp)) {
                Text("다운로드 취소", color = DaywatchColors.Coral, fontSize = 12.sp)
            }
        } else if (!sttPack.isReady) {
            sttDownloadState.error?.let { err ->
                Text(text = err, color = DaywatchColors.Coral, fontSize = 12.sp)
            }
            Button(
                onClick = onDownload,
                colors = ButtonDefaults.buttonColors(containerColor = DaywatchColors.Peach, contentColor = DaywatchColors.Bg),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("전용 한국어 STT 받기 (360 MB)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun LocalAiSection(
    settings: DaywatchSettings,
    installedModels: List<File>,
    downloadState: ModelDownloadState,
    isTestingLocalAi: Boolean,
    onDownloadPreset: (LocalModelPreset) -> Unit,
    onCancelDownload: () -> Unit,
    onPickFile: () -> Unit,
    onSelectInstalledModel: (File) -> Unit,
    onDeleteInstalledModel: (File) -> Unit,
    onToggleLocalGpu: (Boolean) -> Unit,
    onToggleLocalAudio: (Boolean) -> Unit,
    onTestLocalAi: () -> Unit,
    localAiTestResult: String?
) {
    val activeFileName = settings.localModelPath
        .takeIf { it.isNotBlank() }
        ?.let { File(it).name }
        ?: "선택된 모델 없음"

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(DaywatchColors.SurfaceElevated)
            .padding(14.dp)
    ) {
        Text(
            text = "현재 모델: $activeFileName",
            color = if (settings.localModelPath.isNotBlank()) DaywatchColors.Success else DaywatchColors.Peach,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )

        if (downloadState.isDownloading) {
            val total = downloadState.totalBytes.coerceAtLeast(1L)
            val progress = (downloadState.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            val dlMb = downloadState.downloadedBytes / (1024L * 1024L)
            val totMb = downloadState.totalBytes / (1024L * 1024L)
            Text(
                text = "모델 다운로드 중... ${dlMb}MB / ${totMb}MB (${(progress * 100).toInt()}%)",
                color = DaywatchColors.Cream,
                fontSize = 12.sp
            )
            LinearProgressIndicator(
                progress = { progress },
                color = DaywatchColors.Peach,
                trackColor = DaywatchColors.Bg,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(onClick = onCancelDownload, shape = RoundedCornerShape(10.dp)) {
                Text("다운로드 취소", color = DaywatchColors.Coral, fontSize = 12.sp)
            }
        } else {
            downloadState.error?.let { err ->
                Text(text = err, color = DaywatchColors.Coral, fontSize = 12.sp)
            }

            Text("추천 오픈 모델 바로 받기 (Wi-Fi 권장)", color = DaywatchColors.Sub, fontSize = 12.sp)
            LocalModelCatalog.presets.forEach { preset ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DaywatchColors.Surface)
                        .border(1.dp, DaywatchColors.Border, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(preset.displayName, color = DaywatchColors.Cream, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("${preset.description} · ${preset.sizeLabel}", color = DaywatchColors.Faint, fontSize = 11.sp)
                    }
                    IconButton(onClick = { onDownloadPreset(preset) }) {
                        Icon(Icons.Rounded.Download, contentDescription = "다운로드", tint = DaywatchColors.Peach)
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onPickFile,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = DaywatchColors.Peach, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("폰에 있는 .litertlm 파일 가져오기", color = DaywatchColors.Cream, fontSize = 13.sp)
        }

        if (installedModels.isNotEmpty()) {
            Text("설치된 모델 파일", color = DaywatchColors.Sub, fontSize = 12.sp)
            installedModels.forEach { file ->
                val isSelected = settings.localModelPath == file.absolutePath
                val sizeMb = String.format(Locale.US, "%.0f MB", file.length() / (1024.0 * 1024.0))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DaywatchColors.Surface)
                        .border(
                            1.dp,
                            if (isSelected) DaywatchColors.Peach else DaywatchColors.Border,
                            RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectInstalledModel(file) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (isSelected) DaywatchColors.Peach else DaywatchColors.Faint,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(file.name, color = DaywatchColors.Cream, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(sizeMb, color = DaywatchColors.Faint, fontSize = 11.sp)
                    }
                    IconButton(onClick = { onDeleteInstalledModel(file) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "삭제", tint = DaywatchColors.Coral, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("GPU 가속 사용", color = DaywatchColors.Cream, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Switch(
                checked = settings.localModelUseGpu,
                onCheckedChange = onToggleLocalGpu,
                colors = SwitchDefaults.colors(checkedThumbColor = DaywatchColors.Bg, checkedTrackColor = DaywatchColors.Peach)
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("오디오 직접 전사 (Gemma 4 등)", color = DaywatchColors.Cream, fontSize = 13.sp)
                Text("끄면 전사는 Android 온디바이스 인식, 요약·질문은 로컬 AI 사용", color = DaywatchColors.Faint, fontSize = 11.sp)
            }
            Switch(
                checked = settings.localModelSupportsAudio,
                onCheckedChange = onToggleLocalAudio,
                colors = SwitchDefaults.colors(checkedThumbColor = DaywatchColors.Bg, checkedTrackColor = DaywatchColors.Peach)
            )
        }

        Button(
            onClick = onTestLocalAi,
            enabled = !isTestingLocalAi && settings.localModelPath.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = DaywatchColors.Cream, contentColor = DaywatchColors.Bg),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isTestingLocalAi) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DaywatchColors.Bg)
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(if (isTestingLocalAi) "로컬 AI 확인 중..." else "로컬 AI 동작 테스트", fontWeight = FontWeight.SemiBold)
        }

        if (!localAiTestResult.isNullOrBlank()) {
            Text(
                text = localAiTestResult,
                color = if (localAiTestResult.contains("성공")) DaywatchColors.Success else DaywatchColors.Coral,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
private fun ModeChip(selected: Boolean, label: String, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = DaywatchColors.SurfaceElevated,
            labelColor = DaywatchColors.Sub,
            selectedContainerColor = DaywatchColors.Peach,
            selectedLabelColor = DaywatchColors.Bg
        )
    )
}

@Composable
private fun SettingInput(
    label: String,
    value: String,
    isSecret: Boolean = false,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = true,
        visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = DaywatchColors.Peach,
            unfocusedBorderColor = DaywatchColors.Border,
            focusedTextColor = DaywatchColors.Cream,
            unfocusedTextColor = DaywatchColors.Cream,
            focusedLabelColor = DaywatchColors.Peach,
            unfocusedLabelColor = DaywatchColors.Faint
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
