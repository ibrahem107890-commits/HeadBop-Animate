package com.example.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.model.AudioTrackState
import com.example.model.StageRenderParams
import com.example.render.ChromaStageRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

object StudioMediaExporter {

    private const val VIDEO_WIDTH = 720
    private const val VIDEO_HEIGHT = 1280
    private const val VIDEO_FPS = 30
    private const val VIDEO_BITRATE = 4_000_000

    suspend fun exportPngSnapshot(
        context: Context,
        params: StageRenderParams,
    ): Pair<Uri, String> = withContext(Dispatchers.IO) {
        val bmp = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        ChromaStageRenderer.drawStage(canvas, bmp.width.toFloat(), bmp.height.toFloat(), params)

        val fileName = "headbop_${System.currentTimeMillis()}.png"
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val cacheFile = File(exportDir, fileName)
        FileOutputStream(cacheFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()

        val galleryUri = savePngToMediaStore(context, cacheFile, fileName)
            ?: FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheFile)

        galleryUri to fileName
    }

    suspend fun exportVideo(
        context: Context,
        baseParams: StageRenderParams,
        audioTrack: AudioTrackState?,
        durationSec: Float = 8f,
        onProgress: (Float, String) -> Unit,
    ): Pair<Uri, String> = withContext(Dispatchers.IO) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val fileName = "headbop_chroma_${System.currentTimeMillis()}.mp4"
        val outFile = File(exportDir, fileName)

        val actualDurationSec = if (audioTrack != null && audioTrack.durationMs > 1000L) {
            min(12f, audioTrack.durationMs / 1000f).coerceAtLeast(4f)
        } else {
            durationSec
        }
        val totalFrames = (actualDurationSec * VIDEO_FPS).toInt().coerceAtLeast(60)

        onProgress(0.05f, "Preparing video encoder...")

        // Pre-transcode audio to AAC temp track if user uploaded MP3/MP4 and not muted
        val aacTempFile = if (audioTrack != null && !audioTrack.isMuted) {
            onProgress(0.10f, "Preparing audio track...")
            prepareAacAudioFile(context, audioTrack.uri, (actualDurationSec * 1_000_000L).toLong())
        } else null

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_WIDTH, VIDEO_HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        encoder.start()

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var muxerStarted = false
        var wroteVideoSamples = 0
        var wroteAudioSamples = 0
        var encodedFrameCounter = 0L

