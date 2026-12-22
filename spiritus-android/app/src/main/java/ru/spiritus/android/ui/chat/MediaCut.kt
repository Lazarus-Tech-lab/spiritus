package ru.spiritus.android.ui.chat

import java.io.File

/** Вырезать отрезок записанного голосового/кружка без перекодирования. */
internal fun cutMediaFile(source: File, startUs: Long, endUs: Long, dest: File): File {
    val extractor = android.media.MediaExtractor()
    val muxer = android.media.MediaMuxer(dest.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        extractor.setDataSource(source.absolutePath)
        val trackMap = mutableMapOf<Int, Int>()
        var haveVideo = false
        var haveAudio = false
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: continue
            when {
                mime.startsWith("video") && !haveVideo -> {
                    trackMap[i] = muxer.addTrack(format)
                    haveVideo = true
                }
                mime.startsWith("audio") && !haveAudio -> {
                    trackMap[i] = muxer.addTrack(format)
                    haveAudio = true
                }
            }
        }
        if (trackMap.isEmpty()) return source
        muxer.start()
        for ((index, _) in trackMap) extractor.selectTrack(index)
        extractor.seekTo(startUs, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val buffer = java.nio.ByteBuffer.allocate(1024 * 1024)
        while (true) {
            val trackIndex = extractor.sampleTrackIndex
            if (trackIndex < 0) break
            val muxTrack = trackMap[trackIndex]
            if (muxTrack == null) {
                extractor.advance()
                continue
            }
            val ptsUs = extractor.sampleTime
            if (ptsUs > endUs) break
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            if (ptsUs >= startUs) {
                muxer.writeSampleData(muxTrack, buffer, android.media.MediaCodec.BufferInfo().apply {
                    offset = 0
                    this.size = size
                    presentationTimeUs = ptsUs - startUs
                    flags = if (extractor.sampleFlags and android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) {
                        android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                })
            }
            extractor.advance()
        }
        muxer.stop()
        return if (dest.exists() && dest.length() > 0) dest else source
    } catch (e: Exception) {
        return source
    } finally {
        runCatching { muxer.release() }
        runCatching { extractor.release() }
    }
}
