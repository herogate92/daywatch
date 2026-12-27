package io.daywatch.app.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.sqrt

/**
 * Pure-Kotlin on-device semantic vector indexer for Korean/English transcripts.
 * Encodes text into a 256-dim L2-normalized vector combining:
 * - word stems (Korean particle-stripped)
 * - syllable character 2-grams & 3-grams
 * - semantic topic/synonym concept clusters so queries match even without exact words
 *
 * Stored compactly in Room (`segment_embeddings`) with zero native library conflicts.
 */
object LocalSemanticIndex {
    const val VECTOR_DIM = 256

    private val koreanParticles = listOf(
        "에서는", "으로는", "에게는", "한테는", "까지는", "부터는",
        "에서", "으로", "에게", "한테", "까지", "부터", "처럼", "보다", "라고", "이라고",
        "은", "는", "이", "가", "을", "를", "에", "의", "도", "로", "와", "과", "만"
    )

    // Topic/concept expansion clusters to bridge synonymous Korean queries
    private val conceptClusters: List<Pair<String, List<String>>> = listOf(
        "concept:housing" to listOf("집", "부동산", "아파트", "거실", "관리비", "주차", "전세", "월세", "계약", "잔금", "등기부", "남향", "채광", "도보", "역"),
        "concept:schedule" to listOf("일정", "회의", "미팅", "약속", "날짜", "시간", "마감", "금요일", "월요일", "화요일", "수요일", "목요일", "토요일", "일요일", "내일", "오늘", "주말", "오전", "오후", "출시"),
        "concept:money" to listOf("돈", "가격", "비용", "얼마", "만원", "원", "결제", "요금", "예산", "월세", "관리비", "무료", "할인", "정산", "비용"),
        "concept:todo" to listOf("할일", "해야", "하자", "확인", "보내", "공유", "준비", "예약", "연락", "정리", "완료", "체크", "점검", "테스트", "마무리"),
        "concept:commerce" to listOf("배달", "퀵", "커머스", "주문", "배송", "슈퍼마켓", "장보", "온라인", "아이스크림", "기사", "앱", "즉시"),
        "concept:watch_tech" to listOf("워치", "갤럭시", "녹음", "전사", "로컬", "블루투스", "연결", "전송", "동기화", "mcp", "브리지", "wifi", "암호", "보안", "wear", "android"),
        "concept:health" to listOf("건강", "심박", "수면", "잠", "걸음", "운동", "병원", "약", "피곤", "컨디션"),
        "concept:food" to listOf("밥", "점심", "저녁", "아침", "식사", "메뉴", "카페", "커피", "김치찌개", "맛집", "음식")
    )

    fun embedToBlob(text: String): ByteArray {
        val vec = embed(text)
        val bb = ByteBuffer.allocate(VECTOR_DIM * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in vec) bb.putFloat(v)
        return bb.array()
    }

    fun blobToFloatArray(blob: ByteArray): FloatArray {
        if (blob.size < VECTOR_DIM * 4) return FloatArray(VECTOR_DIM)
        val bb = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(VECTOR_DIM) { bb.float }
    }

    fun embed(text: String): FloatArray {
        val vec = FloatArray(VECTOR_DIM)
        val normalized = text.lowercase(Locale.KOREA)
            .replace(Regex("[^0-9a-z가-힣\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isEmpty()) return vec

        val rawTokens = normalized.split(" ").filter { it.isNotBlank() }
        for (raw in rawTokens) {
            val stem = stripKoreanParticle(raw)
            // Exact word & stem features get higher weight
            addHashed(vec, "w:$raw", 2.0f)
            if (stem != raw && stem.length >= 2) {
                addHashed(vec, "s:$stem", 1.8f)
            }
            // Character n-grams capture Korean morphology & compound nouns
            if (stem.length >= 2) {
                for (i in 0..stem.length - 2) {
                    addHashed(vec, "c2:${stem.substring(i, i + 2)}", 0.8f)
                }
            }
            if (stem.length >= 3) {
                for (i in 0..stem.length - 3) {
                    addHashed(vec, "c3:${stem.substring(i, i + 3)}", 1.1f)
                }
            }
        }

        // Concept cluster boosts enable matching semantically related sentences with different wording
        for ((clusterKey, keywords) in conceptClusters) {
            var hits = 0
            for (kw in keywords) {
                if (normalized.contains(kw)) {
                    hits++
                }
            }
            if (hits > 0) {
                val boost = (5.0f + (hits - 1) * 1.5f).coerceAtMost(9.5f)
                addHashed(vec, clusterKey, boost)
            }
        }

        // L2-normalize
        var sumSq = 0.0f
        for (v in vec) sumSq += v * v
        if (sumSq > 1e-8f) {
            val invNorm = 1.0f / sqrt(sumSq)
            for (i in vec.indices) vec[i] *= invNorm
        }
        return vec
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot
    }

    fun hybridScore(query: String, queryVec: FloatArray, candidateText: String, candidateVec: FloatArray): Float {
        val cosine = cosineSimilarity(queryVec, candidateVec).coerceAtLeast(0f)
        val qTokens = query.lowercase(Locale.KOREA)
            .split(Regex("[\\s,.?!\"'()]+"))
            .map { stripKoreanParticle(it.trim()) }
            .filter { it.length >= 2 }

        var lexical = 0f
        if (qTokens.isNotEmpty()) {
            val hay = candidateText.lowercase(Locale.KOREA)
            var matched = 0f
            for (tok in qTokens) {
                if (hay.contains(tok)) matched += 1.0f
                else if (tok.length >= 3 && hay.contains(tok.take(tok.length - 1))) matched += 0.5f
            }
            lexical = matched / qTokens.size.toFloat()
        }

        return cosine * 0.62f + lexical * 0.38f
    }

    private fun stripKoreanParticle(token: String): String {
        for (p in koreanParticles) {
            if (token.length > p.length + 1 && token.endsWith(p)) {
                return token.removeSuffix(p)
            }
        }
        return token
    }

    private fun addHashed(vec: FloatArray, feature: String, weight: Float) {
        val h = feature.hashCode()
        val idx = (h and 0x7fffffff) % VECTOR_DIM
        val sign = if ((h and 1) == 0) 1.0f else -1.0f
        vec[idx] += sign * weight
    }
}
