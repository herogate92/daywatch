package io.daywatch.app.domain.local

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import io.daywatch.app.data.db.SegmentSearchHit
import io.daywatch.app.domain.AskTurn
import io.daywatch.app.domain.ConversationDigest
import io.daywatch.app.domain.FollowUp
import io.daywatch.app.domain.KoreanOutput
import io.daywatch.app.domain.TranscribedSegment
import io.daywatch.app.shared.WavUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Runs on-device LLM and multimodal audio inference directly inside Daywatch
 * via Google's LiteRT-LM (`litertlm-android`) without sending data to external servers.
 */
object LocalLiteRtEngine {
    private const val TAG = "DaywatchLiteRt"
    private const val MAX_WRITING_ATTEMPTS = 3
    private const val KOREAN_ONLY = " 모든 내용은 한글로 된 한국어로만 쓰고, 대화에 나오지 않은 다른 나라 글자는 쓰지 마세요."
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    private var activeEngine: Engine? = null
    private var activeKey: String? = null
    @Volatile
    private var gpuBlockedOnDevice: Boolean = false

    private fun getOrCreateEngine(
        context: Context,
        modelPath: String,
        useGpu: Boolean,
        enableAudio: Boolean
    ): Engine {
        val file = File(modelPath)
        require(file.exists() && file.length() > 1_000_000L) {
            "로컬 모델 파일을 찾을 수 없습니다: $modelPath"
        }

        val effectiveGpu = useGpu && !gpuBlockedOnDevice
        val desiredKey = "$modelPath|gpu=$effectiveGpu|audio=$enableAudio"
        val current = activeEngine
        if (current != null && activeKey == desiredKey && current.isInitialized()) {
            return current
        }

        runCatching { current?.close() }
        activeEngine = null
        activeKey = null

        val backend = if (effectiveGpu) Backend.GPU() else Backend.CPU()
        val config = EngineConfig(
            modelPath = file.absolutePath,
            backend = backend,
            audioBackend = if (enableAudio) Backend.CPU() else null,
            maxNumTokens = 2048,
            cacheDir = context.cacheDir.absolutePath
        )

        return try {
            Engine(config).apply { initialize() }.also {
                activeEngine = it
                activeKey = desiredKey
            }
        } catch (gpuError: Throwable) {
            if (!effectiveGpu) throw gpuError
            Log.w(TAG, "GPU init failed, falling back to CPU", gpuError)
            gpuBlockedOnDevice = true
            val cpuConfig = EngineConfig(
                modelPath = file.absolutePath,
                backend = Backend.CPU(),
                audioBackend = if (enableAudio) Backend.CPU() else null,
                maxNumTokens = 2048,
                cacheDir = context.cacheDir.absolutePath
            )
            Engine(cpuConfig).apply { initialize() }.also {
                activeEngine = it
                activeKey = "$modelPath|gpu=false|audio=$enableAudio"
            }
        }
    }

    private inline fun <T> executeWithFallback(
        context: Context,
        modelPath: String,
        useGpu: Boolean,
        enableAudio: Boolean,
        block: (Engine) -> T
    ): T {
        val engine = getOrCreateEngine(context, modelPath, useGpu, enableAudio)
        return try {
            block(engine)
        } catch (err: Throwable) {
            if (useGpu && !gpuBlockedOnDevice) {
                Log.w(TAG, "GPU inference failed (${err.message}); retrying on CPU", err)
                gpuBlockedOnDevice = true
                runCatching { activeEngine?.close() }
                activeEngine = null
                activeKey = null
                val cpuEngine = getOrCreateEngine(context, modelPath, useGpu = false, enableAudio = enableAudio)
                block(cpuEngine)
            } else {
                throw err
            }
        }
    }