        var audioExtractor: MediaExtractor? = null
        var audioFormatFromTemp: MediaFormat? = null
        if (aacTempFile != null && aacTempFile.exists() && aacTempFile.length() > 0L) {
            val ext = MediaExtractor()
            try {
                ext.setDataSource(aacTempFile.absolutePath)
                for (i in 0 until ext.trackCount) {
                    val fmt = ext.getTrackFormat(i)
                    if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                        ext.selectTrack(i)
                        audioFormatFromTemp = fmt
                        audioExtractor = ext
                        break
                    }
                }
                if (audioExtractor == null) {
                    ext.release()
                }
            } catch (_: Exception) {
                try { ext.release() } catch (_: Exception) {}
                audioExtractor = null
                audioFormatFromTemp = null
            }
        }

        val bufferInfo = MediaCodec.BufferInfo()
        val beatsPerSec = baseParams.bpm / 60f

        fun drainVideoEncoder(endOfStream: Boolean) {
            if (endOfStream) {
                encoder.signalEndOfInputStream()
            }
            var idleRetries = 0
            while (true) {
                val timeoutUs = if (endOfStream) 10_000L else 2_000L
                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!endOfStream) break
                    idleRetries++
                    if (idleRetries >= 250) break
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!muxerStarted) {
                        videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                        if (audioFormatFromTemp != null) {
                            audioTrackIndex = muxer.addTrack(audioFormatFromTemp!!)
                        }
                        muxer.start()
                        muxerStarted = true
                    }
                } else if (outIdx >= 0) {
                    idleRetries = 0
                    val encoded = encoder.getOutputBuffer(outIdx)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (encoded != null && bufferInfo.size > 0 && !isConfig) {
                        if (!muxerStarted) {
                            videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                            if (audioFormatFromTemp != null) {
                                audioTrackIndex = muxer.addTrack(audioFormatFromTemp!!)
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                        encoded.position(bufferInfo.offset)
                        encoded.limit(bufferInfo.offset + bufferInfo.size)
                        bufferInfo.presentationTimeUs = (encodedFrameCounter * 1_000_000L) / VIDEO_FPS
                        encodedFrameCounter++
                        muxer.writeSampleData(videoTrackIndex, encoded, bufferInfo)
                        wroteVideoSamples++
                    }
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    encoder.releaseOutputBuffer(outIdx, false)
                    if (isEos) break
                }
            }
        }

        try {
            for (frameIdx in 0 until totalFrames) {
                val tSec = frameIdx.toFloat() / VIDEO_FPS.toFloat()
                val beatPhase = tSec * beatsPerSec
                val (bass, mid, treble) = sampleTrackBands(audioTrack, tSec)

                val frameParams = baseParams.copy(
                    isPlaying = true,
                    timeSec = tSec,
                    beatPhase = beatPhase,
                    audioBass = bass,
                    audioMid = mid,
                    audioTreble = treble,
                )

                val canvas = inputSurface.lockCanvas(null)
                try {
                    ChromaStageRenderer.drawStage(canvas, VIDEO_WIDTH.toFloat(), VIDEO_HEIGHT.toFloat(), frameParams)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainVideoEncoder(endOfStream = false)

                if (frameIdx % 6 == 0) {
                    val pct = 0.15f + 0.72f * (frameIdx.toFloat() / totalFrames.toFloat())
                    onProgress(pct, "Rendering chroma frames (${frameIdx + 1}/$totalFrames)...")
                }
            }

            drainVideoEncoder(endOfStream = true)

            // Write muxed audio samples if audio track was added
            if (muxerStarted && audioExtractor != null && audioTrackIndex >= 0) {
                onProgress(0.90f, "Muxing audio track...")
                val audioBuf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                val maxAudioUs = (actualDurationSec * 1_000_000L).toLong()
                var lastPtsUs = -1L
                while (true) {
                    val sampleSize = audioExtractor.readSampleData(audioBuf, 0)
                    if (sampleSize < 0) break
                    val rawPts = audioExtractor.sampleTime
                    if (rawPts > maxAudioUs) break
                    val safePts = max(rawPts, lastPtsUs + 1L)
                    lastPtsUs = safePts
                    audioInfo.offset = 0
                    audioInfo.size = sampleSize
                    audioInfo.presentationTimeUs = safePts
                    audioInfo.flags = audioExtractor.sampleFlags
                    muxer.writeSampleData(audioTrackIndex, audioBuf, audioInfo)
                    wroteAudioSamples++
                    audioExtractor.advance()
                }
            }

            if (!muxerStarted || wroteVideoSamples == 0) {
                throw IllegalStateException("Video encoder produced no frames.")
            }
        } finally {
            try {
                audioExtractor?.release()
            } catch (_: Exception) {
            }
            try {
                encoder.stop()
            } catch (_: Exception) {
            }
            try {
                encoder.release()
            } catch (_: Exception) {
            }
            try {
                inputSurface.release()
            } catch (_: Exception) {
            }
            try {
                // Only call muxer.stop() if every added track received at least 1 sample;
                // calling stop() with an empty track triggers MPEG4Writer stop errors.
                val allTracksPopulated = wroteVideoSamples > 0 && (audioTrackIndex < 0 || wroteAudioSamples > 0)
                if (muxerStarted && allTracksPopulated) {
                    muxer.stop()
                }
            } catch (_: Exception) {
            }
            try {
                muxer.release()
            } catch (_: Exception) {
            }
            aacTempFile?.delete()
        }

        if (!outFile.exists() || outFile.length() == 0L) {
            throw IllegalStateException("Exported video file was empty.")
        }

        onProgress(0.96f, "Saving MP4 to device...")
        saveVideoToMediaStore(context, outFile, fileName)

        val previewUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        onProgress(1f, "Ready!")
        previewUri to fileName
    }

    private fun sampleTrackBands(track: AudioTrackState?, tSec: Float): Triple<Float, Float, Float> {
        if (track == null || track.frequencyBands.size < 3) return Triple(0f, 0f, 0f)
        val slices = track.frequencyBands.size / 3
        val idx = (((tSec * 1000f) / track.sliceMs).toInt() % slices).coerceIn(0, slices - 1)
        val base = idx * 3
        return Triple(track.frequencyBands[base], track.frequencyBands[base + 1], track.frequencyBands[base + 2])
    }

    private fun prepareAacAudioFile(context: Context, sourceUri: Uri, maxDurationUs: Long): File? {
        val tempOut = File(context.cacheDir, "exports/tmp_aac_${System.currentTimeMillis()}.m4a")
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var wroteAacSamples = 0

        try {
            extractor.setDataSource(context, sourceUri, null)
            var trackIdx = -1
            var inFmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIdx = i
                    inFmt = fmt
                    break
                }
            }
            if (trackIdx < 0 || inFmt == null) return null

            extractor.selectTrack(trackIdx)
            val mime = inFmt.getString(MediaFormat.KEY_MIME)!!
            if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                val m = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                var directStarted = false
                var directSamples = 0
                try {
                    val outTrack = m.addTrack(inFmt)
                    m.start()
                    directStarted = true
                    val buf = ByteBuffer.allocate(128 * 1024)
                    val info = MediaCodec.BufferInfo()
                    var lastPts = -1L
                    while (true) {
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) break
                        val pts = extractor.sampleTime
                        if (pts > maxDurationUs) break
                        val safePts = max(pts, lastPts + 1L)
                        lastPts = safePts
                        info.set(0, sz, safePts, extractor.sampleFlags)
                        m.writeSampleData(outTrack, buf, info)
                        directSamples++
                        extractor.advance()
                    }
                    if (directSamples == 0) {
                        tempOut.delete()
                        return null
                    }
                    return tempOut
                } finally {
                    try {
                        if (directStarted && directSamples > 0) m.stop()
                    } catch (_: Exception) {
                    }
                    try {
                        m.release()
                    } catch (_: Exception) {
                    }
                }
            }

            // Transcode MP3/other audio -> AAC cleanly
            val sampleRate = if (inFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val channels = if (inFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2

            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(inFmt, null, null, 0)
                start()
            }

            val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var outTrackIdx = -1

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var decInputDone = false
            var decOutputDone = false
            var encOutputDone = false
            var lastEncPtsUs = -1L

            // Pending PCM slice if encoder input queue is temporarily full
            var pendingPcm: ByteArray? = null
            var pendingPtsUs = 0L
            var pendingEos = false

            while (!encOutputDone) {
                if (!decInputDone) {
                    val inIdx = decoder.dequeueInputBuffer(2000)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sz = extractor.readSampleData(buf, 0)
                        val pts = extractor.sampleTime
                        if (sz < 0 || pts > maxDurationUs) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            decInputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sz, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                // Feed pending PCM first if we have one
                if (pendingPcm != null) {
                    val encInIdx = encoder.dequeueInputBuffer(2000)
                    if (encInIdx >= 0) {
                        val encIn = encoder.getInputBuffer(encInIdx)!!
                        encIn.clear()
                        val toWrite = min(encIn.remaining(), pendingPcm.size)
                        encIn.put(pendingPcm, 0, toWrite)
                        encoder.queueInputBuffer(
                            encInIdx,
                            0,
                            toWrite,
                            pendingPtsUs,
                            if (pendingEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                        )
                        pendingPcm = null
                    }
                } else if (!decOutputDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 2000)
                    if (outIdx >= 0) {
                        val pcmBuf = decoder.getOutputBuffer(outIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (pcmBuf != null && decInfo.size > 0) {
                            pcmBuf.position(decInfo.offset)
                            pcmBuf.limit(decInfo.offset + decInfo.size)
                            val encInIdx = encoder.dequeueInputBuffer(2000)
                            if (encInIdx >= 0) {
                                val encIn = encoder.getInputBuffer(encInIdx)!!
                                encIn.clear()
                                val toCopy = min(encIn.remaining(), pcmBuf.remaining())
                                val slice = pcmBuf.slice().apply { limit(toCopy) }
                                encIn.put(slice)
                                encoder.queueInputBuffer(
                                    encInIdx,
                                    0,
                                    toCopy,
                                    decInfo.presentationTimeUs,
                                    if (isEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                                )
                            } else {
                                val bytes = ByteArray(pcmBuf.remaining())
                                pcmBuf.get(bytes)
                                pendingPcm = bytes
                                pendingPtsUs = decInfo.presentationTimeUs
                                pendingEos = isEos
                            }
                        } else if (isEos) {
                            val encInIdx = encoder.dequeueInputBuffer(2000)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(
                                    encInIdx,
                                    0,
                                    0,
                                    decInfo.presentationTimeUs,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                            } else {
                                pendingPcm = ByteArray(0)
                                pendingPtsUs = decInfo.presentationTimeUs
                                pendingEos = true
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) decOutputDone = true
                    }
                }

                while (true) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 2000)
                    if (encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            outTrackIdx = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (encOutIdx >= 0) {
                        val encoded = encoder.getOutputBuffer(encOutIdx)
                        val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (encoded != null && encInfo.size > 0 && !isConfig && muxerStarted) {
                            encoded.position(encInfo.offset)
                            encoded.limit(encInfo.offset + encInfo.size)
                            val safePts = max(encInfo.presentationTimeUs, lastEncPtsUs + 1L)
                            lastEncPtsUs = safePts
                            encInfo.presentationTimeUs = safePts
                            muxer.writeSampleData(outTrackIdx, encoded, encInfo)
                            wroteAacSamples++
                        }
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encOutputDone = true
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                    }
                }
            }
            if (wroteAacSamples == 0) {
                tempOut.delete()
                return null
            }
            return tempOut
        } catch (_: Exception) {
            tempOut.delete()
            return null
        } finally {
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            try { encoder?.stop() } catch (_: Exception) {}
            try { encoder?.release() } catch (_: Exception) {}
            try {
                if (muxerStarted && wroteAacSamples > 0) muxer?.stop()
            } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    private fun savePngToMediaStore(context: Context, file: File, displayName: String): Uri? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/HeadbopStudio")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (_: Exception) {
            null
        }
    }

    private fun saveVideoToMediaStore(context: Context, file: File, displayName: String): Uri? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/HeadbopStudio")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (_: Exception) {
            null
        }
    }
}
