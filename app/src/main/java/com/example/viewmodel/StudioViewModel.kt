package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiDirectorService
import com.example.audio.StudioAudioEngine
import com.example.export.StudioMediaExporter
import com.example.model.BackgroundRemovalMode
import com.example.model.CharacterPreset
import com.example.model.DynamicBackgroundEffect
import com.example.model.ExportState
import com.example.model.GeminiDirectorState
import com.example.model.GrooveStyle
import com.example.model.HandOrbMode
import com.example.model.StageRenderParams
import com.example.model.StudioPanelTab
import com.example.model.StudioUiState
import com.example.model.SubjectSelection
import com.example.processing.BackgroundCutoutProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "StudioViewModel"

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val audioEngine = StudioAudioEngine(appContext)
    private val geminiService = GeminiDirectorService()

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var cutoutJob: Job? = null
    private var audioSyncTickerJob: Job? = null

    init {
        startAudioBandTicker()
    }

    private fun startAudioBandTicker() {
        audioSyncTickerJob?.cancel()
        audioSyncTickerJob = viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                if (!state.micSyncEnabled) {
                    val track = state.audioTrack
                    if (track != null && state.isPlaying) {
                        val (b, m, t) = audioEngine.sampleBandsAtCurrentPosition(track)
                        _uiState.update { it.copy(liveBass = b, liveMid = m, liveTreble = t) }
                    } else if (state.liveBass > 0.01f || state.liveMid > 0.01f || state.liveTreble > 0.01f) {
                        _uiState.update { it.copy(liveBass = 0f, liveMid = 0f, liveTreble = 0f) }
                    }
                }
                delay(33L)
            }
        }
    }

    fun selectPreset(preset: CharacterPreset) {
        _uiState.update { it.copy(activePreset = preset, useCustomSubject = false) }
    }

    fun switchToCustomSubject() {
        if (_uiState.value.customCutout != null) {
            _uiState.update { it.copy(useCustomSubject = true) }
        }
    }

    fun importCustomImageUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessingCutout = true) }
            try {
                val decoded = BackgroundCutoutProcessor.decodeFromUri(appContext, uri)
                if (decoded != null) {
                    val state = _uiState.value
                    val cutout = BackgroundCutoutProcessor.processCutout(
                        originalBitmap = decoded,
                        mode = state.removalMode,
                        tolerance = state.cutoutTolerance,
                        neckSplitRatio = state.neckSplitRatio,
                        sourceUri = uri,
                        displayName = uri.lastPathSegment ?: "Custom Photo",
                    )
                    _uiState.update {
                        it.copy(
                            customCutout = cutout,
                            useCustomSubject = true,
                            isProcessingCutout = false,
                        )
                    }
                } else {
                    _uiState.update { it.copy(isProcessingCutout = false) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode custom image", e)
                _uiState.update { it.copy(isProcessingCutout = false) }
            }
        }
    }

    fun importCustomBitmap(bitmap: Bitmap, label: String = "Pasted Image") {
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessingCutout = true) }
            try {
                val normalized = BackgroundCutoutProcessor.normalizeBitmapSize(bitmap)
                val state = _uiState.value
                val cutout = BackgroundCutoutProcessor.processCutout(
                    originalBitmap = normalized,
                    mode = state.removalMode,
                    tolerance = state.cutoutTolerance,
                    neckSplitRatio = state.neckSplitRatio,
                    sourceUri = null,
                    displayName = label,
                )
                _uiState.update {
                    it.copy(
                        customCutout = cutout,
                        useCustomSubject = true,
                        isProcessingCutout = false,
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to process bitmap", e)
                _uiState.update { it.copy(isProcessingCutout = false) }
            }
        }
    }

    fun setRemovalMode(mode: BackgroundRemovalMode) {
        _uiState.update { it.copy(removalMode = mode) }
        reprocessCurrentCutout()
    }

    fun setCutoutTolerance(tolerance: Int) {
        _uiState.update { it.copy(cutoutTolerance = tolerance.coerceIn(5, 100)) }
        reprocessCurrentCutout()
    }

    fun setNeckSplitRatio(ratio: Float) {
        val clamped = ratio.coerceIn(0.20f, 0.60f)
        _uiState.update { it.copy(neckSplitRatio = clamped) }
        val current = _uiState.value.customCutout ?: return
        viewModelScope.launch {
            val (head, torso) = BackgroundCutoutProcessor.splitHeadAndTorso(current.processedBitmap, clamped)
            _uiState.update { state ->
                state.copy(
                    customCutout = current.copy(
                        headBitmap = head,
                        torsoBitmap = torso,
                        neckSplitRatio = clamped,
                    )
                )
            }
        }
    }

    private fun reprocessCurrentCutout() {
        val current = _uiState.value.customCutout ?: return
        cutoutJob?.cancel()
        cutoutJob = viewModelScope.launch {
            delay(80L)
            _uiState.update { it.copy(isProcessingCutout = true) }
            val state = _uiState.value
            val updated = BackgroundCutoutProcessor.processCutout(
                originalBitmap = current.originalBitmap,
                mode = state.removalMode,
                tolerance = state.cutoutTolerance,
                neckSplitRatio = state.neckSplitRatio,
                sourceUri = current.sourceUri,
                displayName = current.displayName,
            )
            _uiState.update { it.copy(customCutout = updated, isProcessingCutout = false) }
        }
    }

    fun togglePlayPause() {
        val next = !_uiState.value.isPlaying
        _uiState.update { it.copy(isPlaying = next) }
        audioEngine.setPlaying(next)
    }

    fun setBpm(bpm: Int) {
        _uiState.update { it.copy(bpm = bpm.coerceIn(60, 200)) }
    }

    fun setBounceIntensity(intensity: Int) {
        _uiState.update { it.copy(bounceIntensity = intensity.coerceIn(0, 100)) }
    }

    fun setGrooveStyle(style: GrooveStyle) {
        _uiState.update { it.copy(grooveStyle = style) }
    }

    fun setSignatureAura(enabled: Boolean) {
        if (_uiState.value.combatMode) return
        _uiState.update { it.copy(signatureAura = enabled) }
    }

    fun setHandOrbMode(mode: HandOrbMode) {
        if (_uiState.value.combatMode) return
        _uiState.update { it.copy(handOrbMode = mode) }
    }

    fun setCustomOrbColor(color: Color) {
        _uiState.update { it.copy(customOrbColor = color, handOrbMode = HandOrbMode.CUSTOM) }
    }

    fun setBackgroundEffect(effect: DynamicBackgroundEffect) {
        _uiState.update { it.copy(backgroundEffect = effect) }
    }

    fun setCombatMode(enabled: Boolean) {
        _uiState.update { it.copy(combatMode = enabled) }
    }

    fun setSelectedTab(tab: StudioPanelTab) {
        _uiState.update { it.copy(selectedTab = tab, isPanelExpanded = true) }
    }

    fun togglePanelExpanded() {
        _uiState.update { it.copy(isPanelExpanded = !it.isPanelExpanded) }
    }

    fun setControlsHidden(hidden: Boolean) {
        _uiState.update { it.copy(controlsHidden = hidden) }
    }

    fun loadAudioTrack(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzingAudio = true) }
            val analyzed = audioEngine.analyzeTrack(uri)

            // Auto-sync tempo, groove, and scene vibe to detected BPM & energy
            val autoGroove = when {
                analyzed.energyLevel > 0.62f -> GrooveStyle.HEAVY_BASS_BOB
                analyzed.detectedBpm >= 138 -> GrooveStyle.ENERGETIC_BOUNCE
                analyzed.detectedBpm <= 96 -> GrooveStyle.SIDE_SWAY
                else -> GrooveStyle.CLASSIC_NOD
            }

            _uiState.update { state ->
                state.copy(
                    audioTrack = analyzed,
                    isAnalyzingAudio = false,
                    bpm = analyzed.detectedBpm,
                    grooveStyle = autoGroove,
                    bounceIntensity = (65 + (analyzed.energyLevel * 32)).toInt().coerceIn(55, 98),
                    isPlaying = true,
                )
            }

            audioEngine.prepareAndPlay(
                uri = uri,
                muted = _uiState.value.audioTrack?.isMuted == true,
                shouldPlay = _uiState.value.isPlaying,
            )
        }
    }

    fun toggleAudioMute() {
        val track = _uiState.value.audioTrack ?: return
        val nextMute = !track.isMuted
        audioEngine.setMuted(nextMute)
        _uiState.update { it.copy(audioTrack = track.copy(isMuted = nextMute)) }
    }

    fun removeAudioTrack() {
        audioEngine.releasePlayer()
        _uiState.update { it.copy(audioTrack = null, liveBass = 0f, liveMid = 0f, liveTreble = 0f) }
    }

    fun setMicSyncEnabled(enabled: Boolean) {
        if (enabled) {
            _uiState.update { it.copy(micSyncEnabled = true, micPermissionDenied = false) }
            audioEngine.startMicSync(viewModelScope) { b, m, t, estBpm ->
                _uiState.update { state ->
                    state.copy(
                        liveBass = b,
                        liveMid = m,
                        liveTreble = t,
                        bpm = estBpm ?: state.bpm,
                    )
                }
            }
        } else {
            audioEngine.stopMicSync()
            _uiState.update { it.copy(micSyncEnabled = false, liveBass = 0f, liveMid = 0f, liveTreble = 0f) }
        }
    }

    fun onMicPermissionDenied() {
        audioEngine.stopMicSync()
        _uiState.update { it.copy(micSyncEnabled = false, micPermissionDenied = true) }
    }

    fun askGeminiDirector(vibePrompt: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(geminiState = GeminiDirectorState.Loading) }
            val state = _uiState.value
            val customBmp = if (state.useCustomSubject) state.customCutout?.processedBitmap else null
            try {
                val recommendation = geminiService.directScene(
                    vibePrompt = vibePrompt,
                    activePreset = state.activePreset,
                    customBitmap = customBmp,
                    audioTrack = state.audioTrack,
                    onStreamingText = { partial ->
                        _uiState.update { it.copy(geminiState = GeminiDirectorState.Streaming("Thinking... (${partial.length} chars)")) }
                    },
                )
                // Apply Gemini's creative scene settings immediately
                val groove = GrooveStyle.entries.find { it.index == recommendation.grooveStyleIndex } ?: GrooveStyle.CLASSIC_NOD
                val parsedColor = try {
                    Color(android.graphics.Color.parseColor(recommendation.customOrbHex))
                } catch (_: Exception) {
                    Color(0xFF00E5FF)
                }

                _uiState.update { s ->
                    s.copy(
                        bpm = recommendation.bpm,
                        grooveStyle = groove,
                        bounceIntensity = recommendation.bounceIntensity,
                        backgroundEffect = recommendation.backgroundEffect,
                        combatMode = recommendation.combatMode,
                        signatureAura = if (recommendation.combatMode) s.signatureAura else recommendation.signatureAura,
                        handOrbMode = if (recommendation.combatMode) s.handOrbMode else recommendation.handOrbMode,
                        customOrbColor = parsedColor,
                        isPlaying = true,
                        geminiState = GeminiDirectorState.Success(recommendation),
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini Director timed out", e)
                _uiState.update {
                    it.copy(geminiState = GeminiDirectorState.Error("Gemini timed out. Please try again."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini Director failed", e)
                _uiState.update {
                    it.copy(geminiState = GeminiDirectorState.Error(e.localizedMessage ?: "Gemini AI failed."))
                }
            }
        }
    }

    fun clearGeminiState() {
        _uiState.update { it.copy(geminiState = GeminiDirectorState.Idle) }
    }

    fun exportPngSnapshot(timeSec: Float, beatPhase: Float, auraBlend: Float, combatBlend: Float) {
        viewModelScope.launch {
            _uiState.update { it.copy(exportState = ExportState.Exporting(0.5f, "Capturing #00FF00 PNG...")) }
            try {
                val params = buildRenderParams(timeSec, beatPhase, auraBlend, combatBlend)
                val (uri, name) = StudioMediaExporter.exportPngSnapshot(appContext, params)
                _uiState.update { it.copy(exportState = ExportState.PngSaved(uri, name)) }
            } catch (e: Exception) {
                Log.e(TAG, "PNG export failed", e)
                _uiState.update { it.copy(exportState = ExportState.Error(e.localizedMessage ?: "PNG export failed.")) }
            }
        }
    }

    fun exportGreenScreenVideo(auraBlend: Float, combatBlend: Float) {
        viewModelScope.launch {
            _uiState.update { it.copy(exportState = ExportState.Exporting(0.02f, "Initializing video export...")) }
            try {
                val params = buildRenderParams(0f, 0f, auraBlend, combatBlend)
                val track = _uiState.value.audioTrack
                val (uri, name) = StudioMediaExporter.exportVideo(
                    context = appContext,
                    baseParams = params,
                    audioTrack = track,
                    onProgress = { pct, msg ->
                        _uiState.update { it.copy(exportState = ExportState.Exporting(pct, msg)) }
                    }
                )
                _uiState.update { it.copy(exportState = ExportState.VideoReady(uri, name)) }
            } catch (e: Exception) {
                Log.e(TAG, "Video export failed", e)
                _uiState.update { it.copy(exportState = ExportState.Error(e.localizedMessage ?: "Video export failed.")) }
            }
        }
    }

    fun dismissExportState() {
        _uiState.update { it.copy(exportState = ExportState.Idle) }
    }

    fun buildRenderParams(
        timeSec: Float,
        beatPhase: Float,
        auraBlend: Float,
        combatBlend: Float,
    ): StageRenderParams {
        val state = _uiState.value
        val subject = if (state.useCustomSubject && state.customCutout != null) {
            SubjectSelection.Custom(state.customCutout)
        } else {
            SubjectSelection.Preset(state.activePreset)
        }
        return StageRenderParams(
            subject = subject,
            isPlaying = state.isPlaying,
            timeSec = timeSec,
            beatPhase = beatPhase,
            bpm = state.bpm,
            bounceIntensity = state.bounceIntensity / 100f,
            grooveStyle = state.grooveStyle,
            signatureAuraEnabled = state.signatureAura,
            auraBlend = auraBlend,
            handOrbMode = state.handOrbMode,
            customOrbColorInt = state.customOrbColor.toArgb(),
            backgroundEffect = state.backgroundEffect,
            combatMode = state.combatMode,
            combatBlend = combatBlend,
            audioBass = state.liveBass,
            audioMid = state.liveMid,
            audioTreble = state.liveTreble,
        )
    }

    override fun onCleared() {
        super.onCleared()
        audioEngine.stopMicSync()
        audioEngine.releasePlayer()
    }
}