    suspend fun transcribeAudio(
        context: Context,
        wavFile: File,
        modelPath: String,
        useGpu: Boolean
    ): List<TranscribedSegment>? = withContext(Dispatchers.IO) {
        if (!wavFile.exists() || wavFile.length() <= 44L || modelPath.isBlank()) return@withContext null
        mutex.withLock {
            runCatching {
                val slices = sliceWavByVadOr25s(context, wavFile)
                try {
                    executeWithFallback(context, modelPath, useGpu, enableAudio = true) { engine ->
                        val resultSegments = mutableListOf<TranscribedSegment>()
                        for ((sliceOffsetMs, sliceFile, sliceDurationMs) in slices) {
                            val convConfig = ConversationConfig(
                                systemInstruction = Contents.of(
                                    "You are an accurate Korean/English speech transcriber. Output only spoken sentences in natural Korean, one sentence per line, without commentary."
                                ),
                                thinkingConfig = ThinkingConfig(false)
                            )
                            val responseText = engine.createConversation(convConfig).use { conv ->
                                val prompt = Contents.of(
                                    Content.AudioFile(sliceFile.absolutePath),
                                    Content.Text("이 음성 파일의 대화 내용을 한국어 문장 단위로 줄바꿈해서 전사해 주세요.")
                                )
                                extractText(conv.sendMessage(prompt))
                            }
                            val lines = responseText.lines()
                                .map { it.trim().removePrefix("- ").removePrefix("• ") }
                                .filter { it.isNotBlank() }
                            if (lines.isEmpty()) continue

                            val step = (sliceDurationMs / lines.size).coerceAtLeast(800L)
                            lines.forEachIndexed { idx, line ->
                                val start = sliceOffsetMs + idx * step
                                val end = (sliceOffsetMs + (idx + 1) * step).coerceAtMost(sliceOffsetMs + sliceDurationMs)
                                resultSegments.add(TranscribedSegment(startMs = start, endMs = end, text = line))
                            }
                        }
                        resultSegments.takeIf { it.isNotEmpty() }
                    }
                } finally {
                    slices.forEach { (_, file, _) ->
                        if (file.absolutePath != wavFile.absolutePath) file.delete()
                    }
                }
            }.onFailure {
                Log.w(TAG, "Local audio transcription failed", it)
            }.getOrNull()
        }
    }

    private data class WavSlice(
        val offsetMs: Long,
        val file: File,
        val durationMs: Long
    )

