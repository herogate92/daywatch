package io.daywatch.app.data

import io.daywatch.app.data.db.ConversationEntity
import io.daywatch.app.data.db.DaywatchDao
import io.daywatch.app.data.db.NoteEntity
import io.daywatch.app.data.db.TodoItemEntity
import io.daywatch.app.data.db.TranscriptSegmentEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Seeds realistic Korean sample conversations for immediate exploration of
 * hourly timelines, transcript search, Ask citations, Notes, and MCP tools.
 */
object SampleDataSeeder {

    suspend fun seedIfEmpty(dao: DaywatchDao) {
        if (dao.countConversations() > 0) return
        seedForce(dao)
    }

    suspend fun seedForce(dao: DaywatchDao) {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        cal.set(Calendar.MINUTE, 10)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)

        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        // 1. Morning product launch sync (today 10:10)
        val c1Cal = (cal.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 10) }
        val c1Start = c1Cal.timeInMillis.coerceAtMost(now - 3 * 3600_000L)
        val c1Hour = Calendar.getInstance().apply { timeInMillis = c1Start }.get(Calendar.HOUR_OF_DAY)
        val c1Day = dayFmt.format(Date(c1Start))

        val c1 = ConversationEntity(
            id = "sample_launch_sync",
            title = "Android · Wear OS 출시 일정 회의",
            startedAtMs = c1Start,
            endedAtMs = c1Start + 420_000L,
            durationMs = 420_000L,
            dayKey = c1Day,
            hourOfDay = c1Hour,
            summary = "갤럭시 워치 단독 녹음 기능과 로컬 MCP 읽기 전용 연결을 이번 주 금요일까지 점검하기로 했습니다.",
            sourceDevice = "Galaxy Watch6",
            audioFilePath = null,
            processingMode = "ON_DEVICE",
            avgHeartRateBpm = 74
        )
        val c1Segs = listOf(
            TranscriptSegmentEntity("s1_0", c1.id, 0L, 12_000L, "이번 주 금요일 오후 3시까지 갤럭시 워치 녹음 안정화 테스트를 마무리합시다."),
            TranscriptSegmentEntity("s1_1", c1.id, 13_000L, 28_000L, "블루투스가 끊겼을 때도 워치 내부에 큐를 쌓았다가 재연결 시 자동 전송되게 확인해야 해요."),
            TranscriptSegmentEntity("s1_2", c1.id, 29_000L, 45_000L, "MCP 브리지 연결 화면은 같은 Wi-Fi에서만 열리고 비밀번호를 바꾸면 바로 끊기도록 유지할게요.")
        )
        val n1 = NoteEntity(
            id = "note_sample_1",
            conversationId = c1.id,
            title = "Android · Wear OS 출시 일정 회의",
            summary = c1.summary,
            keyPointsJoined = "금요일 오후 3시까지 워치 녹음 안정화 점검\n오프라인 청크 큐잉 및 재연결 자동 전송 검증\n같은 Wi-Fi 읽기 전용 MCP 보안 유지",
            dayKey = c1Day,
            createdAtMs = c1.endedAtMs
        )
        val t1 = listOf(
            TodoItemEntity("todo_1", n1.id, c1.id, "금요일 오후 3시 전 갤럭시 워치 녹음 테스트 완료하기", false, c1.endedAtMs),
            TodoItemEntity("todo_2", n1.id, c1.id, "오프라인 재연결 자동 전송 시나리오 확인하기", true, c1.endedAtMs)
        )
        dao.saveProcessedConversation(c1, c1Segs, n1, t1)

        // 2. Afternoon camping plan call (today 14:15)
        val c2Cal = (cal.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 14) }
        val c2Start = c2Cal.timeInMillis.coerceAtMost(now - 900_000L)
        val c2Hour = Calendar.getInstance().apply { timeInMillis = c2Start }.get(Calendar.HOUR_OF_DAY)
        val c2Day = dayFmt.format(Date(c2Start))

        val c2 = ConversationEntity(
            id = "sample_camping_plan",
            title = "캠핑 준비 통화",
            startedAtMs = c2Start,
            endedAtMs = c2Start + 310_000L,
            durationMs = 310_000L,
            dayKey = c2Day,
            hourOfDay = c2Hour,
            summary = "캠핑장은 호수 쪽 자리로 예약했고, 텐트 대여와 준비물 목록을 내일까지 다시 확인하기로 했습니다.",
            sourceDevice = "Galaxy Watch6",
            audioFilePath = null,
            processingMode = "ON_DEVICE",
            avgHeartRateBpm = 78
        )
        val c2Segs = listOf(
            TranscriptSegmentEntity("s2_0", c2.id, 0L, 14_000L, "호수 쪽 자리가 하나 남아서 토요일 오후 두 시 입장으로 예약했어요."),
            TranscriptSegmentEntity("s2_1", c2.id, 15_000L, 31_000L, "텐트 대여비는 하루 4만 원이고 장작은 따로 사야 한대요."),
            TranscriptSegmentEntity("s2_2", c2.id, 32_000L, 48_000L, "내일 오전까지 준비물 목록을 정리해서 단체 채팅방에 올릴게요.")
        )
        val n2 = NoteEntity(
            id = "note_sample_2",
            conversationId = c2.id,
            title = "캠핑 준비 통화",
            summary = c2.summary,
            keyPointsJoined = "호수 쪽 자리, 토요일 오후 2시 입장\n텐트 대여 하루 4만 원, 장작 별도",
            dayKey = c2Day,
            createdAtMs = c2.endedAtMs
        )
        val t2 = listOf(
            TodoItemEntity("todo_3", n2.id, c2.id, "내일 오전까지 준비물 목록 정리해서 공유하기", false, c2.endedAtMs)
        )
        dao.saveProcessedConversation(c2, c2Segs, n2, t2)
    }
}
