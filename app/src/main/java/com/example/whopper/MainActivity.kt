package com.example.whopper

import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.whopper.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val pickVideo = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Some document providers do not support persistent access.
            }

            showVideoDetails(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnNewProject.setOnClickListener {
            pickVideo.launch(arrayOf("video/*"))
        }
    }

    private fun showVideoDetails(uri: Uri) {
        binding.videoPreviewCard.visibility = View.VISIBLE
        binding.videoFileName.text = "Loading video information..."
        binding.videoDuration.text = "Duration: Checking..."
        binding.videoFileSize.text = "File size: Checking..."
        binding.videoThumbnail.setImageResource(
            android.R.drawable.ic_menu_report_image
        )

        Thread {
            var fileName = "Selected video"
            var fileSize: Long? = null
            var durationMs: Long? = null
            var thumbnail: Bitmap? = null

            // Read the display name and file size from the selected document.
            try {
                contentResolver.query(
                    uri,
                    arrayOf(
                        OpenableColumns.DISPLAY_NAME,
                        OpenableColumns.SIZE
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(
                            OpenableColumns.DISPLAY_NAME
                        )
                        val sizeIndex = cursor.getColumnIndex(
                            OpenableColumns.SIZE
                        )

                        if (nameIndex >= 0) {
                            fileName = cursor.getString(nameIndex) ?: fileName
                        }
                        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                            fileSize = cursor.getLong(sizeIndex)
                        }
                    }
                }
            } catch (_: Exception) {
                // Keep fallback values if the document provider omits metadata.
            }

            // Read the thumbnail and the normal duration metadata.
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(this, uri)

                durationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION
                )?.toLongOrNull()?.takeIf { it > 0L }

                thumbnail = retriever.getFrameAtTime(
                    1_000_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
            } catch (_: Exception) {
                // The extractor below will try a second way to read duration.
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }

            // Some files report a missing or zero duration through the retriever.
            // MediaExtractor can expose the duration from the audio/video track format.
            if (durationMs == null) {
                durationMs = readDurationWithExtractor(uri)
            }

            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    binding.videoFileName.text = fileName
                    binding.videoDuration.text =
                        "Duration: ${formatDuration(durationMs)}"
                    binding.videoFileSize.text =
                        "File size: ${formatFileSize(fileSize)}"

                    if (thumbnail != null) {
                        binding.videoThumbnail.setImageBitmap(thumbnail)
                    }
                }
            }
        }.start()
    }

    private fun readDurationWithExtractor(uri: Uri): Long? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(this, uri, null)

            var audioFallbackUs: Long? = null

            for (trackIndex in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(trackIndex)
                if (!format.containsKey(MediaFormat.KEY_DURATION)) {
                    continue
                }

                val durationUs = try {
                    format.getLong(MediaFormat.KEY_DURATION)
                } catch (_: Exception) {
                    0L
                }

                if (durationUs <= 0L) {
                    continue
                }

                val mime = if (format.containsKey(MediaFormat.KEY_MIME)) {
                    format.getString(MediaFormat.KEY_MIME)
                } else {
                    null
                }

                // Prefer the video track's duration when available.
                if (mime?.startsWith("video/") == true) {
                    return durationUs / 1_000L // microseconds to milliseconds
                }

                if (audioFallbackUs == null) {
                    audioFallbackUs = durationUs
                }
            }

            return audioFallbackUs?.div(1_000L)
        } catch (_: Exception) {
            return null
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun formatDuration(milliseconds: Long?): String {
        if (milliseconds == null || milliseconds <= 0L) {
            return "Unavailable"
        }

        val totalSeconds = milliseconds / 1_000L
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L

        return if (hours > 0L) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%d:%02d", minutes, seconds)
        }
    }

    private fun formatFileSize(bytes: Long?): String {
        if (bytes == null || bytes < 0L) {
            return "Unknown"
        }

        return when {
            bytes < 1_024L -> "$bytes B"
            bytes < 1_048_576L -> String.format("%.1f KB", bytes / 1_024.0)
            else -> String.format("%.2f MB", bytes / 1_048_576.0)
        }
    }
}
