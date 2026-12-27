package io.daywatch.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.daywatch.app.R
import io.daywatch.app.data.settings.DaywatchSettings
import io.daywatch.app.domain.Onboarding
import io.daywatch.app.domain.Onboarding.WatchSetup
import io.daywatch.app.domain.local.LocalModelCatalog
import io.daywatch.app.domain.local.LocalModelPreset
import io.daywatch.app.domain.local.LocalSttManager
import io.daywatch.app.domain.local.ModelDownloadState
import io.daywatch.app.domain.local.SttDownloadState
import io.daywatch.app.domain.local.SttPackFiles
import io.daywatch.app.ui.theme.DaywatchColors
import io.daywatch.app.wear.ConnectedWatchInfo
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

private enum class GuidePage { WELCOME, WATCH, PHONE, MODELS, READY }

private const val WATCH_CHECK_INTERVAL_MS = 3_000L

private val WholeWords = LineBreak(
    strategy = LineBreak.Strategy.HighQuality,
    strictness = LineBreak.Strictness.Strict,
    wordBreak = LineBreak.WordBreak.Phrase
)

/** What the phone itself allows right now. Read again on every return to the app. */
private data class PhoneState(
    val micGranted: Boolean,
    val batteryUnrestricted: Boolean,
    val isMetered: Boolean,
    val freeBytes: Long
)

private fun readPhoneState(context: Context) = PhoneState(
    micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED,
    batteryUnrestricted = context.getSystemService(PowerManager::class.java)
        .isIgnoringBatteryOptimizations(context.packageName),
    isMetered = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered,
    freeBytes = context.filesDir.usableSpace
)

/**
 * Walks through what a first run needs: watch, phone permissions, and AI models. Every step can be
 * skipped, and Settings opens the guide again with the current state.
 */
