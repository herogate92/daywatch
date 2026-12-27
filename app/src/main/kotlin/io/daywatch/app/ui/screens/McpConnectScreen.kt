package io.daywatch.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.daywatch.app.mcp.McpServerState
import io.daywatch.app.ui.theme.DaywatchColors

@Composable
fun McpConnectScreen(
    mcpState: McpServerState,
    passcode: String,
    onBack: () -> Unit,
    onToggleServer: (Boolean) -> Unit,
    onRotatePasscode: () -> Unit
) {
    val context = LocalContext.current
    var copiedNotice by remember { mutableStateOf(false) }

    val bridgePrompt = remember(mcpState.localIp, mcpState.port, mcpState.fingerprint, passcode) {
        """
        하루지기(Daywatch) MCP 연결 정보 (읽기 전용):
        - URL: https://${mcpState.localIp}:${mcpState.port}
        - Token: $passcode
        - 인증서 지문(SHA-256): ${mcpState.fingerprint}
        - 실행 명령: node daywatch-mcp-bridge.mjs --url https://${mcpState.localIp}:${mcpState.port} --token $passcode --fingerprint ${mcpState.fingerprint}
        사용 가능한 도구: search, read_transcript, read_note, list_todos, daily_summary
        """.trimIndent()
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
                    text = "MCP · 다른 AI 도구와 연결",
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
                    .padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "같은 Wi-Fi의 PC에 열어 주기",
                            color = DaywatchColors.Cream,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (mcpState.isRunning) {
                                "켜짐 · 암호화 연결, 읽기만 가능"
                            } else {
                                "켜 둔 동안만 컴퓨터 AI 에이전트가 접근할 수 있어요"
                            },
                            color = if (mcpState.isRunning) DaywatchColors.Success else DaywatchColors.Sub,
                            fontSize = 13.sp
                        )
                    }
                    Switch(
                        checked = mcpState.isRunning,
                        onCheckedChange = onToggleServer,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DaywatchColors.Bg,
                            checkedTrackColor = DaywatchColors.Peach
                        )
                    )
                }

                if (mcpState.isRunning) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("로컬 주소", color = DaywatchColors.Faint, fontSize = 12.sp)
                    Text(
                        text = "https://${mcpState.localIp}:${mcpState.port}",
                        color = DaywatchColors.Cream,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("연결 암호 (Bearer Token)", color = DaywatchColors.Faint, fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = passcode,
                            color = DaywatchColors.Peach,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = onRotatePasscode, shape = RoundedCornerShape(12.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = DaywatchColors.Peach
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("암호 새로 발급", color = DaywatchColors.Cream, fontSize = 12.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text("이 폰의 인증서 지문", color = DaywatchColors.Faint, fontSize = 12.sp)
                    Text(
                        text = mcpState.fingerprint.chunked(4).joinToString(" "),
                        color = DaywatchColors.Sub,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                    Text(
                        text = "PC가 이 지문으로 진짜 이 폰인지 확인한 뒤에만 암호를 보내요.",
                        color = DaywatchColors.Faint,
                        fontSize = 12.sp
                    )

                    mcpState.lastClientInfo?.let { client ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "최근 요청: $client",
                            color = DaywatchColors.Faint,
                            fontSize = 12.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("하루지기 MCP", bridgePrompt))
                            copiedNotice = true
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DaywatchColors.Cream,
                            contentColor = DaywatchColors.Bg
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (copiedNotice) "안내문을 복사했어요" else "AI에 붙여 넣을 안내문 복사",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(DaywatchColors.Surface)
                    .border(1.dp, DaywatchColors.Border, RoundedCornerShape(20.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "허용되는 읽기 전용 MCP 도구",
                    color = DaywatchColors.Peach,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                ToolRow("search", "키워드로 문장 찾기 (시각과 대화 ID 포함)")
                ToolRow("read_transcript", "특정 대화의 전체 앞뒤 문장 읽기")
                ToolRow("read_note", "정리된 노트 요약 및 할 일 읽기")
                ToolRow("list_todos", "남은 할 일 모아 읽기")
                ToolRow("daily_summary", "날짜를 골라 그날의 요약 읽기")
                Text(
                    text = "읽기만 할 수 있고, 기록을 바꾸거나 지울 수는 없어요.",
                    color = DaywatchColors.Faint,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ToolRow(name: String, desc: String) {
    Column(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(
            text = name,
            color = DaywatchColors.Cream,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(text = desc, color = DaywatchColors.Sub, fontSize = 12.sp)
    }
}
