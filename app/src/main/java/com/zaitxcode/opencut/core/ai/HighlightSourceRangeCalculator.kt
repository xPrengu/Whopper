package com.zaitxcode.opencut.core.ai

/** A validated source-video range in microseconds. */
data class HighlightSourceRange(
    val startUs: Long,
    val durationUs: Long,
) {
    val endUs: Long get() = startUs + durationUs
}

/**
 * Converts the highlight timestamps to the editor's microsecond time base.
 *
 * Candidate timestamps are produced from the exact decoded-audio duration. Do not
 * clamp them using a second metadata probe of a copied file: Android containers can
 * report a different duration for the copied Uri even though the analyzed source is
 * still the same video.
 */
object HighlightSourceRangeCalculator {
    private const val MIN_EDITABLE_DURATION_MS = 100L

    fun calculate(
        candidate: HighlightCandidate,
        analyzedDurationMs: Long,
    ): HighlightSourceRange {
        require(analyzedDurationMs > 0L) { "The analyzed video duration is unavailable." }

        val startMs = candidate.startMs.coerceIn(0L, analyzedDurationMs)
        val endMs = candidate.endMs.coerceIn(startMs, analyzedDurationMs)
        val durationMs = endMs - startMs

        require(durationMs >= MIN_EDITABLE_DURATION_MS) {
            "This highlight has no usable time range. Analyze the video again and select another result."
        }

        return HighlightSourceRange(
            startUs = startMs * 1_000L,
            durationUs = durationMs * 1_000L,
        )
    }
}
