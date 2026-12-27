package io.daywatch.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KoreanOutputTest {

    private val source = "텐트 예약은 이틀 안에 하기로 했어요."

    @Test
    fun wordsInOtherScriptsAreFound() {
        assertEquals("ภายใน", KoreanOutput.strayText("이틀ภายใน 텐트를 예약", source))
        assertEquals("会議", KoreanOutput.strayText("내일 会議 준비", source))
        assertEquals("скоро", KoreanOutput.strayText("скоро 발표", source))
    }

    @Test
    fun ordinaryKoreanTextIsClean() {
        val text = "Android · Wear OS 회의 – 「관리비」 14만 원, 영하 12.8℃, 3~4개 ㅎㅎ 👍 café"
        assertEquals("", KoreanOutput.strayText(text, source))
    }

    @Test
    fun scriptsSpokenInTheConversationAreAllowed() {
        assertEquals("", KoreanOutput.strayText("東京 여행 준비", "이번 여름 東京 여행을 준비하자"))
    }

    @Test
    fun aGarbledAnswerIsWrittenAgain() {
        val answers = listOf("이틀ภายใน 예약", null, "이틀 안에 예약", "부르지 않음")
        val strays = mutableListOf<String>()
        var calls = 0
        val result = KoreanOutput.firstClean(
            source = source,
            attempts = 3,
            textOf = { it: String -> it },
            onStray = { attempt, stray -> strays += "$attempt:$stray" },
            generate = { answers[it - 1].also { calls++ } }
        )
        assertEquals("이틀 안에 예약", result)
        assertEquals(3, calls)
        assertEquals(listOf("1:ภายใน"), strays)
    }

    @Test
    fun aReplyWithoutAnyKoreanIsNotUsed() {
        val english = "It seems like you might have made a mistake in your message."
        assertNull(KoreanOutput.firstClean(source, 3, { it: String -> it }) { english })
        assertEquals("An English talk may stay English", "Budget review", KoreanOutput.firstClean("Let's review the budget.", 3, { it: String -> it }) { "Budget review" })
    }

    @Test
    fun givesUpInsteadOfReturningGarbledText() {
        assertNull(KoreanOutput.firstClean(source, 3, { it: String -> it }) { "이틀ภายใน" })
    }
}
