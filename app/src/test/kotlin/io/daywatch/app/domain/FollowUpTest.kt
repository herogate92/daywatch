package io.daywatch.app.domain

import io.daywatch.app.data.db.SegmentSearchHit
import io.daywatch.app.data.settings.DaywatchSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowUpTest {

    private val engine = IntelligenceEngine()

    private fun hit(id: String, title: String, text: String) = SegmentSearchHit(
        segmentId = id, conversationId = title, conversationTitle = title, startedAtMs = 0L,
        dayKey = "2026-12-28", startMs = 0L, endMs = 1000L, text = text, audioFilePath = null
    )

    private val hits = listOf(
        hit("camp1", "캠핑 준비 통화", "텐트 대여는 하루에 4만 원이고 장작은 따로 사야 한대."),
        hit("camp2", "캠핑 준비 통화", "캠핑장은 호수 쪽 자리로 예약했어."),
        hit("book1", "독서 모임", "다음 책은 수요일까지 투표로 정하기로 했어요."),
        hit("book2", "독서 모임", "모임 장소는 2층 회의실이에요.")
    )

    private fun turn(question: String, answer: String = "답") = AskTurn(1L, question, AskAnswer(answer, emptyList()))

    private fun ask(question: String, history: List<AskTurn>) =
        runBlocking { engine.answerQuestion(question, hits, DaywatchSettings(), history = history) }

    @Test
    fun aQuestionThatPointsBackStaysOnTheSameConversation() {
        val alone = ask("그럼 장소는 어디야?", emptyList())
        assertEquals("Without history it can only match the words", "독서 모임", alone.citations.first().conversationTitle)
        val followUp = ask("그럼 장소는 어디야?", listOf(turn("캠핑 텐트 대여비가 얼마였지?")))
        assertEquals("캠핑 준비 통화", followUp.citations.first().conversationTitle)
    }

    @Test
    fun aQuestionWithNothingToSearchForUsesThePreviousOne() {
        assertTrue(ask("더 자세히 알려줄래?", emptyList()).citations.isEmpty())
        assertEquals(
            "독서 모임",
            ask("더 자세히 알려줄래?", listOf(turn("독서 모임 책은 언제까지 정해?"))).citations.first().conversationTitle
        )
    }

    @Test
    fun aNewTopicIsNotPulledBack() {
        val answer = ask("독서 모임 장소가 어디야?", listOf(turn("캠핑 텐트 대여비가 얼마였지?")))
        assertEquals("book2", answer.citations.first().segmentId)
    }

    @Test
    fun onlyPointingWordsAtTheStartCount() {
        assertTrue(FollowUp.pointsBack("그럼 언제까지야?"))
        assertTrue(FollowUp.pointsBack("거기, 몇 시에 가?"))
        assertFalse(FollowUp.pointsBack("그림 대회는 언제야?"))
        assertFalse(FollowUp.pointsBack("캠핑은 그럼 언제야?"))
    }

    @Test
    fun thePromptCarriesTheLastTwoAnswersWithoutTheirOldNumbers() {
        val prompt = FollowUp.prompt(
            question = "그럼 언제까지야?",
            history = listOf(turn("첫째"), turn("둘째", "4만 원이에요 [1], [2]."), turn("셋째", "가".repeat(500))),
            contextLines = "[1] 문장"
        )
        assertFalse(prompt.contains("첫째"))
        assertTrue(prompt.contains("둘째"))
        assertFalse(prompt.contains("[2]"))
        assertTrue(prompt.contains("가".repeat(200) + "…"))
        assertFalse(prompt.contains("가".repeat(201)))
        assertTrue(prompt.startsWith("대화 기록:\n[1] 문장\n\n"))
        assertTrue(prompt.endsWith("\n\n질문: 그럼 언제까지야?"))
    }

    @Test
    fun theSubjectSurvivesSeveralQuestionsThatPointBack() {
        val history = listOf(turn("독서 모임은 어디서 해?"), turn("캠핑 텐트 대여비가 얼마였지?"), turn("그럼 이틀이면 얼마야?"))
        assertEquals("캠핑 텐트 대여비가 얼마였지? 그럼 이틀이면 얼마야? 거기 몇 시에 가?", FollowUp.searchText("거기 몇 시에 가?", history))
        assertEquals("얼마야?", FollowUp.searchText("얼마야?", emptyList()))
    }

    @Test
    fun sentencesAroundTheLastAnswerCountAsEvidence() {
        val talk = hits + hit("camp3", "캠핑 준비 통화", "토요일 오후 두 시 입장이래.")
        val first = AskTurn(1L, "캠핑 텐트 대여비가 얼마였지?", AskAnswer("4만 원", listOf(hits[0])))
        val found = runBlocking { engine.answerQuestion("거기 언제 들어가?", talk, DaywatchSettings(), history = listOf(first)) }.citations
        assertTrue("camp3" in found.map { it.segmentId })
        assertTrue(FollowUp.nearLastAnswer(emptyList(), talk).isEmpty())
    }

    @Test
    fun aRepeatedQuestionIsLeftOutOfTheAnswer() {
        assertEquals("8만 원이야. [1]", FollowUp.answerOnly("질문: 이틀이면 얼마야?  \n답: 8만 원이야. [1]"))
        assertEquals("8만 원이야.", FollowUp.answerOnly("답변: 8만 원이야."))
        assertEquals("질문을 정리하면 두 가지예요.", FollowUp.answerOnly("질문을 정리하면 두 가지예요."))
    }

    @Test
    fun aFirstQuestionHasThePlainPrompt() {
        assertEquals("대화 기록:\n[1] 문장\n\n질문: 얼마야?", FollowUp.prompt("얼마야?", emptyList(), "[1] 문장"))
    }
}
