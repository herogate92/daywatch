package io.daywatch.app.domain

import io.daywatch.app.data.db.SegmentSearchHit
import kotlin.math.abs

/** One question and its answer in the current chain of questions. */
data class AskTurn(
    val id: Long,
    val question: String,
    val answer: AskAnswer
)

/** Lets a question such as "그럼 언제까지야?" build on the ones before it. */
internal object FollowUp {
    /** Added to the instruction for a question that follows others, or small models repeat the last answer. */
    const val INSTRUCTION = " 마지막 질문에만 답하고, 앞 문답에서 수량이나 기간이 바뀌면 계산해서 답하세요."
    private const val TURNS_IN_PROMPT = 2
    private const val MAX_ANSWER_CHARS = 200
    private val CITATION_NUMBER = Regex("""\s*\[\d+]""")
    private val REPEATED_QUESTION = Regex("""^\s*질문\s*:[^\n]*\n\s*""")
    private val ANSWER_LABEL = Regex("""^\s*답변?\s*:\s*""")
    private val POINTING_WORDS = setOf(
        "그", "그럼", "그러면", "그래서", "그리고", "그런데", "근데", "그때", "그날", "그거", "그건", "그게", "그걸",
        "그것", "그것도", "그곳", "거기", "거기서", "거긴", "그중", "이거", "이건", "또", "왜", "그분", "그쪽"
    )

    /** True when [question] points back at something said before instead of naming it. */
    fun pointsBack(question: String): Boolean =
        question.trim().split(Regex("""[\s,.?!]+""")).firstOrNull() in POINTING_WORDS

    /**
     * The text to search with. Goes back to the last question that named its subject, so the subject is not
     * lost when several questions in a row only point back.
     */
    fun searchText(question: String, history: List<AskTurn>): String {
        val earlier = history.map { it.question }
        val subject = earlier.indexOfLast { !pointsBack(it) }.coerceAtLeast(0)
        return (earlier.drop(subject) + question).joinToString(" ")
    }

    /**
     * The sentences spoken around the one that answered the last question. "거기 몇 시에 들어가?" shares no word
     * with "두 시 입장으로 예약했어요", so searching by words alone would miss it.
     */
    fun nearLastAnswer(history: List<AskTurn>, candidates: List<SegmentSearchHit>): List<SegmentSearchHit> {
        val cited = history.lastOrNull()?.answer?.citations?.firstOrNull() ?: return emptyList()
        return candidates.filter { it.conversationId == cited.conversationId }
            .sortedBy { abs(it.startMs - cited.startMs) }
    }

    /**
     * The user part of the prompt. The question comes last, small models lose it in front of the records.
     * Citation numbers of old answers are dropped, they would point to new lines.
     */
    fun prompt(question: String, history: List<AskTurn>, contextLines: String): String = buildString {
        append("대화 기록:\n$contextLines\n\n")
        val recent = history.takeLast(TURNS_IN_PROMPT)
        if (recent.isNotEmpty()) {
            append("앞서 나눈 문답 (질문의 뜻을 알기 위한 참고용):\n")
            recent.forEach { turn ->
                append("- 질문: ${turn.question}\n")
                append("  답: ${shorten(turn.answer.answer)}\n")
            }
            append("\n")
        }
        append("질문: $question")
    }

    /** Removes the "질문: … 답:" that small models copy from the layout of [prompt]. */
    fun answerOnly(raw: String): String =
        raw.trim().replace(REPEATED_QUESTION, "").replace(ANSWER_LABEL, "").trim()

    private fun shorten(answer: String): String {
        val plain = answer.replace(CITATION_NUMBER, "").replace(Regex("""\s+"""), " ").trim()
        return if (plain.length > MAX_ANSWER_CHARS) plain.take(MAX_ANSWER_CHARS) + "…" else plain
    }
}
