package io.daywatch.app.domain

/** What the recording worker is doing. Work that is only queued has no step yet. */
enum class ProcessingStep(val label: String) {
    PREPARING("녹음 파일을 여는 중"),
    TRANSCRIBING("말소리를 글로 옮기는 중"),
    SUMMARIZING("요약과 할 일을 정리하는 중"),
    SAVING("저장하는 중")
}

/** One recording in the queue. [percent] is only known while speech is being transcribed. */
data class ProcessingItem(
    val isRunning: Boolean,
    val step: ProcessingStep? = null,
    val percent: Int? = null
)

/** What the home screen shows while recordings are being processed. */
data class ProcessingOverview(
    val label: String,
    val percent: Int?,
    val waitingCount: Int
) {
    companion object {
        /** Null when nothing is queued, so the card disappears. */
        fun of(items: List<ProcessingItem>): ProcessingOverview? {
            if (items.isEmpty()) return null
            // The speech and summary models handle one recording at a time, so show the furthest one
            val current = items.filter { it.isRunning }
                .maxWithOrNull(compareBy({ it.step?.ordinal ?: -1 }, { it.percent ?: -1 }))
            return ProcessingOverview(
                label = current?.let { it.step ?: ProcessingStep.PREPARING }?.label ?: "정리할 차례를 기다리는 중",
                percent = current?.percent,
                waitingCount = if (current == null) items.size else items.size - 1
            )
        }
    }
}
