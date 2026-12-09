package com.zaitxcode.opencut.core.ai

import android.content.Context
import android.net.Uri
import app.naz.whispernote.core.AudioDecoder
import app.naz.whispernote.core.ModelManager
import app.naz.whispernote.core.WhisperEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class TranscriptSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class TranscriptionResult(
    val durationMs: Long,
    val detectedLanguage: String,
    val modelId: String,
    val segments: List<TranscriptSegment>,
)

enum class TranscriptionStage {
    PREPARING_AUDIO,
    DOWNLOADING_MODEL,
    TRANSCRIBING,
}

/** Local Whisper transcription. Only the first selected-model download needs internet. */
class LocalTranscriber(context: Context) {
    private val appContext = context.applicationContext
    private val modelManager = ModelManager(appContext)
    private val audioDecoder = AudioDecoder(appContext)

    val availableModels get() = modelManager.models
    var preferredModel: String
        get() = modelManager.preferredModel
        set(value) { modelManager.preferredModel = value }

    suspend fun transcribe(
        source: Uri,
        modelId: String = preferredModel,
        language: String = "auto",
        onStage: (TranscriptionStage, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): TranscriptionResult = withContext(Dispatchers.IO) {
        val cancellationCheck = isCancelled
        coroutineContext.ensureActive()
        check(!cancellationCheck()) { "Analysis cancelled." }

        val modelFile = modelManager.file(modelId)
        if (!modelManager.ready(modelId)) {
            onStage(TranscriptionStage.DOWNLOADING_MODEL, 0)
            modelManager.download(modelId) { percent ->
                onStage(TranscriptionStage.DOWNLOADING_MODEL, percent.coerceIn(0, 100))
            }
        }

        coroutineContext.ensureActive()
        check(!cancellationCheck()) { "Analysis cancelled." }

        val pcm = File(appContext.cacheDir, "whopper_audio_" + UUID.randomUUID().toString() + ".f32")
        try {
            onStage(TranscriptionStage.PREPARING_AUDIO, 0)
            val durationMs = audioDecoder.decode(
                uri = source,
                output = pcm,
                cancelled = cancellationCheck,
            )
            coroutineContext.ensureActive()
            check(!cancellationCheck()) { "Analysis cancelled." }

            val output = mutableListOf<TranscriptSegment>()
            var detectedLanguage = language
            val engine = WhisperEngine()
            try {
                engine.load(modelFile.absolutePath)
                onStage(TranscriptionStage.TRANSCRIBING, 0)
                withContext(Dispatchers.Default) {
                    detectedLanguage = engine.transcribe(
                        model = modelFile.absolutePath,
                        pcm = pcm.absolutePath,
                        resumeMs = 0L,
                        language = language,
                        listener = object : WhisperEngine.Listener {
                            override fun onProgress(progress: Int) {
                                onStage(TranscriptionStage.TRANSCRIBING, progress.coerceIn(0, 100))
                            }

                            override fun onSegment(start: Long, end: Long, text: String) {
                                if (end > start && text.isNotBlank()) {
                                    output += TranscriptSegment(start, end, text.trim())
                                }
                            }

                            override fun onLanguage(language: String) {
                                detectedLanguage = language
                            }

                            override fun isCancelled(): Boolean = cancellationCheck()
                        },
                        vadModel = if (modelManager.skipSilence && modelManager.vadReady) {
                            modelManager.vadFile.absolutePath
                        } else {
                            ""
                        },
                    )
                }
                onStage(TranscriptionStage.TRANSCRIBING, 100)
            } finally {
                engine.unload()
            }

            TranscriptionResult(
                durationMs = durationMs,
                detectedLanguage = detectedLanguage,
                modelId = modelId,
                segments = output.sortedBy { it.startMs },
            )
        } finally {
            pcm.delete()
        }
    }
}