    private fun sliceWavByVadOr25s(context: Context, wavFile: File): List<WavSlice> {
        val vadClips = runCatching {
            LocalSherpaSttEngine.extractSpeechClips(context, wavFile)
        }.getOrNull()
        if (!vadClips.isNullOrEmpty()) {
            val cacheDir = File(context.cacheDir, "audio_slices").apply { mkdirs() }
            return vadClips.mapIndexed { idx, clip ->
                val outFile = File(cacheDir, "${wavFile.nameWithoutExtension}_vad$idx.wav")
                val pcmBytes = clip.samples.size * 2L
                outFile.outputStream().use { out ->
                    out.write(WavUtils.createHeaderBytes(pcmBytes))
                    val bb = java.nio.ByteBuffer.allocate(clip.samples.size * 2)
                        .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    for (s in clip.samples) {
                        val clamped = (s * 32767.0f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        bb.putShort(clamped.toShort())
                    }
                    out.write(bb.array())
                }
                WavSlice(
                    offsetMs = clip.startMs,
                    file = outFile,
                    durationMs = (clip.endMs - clip.startMs).coerceAtLeast(800L)
                )
            }
        }
        return sliceWavInto25sChunks(context, wavFile)
    }

    private fun sliceWavInto25sChunks(context: Context, wavFile: File): List<WavSlice> {
        val headerSize = 44
        val totalPcmBytes = (wavFile.length() - headerSize).coerceAtLeast(0L)
        val bytesPerSecond = 16000L * 2L
        val maxSliceBytes = 25L * bytesPerSecond
        if (totalPcmBytes <= maxSliceBytes) {
            return listOf(WavSlice(0L, wavFile, WavUtils.estimateDurationMs(wavFile).coerceAtLeast(1000L)))
        }

        val slices = mutableListOf<WavSlice>()
        val cacheDir = File(context.cacheDir, "audio_slices").apply { mkdirs() }
        wavFile.inputStream().use { input ->
            input.skip(headerSize.toLong())
            var offsetBytes = 0L
            var index = 0
            val copyBuf = ByteArray(16 * 1024)
            while (offsetBytes < totalPcmBytes) {
                val chunkBytes = minOf(maxSliceBytes, totalPcmBytes - offsetBytes)
                val outFile = File(cacheDir, "${wavFile.nameWithoutExtension}_s$index.wav")
                outFile.outputStream().use { out ->
                    out.write(WavUtils.createHeaderBytes(chunkBytes))
                    var remaining = chunkBytes
                    while (remaining > 0) {
                        val toRead = minOf(copyBuf.size.toLong(), remaining).toInt()
                        val read = input.read(copyBuf, 0, toRead)
                        if (read <= 0) break
                        out.write(copyBuf, 0, read)
                        remaining -= read
                    }
                }
                val offsetMs = (offsetBytes * 1000L) / bytesPerSecond
                val durMs = ((chunkBytes * 1000L) / bytesPerSecond).coerceAtLeast(1000L)
                slices.add(WavSlice(offsetMs, outFile, durMs))
                offsetBytes += chunkBytes
                index++
            }
        }
        return slices
    }

    suspend fun summarize(
        context: Context,
        transcript: String,
        modelPath: String,
        useGpu: Boolean,
        enableAudio: Boolean
    ): ConversationDigest? = withContext(Dispatchers.IO) {
        if (transcript.isBlank() || modelPath.isBlank()) return@withContext null
        mutex.withLock {
            runCatching {
                executeWithFallback(context, modelPath, useGpu, enableAudio) { engine ->
                    val instruction = "당신은 하루지기(Daywatch) 한국어 대화 정리 AI입니다. 반드시 JSON 객체 하나만 출력하세요. " +
                        "스키마: {\"title\":\"15자 이내 제목\",\"summary\":\"1~2문장 요약\",\"keyPoints\":[\"핵심1\"],\"todos\":[\"할일1\"],\"createNote\":true}" + KOREAN_ONLY
                    writeKorean(
                        engine = engine,
                        instruction = instruction,
                        prompt = "다음 대화를 정리해 주세요:\n\n${transcript.take(3000)}",
                        source = transcript,
                        textOf = { (listOf(it.title, it.summary) + it.keyPoints + it.todos).joinToString("\n") },
                        parse = ::parseDigestJson
                    )
                }
            }.onFailure {
                Log.w(TAG, "Local summarization failed", it)
            }.getOrNull()
        }
    }

    suspend fun summarizeDay(
        context: Context,
        dayKey: String,
        conversationsBlock: String,
        modelPath: String,
        useGpu: Boolean,
        enableAudio: Boolean
    ): Pair<String, List<String>>? = withContext(Dispatchers.IO) {
        if (conversationsBlock.isBlank() || modelPath.isBlank()) return@withContext null
        mutex.withLock {
            runCatching {
                executeWithFallback(context, modelPath, useGpu, enableAudio) { engine ->
                    val instruction = "당신은 하루지기(Daywatch) 하루 돌아보기 AI입니다. 반드시 JSON 객체 하나만 출력하세요. " +
                        "스키마: {\"summary\":\"2문장 이내 하루 총평\",\"highlights\":[\"핵심 주제1\",\"핵심 주제2\"]}" + KOREAN_ONLY
                    writeKorean(
                        engine = engine,
                        instruction = instruction,
                        prompt = "${dayKey}의 대화 기록:\n\n${conversationsBlock.take(3000)}",
                        source = conversationsBlock,
                        textOf = { (summary, highlights) -> (listOf(summary) + highlights).joinToString("\n") },
                        parse = ::parseDayJson
                    )
                }
            }.onFailure {
                Log.w(TAG, "Local daily summary failed", it)
            }.getOrNull()
        }
    }

    suspend fun answerQuestion(
        context: Context,
        question: String,
        history: List<AskTurn>,
        citations: List<SegmentSearchHit>,
        modelPath: String,
        useGpu: Boolean,
        enableAudio: Boolean
    ): String? = withContext(Dispatchers.IO) {
        if (citations.isEmpty() || modelPath.isBlank()) return@withContext null
        mutex.withLock {
            runCatching {
                executeWithFallback(context, modelPath, useGpu, enableAudio) { engine ->
                    val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA)
                    val contextLines = citations.mapIndexed { idx, hit ->
                        "[${idx + 1}] (${hit.conversationTitle}, ${timeFmt.format(Date(hit.startedAtMs))}): ${hit.text}"
                    }.joinToString("\n")

                    val prompt = FollowUp.prompt(question, history, contextLines)
                    writeKorean(
                        engine = engine,
                        instruction = "제공된 대화 발췌문만을 근거로 한국어로 간결하게 답하세요. " +
                            "근거 번호 [1] 등을 함께 표시하세요." +
                            (if (history.isEmpty()) "" else FollowUp.INSTRUCTION) + KOREAN_ONLY,
                        prompt = prompt,
                        source = prompt,
                        textOf = { it },
                        parse = { raw -> FollowUp.answerOnly(raw).takeIf { it.isNotEmpty() } }
                    )
                }
            }.onFailure {
                Log.w(TAG, "Local Q&A failed", it)
            }.getOrNull()
        }
    }

