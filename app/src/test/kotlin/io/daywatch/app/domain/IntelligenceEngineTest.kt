package io.daywatch.app.domain

import io.daywatch.app.data.db.SegmentSearchHit
import io.daywatch.app.data.settings.DaywatchSettings
import io.daywatch.app.data.settings.ProcessingMode
import io.daywatch.app.domain.local.LocalSherpaSttEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceEngineTest {

    private val engine = IntelligenceEngine()

    @Test
    fun onDeviceSummaryExtractsTodosAndTitle() = runBlocking {
        val segments = listOf(
            TranscribedSegment(0L, 4000L, "출시 일정은 금요일 오후로 정합시다."),
            TranscribedSegment(4000L, 9000L, "내일까지 디자인 시안을 공유해야 해요.")
        )
        val digest = engine.summarizeConversation(
            segments = segments,
            startedAtMs = 1_700_000_000_000L,
            settings = DaywatchSettings(processingMode = ProcessingMode.ON_DEVICE)
        )
        assertTrue(digest.title.isNotBlank())
        assertTrue(digest.createNote)
        assertTrue(digest.todos.any { it.contains("공유") })
    }

    @Test
    fun onDeviceAskFindsBestMatchingCitation() = runBlocking {
        val hits = listOf(
            SegmentSearchHit(
                segmentId = "seg1",
                conversationId = "c1",
                conversationTitle = "이사 갈 집 구경",
                startedAtMs = 1_700_000_000_000L,
                dayKey = "2026-12-13",
                startMs = 1000L,
                endMs = 4000L,
                text = "관리비는 월 14만 원 정도라고 하셨어요.",
                audioFilePath = null
            ),
            SegmentSearchHit(
                segmentId = "seg2",
                conversationId = "c2",
                conversationTitle = "점심 메뉴",
                startedAtMs = 1_700_000_100_000L,
                dayKey = "2026-12-13",
                startMs = 0L,
                endMs = 2000L,
                text = "오늘은 김치찌개를 먹자.",
                audioFilePath = null
            )
        )

        val result = engine.answerQuestion(
            question = "집 관리비가 얼마였지?",
            candidates = hits,
            settings = DaywatchSettings(processingMode = ProcessingMode.ON_DEVICE)
        )
        assertEquals("c1", result.citations.first().conversationId)
        assertTrue(result.answer.contains("14만 원"))
    }

    @Test
    fun whisperTagStrippingProducesCleanKoreanText() {
        val raw = "<|ko|><|transcribe|><|0.00|>오늘 오후 3시에 회의 시작합니다.<|2.50|>"
        val cleaned = LocalSherpaSttEngine.cleanTranscriptText(raw)
        assertEquals("오늘 오후 3시에 회의 시작합니다.", cleaned)
    }

    @Test
    fun semanticSearchMatchesSynonymousKoreanConcept() = runBlocking {
        val hits = listOf(
            SegmentSearchHit(
                segmentId = "h1",
                conversationId = "c_home",
                conversationTitle = "주말 일정",
                startedAtMs = 1_700_000_000_000L,
                dayKey = "2026-12-26",
                startMs = 0L,
                endMs = 4000L,
                text = "아파트 거실이 남향이고 전세 계약 전에 등기부등본과 잔금을 확인하자.",
                audioFilePath = null
            ),
            SegmentSearchHit(
                segmentId = "h2",
                conversationId = "c_lunch",
                conversationTitle = "식사",
                startedAtMs = 1_700_000_100_000L,
                dayKey = "2026-12-26",
                startMs = 0L,
                endMs = 2000L,
                text = "오늘 점심은 카페에서 커피랑 샌드위치 먹자.",
                audioFilePath = null
            )
        )
        // Query uses "부동산 집 비용" which shares no exact words with "아파트/전세/잔금"
        val res = engine.answerQuestion(
            question = "부동산 집 문제로 얘기한 내용",
            candidates = hits,
            settings = DaywatchSettings(processingMode = ProcessingMode.ON_DEVICE)
        )
        assertEquals("c_home", res.citations.first().conversationId)
    }

    @Test
    fun embeddingBlobRoundTripsDeterministically() {
        val text = "갤럭시 워치 녹음 동기화 테스트"
        val orig = LocalSemanticIndex.embed(text)
        val blob = LocalSemanticIndex.embedToBlob(text)
        val restored = LocalSemanticIndex.blobToFloatArray(blob)
        val sim = LocalSemanticIndex.cosineSimilarity(orig, restored)
        assertTrue(sim > 0.999f)
    }

    @Test
    fun recentTopicsBriefingExtractsKeywords() {
        val now = System.currentTimeMillis()
        val convs = listOf(
            io.daywatch.app.data.db.ConversationWithSegments(
                conversation = io.daywatch.app.data.db.ConversationEntity(
                    id = "r1",
                    title = "전기차 충전 시장 성장",
                    startedAtMs = now,
                    endedAtMs = now + 10_000L,
                    durationMs = 10_000L,
                    dayKey = "2026-12-26",
                    hourOfDay = 0,
                    summary = "충전 시장과 전기차 보급 분석",
                    sourceDevice = "Galaxy Watch",
                    audioFilePath = null,
                    processingMode = "LOCAL_LITERT"
                ),
                segments = emptyList()
            )
        )
        val briefing = engine.buildRecentTopicsBriefing(convs)
        assertTrue(briefing != null)
        assertTrue(briefing!!.keywords.contains("전기차"))
    }
}
