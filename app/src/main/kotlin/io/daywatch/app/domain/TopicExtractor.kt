package io.daywatch.app.domain

/**
 * Picks topic nouns out of Korean titles and summaries without a morphological analyzer.
 *
 * Particles are only peeled off when the preceding syllable allows them (을/은/이/과 follow a final
 * consonant, 를/는/가/와 follow a vowel), which keeps nouns such as "전문가", "결과" and "가을" whole.
 */
internal object TopicExtractor {

    private const val TITLE_WEIGHT = 2
    private const val SUMMARY_WEIGHT = 1

    /** A word has to be in a title, or come up at least twice, to count as a topic. */
    private const val MIN_SCORE = 2

    private enum class Before { ANY, CONSONANT, VOWEL, VOWEL_OR_RIEUL }

    private val particles: List<Pair<String, Before>> = listOf(
        "이라고" to Before.CONSONANT, "이라는" to Before.CONSONANT, "이에요" to Before.CONSONANT,
        "입니다" to Before.ANY, "이었던" to Before.CONSONANT, "이지만" to Before.CONSONANT,
        "에서" to Before.ANY, "에게" to Before.ANY, "한테" to Before.ANY, "까지" to Before.ANY,
        "부터" to Before.ANY, "보다" to Before.ANY, "처럼" to Before.ANY, "마다" to Before.ANY,
        "밖에" to Before.ANY, "조차" to Before.ANY, "이며" to Before.ANY, "이고" to Before.ANY,
        "인데" to Before.ANY, "이나" to Before.CONSONANT, "이랑" to Before.CONSONANT,
        "으로" to Before.CONSONANT, "예요" to Before.VOWEL, "라고" to Before.VOWEL, "라는" to Before.VOWEL,
        "을" to Before.CONSONANT, "은" to Before.CONSONANT, "이" to Before.CONSONANT, "과" to Before.CONSONANT,
        "를" to Before.VOWEL, "는" to Before.VOWEL, "가" to Before.VOWEL, "와" to Before.VOWEL,
        "랑" to Before.VOWEL, "로" to Before.VOWEL_OR_RIEUL,
        "의" to Before.ANY, "에" to Before.ANY, "도" to Before.ANY, "만" to Before.ANY
    )

    /** Particles that also end ordinary two-syllable nouns (회의, 휴가, 지도, 불만, 도로, 안과, 길이). */
    private val nounLikeParticles = setOf("의", "가", "도", "만", "로", "과", "이", "와")

    private val protectedEndings = listOf(
        "회의", "강의", "정의", "논의", "문의", "협의", "합의", "휴가", "주가", "추가", "난이도",
        "고양이", "어린이", "호랑이", "원숭이", "볶이", "놀이", "구이", "길이", "높이", "깊이",
        "기한", "권한", "제한", "역할", "이해", "피해", "손해", "방해", "오해", "새해", "포함", "명함"
    )

    /** 하다·되다 verbs keep the noun they are built on: "분석하기로" → "분석". */
    private val lightVerb = Regex(
        "(?:하|해|했|한|할|함|합|되|돼|됐|된|될|됨|됩|시키|시킨|시켜|시켰)" +
            "(?:기로|기|고|는|는데|며|면|면서|지|지만|자|자고|려고|려면|도록|니까|" +
            "서|야|야겠다|요|다|다고|다는|던|네요|세요|셨어요|셨습니다|습니다|니다|시다|" +
            "어요|어야|었다|었던|었고|었어요|었습니다|겠다|겠습니다|겠어요|을|은|거나|더라|" +
            "나요|까요|게|데요|죠)?$"
    )

    private val predicateEndings = listOf(
        "니다", "시다", "어요", "아요", "여요", "네요", "세요", "데요", "까요", "나요", "지요", "게요", "래요", "죠",
        "았다", "었다", "였다", "겠다", "는다", "다고", "다는", "다가", "면서", "지만", "는데", "은데", "던데",
        "어서", "아서", "려고", "으러", "으면", "다면", "었던", "았던", "어야", "아야", "도록", "든지", "거나",
        "니까", "더라", "더니", "구나", "군요", "자고", "냐고", "었고", "았고", "였고", "겠고"
    )

    /** One-syllable nouns that still say something as a topic. */
    private val shortNouns = setOf("집", "돈", "책", "앱")

