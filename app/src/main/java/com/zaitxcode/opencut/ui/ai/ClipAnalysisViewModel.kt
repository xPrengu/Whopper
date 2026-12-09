package com.zaitxcode.opencut.ui.ai

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.naz.whispernote.core.ModelCatalog
import com.zaitxcode.opencut.core.ai.HighlightCandidate
import com.zaitxcode.opencut.core.ai.HighlightDetector
import com.zaitxcode.opencut.core.ai.HighlightSourceRangeCalculator
import com.zaitxcode.opencut.core.ai.LocalTranscriber
import com.zaitxcode.opencut.core.ai.TranscriptionResult
import com.zaitxcode.opencut.core.ai.TranscriptionStage
import com.zaitxcode.opencut.core.editor.newProject
import com.zaitxcode.opencut.core.media.MediaKind
import com.zaitxcode.opencut.core.media.MediaProbe
import com.zaitxcode.opencut.core.model.Canvas
import com.zaitxcode.opencut.core.model.Clip
import com.zaitxcode.opencut.core.model.Material
import com.zaitxcode.opencut.core.model.MaterialKind
import com.zaitxcode.opencut.core.model.MaterialLibrary
import com.zaitxcode.opencut.core.model.Segment
import com.zaitxcode.opencut.core.model.TimeRange
import com.zaitxcode.opencut.core.model.Track
import com.zaitxcode.opencut.core.model.TrackType
import com.zaitxcode.opencut.core.model.Transform
import com.zaitxcode.opencut.core.store.ProjectStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class ClipAnalysisUiState(
    val source: Uri? = null,
    val sourceName: String = "",
    val sourcePersisted: Boolean = false,
    val modelId: String = "tiny",
    val stage: TranscriptionStage? = null,
    val progress: Int = 0,
    val busy: Boolean = false,
    val error: String? = null,
    val result: TranscriptionResult? = null,
    val candidates: List<HighlightCandidate> = emptyList(),
)

class ClipAnalysisViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(ClipAnalysisUiState())
    val state: StateFlow<ClipAnalysisUiState> = _state.asStateFlow()
    val models = ModelCatalog.models
    private val projectStore = ProjectStore(application)
    private var analysisJob: Job? = null

    fun selectSource(uri: Uri, persistablePermission: Boolean = false) {
        analysisJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            val name = runCatching {
                getApplication<Application>().contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull().orEmpty().ifBlank {
                uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Selected video"
            }
            _state.value = ClipAnalysisUiState(
                source = uri,
                sourceName = name,
                sourcePersisted = persistablePermission,
                modelId = _state.value.modelId,
            )
        }
    }

    fun selectModel(modelId: String) {
        if (models.none { it.id == modelId }) return
        _state.value = _state.value.copy(modelId = modelId, error = null)
    }

    fun analyze() {
        val source = _state.value.source ?: return
        if (_state.value.busy) return
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            val job = currentCoroutineContext()[Job]
            _state.value = _state.value.copy(
                busy = true,
                progress = 0,
                stage = TranscriptionStage.DOWNLOADING_MODEL,
                error = null,
                result = null,
                candidates = emptyList(),
            )
            try {
                val transcriber = LocalTranscriber(getApplication())
                val result = transcriber.transcribe(
                    source = source,
                    modelId = _state.value.modelId,
                    onStage = { stage, percent ->
                        _state.value = _state.value.copy(stage = stage, progress = percent)
                    },
                    isCancelled = { job?.isActive == false },
                )
                currentCoroutineContext().ensureActive()
                val highlights = withContext(Dispatchers.Default) {
                    HighlightDetector.rank(result.segments, result.durationMs)
                }
                _state.value = _state.value.copy(
                    busy = false,
                    stage = null,
                    progress = 100,
                    result = result,
                    candidates = highlights,
                    error = if (highlights.isEmpty()) {
                        "No strong highlight suggestions were found. Try a different model or video."
                    } else null,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.value = _state.value.copy(busy = false, stage = null)
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    busy = false,
                    stage = null,
                    error = e.message ?: "Analysis failed. Check the file and try again.",
                )
            }
        }
    }

    fun cancel() {
        analysisJob?.cancel()
        _state.value = _state.value.copy(busy = false, stage = null)
    }

    suspend fun createProjectFor(candidate: HighlightCandidate): String = withContext(Dispatchers.IO) {
        val selected = _state.value
        val sourceUri = selected.source ?: error("Select a video first.")
        val result = selected.result ?: error("Analyze the video first.")
        val app = getApplication<Application>()

        // The highlight was ranked against this exact decoded-audio duration.
        // Keep that valid range; do not shorten it using a second probe of a copied Uri.
        val sourceRange = HighlightSourceRangeCalculator.calculate(candidate, result.durationMs)
        val info = MediaProbe.probe(app, sourceUri)
            ?: error("Whopper could not read the selected source video.")
        require(info.kind == MediaKind.VIDEO) { "The selected file is not a video." }

        // OpenDocument grants persistable read access on supported document providers.
        // Referencing that URI avoids copying a potentially multi-gigabyte source file
        // just to create a short clip project. Fall back to an app-private copy only
        // when the provider did not grant persistable access.
        var ownedCopy: File? = null
        val materialUri = if (selected.sourcePersisted) {
            sourceUri
        } else {
            val mediaDir = File(app.filesDir, "media").apply { mkdirs() }
            val mime = app.contentResolver.getType(sourceUri).orEmpty()
            val extension = mime.substringAfter('/', "").takeIf {
                it.matches(Regex("[A-Za-z0-9]{2,5}"))
            } ?: sourceUri.lastPathSegment?.substringAfterLast('.', "")?.takeIf {
                it.matches(Regex("[A-Za-z0-9]{2,5}"))
            } ?: "mp4"
            val file = File(mediaDir, UUID.randomUUID().toString() + "." + extension)
            app.contentResolver.openInputStream(sourceUri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Could not copy the selected video into Whopper storage.")
            require(file.length() > 0L) { "The selected video could not be copied." }
            ownedCopy = file
            Uri.fromFile(file)
        }

        try {
            val materialId = UUID.randomUUID().toString()
            val materialDurationUs = maxOf(
                info.durationUs,
                result.durationMs * 1_000L,
                sourceRange.endUs,
            )
            val material = Material(
                id = materialId,
                kind = MaterialKind.VIDEO,
                path = materialUri.toString(),
                name = selected.sourceName,
                durationUs = materialDurationUs,
                width = info.displayWidth,
                height = info.displayHeight,
                frameRate = info.frameRate,
                hasAudio = info.hasAudio,
            )
            val segment = Segment(
                id = UUID.randomUUID().toString(),
                materialId = materialId,
                source = TimeRange(
                    start = sourceRange.startUs,
                    duration = sourceRange.durationUs,
                ),
                target = TimeRange(start = 0L, duration = sourceRange.durationUs),
            )
            val videoTrack = Track(
                id = UUID.randomUUID().toString(),
                type = TrackType.VIDEO,
                segments = listOf(segment),
            )

            // Transcript lines become editable text layers, aligned to the clip's timeline.
            val captionMaterials = mutableListOf<Material>()
            val clipStartMs = sourceRange.startUs / 1_000L
            val clipEndMs = sourceRange.endUs / 1_000L
            val captionSegments = result.segments.mapNotNull { spoken ->
                val clippedStart = maxOf(clipStartMs, spoken.startMs)
                val clippedEnd = minOf(clipEndMs, spoken.endMs)
                if (clippedEnd - clippedStart < 120L || spoken.text.isBlank()) return@mapNotNull null
                val captionDurationUs = (clippedEnd - clippedStart) * 1_000L
                val captionMaterialId = UUID.randomUUID().toString()
                captionMaterials += Material(
                    id = captionMaterialId,
                    kind = MaterialKind.TEXT,
                    name = spoken.text.take(24),
                    content = spoken.text.trim(),
                    durationUs = captionDurationUs,
                )
                Segment(
                    id = UUID.randomUUID().toString(),
                    materialId = captionMaterialId,
                    source = TimeRange(0L, captionDurationUs),
                    target = TimeRange(
                        start = (clippedStart - clipStartMs) * 1_000L,
                        duration = captionDurationUs,
                    ),
                    clip = Clip(transform = Transform(x = 0f, y = -0.30f)),
                )
            }
            val tracks = buildList {
                add(videoTrack)
                if (captionSegments.isNotEmpty()) {
                    add(Track(
                        id = UUID.randomUUID().toString(),
                        type = TrackType.TEXT,
                        segments = captionSegments,
                    ))
                }
            }

            val project = newProject(
                name = "Whopper clip · ${selected.sourceName.take(28)}",
                canvas = Canvas(width = 1080, height = 1920, ratio = "9:16"),
            ).copy(
                tracks = tracks,
                materials = MaterialLibrary(
                    videos = listOf(material),
                    texts = captionMaterials,
                ),
                durationUs = sourceRange.durationUs,
                updatedAt = System.currentTimeMillis(),
            )
            check(projectStore.writeProject(project)) { "Could not save the new clip project." }
            project.id
        } catch (e: Exception) {
            ownedCopy?.delete()
            throw e
        }
    }
}
