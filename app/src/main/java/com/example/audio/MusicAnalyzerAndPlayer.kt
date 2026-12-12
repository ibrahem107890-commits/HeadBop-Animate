package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.AudioTrackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Decodes MP3 / MP4 audio tracks via MediaExtractor + MediaCodec for fast BPM & energy analysis,
 * drives synced frequency pulses, and manages MediaPlayer + optional Live Microphone Beat Sync.
 */
class StudioAudioEngine(private val context: Context) {

    private var mediaPlayer: MediaPlayer? = null
    private var micRecord: AudioRecord? = null
    private var micJob: Job? = null

    suspend fun analyzeTrack(uri: Uri): AudioTrackState = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: "Audio Track"
        val durationMs = queryDurationMs(uri)
        val (bands, detectedBpm, avgEnergy) = extractSpectrumAndBpm(uri)

        AudioTrackState(
            uri = uri,
            displayName = displayName,
            durationMs = durationMs,
            detectedBpm = detectedBpm,
            energyLevel = avgEnergy,
            isMuted = false,
            isPlayingAudio = false,
            frequencyBands = bands,
            sliceMs = 50,
        )
    }

    fun prepareAndPlay(uri: Uri, muted: Boolean, shouldPlay: Boolean, onPrepared: () -> Unit = {}) {
        releasePlayer()
        try {
            val player = MediaPlayer().apply {
                setDataSource(context, uri)
                isLooping = true
                val vol = if (muted) 0f else 1f
                setVolume(vol, vol)
                setOnPreparedListener { mp ->
                    if (shouldPlay) mp.start()
                    onPrepared()
                }
                prepareAsync()
            }
            mediaPlayer = player
        } catch (_: Exception) {
            releasePlayer()
        }
    }

    fun setPlaying(play: Boolean) {
        val mp = mediaPlayer ?: return
        try {
            if (play && !mp.isPlaying) mp.start()
            else if (!play && mp.isPlaying) mp.pause()
        } catch (_: IllegalStateException) {
        }
    }

    fun setMuted(muted: Boolean) {
        val vol = if (muted) 0f else 1f
        try {
            mediaPlayer?.setVolume(vol, vol)
        } catch (_: IllegalStateException) {
        }
    }

    fun currentPositionMs(): Int {
        return try {
            mediaPlayer?.currentPosition ?: 0
        } catch (_: IllegalStateException) {
            0
        }
    }

    fun sampleBandsAtCurrentPosition(track: AudioTrackState): Triple<Float, Float, Float> {
        if (track.frequencyBands.size < 3) return Triple(0f, 0f, 0f)
        val totalSlices = track.frequencyBands.size / 3
        val posMs = currentPositionMs()
        val sliceIndex = ((posMs / track.sliceMs) % totalSlices).coerceIn(0, totalSlices - 1)
        val base = sliceIndex * 3
        return Triple(
            track.frequencyBands[base],
            track.frequencyBands[base + 1],
            track.frequencyBands[base + 2],
        )
    }

    fun releasePlayer() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    @SuppressLint("MissingPermission")
    fun startMicSync(
        scope: CoroutineScope,
        onLevels: (bass: Float, mid: Float, treble: Float, estimatedBpm: Int?) -> Unit,
    ) {
        stopMicSync()
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (_: Exception) {
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return
        }

        micRecord = recorder
        recorder.startRecording()

        micJob = scope.launch(Dispatchers.IO) {
            val buffer = ShortArray(1024)
            var lp = 0f
            var prevLp = 0f
            var avgEnergy = 0.05f
            var lastBeatMs = 0L
            val intervals = ArrayDeque<Long>()

            while (isActive) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) continue

                var bassSum = 0.0
                var midSum = 0.0
                var trebleSum = 0.0
                for (i in 0 until read) {
                    val s = buffer[i] / 32768f
                    lp += 0.14f * (s - lp)
                    val high = s - lp
                    val hpDiff = lp - prevLp
                    prevLp = lp
                    bassSum += (lp * lp)
                    midSum += (hpDiff * hpDiff)
                    trebleSum += (high * high)
                }

                val bassRms = sqrt(bassSum / read).toFloat()
                val midRms = sqrt(midSum / read).toFloat()
                val trebleRms = sqrt(trebleSum / read).toFloat()

                val bassNorm = (bassRms * 5.2f).coerceIn(0f, 1f)
                val midNorm = (midRms * 8.0f).coerceIn(0f, 1f)
                val trebleNorm = (trebleRms * 6.0f).coerceIn(0f, 1f)

                avgEnergy = avgEnergy * 0.92f + bassNorm * 0.08f
                val now = System.currentTimeMillis()
                var detectedBpm: Int? = null
                if (bassNorm > max(0.24f, avgEnergy * 1.48f) && (now - lastBeatMs) in 260L..1100L) {
                    val delta = now - lastBeatMs
                    intervals.addLast(delta)
                    if (intervals.size > 6) intervals.removeFirst()
                    if (intervals.size >= 3) {
                        val avgMs = intervals.average()
                        val bpm = (60_000.0 / avgMs).toInt().coerceIn(60, 200)
                        detectedBpm = bpm
                    }
                    lastBeatMs = now
                } else if (now - lastBeatMs > 1200L && bassNorm > 0.25f) {
                    lastBeatMs = now
                }

                onLevels(bassNorm, midNorm, trebleNorm, detectedBpm)
            }
        }
    }

    fun stopMicSync() {
        micJob?.cancel()
        micJob = null
        try {
            micRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            micRecord?.release()
        } catch (_: Exception) {
        }
        micRecord = null
    }

    private fun queryDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment
    }

    private fun queryDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun extractSpectrumAndBpm(uri: Uri): Triple<List<Float>, Int, Float> {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                return Triple(emptyList(), 120, 0.5f)
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            val channels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(audioFormat, null, null, 0)
                start()
            }

            val info = MediaCodec.BufferInfo()
            val samplesPerSlice = max(1, (sampleRate * 50) / 1000) // 50ms slices
            val maxAnalyzeSlices = 900 // ~45 seconds is plenty for rock-solid BPM + envelope
            val bands = ArrayList<Float>(maxAnalyzeSlices * 3)
            val onsetEnergies = ArrayList<Float>(maxAnalyzeSlices)

            var lp = 0f
            var prevLp = 0f
            var accBass = 0.0
            var accMid = 0.0
            var accTreble = 0.0
            var accSamples = 0
            var inputDone = false
            var outputDone = false

            while (!outputDone && onsetEnergies.size < maxAnalyzeSlices) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val readSize = extractor.readSampleData(inBuf, 0)
                        if (readSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, readSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalShorts = shortBuf.remaining()
                        var i = 0
                        while (i < totalShorts && onsetEnergies.size < maxAnalyzeSlices) {
                            var mono = 0f
                            for (c in 0 until channels) {
                                if (i < totalShorts) {
                                    mono += shortBuf.get(i++) / 32768f
                                }
                            }
                            mono /= max(1, channels).toFloat()

                            lp += 0.08f * (mono - lp)
                            val high = mono - lp
                            val mid = lp - prevLp
                            prevLp = lp

                            accBass += lp * lp
                            accMid += mid * mid
                            accTreble += high * high
                            accSamples++

                            if (accSamples >= samplesPerSlice) {
                                val bVal = (sqrt(accBass / accSamples).toFloat() * 4.2f).coerceIn(0f, 1f)
                                val mVal = (sqrt(accMid / accSamples).toFloat() * 9.5f).coerceIn(0f, 1f)
                                val tVal = (sqrt(accTreble / accSamples).toFloat() * 4.8f).coerceIn(0f, 1f)
                                bands.add(bVal)
                                bands.add(mVal)
                                bands.add(tVal)
                                onsetEnergies.add(bVal * 0.7f + mVal * 0.3f)
                                accBass = 0.0
                                accMid = 0.0
                                accTreble = 0.0
                                accSamples = 0
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }

            val bpm = estimateBpmAutocorrelation(onsetEnergies, sliceSec = 0.05f)
            val avgEnergy = if (onsetEnergies.isNotEmpty()) {
                onsetEnergies.average().toFloat().coerceIn(0.15f, 1f)
            } else 0.55f

            return Triple(bands, bpm, avgEnergy)
        } catch (_: Exception) {
            return Triple(emptyList(), 124, 0.6f)
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun estimateBpmAutocorrelation(energies: List<Float>, sliceSec: Float): Int {
        if (energies.size < 40) return 124
        val onsets = FloatArray(energies.size)
        for (i in 1 until energies.size) {
            onsets[i] = max(0f, energies[i] - energies[i - 1])
        }

        var bestBpm = 124
        var bestScore = -1f
        // Search 60..200 BPM via lag autocorrelation in 50ms slices
        for (bpm in 60..200) {
            val beatPeriodSlices = (60f / bpm) / sliceSec
            var score = 0f
            val lag1 = beatPeriodSlices.toInt().coerceAtLeast(1)
            val lag2 = (beatPeriodSlices * 2f).toInt().coerceAtLeast(2)
            for (i in 0 until onsets.size - lag2) {
                score += onsets[i] * onsets[i + lag1]
                score += 0.5f * onsets[i] * onsets[i + lag2]
            }
            // Mild tempo prior around 105..140 BPM to prevent octave halving/doubling bias
            val prior = 1f - (abs(bpm - 122) / 260f)
            val weighted = score * prior
            if (weighted > bestScore) {
                bestScore = weighted
                bestBpm = bpm
            }
        }
        return bestBpm.coerceIn(60, 200)
    }
}
