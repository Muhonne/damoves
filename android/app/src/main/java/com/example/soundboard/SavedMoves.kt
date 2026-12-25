package com.example.soundboard

import android.content.Context
import android.net.Uri
import android.media.*
import java.io.File
import java.nio.ByteBuffer

object SavedMoves {
    fun load(context: Context): List<Move> = context.getSharedPreferences("imports", Context.MODE_PRIVATE)
        .all.mapNotNull { (id, name) ->
            val file = File(context.filesDir, "$id.mp4")
            if (file.exists() && name is String) Move(name, 0, Uri.fromFile(file).toString()) else null
        }

    fun delete(context: Context, uri: String): Boolean {
        val id = importedMoveId(uri) ?: return false
        val preferences = context.getSharedPreferences("imports", Context.MODE_PRIVATE)
        if (!preferences.contains(id)) return false
        val deleted = File(context.filesDir, "$id.mp4").delete()
        if (deleted) preferences.edit().remove(id).apply()
        return deleted
    }

    // Stream-copy at sync boundaries: no codec dependency or loss of quality.
    fun save(context: Context, uri: Uri, name: String, startMs: Int, endMs: Int) {
        val id = java.util.UUID.randomUUID().toString()
        val file = File(context.filesDir, "$id.mp4")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, uri, null)
            val output = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = output
            val tracks = mutableMapOf<Int, Int>()
            var maxBufferSize = 2 * 1024 * 1024
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    tracks[i] = output.addTrack(format)
                    extractor.selectTrack(i)
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        val size = format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                        if (size > maxBufferSize) maxBufferSize = size
                    }
                }
            }
            require(tracks.isNotEmpty()) { "No supported video tracks" }
            val metadata = MediaMetadataRetriever()
            try {
                metadata.setDataSource(context, uri)
                metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?.let { output.setOrientationHint(it) }
            } finally { metadata.release() }
            extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val base = extractor.sampleTime.coerceAtLeast(0)
            output.start()
            val buffer = ByteBuffer.allocate(maxBufferSize.coerceAtMost(8 * 1024 * 1024))
            val info = MediaCodec.BufferInfo()
            var samples = 0
            while (extractor.sampleTrackIndex >= 0 && extractor.sampleTime < endMs * 1000L) {
                val sampleTime = extractor.sampleTime
                if (sampleTime < base) {
                    extractor.advance()
                    continue
                }
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.set(0, size, sampleTime - base,
                    if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                output.writeSampleData(tracks.getValue(extractor.sampleTrackIndex), buffer, info)
                samples++
                extractor.advance()
            }
            require(samples > 0) { "Empty selection" }
            output.stop()
            check(context.getSharedPreferences("imports", Context.MODE_PRIVATE).edit().putString(id, name).commit())
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally {
            extractor.release()
            muxer?.release()
        }
    }
}

// Imported clips are only ever written as "<id>.mp4" inside the app's own files directory.
internal fun importedMoveId(uri: String): String? {
    val fileName = uri.substringAfterLast('/', "")
    if (!fileName.endsWith(".mp4")) return null
    return fileName.removeSuffix(".mp4").takeIf { it.isNotEmpty() }
}
