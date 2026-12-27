package io.daywatch.app.domain

/**
 * Catches words in other scripts that a small language model sometimes slips into Korean text,
 * such as "이틀ภายใน 예약을".
 */
internal object KoreanOutput {
    const val MAX_REPORTED_CHARS = 40

    private val expectedScripts = setOf(
        Character.UnicodeScript.HANGUL,
        Character.UnicodeScript.LATIN,
        Character.UnicodeScript.COMMON,
        Character.UnicodeScript.INHERITED
    )

    /** Characters of [text] in a script that neither Korean writing nor [source] uses. */
    fun strayText(text: String, source: String): String {
        val allowed = expectedScripts + scriptsIn(source)
        return buildString {
            text.codePoints().forEach { if (Character.UnicodeScript.of(it) !in allowed) appendCodePoint(it) }
        }
    }

    /** True when Korean text was asked for and [text] has none, such as an English reply to a Korean question. */
    fun lacksKorean(text: String, source: String): Boolean =
        Character.UnicodeScript.HANGUL in scriptsIn(source) && Character.UnicodeScript.HANGUL !in scriptsIn(text)

    /**
     * Calls [generate] until its text is clean, at most [attempts] times. Returns null when no attempt
     * was usable, so the caller can fall back instead of saving a garbled result.
     */
    inline fun <T : Any> firstClean(
        source: String,
        attempts: Int,
        textOf: (T) -> String,
        onStray: (attempt: Int, stray: String) -> Unit = { _, _ -> },
        generate: (attempt: Int) -> T?
    ): T? {
        for (attempt in 1..attempts) {
            val result = generate(attempt) ?: continue
            val text = textOf(result)
            val stray = if (lacksKorean(text, source)) text.take(MAX_REPORTED_CHARS) else strayText(text, source)
            if (stray.isEmpty()) return result
            onStray(attempt, stray)
        }
        return null
    }

    private fun scriptsIn(text: String): Set<Character.UnicodeScript> {
        val scripts = HashSet<Character.UnicodeScript>()
        text.codePoints().forEach { scripts += Character.UnicodeScript.of(it) }
        return scripts
    }
}
