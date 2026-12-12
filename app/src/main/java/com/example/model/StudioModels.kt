package com.example.model

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.Color

enum class CharacterPreset(
    val displayName: String,
    val standardTitle: String,
    val combatTitle: String,
    val accentColorInt: Int,
    val combatColorInt: Int,
) {
    KURO(
        displayName = "Kuro",
        standardTitle = "Cyber Ronin",
        combatTitle = "Oni Overdrive",
        accentColorInt = 0xFF00E5FF.toInt(),
        combatColorInt = 0xFF00F0FF.toInt(),
    ),
    AKIRA(
        displayName = "Akira",
        standardTitle = "Crimson Striker",
        combatTitle = "Blazing Fist",
        accentColorInt = 0xFFFF3358.toInt(),
        combatColorInt = 0xFFFF5E2B.toInt(),
    ),
    NOVA(
        displayName = "Nova",
        standardTitle = "Astral Mage",
        combatTitle = "Celestial Sovereign",
        accentColorInt = 0xFFA855F7.toInt(),
        combatColorInt = 0xFFFFD147.toInt(),
    ),
    VEX(
        displayName = "Vex",
        standardTitle = "Street DJ",
        combatTitle = "Bass Exo-Frame",
        accentColorInt = 0xFF38BDF8.toInt(),
        combatColorInt = 0xFFFF2E93.toInt(),
    ),
}

enum class BackgroundRemovalMode(val label: String, val subtitle: String) {
    AUTO_CUT("Auto Cut", "Edge flood-fill + soft feather"),
    PORTRAIT_CUTOUT("Portrait", "Subject-aware cutout"),
    ORIGINAL("Original", "No background cut"),
}

enum class HandOrbMode(val label: String) {
    NONE("None"),
    RED("Red Orb"),
    BLUE("Blue Orb"),
    CUSTOM("Custom"),
}

enum class DynamicBackgroundEffect(val label: String) {
    NONE("None"),
    ANIME_EYES("Anime Eyes"),
    MERGING_ORBS("Merging Orbs"),
}

enum class GrooveStyle(val index: Int, val label: String) {
    CLASSIC_NOD(1, "Classic Nod"),
    SIDE_SWAY(2, "Side Sway"),
    ENERGETIC_BOUNCE(3, "Energetic Bounce"),
    HEAVY_BASS_BOB(4, "Heavy Bass Bob"),
}

data class CustomCutoutData(
    val sourceUri: Uri? = null,
    val displayName: String = "Custom Upload",
    val originalBitmap: Bitmap,
    val processedBitmap: Bitmap,
    val headBitmap: Bitmap,
    val torsoBitmap: Bitmap,
    val neckSplitRatio: Float = 0.39f,
    val removalMode: BackgroundRemovalMode = BackgroundRemovalMode.AUTO_CUT,
    val tolerance: Int = 34,
)

sealed interface SubjectSelection {
    data class Preset(val preset: CharacterPreset) : SubjectSelection
    data class Custom(val data: CustomCutoutData) : SubjectSelection
}

data class AudioTrackState(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val detectedBpm: Int,
    val energyLevel: Float,
    val isMuted: Boolean = false,
    val isPlayingAudio: Boolean = false,
    val frequencyBands: List<Float> = emptyList(), // packed [bass, mid, treble] per 50ms slice
    val sliceMs: Int = 50,
)

sealed interface GeminiDirectorState {
    data object Idle : GeminiDirectorState
    data object Loading : GeminiDirectorState
    data class Streaming(val partialNote: String) : GeminiDirectorState
    data class Success(val recommendation: GeminiSceneRecommendation) : GeminiDirectorState
    data class Error(val message: String) : GeminiDirectorState
}

data class GeminiSceneRecommendation(
    val bpm: Int,
    val grooveStyleIndex: Int,
    val bounceIntensity: Int,
    val backgroundEffect: DynamicBackgroundEffect,
    val combatMode: Boolean,
    val signatureAura: Boolean,
    val handOrbMode: HandOrbMode,
    val customOrbHex: String,
    val directorNote: String,
)

sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(val progress: Float, val message: String) : ExportState
    data class VideoReady(val uri: Uri, val fileName: String) : ExportState
    data class PngSaved(val uri: Uri, val fileName: String) : ExportState
    data class Error(val message: String) : ExportState
}

enum class StudioPanelTab(val label: String) {
    CHARACTER("Character"),
    FX_MODE("FX & Stance"),
    AUDIO_AI("Music & AI"),
    EXPORT("Controls & Export"),
}

data class StageRenderParams(
    val subject: SubjectSelection,
    val isPlaying: Boolean,
    val timeSec: Float,
    val beatPhase: Float,
    val bpm: Int,
    val bounceIntensity: Float, // 0f..1f
    val grooveStyle: GrooveStyle,
    val signatureAuraEnabled: Boolean,
    val auraBlend: Float, // smoothly animated 0f..1f
    val handOrbMode: HandOrbMode,
    val customOrbColorInt: Int,
    val backgroundEffect: DynamicBackgroundEffect,
    val combatMode: Boolean,
    val combatBlend: Float, // smoothly animated 0f..1f
    val audioBass: Float,
    val audioMid: Float,
    val audioTreble: Float,
)

data class StudioUiState(
    val activePreset: CharacterPreset = CharacterPreset.KURO,
    val customCutout: CustomCutoutData? = null,
    val useCustomSubject: Boolean = false,
    val isProcessingCutout: Boolean = false,
    val removalMode: BackgroundRemovalMode = BackgroundRemovalMode.AUTO_CUT,
    val cutoutTolerance: Int = 34,
    val neckSplitRatio: Float = 0.39f,
    val isPlaying: Boolean = true,
    val bpm: Int = 124,
    val bounceIntensity: Int = 78,
    val grooveStyle: GrooveStyle = GrooveStyle.CLASSIC_NOD,
    val signatureAura: Boolean = true,
    val handOrbMode: HandOrbMode = HandOrbMode.BLUE,
    val customOrbColor: Color = Color(0xFF00E5FF),
    val backgroundEffect: DynamicBackgroundEffect = DynamicBackgroundEffect.NONE,
    val combatMode: Boolean = false,
    val audioTrack: AudioTrackState? = null,
    val isAnalyzingAudio: Boolean = false,
    val micSyncEnabled: Boolean = false,
    val micPermissionDenied: Boolean = false,
    val liveBass: Float = 0f,
    val liveMid: Float = 0f,
    val liveTreble: Float = 0f,
    val controlsHidden: Boolean = false,
    val selectedTab: StudioPanelTab = StudioPanelTab.CHARACTER,
    val isPanelExpanded: Boolean = true,
    val geminiState: GeminiDirectorState = GeminiDirectorState.Idle,
    val exportState: ExportState = ExportState.Idle,
)