@Composable
fun OnboardingScreen(
    isFirstRun: Boolean,
    settings: DaywatchSettings,
    connectedWatch: ConnectedWatchInfo?,
    installedModels: List<File>,
    modelDownloadState: ModelDownloadState,
    sttPack: SttPackFiles,
    sttDownloadState: SttDownloadState,
    onCheckWatch: suspend () -> Unit,
    onDownloadSttPack: () -> Unit,
    onCancelSttDownload: () -> Unit,
    onDownloadPreset: (LocalModelPreset) -> Unit,
    onCancelModelDownload: () -> Unit,
    onSelectInstalledModel: (File) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var pageIndex by rememberSaveable { mutableIntStateOf(0) }
    val page = GuidePage.entries[pageIndex]
    var phone by remember { mutableStateOf(readPhoneState(context)) }

    LifecycleResumeEffect(page) {
        phone = readPhoneState(context)
        onPauseOrDispose { }
    }

    LaunchedEffect(page) {
        if (page == GuidePage.WATCH || page == GuidePage.READY) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    onCheckWatch()
                    delay(WATCH_CHECK_INTERVAL_MS)
                }
            }
        }
    }

    // On the first page of a first run, back leaves the app as usual
    BackHandler(enabled = pageIndex > 0 || !isFirstRun) {
        if (pageIndex > 0) pageIndex-- else onFinish()
    }

    val activeModel = installedModels.firstOrNull { it.absolutePath == settings.localModelPath }

    // Keeps Korean words whole at the end of a line, where Android supports it
    ProvideTextStyle(LocalTextStyle.current.copy(lineBreak = WholeWords, localeList = LocaleList("ko-KR"))) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(DaywatchColors.Bg)
                .padding(horizontal = 20.dp)
        ) {
            GuideHeader(pageIndex = pageIndex, showSkip = page != GuidePage.READY, onSkip = onFinish)

            // A new scroll position for each page
            val scrollState = key(page) { rememberScrollState() }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (page) {
                    GuidePage.WELCOME -> WelcomePage()

                    GuidePage.WATCH -> WatchPage(connectedWatch)

                    GuidePage.PHONE -> PhonePage(
                        phone = phone,
                        onPhoneChanged = { phone = readPhoneState(context) }
                    )

                    GuidePage.MODELS -> ModelsPage(
                        phone = phone,
                        activeModel = activeModel,
                        installedModels = installedModels,
                        modelDownloadState = modelDownloadState,
                        sttPack = sttPack,
                        sttDownloadState = sttDownloadState,
                        onDownloadSttPack = onDownloadSttPack,
                        onCancelSttDownload = onCancelSttDownload,
                        onDownloadPreset = onDownloadPreset,
                        onCancelModelDownload = onCancelModelDownload,
                        onSelectInstalledModel = onSelectInstalledModel
                    )

                    GuidePage.READY -> ReadyPage(
                        isFirstRun = isFirstRun,
                        checks = listOf(
                            GuideCheck("워치", Onboarding.watchSetup(connectedWatch) == WatchSetup.READY, GuidePage.WATCH),
                            GuideCheck("폰 마이크", phone.micGranted, GuidePage.PHONE),
                            GuideCheck("배터리 제한 해제", phone.batteryUnrestricted, GuidePage.PHONE),
                            GuideCheck(
                                label = "말소리를 글로 바꾸는 모델",
                                isReady = sttPack.isReady,
                                page = GuidePage.MODELS,
                                downloadPercent = sttDownloadState.takeIf { it.isDownloading }
                                    ?.let { Onboarding.percent(it.downloadedBytes, it.totalBytes) }
                            ),
                            GuideCheck(
                                label = "요약하고 답하는 모델",
                                isReady = activeModel != null,
                                page = GuidePage.MODELS,
                                downloadPercent = modelDownloadState.takeIf { it.isDownloading }
                                    ?.let { Onboarding.percent(it.downloadedBytes, it.totalBytes) }
                            )
                        ),
                        onOpenPage = { pageIndex = it.ordinal }
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
            ) {
                if (pageIndex > 0) {
                    TextButton(onClick = { pageIndex-- }) {
                        Text("이전", color = DaywatchColors.Sub, fontSize = 15.sp)
                    }
                }
                Button(
                    onClick = { if (page == GuidePage.READY) onFinish() else pageIndex++ },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DaywatchColors.Cream,
                        contentColor = DaywatchColors.Bg
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                ) {
                    Text(
                        text = when {
                            page != GuidePage.READY -> "다음"
                            isFirstRun -> "하루지기 시작하기"
                            else -> "닫기"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideHeader(pageIndex: Int, showSkip: Boolean, onSkip: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f)
        ) {
            GuidePage.entries.forEach { page ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(if (page.ordinal <= pageIndex) DaywatchColors.Peach else DaywatchColors.Border)
                )
            }
        }
        if (showSkip) {
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(onClick = onSkip) {
                Text("건너뛰기", color = DaywatchColors.Faint, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun WelcomePage() {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
    ) {
        // The launcher artwork keeps a wide empty margin, so draw it larger than its box
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.requiredSize(260.dp)
        )
    }
    GuideTitle("하루지기와 함께하는 첫날", "몇 가지만 준비하면 돼요. 필요 없는 단계는 넘어가도 괜찮아요.")
    GuideCard {
        FeatureRow(Icons.Rounded.Watch, "손목에서 녹음", "말이 없는 구간은 빼고 저장해요.")
        FeatureRow(Icons.AutoMirrored.Rounded.Notes, "폰에서 정리", "녹음을 글로 옮기고 요약과 할 일을 만들어요.")
        FeatureRow(
            Icons.Rounded.Lock,
            "기록은 이 폰 안에",
            "외부 AI나 PC 연결을 직접 켜지 않는 한 녹음과 글을 내보내지 않아요."
        )
    }
    GuideNote("함께 있는 분들에게는 녹음한다고 미리 알려 주세요.")
}

@Composable
private fun WatchPage(connectedWatch: ConnectedWatchInfo?) {
    GuideTitle("워치 연결", "워치 없이 폰으로만 녹음해도 괜찮아요.")
    when (Onboarding.watchSetup(connectedWatch)) {
        WatchSetup.NO_WATCH -> StatusCard(
            isReady = false,
            title = "연결된 워치를 찾고 있어요",
            body = "Galaxy Wearable 앱에서 워치가 이 폰에 연결됐는지 확인해 주세요."
        )

        WatchSetup.APP_MISSING -> StatusCard(
            isReady = false,
            title = "${connectedWatch?.displayName}에 하루지기가 없어요",
            body = "워치에 하루지기 워치 앱을 설치하고 한 번 열면 여기에 바로 표시돼요."
        )

        WatchSetup.READY -> StatusCard(
            isReady = true,
            title = "${connectedWatch?.displayName} 연결됨",
            body = "워치에 하루지기가 설치돼 있어요."
        )
    }
    GuideCard {
        Text("워치에서 처음 한 번", color = DaywatchColors.Cream, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        NumberedRow(1, "워치에서 하루지기를 열고 녹음 버튼을 눌러요.")
        NumberedRow(2, "마이크와 신체 센서 권한을 허용해요. 센서는 착용 여부와 심박수를 읽는 데 써요.")
        NumberedRow(3, "허용하면 녹음이 바로 시작돼요. 몇 마디 해 보고 종료하면 폰으로 넘어와요.")
    }
}

@SuppressLint("BatteryLife") // Recordings arrive from the watch while the app is closed
@Composable
private fun PhonePage(phone: PhoneState, onPhoneChanged: () -> Unit) {
    val context = LocalContext.current
    // After a refusal Android may stop showing its prompt, and only its settings page is left
    var micPromptRefused by rememberSaveable { mutableStateOf(false) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micPromptRefused = !granted &&
            (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) != true
        onPhoneChanged()
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onPhoneChanged()
    }
    val packageUri = remember { Uri.fromParts("package", context.packageName, null) }

    GuideTitle("폰 설정", "둘 다 나중에 폰 설정에서 바꿀 수 있어요.")
    ActionCard(
        icon = Icons.Rounded.Mic,
        title = "마이크",
        body = "폰으로 녹음하거나 폰에 내장된 음성 인식을 쓸 때 필요해요.",
        isReady = phone.micGranted,
        readyLabel = "허용됨",
        actionLabel = if (micPromptRefused) "설정에서 허용하기" else "마이크 허용하기",
        onAction = {
            if (micPromptRefused) {
                settingsLauncher.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
            } else {
                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    )
    ActionCard(
        icon = Icons.Rounded.BatteryFull,
        title = "배터리 제한 해제 (권장)",
        body = "앱을 닫아 두어도 절전 때문에 녹음 정리가 늦어지지 않게 해요.",
        isReady = phone.batteryUnrestricted,
        readyLabel = "해제됨",
        actionLabel = "제한 해제하기",
        onAction = {
            settingsLauncher.launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri))
        }
    )
}

@Composable
private fun ModelsPage(
    phone: PhoneState,
    activeModel: File?,
    installedModels: List<File>,
    modelDownloadState: ModelDownloadState,
    sttPack: SttPackFiles,
    sttDownloadState: SttDownloadState,
    onDownloadSttPack: () -> Unit,
    onCancelSttDownload: () -> Unit,
    onDownloadPreset: (LocalModelPreset) -> Unit,
    onCancelModelDownload: () -> Unit,
    onSelectInstalledModel: (File) -> Unit
) {
    GuideTitle("AI 모델 받기", "한 번 받아 두면 인터넷 없이 이 폰에서 돌아가요.")
    if (phone.isMetered && !(sttPack.isReady && activeModel != null)) {
        GuideNote("지금은 데이터 요금이 나올 수 있는 네트워크예요. Wi-Fi에서 받는 것이 좋아요.")
    }

    GuideCard {
        ModelHeading(
            title = "말소리를 글로 바꾸는 모델",
            body = if (sttPack.isReady) "준비됐어요 · ${sttPack.totalSizeMb} MB" else "Whisper Small · 360 MB",
            isReady = sttPack.isReady
        )
        if (sttDownloadState.isDownloading) {
            DownloadProgress(sttDownloadState.downloadedBytes, sttDownloadState.totalBytes, onCancelSttDownload)
        } else if (!sttPack.isReady) {
            sttDownloadState.error?.let { ErrorText(it) }
            DownloadButton(
                label = "받기",
                freeBytes = phone.freeBytes,
                modelBytes = LocalSttManager.ESTIMATED_TOTAL_BYTES,
                onClick = onDownloadSttPack
            )
        }
    }

    GuideCard {
        ModelHeading(
            title = "요약하고 답하는 모델",
            body = activeModel?.let { "준비됐어요 · ${it.name}" } ?: "둘 중 하나만 받으면 돼요.",
            isReady = activeModel != null
        )
        if (modelDownloadState.isDownloading) {
            DownloadProgress(modelDownloadState.downloadedBytes, modelDownloadState.totalBytes, onCancelModelDownload)
        } else if (activeModel == null) {
            modelDownloadState.error?.let { ErrorText(it) }
            LocalModelCatalog.presets.forEach { preset ->
                val installed = installedModels.firstOrNull { it.name == preset.fileName }
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DaywatchColors.SurfaceElevated)
                        .padding(14.dp)
                ) {
                    Text(preset.displayName, color = DaywatchColors.Cream, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("${preset.description} · ${preset.sizeLabel}", color = DaywatchColors.Sub, fontSize = 12.sp, lineHeight = 17.sp)
                    if (installed != null) {
                        GuideButton("사용하기", onClick = { onSelectInstalledModel(installed) })
                    } else {
                        DownloadButton(
                            label = "받기",
                            freeBytes = phone.freeBytes,
                            modelBytes = preset.sizeBytes,
                            onClick = { onDownloadPreset(preset) }
                        )
                    }
                }
            }
        }
    }

    if (sttDownloadState.isDownloading || modelDownloadState.isDownloading) {
        GuideNote("받는 동안 다음으로 넘어가도 돼요. 다 받을 때까지 앱은 끄지 마세요.")
    } else if (!sttPack.isReady) {
        GuideNote("받지 않으면 폰에 내장된 음성 인식을 써요. 그것도 없으면 녹음은 남지만 글로 바뀌지 않아요.")
    }
}

private data class GuideCheck(
    val label: String,
    val isReady: Boolean,
    val page: GuidePage,
    val downloadPercent: Int? = null
)

@Composable
private fun ReadyPage(isFirstRun: Boolean, checks: List<GuideCheck>, onOpenPage: (GuidePage) -> Unit) {
    val allReady = checks.all { it.isReady }
    GuideTitle(
        title = if (allReady) "준비가 끝났어요" else "이대로 시작해도 돼요",
        body = if (allReady) "이제 워치나 폰에서 녹음해 보세요." else "남은 항목은 눌러서 준비하거나, 나중에 설정에서 이어 갈 수 있어요."
    )
    GuideCard {
        checks.forEach { check ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !check.isReady) { onOpenPage(check.page) }
                    .padding(vertical = 8.dp)
            ) {
                StateIcon(check.isReady)
                Spacer(modifier = Modifier.width(12.dp))
                Text(check.label, color = DaywatchColors.Cream, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(
                    text = when {
                        check.isReady -> "준비됨"
                        check.downloadPercent != null -> "받는 중 ${check.downloadPercent}%"
                        else -> "준비하기"
                    },
                    color = if (check.isReady) DaywatchColors.Success else DaywatchColors.Peach,
                    fontSize = 13.sp
                )
            }
        }
    }
    if (isFirstRun) {
        GuideNote("둘러보실 수 있게 예시 대화 두 개를 넣어 두었어요. 대화를 열고 휴지통을 누르면 지워져요.")
    }
}

@Composable
private fun GuideTitle(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
        Text(title, color = DaywatchColors.Cream, fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
        Text(body, color = DaywatchColors.Sub, fontSize = 14.sp, lineHeight = 21.sp)
    }
}

@Composable
private fun GuideCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
            .padding(18.dp),
        content = content
    )
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, body: String) {
    Row {
        Icon(icon, contentDescription = null, tint = DaywatchColors.Peach, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = DaywatchColors.Cream, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(body, color = DaywatchColors.Sub, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun NumberedRow(number: Int, text: String) {
    Row {
        Text("$number", color = DaywatchColors.Peach, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
        Text(text, color = DaywatchColors.Sub, fontSize = 14.sp, lineHeight = 21.sp)
    }
}

@Composable
private fun StatusCard(isReady: Boolean, title: String, body: String) {
    GuideCard {
        ModelHeading(title = title, body = body, isReady = isReady)
    }
}

@Composable
private fun ActionCard(
    icon: ImageVector,
    title: String,
    body: String,
    isReady: Boolean,
    readyLabel: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    GuideCard {
        FeatureRow(icon, title, body)
        if (isReady) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateIcon(isReady = true)
                Spacer(modifier = Modifier.width(14.dp))
                Text(readyLabel, color = DaywatchColors.Success, fontSize = 14.sp)
            }
        } else {
            GuideButton(actionLabel, onClick = onAction)
        }
    }
}

@Composable
private fun ModelHeading(title: String, body: String, isReady: Boolean) {
    Row {
        StateIcon(isReady)
        Spacer(modifier = Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = DaywatchColors.Cream, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(body, color = DaywatchColors.Sub, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun StateIcon(isReady: Boolean) {
    Icon(
        imageVector = if (isReady) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
        contentDescription = null,
        tint = if (isReady) DaywatchColors.Success else DaywatchColors.Faint,
        modifier = Modifier.size(22.dp)
    )
}

@Composable
private fun DownloadProgress(downloadedBytes: Long, totalBytes: Long, onCancel: () -> Unit) {
    val percent = Onboarding.percent(downloadedBytes, totalBytes)
    LinearProgressIndicator(
        progress = { percent / 100f },
        color = DaywatchColors.Peach,
        trackColor = DaywatchColors.SurfaceElevated,
        modifier = Modifier.fillMaxWidth()
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "받는 중 $percent%",
            color = DaywatchColors.Cream,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onCancel) {
            Text("취소", color = DaywatchColors.Coral, fontSize = 13.sp)
        }
    }
}

@Composable
private fun DownloadButton(label: String, freeBytes: Long, modelBytes: Long, onClick: () -> Unit) {
    val hasSpace = Onboarding.hasSpaceFor(freeBytes, modelBytes)
    if (!hasSpace) {
        val freeGb = String.format(Locale.US, "%.1f", freeBytes / (1024.0 * 1024.0 * 1024.0))
        ErrorText("폰의 저장 공간이 부족해요. 지금 $freeGb GB 남아 있어요.")
    }
    GuideButton(label, enabled = hasSpace, onClick = onClick)
}

@Composable
private fun GuideButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = DaywatchColors.Peach,
            contentColor = DaywatchColors.Bg,
            disabledContainerColor = DaywatchColors.SurfaceElevated,
            disabledContentColor = DaywatchColors.Faint
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
private fun GuideNote(text: String) = SmallText(text, DaywatchColors.Faint)

@Composable
private fun ErrorText(text: String) = SmallText(text, DaywatchColors.Coral)

@Composable
private fun SmallText(text: String, color: Color) {
    Text(text, color = color, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 4.dp))
}
