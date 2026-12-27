package io.daywatch.app.domain

import android.content.Context
import io.daywatch.app.data.db.ConversationWithSegments
import io.daywatch.app.data.db.DailySummaryEntity
import io.daywatch.app.data.db.SegmentSearchHit
import io.daywatch.app.data.settings.DaywatchSettings
import io.daywatch.app.data.settings.ProcessingMode
import io.daywatch.app.domain.local.LocalLiteRtEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ConversationDigest(
    val title: String,
    val summary: String,
    val keyPoints: List<String>,
    val todos: List<String>,
    val createNote: Boolean
)

data class RecentTopicsBriefing(
    val headline: String,
    val keywords: List<String>,
    val conversationCount: Int,
    val daySpanLabel: String
)

data class AskAnswer(
    val answer: String,
    val citations: List<SegmentSearchHit>
)

class IntelligenceEngine(private val context: Context? = null) {

    private companion object {
        const val MAX_CITATIONS = 6
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun summarizeConversation(
        segments: List<TranscribedSegment>,
        startedAtMs: Long,
        settings: DaywatchSettings
    ): ConversationDigest {
        val transcriptText = segments.joinToString("\n") { it.text }.trim()
        if (transcriptText.isBlank()) {
            return ConversationDigest(
                title = "${formatHourLabel(startedAtMs)} 녹음",
                summary = "녹음된 대화가 저장되었습니다.",
                keyPoints = emptyList(),
                todos = emptyList(),
                createNote = false
            )
        }

        if (settings.processingMode == ProcessingMode.LOCAL_LITERT &&
            context != null &&
            settings.localModelPath.isNotBlank()
        ) {
            val localDigest = LocalLiteRtEngine.summarize(
                context = context,
                transcript = transcriptText,
                modelPath = settings.localModelPath,
                useGpu = settings.localModelUseGpu,
                enableAudio = settings.localModelSupportsAudio
            )
            if (localDigest != null) return localDigest
        }

        if (settings.processingMode == ProcessingMode.SERVER_API && settings.llmApiKey.isNotBlank()) {
            val remote = runCatching { summarizeViaLlm(transcriptText, settings) }.getOrNull()
            if (remote != null) return remote
        }

        return summarizeOnDevice(segments, startedAtMs)
    }

    suspend fun generateDailyBriefing(
        dayKey: String,
        dayConversations: List<ConversationWithSegments>,
        settings: DaywatchSettings
    ): DailySummaryEntity? {
        if (dayConversations.isEmpty()) return null
        val totalDuration = dayConversations.sumOf { it.conversation.durationMs }
        val timeFmt = SimpleDateFormat("HH:mm", Locale.KOREA)
        val block = dayConversations.sortedBy { it.conversation.startedAtMs }.joinToString("\n") { c ->
            "- [${timeFmt.format(Date(c.conversation.startedAtMs))}] ${c.conversation.title}: ${c.conversation.summary}"
        }

        var summaryText: String? = null
        var highlights: List<String> = emptyList()

        if (settings.processingMode == ProcessingMode.LOCAL_LITERT &&
            context != null &&
            settings.localModelPath.isNotBlank()
        ) {
            val localRes = LocalLiteRtEngine.summarizeDay(
                context = context,
                dayKey = dayKey,
                conversationsBlock = block,
                modelPath = settings.localModelPath,
                useGpu = settings.localModelUseGpu,
                enableAudio = settings.localModelSupportsAudio
            )
            if (localRes != null) {
                summaryText = localRes.first
                highlights = localRes.second
            }
        }

        if (summaryText == null &&
            settings.processingMode == ProcessingMode.SERVER_API &&
            settings.llmApiKey.isNotBlank()
        ) {
            val remote = runCatching { summarizeDayViaLlm(dayKey, block, settings) }.getOrNull()
            if (remote != null) {
                summaryText = remote.first
                highlights = remote.second
            }
        }

        if (summaryText == null) {
            val titles = dayConversations.map { it.conversation.title }
            val minutes = (totalDuration / 60_000L).coerceAtLeast(1L)
            summaryText = "오늘 ${dayConversations.size}개의 대화(약 ${minutes}분)가 기록되었어요. " +
                "주요 주제는 ${titles.take(2).joinToString(", ")}입니다."
            highlights = dayConversations.take(3).map {
                val timeStr = timeFmt.format(Date(it.conversation.startedAtMs))
                "$timeStr · ${it.conversation.title}"
            }
        }

        return DailySummaryEntity(
            dayKey = dayKey,
            summary = summaryText,
            highlightsJoined = highlights.joinToString("\n"),
            conversationCount = dayConversations.size,
            totalDurationMs = totalDuration,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun buildRecentTopicsBriefing(conversations: List<ConversationWithSegments>): RecentTopicsBriefing? {
        if (conversations.isEmpty()) return null
        val cutoff = System.currentTimeMillis() - 7L * 86_400_000L
        val recent = conversations.filter { it.conversation.startedAtMs >= cutoff }
            .ifEmpty { conversations.take(8) }

        val topKeywords = TopicExtractor.topKeywords(
            texts = recent.sortedByDescending { it.conversation.startedAtMs }
                .map { it.conversation.title to it.conversation.summary },
            limit = 5
        )

        val distinctDays = recent.map { it.conversation.dayKey }.distinct().size
        val headline = if (topKeywords.isNotEmpty()) {
            "최근 ${distinctDays}일 동안 ${topKeywords.take(3).joinToString(" · ")} 이야기가 자주 나왔어요."
        } else {
            "최근 ${distinctDays}일 동안 ${recent.size}건의 대화를 기록했어요."
        }

        return RecentTopicsBriefing(
            headline = headline,
            keywords = topKeywords,
            conversationCount = recent.size,
            daySpanLabel = "최근 7일"
        )
    }

    suspend fun answerQuestion(
        question: String,
        candidates: List<SegmentSearchHit>,
        settings: DaywatchSettings,
        precomputedVectors: Map<String, FloatArray> = emptyMap(),
        history: List<AskTurn> = emptyList()
    ): AskAnswer {
        if (candidates.isEmpty()) {
            return AskAnswer(
                answer = "선택한 기간에 해당하는 대화 기록이 아직 없어요.",
                citations = emptyList()
            )
        }

        val ranked = rankForQuestion(question, history, candidates, precomputedVectors)

        if (settings.processingMode == ProcessingMode.LOCAL_LITERT &&
            context != null &&
            settings.localModelPath.isNotBlank() &&
            ranked.isNotEmpty()
        ) {
            val localAns = LocalLiteRtEngine.answerQuestion(
                context = context,
                question = question,
                history = history,
                citations = ranked,
                modelPath = settings.localModelPath,
                useGpu = settings.localModelUseGpu,
                enableAudio = settings.localModelSupportsAudio
            )
            if (localAns != null) {
                return AskAnswer(answer = localAns, citations = ranked)
            }
        }

        if (settings.processingMode == ProcessingMode.SERVER_API && settings.llmApiKey.isNotBlank()) {
            val remote = runCatching { answerViaLlm(question, history, ranked, settings) }.getOrNull()
            if (remote != null) return remote
        }

        if (ranked.isEmpty()) {
            return AskAnswer(
                answer = "질문과 관련된 문장을 찾지 못했어요. 날짜 범위를 넓히거나 다른 표현으로 물어보세요.",
                citations = emptyList()
            )
        }

        val top = ranked.first()
        val timeText = SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(top.startedAtMs))
        val answer = buildString {
            append("「${top.conversationTitle}」 ($timeText) 대화에서 가장 관련 깊은 내용을 찾았어요:\n\n")
            ranked.take(3).forEach { hit ->
                append("• \"${hit.text}\"\n")
            }
        }.trim()

        return AskAnswer(answer = answer, citations = ranked.take(4))
    }

    private suspend fun summarizeViaLlm(
        transcript: String,
        settings: DaywatchSettings
    ): ConversationDigest = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("model", settings.llmModel)
            put("response_format", buildJsonObject { put("type", "json_object") })
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put(
                                "content",
                                "당신은 하루지기(Daywatch) 한국어 대화 정리 비서입니다. " +
                                    "JSON 형식으로만 응답하세요: " +
                                    "{\"title\": string(15자 이내 제목), \"summary\": string(1~2문장 요약), " +
                                    "\"keyPoints\": string[], \"todos\": string[], \"createNote\": boolean}."
                            )
                        }
                    )
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", transcript)
                        }
                    )
                }
            )
        }.toString()

        val raw = extractJsonObject(postChatCompletion(payload, settings))
        val obj = json.parseToJsonElement(raw).jsonObject
        val title = obj["title"]?.jsonPrimitive?.content?.trim().orEmpty().ifEmpty { "새로운 대화" }
        val summary = obj["summary"]?.jsonPrimitive?.content?.trim().orEmpty()
        val keyPoints = (obj["keyPoints"] as? JsonArray)?.mapNotNull {
            it.jsonPrimitive.content.trim().takeIf { s -> s.isNotEmpty() }
        }.orEmpty()
        val todos = (obj["todos"] as? JsonArray)?.mapNotNull {
            it.jsonPrimitive.content.trim().takeIf { s -> s.isNotEmpty() }
        }.orEmpty()
        val createNote = obj["createNote"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
            ?: (keyPoints.isNotEmpty() || todos.isNotEmpty())

        ConversationDigest(title, summary, keyPoints, todos, createNote)
    }

    private suspend fun summarizeDayViaLlm(
        dayKey: String,
        block: String,
        settings: DaywatchSettings
    ): Pair<String, List<String>> = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("model", settings.llmModel)
            put("response_format", buildJsonObject { put("type", "json_object") })
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put(
                                "content",
                                "JSON 객체 하나만 응답하세요: " +
                                    "{\"summary\": \"2문장 이내 하루 돌아보기\", \"highlights\": [\"핵심1\", \"핵심2\"]}"
                            )
                        }
                    )
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", "${dayKey}의 대화:\n$block")
                        }
                    )
                }
            )
        }.toString()

        val raw = extractJsonObject(postChatCompletion(payload, settings))
        val obj = json.parseToJsonElement(raw).jsonObject
        val summary = obj["summary"]?.jsonPrimitive?.content?.trim().orEmpty()
        val highlights = (obj["highlights"] as? JsonArray)?.mapNotNull {
            it.jsonPrimitive.content.trim().takeIf { s -> s.isNotEmpty() }
        }.orEmpty().take(3)
        if (summary.isBlank()) error("Empty daily summary")
        summary to highlights
    }

    private suspend fun answerViaLlm(
        question: String,
        history: List<AskTurn>,
        citations: List<SegmentSearchHit>,
        settings: DaywatchSettings
    ): AskAnswer = withContext(Dispatchers.IO) {
        val contextLines = citations.mapIndexed { index, hit ->
            val timeStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(Date(hit.startedAtMs))
            "[${index + 1}] (${hit.conversationTitle}, $timeStr): ${hit.text}"
        }.joinToString("\n")

        val payload = buildJsonObject {
            put("model", settings.llmModel)
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put(
                                "content",
                                "제공된 대화 발췌문만을 근거로 한국어로 간결하고 정확하게 답하세요. " +
                                    "추측하지 말고, 근거 번호 [1] 등을 함께 언급하세요."
                            )
                        }
                    )
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", FollowUp.prompt(question, history, contextLines))
                        }
                    )
                }
            )
        }.toString()

        val answer = postChatCompletion(payload, settings)
        AskAnswer(answer = answer, citations = citations)
    }

    private fun postChatCompletion(jsonBody: String, settings: DaywatchSettings): String {
        val baseUrl = settings.llmBaseUrl.trimEnd('/')
        val request = Request.Builder()
            .url("$baseUrl/chat/completions")
            .header("Authorization", "Bearer ${settings.llmApiKey}")
            .post(jsonBody.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("LLM HTTP ${response.code}")
            val body = response.body?.string() ?: error("Empty LLM response")
            val root = json.parseToJsonElement(body).jsonObject
            return root["choices"]?.jsonArray?.firstOrNull()
                ?.let { it as? JsonObject }
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.content?.trim()
                ?: error("Malformed LLM response")
        }
    }

    private fun extractJsonObject(raw: String): String {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else raw
    }

    private fun summarizeOnDevice(
        segments: List<TranscribedSegment>,
        startedAtMs: Long
    ): ConversationDigest {
        val lines = segments.map { it.text.trim() }.filter { it.isNotEmpty() }
        val firstMeaningful = lines.firstOrNull { !it.startsWith("음성 구간") && !it.startsWith("녹음된 대화") }
        val title = if (firstMeaningful != null) {
            firstMeaningful.take(22).let { if (firstMeaningful.length > 22) "$it…" else it }
        } else {
            "${formatHourLabel(startedAtMs)} 녹음"
        }

        val todoKeywords = listOf(
            "해야", "하자", "할 일", "내일", "까지", "보내", "확인", "예약", "준비", "정리", "공유", "일정", "todo"
        )
        val todos = lines.filter { line ->
            todoKeywords.any { kw -> line.contains(kw, ignoreCase = true) }
        }.distinct().take(4)

        val keyPoints = lines
            .filter { !it.startsWith("음성 구간") && !it.startsWith("녹음된 대화") }
            .take(3)

        val summary = when {
            keyPoints.isNotEmpty() -> keyPoints.take(2).joinToString(" ")
            else -> lines.firstOrNull().orEmpty()
        }

        val shouldCreateNote = keyPoints.size >= 2 || todos.isNotEmpty()
        return ConversationDigest(
            title = title,
            summary = summary,
            keyPoints = keyPoints,
            todos = todos,
            createNote = shouldCreateNote
        )
    }

    /** Up to six sentences to answer from. A follow-up also finds sentences through the question before it. */
    private fun rankForQuestion(
        question: String,
        history: List<AskTurn>,
        candidates: List<SegmentSearchHit>,
        vectors: Map<String, FloatArray>
    ): List<SegmentSearchHit> {
        val own = rankSegmentsSemantically(question, candidates, vectors)
        if (history.isEmpty()) return own.take(MAX_CITATIONS)
        val together = rankSegmentsSemantically(FollowUp.searchText(question, history), candidates, vectors)
        val ordered = if (own.isEmpty() || FollowUp.pointsBack(question)) {
            together.take(3) + FollowUp.nearLastAnswer(history, candidates).take(3) + own.take(2)
        } else {
            own.take(4) + together.take(2)
        }
        return ordered.distinctBy { it.segmentId }.take(MAX_CITATIONS)
    }

    internal fun rankSegmentsSemantically(
        question: String,
        candidates: List<SegmentSearchHit>,
        precomputedVectors: Map<String, FloatArray> = emptyMap()
    ): List<SegmentSearchHit> {
        val queryVec = LocalSemanticIndex.embed(question)
        val scored = candidates.mapNotNull { hit ->
            val combinedText = "${hit.conversationTitle} ${hit.text}"
            val candVec = precomputedVectors[hit.segmentId] ?: LocalSemanticIndex.embed(combinedText)
            val score = LocalSemanticIndex.hybridScore(question, queryVec, combinedText, candVec)
            if (score >= 0.12f) hit to score else null
        }

        return scored
            .sortedWith(
                compareByDescending<Pair<SegmentSearchHit, Float>> { it.second }
                    .thenByDescending { it.first.startedAtMs }
            )
            .map { it.first }
    }

    private fun formatHourLabel(epochMs: Long): String {
        return SimpleDateFormat("a h시", Locale.KOREA).format(Date(epochMs))
    }
}
