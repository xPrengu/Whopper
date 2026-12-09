package com.zaitxcode.opencut.core.ai

import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class HighlightCandidate(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val score: Int,
    val transcript: String,
    val reasons: List<String>,
) {
    val durationMs: Long get() = endMs - startMs
}

/**
 * Offline highlight ranking. This is a transparent heuristic ranker, not a
 * claim that a model understands the video's full visual context.
 */
object HighlightDetector {
    private val hookTerms = setOf(
        "actually", "imagine", "listen", "look", "mistake", "never",
        "secret", "truth", "unbelievable", "watch", "why", "what", "if",
        "how", "here's", "heres", "impossible", "nobody", "everyone",
    )
    private val energyTerms = setOf(
        "amazing", "angry", "crazy", "destroyed", "excellent", "funny",
        "insane", "laugh", "laughed", "laughing", "love", "mad", "no",
        "perfect", "ridiculous", "shocking", "terrible", "wow",
    )
    private val directTerms = setOf("you", "your", "you're", "we", "our", "i")

    fun rank(
        segments: List<TranscriptSegment>,
        durationMs: Long,
        targetSeconds: List<Int> = listOf(30, 45, 60),
        maxResults: Int = 8,
    ): List<HighlightCandidate> {
        if (durationMs <= 0 || segments.isEmpty() || maxResults <= 0) return emptyList()
        val clean = segments.filter { it.endMs > it.startMs && it.text.isNotBlank() }.sortedBy { it.startMs }
        if (clean.isEmpty()) return emptyList()

        val durations = targetSeconds.filter { it > 0 && it * 1000L <= durationMs }.distinct().sorted()
            .ifEmpty { listOf((min(30_000L, durationMs) / 1000L).toInt()).filter { it > 0 } }

        val candidates = mutableListOf<HighlightCandidate>()
        for (seconds in durations) {
            val windowMs = seconds * 1000L
            var start = 0L
            while (start + windowMs <= durationMs) {
                val end = start + windowMs
                val inWindow = clean.filter { it.endMs > start && it.startMs < end }
                val text = inWindow.joinToString(" ") { it.text }
                val words = tokenize(text)
                if (words.size >= 12) {
                    val scored = scoreWindow(start, end, words, inWindow, text)
                    if (scored.first >= 18) {
                        candidates += HighlightCandidate(
                            id = UUID.randomUUID().toString(),
                            startMs = start,
                            endMs = end,
                            score = scored.first,
                            transcript = text.take(260),
                            reasons = scored.second,
                        )
                    }
                }
                start += 5_000L
            }
        }

        val selected = mutableListOf<HighlightCandidate>()
        for (candidate in candidates.sortedByDescending { it.score }) {
            val overlaps = selected.any { existing ->
                val intersection = max(0L, min(existing.endMs, candidate.endMs) - max(existing.startMs, candidate.startMs))
                intersection.toDouble() / min(existing.durationMs, candidate.durationMs).coerceAtLeast(1L) > 0.55
            }
            if (!overlaps) selected += candidate
            if (selected.size >= maxResults) break
        }
        return selected
    }

    private fun scoreWindow(
        startMs: Long,
        endMs: Long,
        words: List<String>,
        segments: List<TranscriptSegment>,
        fullText: String,
    ): Pair<Int, List<String>> {
        val seconds = (endMs - startMs) / 1000.0
        val speechRate = words.size / seconds
        val density = when {
            speechRate < 0.55 || speechRate > 5.8 -> 0.0
            speechRate in 1.8..3.6 -> 1.0
            speechRate < 1.8 -> (speechRate - 0.55) / 1.25
            else -> (5.8 - speechRate) / 2.2
        }.coerceIn(0.0, 1.0)

        val openingTokens = segments.filter { it.startMs < startMs + 4_000L && it.endMs > startMs }
            .flatMap { tokenize(it.text) }
        val hook = (openingTokens.count { it in hookTerms } / 2.0).coerceIn(0.0, 1.0)

        val lowerWords = words.map { it.lowercase(Locale.ROOT).trim('?', '!', '.', ',', ':', ';', '"', '\'') }
        val curiosityMarks = fullText.count { it == '?' || it == '!' }
        val questionTerms = lowerWords.count { it in setOf("why", "how", "what", "when", "where", "really") }
        val curiosity = ((curiosityMarks + questionTerms) / 5.0).coerceIn(0.0, 1.0)

        val energy = (lowerWords.count { it in energyTerms } / 4.0).coerceIn(0.0, 1.0)
        val direct = (lowerWords.count { it in directTerms } / 7.0).coerceIn(0.0, 1.0)

        val lastText = segments.lastOrNull()?.text?.trim().orEmpty()
        val completeEnding = if (
            lastText.endsWith(".") || lastText.endsWith("?") ||
            lastText.endsWith("!") || lastText.endsWith("…")
        ) 1.0 else 0.35

        val first = segments.firstOrNull()
        val last = segments.lastOrNull()
        val openingCoverage = if (first != null) {
            (1.0 - abs(first.startMs - startMs).toDouble() / 7_000.0).coerceIn(0.0, 1.0)
        } else 0.0
        val closingCoverage = if (last != null) {
            (1.0 - abs(endMs - last.endMs).toDouble() / 7_000.0).coerceIn(0.0, 1.0)
        } else 0.0
        val boundary = (openingCoverage + closingCoverage) / 2.0

        val total = (
            density * 28.0 + hook * 20.0 + curiosity * 16.0 +
            energy * 14.0 + direct * 8.0 + completeEnding * 8.0 + boundary * 6.0
        ).toInt().coerceIn(0, 100)

        val reasons = buildList {
            if (hook >= 0.5) add("Strong opening")
            if (curiosity >= 0.4) add("Curiosity or questions")
            if (energy >= 0.5) add("Expressive moment")
            if (density >= 0.65) add("Good speech pace")
            if (completeEnding >= 0.9) add("Clean ending")
            if (direct >= 0.45) add("Direct audience address")
        }.take(3)

        return total to reasons.ifEmpty { listOf("Speech activity") }
    }

    private fun tokenize(text: String): List<String> =
        Regex("[\\p{L}\\p{N}']+").findAll(text).map { it.value.lowercase(Locale.ROOT) }.toList()
}