    private val stopWords = setOf(
        // when
        "오늘", "내일", "어제", "모레", "그제", "이번", "지난", "다음", "저번", "지금", "이제", "아까", "나중", "요즘",
        "최근", "올해", "작년", "내년", "오전", "오후", "아침", "저녁", "새벽", "하루", "매일", "주말", "평일", "당시",
        "월요일", "화요일", "수요일", "목요일", "금요일", "토요일", "일요일", "시간", "순간", "동안", "이후", "이전",
        // who and which
        "우리", "저희", "제가", "내가", "네가", "누가", "너희", "당신", "본인", "자신", "자기", "서로", "모두", "여러분",
        "이것", "그것", "저것", "이거", "그거", "저거", "여기", "거기", "저기", "무엇", "뭔가", "누구", "어디", "언제",
        "이런", "그런", "저런", "어떤", "모든", "다른", "여러", "하나", "둘이", "가지", "번째", "사람", "부분", "경우",
        "때문", "덕분", "정도", "관련", "내용", "생각", "이야기", "얘기", "문제", "느낌", "상황", "방법", "이유", "결국",
        // connectors and adverbs
        "그리고", "하지만", "그래서", "그러나", "그런데", "근데", "그냥", "그럼", "그러면", "그러니까", "그래도", "또는",
        "혹은", "혹시", "아마", "아주", "매우", "정말", "진짜", "너무", "많이", "조금", "약간", "거의", "계속", "항상",
        "자주", "가끔", "빨리", "천천히", "바로", "먼저", "다시", "새로", "함께", "같이", "따로", "별로", "일단", "사실",
        "역시", "특히", "오히려", "아직", "이미", "벌써", "앞으로", "그대로", "제대로", "스스로", "이렇게", "그렇게",
        "어떻게", "대한", "대해", "통해", "위한", "위해", "인해", "따라", "관해", "보다", "부터", "까지", "에서", "으로",
        // verbs and adjectives left over in short forms
        "있는", "없는", "있고", "없고", "있다", "없다", "있음", "없음", "같은", "같고", "좋은", "좋고", "좋다", "좋아",
        "싫어", "많은", "작은", "새로운", "가까운", "어려운", "쉬운", "추운", "더운", "매운", "빠른", "느린", "괜찮",
        "보러", "사러", "하러", "가러", "먹고", "가고", "오고", "하고", "쓰고", "보니", "만드", "나오", "보이", "다니",
        "필요", "중요", "가능", "간단", "다양", "충분", "비슷", "따뜻", "편안", "시작", "완료", "진행", "예정", "사용",
        // words the app itself writes
        "녹음", "대화", "확인", "정리", "점검", "테스트", "구간", "음성", "저장", "기록", "설정", "탭하", "요약", "전사",
        "샘플", "언급", "논하", "결정",
        "the", "and", "for", "with", "you", "that", "this", "is", "are", "of", "to", "in", "on"
    )

    private val separators = Regex("[^0-9a-zA-Z가-힣]+")
    private val numberWithUnit = Regex("^\\d+[가-힣]*$")

    /** Topics from most to least talked about. [texts] holds title to summary, newest first. */
    fun topKeywords(texts: List<Pair<String, String>>, limit: Int): List<String> {
        val scores = LinkedHashMap<String, Int>()
        val conversations = HashMap<String, Int>()
        val display = HashMap<String, String>()

        for ((title, summary) in texts) {
            val seenHere = HashSet<String>()
            fun count(text: String, weight: Int) {
                for (noun in nounsIn(text)) {
                    val key = noun.lowercase()
                    display.putIfAbsent(key, noun)
                    scores[key] = (scores[key] ?: 0) + weight
                    if (seenHere.add(key)) conversations[key] = (conversations[key] ?: 0) + 1
                }
            }
            count(title, TITLE_WEIGHT)
            count(summary, SUMMARY_WEIGHT)
        }

        return scores.entries
            .filter { it.value >= MIN_SCORE }
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { conversations[it.key] ?: 0 }
                    .thenByDescending { it.value }
            )
            .take(limit)
            .map { display.getValue(it.key) }
    }

    internal fun nounsIn(text: String): List<String> =
        text.split(separators).mapNotNull { toNoun(it) }

    internal fun toNoun(token: String): String? {
        if (token.isEmpty() || numberWithUnit.matches(token)) return null
        if (token.none { it in '가'..'힣' }) return token.takeIf { it.length >= 2 && it.lowercase() !in stopWords }

        var word = token
        repeat(3) {
            if (word in stopWords) return null
            if (protectedEndings.any { word.endsWith(it) }) return word

            lightVerb.find(word)?.let { match ->
                val stem = word.substring(0, match.range.first)
                when {
                    stem.length >= 2 -> return stem.takeIf { it !in stopWords }
                    // "제한", "북한" are nouns; "말했습니다", "정하기로" are not
                    match.value.length >= 2 -> return null
                }
            }

            val hit = particles.firstOrNull { (particle, before) ->
                word.length > particle.length && word.endsWith(particle) &&
                    fits(word[word.length - particle.length - 1], before)
            }
            if (hit == null) {
                return word.takeIf { w -> isNounShaped(w) }
            }
            val stem = word.dropLast(hit.first.length)
            if (stem.length == 1) {
                if (stem in shortNouns) return stem
                return word.takeIf { hit.first in nounLikeParticles && it.length >= 2 }
            }
            word = stem
        }
        return word.takeIf { it !in stopWords && isNounShaped(it) }
    }

    private fun isNounShaped(word: String): Boolean {
        if (word.length < 2) return word in shortNouns
        // "는" after a final consonant is a verb form (먹는, 읽는), never a particle
        if (word.endsWith("는")) return false
        return predicateEndings.none { word.endsWith(it) }
    }

    private fun fits(previous: Char, before: Before): Boolean {
        if (previous !in '가'..'힣') return true
        val finalConsonant = (previous - '가') % 28
        return when (before) {
            Before.ANY -> true
            Before.CONSONANT -> finalConsonant != 0
            Before.VOWEL -> finalConsonant == 0
            Before.VOWEL_OR_RIEUL -> finalConsonant == 0 || finalConsonant == 8
        }
    }
}