    suspend fun runSanityCheck(
        context: Context,
        modelPath: String,
        useGpu: Boolean,
        enableAudio: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                executeWithFallback(context, modelPath, useGpu, enableAudio) { engine ->
                    val convConfig = ConversationConfig(thinkingConfig = ThinkingConfig(false))
                    engine.createConversation(convConfig).use { conv ->
                        extractText(conv.sendMessage("한 문장으로 인사해 주세요.")).trim()
                    }
                }
            }.onSuccess { reply ->
                Log.i(TAG, "SanityCheck success: $reply")
            }.onFailure { err ->
                Log.e(TAG, "SanityCheck failed", err)
            }
        }
    }

    fun release() {
        runCatching { activeEngine?.close() }
        activeEngine = null
        activeKey = null
    }

    /** Asks the model for Korean text, again if words in another script slipped in, or null if they stay. */
    private fun <T : Any> writeKorean(
        engine: Engine,
        instruction: String,
        prompt: String,
        source: String,
        textOf: (T) -> String,
        parse: (String) -> T?
    ): T? = KoreanOutput.firstClean(
        source = source,
        attempts = MAX_WRITING_ATTEMPTS,
        textOf = textOf,
        onStray = { attempt, stray -> Log.w(TAG, "Attempt $attempt has text in another script: $stray") }
    ) { attempt ->
        val config = ConversationConfig(
            systemInstruction = Contents.of(instruction),
            // Each attempt has its own seed, so a retry does not repeat the same text
            samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.4, seed = attempt),
            thinkingConfig = ThinkingConfig(false)
        )
        val raw = engine.createConversation(config).use { conv -> extractText(conv.sendMessage(prompt)) }
        runCatching { parse(raw) }
            .onFailure { Log.w(TAG, "Attempt $attempt was not valid JSON", it) }
            .getOrNull()
    }

    private fun extractText(message: Message): String {
        val textParts = message.contents.contents.mapNotNull { part ->
            (part as? Content.Text)?.text
        }
        return textParts.joinToString("")
            .replace(Regex("<think>[\\s\\S]*?</think>"), "")
            .trim()
    }

    private fun parseDayJson(raw: String): Pair<String, List<String>>? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject
        val summary = obj["summary"]?.jsonPrimitive?.content?.trim().orEmpty()
        val highlights = (obj["highlights"] as? JsonArray)?.mapNotNull {
            it.jsonPrimitive.content.trim().takeIf { s -> s.isNotEmpty() }
        }.orEmpty().take(3)
        return if (summary.isBlank()) null else summary to highlights
    }

    private fun parseDigestJson(raw: String): ConversationDigest? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject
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
        return ConversationDigest(title, summary, keyPoints, todos, createNote)
    }
}
