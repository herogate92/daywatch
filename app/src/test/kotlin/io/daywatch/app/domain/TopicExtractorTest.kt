package io.daywatch.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicExtractorTest {

    private fun nouns(text: String) = TopicExtractor.nounsIn(text)

    @Test
    fun particlesArePeeledOff() {
        assertEquals(listOf("관리비", "계약", "조건"), nouns("관리비와 계약 조건을"))
        assertEquals(listOf("집"), nouns("집을"))
        assertEquals(listOf("회사", "프로젝트", "사무실"), nouns("회사에서는 프로젝트가 사무실까지도"))
        assertEquals(listOf("거리"), nouns("거리이며"))
    }

    @Test
    fun nounsThatLookLikeParticlesStayWhole() {
        val words = listOf(
            "회의", "주간회의", "전문가", "평가", "여름휴가", "결과", "효과", "가을", "마을",
            "지도", "도로", "불만", "아이", "고양이", "떡볶이", "권한", "제한", "역할"
        )
        assertEquals(words, words.map { TopicExtractor.toNoun(it) })
    }

    @Test
    fun verbsTimesAndFillersAreDropped() {
        val words = listOf(
            "했습니다", "있습니다", "먹었어요", "좋은", "먹는", "말했습니다", "정하기로", "보러", "그런데",
            "9시", "6분", "14만", "2026", "내일까지", "금요일까지", "오후", "녹음", "확인하기로"
        )
        words.forEach { assertNull(it, TopicExtractor.toNoun(it)) }
    }

    @Test
    fun verbalNounsKeepTheirNoun() {
        assertEquals("분석", TopicExtractor.toNoun("분석했습니다"))
        assertEquals("예약", TopicExtractor.toNoun("예약하기로"))
        assertEquals("출시", TopicExtractor.toNoun("출시되는"))
    }

    @Test
    fun sampleRecordsGiveRealTopics() {
        val keywords = TopicExtractor.topKeywords(
            listOf(
                "오후 9시 녹음" to "녹음된 대화가 저장되었습니다.",
                "집을 보러 다닌 날" to
                    "채광이 좋고 역에서 도보 6분 거리이며, 관리비와 계약 조건을 내일까지 다시 확인하기로 했습니다.",
                "Android · Wear OS 출시 일정 회의" to
                    "갤럭시 워치 단독 녹음 기능과 로컬 MCP 읽기 전용 연결을 이번 주 금요일까지 점검하기로 했습니다."
            ),
            limit = 5
        )
        assertEquals("집", keywords.first())
        assertTrue(keywords.containsAll(listOf("출시", "일정")) || keywords.contains("Android"))
        listOf("집을", "했습니다", "9시", "오후", "보러").forEach { assertTrue(it, it !in keywords) }
    }

    @Test
    fun topicsSharedByMoreConversationsComeFirst() {
        val keywords = TopicExtractor.topKeywords(
            listOf(
                "이사 준비" to "이사 비용을 비교했습니다. 이사 업체를 골랐습니다.",
                "점심 메뉴" to "커피 가격이 올랐습니다.",
                "카페 창업" to "커피 원두를 골랐습니다."
            ),
            limit = 2
        )
        assertEquals(listOf("커피", "이사"), keywords)
    }
}
