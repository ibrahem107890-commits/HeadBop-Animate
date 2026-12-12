package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BackgroundRemovalMode
import com.example.model.CharacterPreset
import com.example.model.DynamicBackgroundEffect
import com.example.model.ExportState
import com.example.model.GeminiDirectorState
import com.example.model.GrooveStyle
import com.example.model.HandOrbMode
import com.example.model.StudioUiState
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonEnergy
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.NeonViolet
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurfaceSolid
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CharacterTabContent(
    state: StudioUiState,
    onSelectPreset: (CharacterPreset) -> Unit,
    onSwitchToCustom: () -> Unit,
    onPickPhoto: () -> Unit,
    onPickFile: () -> Unit,
    onPasteClipboard: () -> Unit,
    onSelectRemovalMode: (BackgroundRemovalMode) -> Unit,
    onToleranceChange: (Int) -> Unit,
    onNeckSplitChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Built-in Presets",
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CharacterPreset.entries.forEach { preset ->
                val selected = !state.useCustomSubject && state.activePreset == preset
                val accent = Color(if (state.combatMode) preset.combatColorInt else preset.accentColorInt)
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(62.dp)
                        .testTag("preset_${preset.name.lowercase()}")
                        .clickable { onSelectPreset(preset) },
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) accent.copy(alpha = 0.18f) else ObsidianCard,
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) accent else ObsidianBorderSubtle,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Column {
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                maxLines = 1,
                            )
                            Text(
                                text = if (state.combatMode) preset.combatTitle else preset.standardTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = "Custom Image / Photo (or Drag & Drop onto Stage)",
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onPickPhoto,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("upload_photo_button"),
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Photo", color = TextPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }

            OutlinedButton(
                onClick = onPickFile,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("upload_file_button"),
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = NeonViolet, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("File", color = TextPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }

            OutlinedButton(
                onClick = onPasteClipboard,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("paste_clipboard_button"),
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.ContentPaste, contentDescription = null, tint = AmberGold, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Paste", color = TextPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }

        if (state.isProcessingCutout) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ElectricCyan)
                Text("Processing cutout & head-neck split...", style = MaterialTheme.typography.bodySmall, color = ElectricCyan)
            }
        }

        if (state.customCutout != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = ObsidianCard,
                border = BorderStroke(1.dp, if (state.useCustomSubject) ElectricCyan else ObsidianBorderSubtle),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.customCutout.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (state.useCustomSubject) "Active on stage" else "Tap Use to activate",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.useCustomSubject) ElectricCyan else TextSecondary,
                            )
                        }
                        if (!state.useCustomSubject) {
                            Button(
                                onClick = onSwitchToCustom,
                                modifier = Modifier.height(40.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = ObsidianSurfaceSolid),
                            ) {
                                Text("Use")
                            }
                        }
                    }

                    Text("Background Removal Mode", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BackgroundRemovalMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.removalMode == mode,
                                onClick = { onSelectRemovalMode(mode) },
                                label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("bg_mode_${mode.name.lowercase()}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricCyanContainer,
                                    selectedLabelColor = ElectricCyan,
                                ),
                            )
                        }
                    }

                    if (state.removalMode != BackgroundRemovalMode.ORIGINAL) {
                        StudioSliderRow(
                            label = "Cutout Tolerance",
                            valueText = "${state.cutoutTolerance}",
                            value = state.cutoutTolerance.toFloat(),
                            range = 5f..100f,
                            testTag = "tolerance_slider",
                            onValueChange = { onToleranceChange(it.toInt()) },
                        )
                    }

                    StudioSliderRow(
                        label = "Head-to-Neck Split Line",
                        valueText = "${(state.neckSplitRatio * 100).toInt()}%",
                        value = state.neckSplitRatio,
                        range = 0.22f..0.58f,
                        testTag = "neck_split_slider",
                        onValueChange = onNeckSplitChange,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FxAndStanceTabContent(
    state: StudioUiState,
    onCombatModeChange: (Boolean) -> Unit,
    onSignatureAuraChange: (Boolean) -> Unit,
    onHandOrbModeChange: (HandOrbMode) -> Unit,
    onCustomOrbColorChange: (Color) -> Unit,
    onBackgroundEffectChange: (DynamicBackgroundEffect) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Awakened / Combat Mode Toggle
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("combat_mode_card"),
            shape = RoundedCornerShape(16.dp),
            color = if (state.combatMode) CrimsonContainer else ObsidianCard,
            border = BorderStroke(1.5.dp, if (state.combatMode) CrimsonEnergy else ObsidianBorderSubtle),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = if (state.combatMode) CrimsonEnergy else TextSecondary,
                    )
                    Column {
                        Text(
                            text = "Awakened / Combat Mode",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = if (state.combatMode) {
                                "Battle stance active • Aura & Hand Orb locked"
                            } else {
                                "Wide-legged guard stance + dual combat fists"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.combatMode) CrimsonEnergy else TextSecondary,
                        )
                    }
                }
                Switch(
                    checked = state.combatMode,
                    onCheckedChange = onCombatModeChange,
                    modifier = Modifier.testTag("combat_mode_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = CrimsonEnergy,
                    ),
                )
            }
        }

        // Standard Mode Controls (disabled automatically when Combat Mode is active)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = ObsidianCard.copy(alpha = if (state.combatMode) 0.45f else 0.9f),
            border = BorderStroke(1.dp, ObsidianBorderSubtle),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Signature Aura / Glow",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (state.combatMode) TextMuted else TextPrimary,
                        )
                        Text(
                            text = if (state.combatMode) "Disabled in Combat Mode" else "Energy aura around character",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    Switch(
                        checked = state.signatureAura && !state.combatMode,
                        onCheckedChange = onSignatureAuraChange,
                        enabled = !state.combatMode,
                        modifier = Modifier.testTag("signature_aura_switch"),
                    )
                }

                Text(
                    text = "Hand Energy Orb",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (state.combatMode) TextMuted else TextPrimary,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HandOrbMode.entries.forEach { orbMode ->
                        FilterChip(
                            selected = !state.combatMode && state.handOrbMode == orbMode,
                            onClick = { onHandOrbModeChange(orbMode) },
                            enabled = !state.combatMode,
                            label = { Text(orbMode.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("hand_orb_${orbMode.name.lowercase()}"),
                        )
                    }
                }

                if (!state.combatMode && state.handOrbMode == HandOrbMode.CUSTOM) {
                    CustomOrbColorPicker(
                        currentColor = state.customOrbColor,
                        onColorSelected = onCustomOrbColorChange,
                    )
                }
            }
        }

        // Dynamic Background Effects (behind character)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Dynamic Background FX (Behind Character)",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DynamicBackgroundEffect.entries.forEach { fx ->
                    FilterChip(
                        selected = state.backgroundEffect == fx,
                        onClick = { onBackgroundEffectChange(fx) },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (fx == DynamicBackgroundEffect.ANIME_EYES) {
                                    Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                                Text(fx.label, style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        modifier = Modifier.testTag("bg_fx_${fx.name.lowercase()}"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricCyanContainer,
                            selectedLabelColor = ElectricCyan,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomOrbColorPicker(
    currentColor: Color,
    onColorSelected: (Color) -> Unit,
) {
    val swatches = listOf(
        Color(0xFF00E5FF),
        Color(0xFFA855F7),
        Color(0xFFFF2E93),
        Color(0xFFFFC845),
        Color(0xFFFF5E2B),
        Color(0xFF38BDF8),
        Color(0xFFFFFFFF),
    )
    var hue by remember { mutableFloatStateOf(190f) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            swatches.forEach { swatch ->
                val isSelected = swatch == currentColor
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) TextPrimary else ObsidianBorder,
                            shape = CircleShape,
                        )
                        .clickable { onColorSelected(swatch) }
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Hue", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Slider(
                value = hue,
                onValueChange = { nextHue ->
                    hue = nextHue
                    onColorSelected(Color.hsv(nextHue, 0.92f, 1f))
                },
                valueRange = 0f..360f,
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_orb_hue_slider"),
                colors = SliderDefaults.colors(thumbColor = currentColor, activeTrackColor = currentColor),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioAndAiTabContent(
    state: StudioUiState,
    onUploadAudio: () -> Unit,
    onToggleMute: () -> Unit,
    onRemoveAudio: () -> Unit,
    onToggleMicSync: (Boolean) -> Unit,
    onAskGemini: (String) -> Unit,
) {
    var vibePrompt by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Music Upload (MP3 / MP4)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = ObsidianCard,
            border = BorderStroke(1.dp, ObsidianBorderSubtle),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.MusicNote, contentDescription = null, tint = ElectricCyan)
                        Text("Music Track (MP3 / MP4)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    }
                    Button(
                        onClick = onUploadAudio,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("upload_music_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan,
                            contentColor = ObsidianSurfaceSolid,
                        ),
                    ) {
                        Text(if (state.audioTrack == null) "Load Track" else "Replace")
                    }
                }

                if (state.isAnalyzingAudio) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ElectricCyan)
                    Text("Analyzing BPM & frequency spectrum...", style = MaterialTheme.typography.bodySmall, color = ElectricCyan)
                }

                val track = state.audioTrack
                if (track != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Synced ${track.detectedBpm} BPM • Energy ${(track.energyLevel * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan,
                            )
                        }
                        IconButton(
                            onClick = onToggleMute,
                            modifier = Modifier.testTag("mute_audio_button"),
                        ) {
                            Icon(
                                imageVector = if (track.isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = stringResource(R.string.cd_mute_audio),
                                tint = if (track.isMuted) CrimsonEnergy else ElectricCyan,
                            )
                        }
                        IconButton(
                            onClick = onRemoveAudio,
                            modifier = Modifier.testTag("remove_audio_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = stringResource(R.string.cd_remove_audio),
                                tint = TextSecondary,
                            )
                        }
                    }
                }

                // Live Microphone Beat Sync Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = null,
                            tint = if (state.micSyncEnabled) ElectricCyan else TextSecondary,
                        )
                        Column {
                            Text("Live Mic Beat Sync", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                            Text(
                                text = if (state.micPermissionDenied) {
                                    "Microphone permission denied"
                                } else if (state.micSyncEnabled) {
                                    "Listening to room audio live"
                                } else {
                                    "Pulse headbob to live mic input"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.micPermissionDenied) CrimsonEnergy else TextSecondary,
                            )
                        }
                    }
                    Switch(
                        checked = state.micSyncEnabled,
                        onCheckedChange = onToggleMicSync,
                        modifier = Modifier.testTag("mic_sync_switch"),
                    )
                }

                if (state.audioTrack != null || state.micSyncEnabled) {
                    // Compact 3-band live audio reactive meter
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                        LinearProgressIndicator(progress = { state.liveBass }, modifier = Modifier.weight(1f).height(5.dp), color = CrimsonEnergy)
                        LinearProgressIndicator(progress = { state.liveMid }, modifier = Modifier.weight(1f).height(5.dp), color = ElectricCyan)
                        LinearProgressIndicator(progress = { state.liveTreble }, modifier = Modifier.weight(1f).height(5.dp), color = NeonViolet)
                    }
                }
            }
        }

        // Gemini AI Director
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = ObsidianCard,
            border = BorderStroke(1.dp, NeonViolet.copy(alpha = 0.5f)),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = NeonViolet)
                    Text("Gemini AI Scene Director", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Anime Boss Fight", "Phonk Heavy Bass", "Cyberpunk Chill").forEach { chip ->
                        FilterChip(
                            selected = vibePrompt == chip,
                            onClick = { vibePrompt = chip },
                            label = { Text(chip, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = vibePrompt,
                        onValueChange = { vibePrompt = it },
                        placeholder = { Text("Describe vibe or match character...", style = MaterialTheme.typography.bodySmall) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("gemini_prompt_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonViolet,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                        ),
                    )
                    Button(
                        onClick = { onAskGemini(vibePrompt) },
                        enabled = state.geminiState !is GeminiDirectorState.Loading && state.geminiState !is GeminiDirectorState.Streaming,
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("ask_gemini_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonViolet, contentColor = TextPrimary),
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Direct")
                    }
                }

                when (val gState = state.geminiState) {
                    is GeminiDirectorState.Loading -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = NeonViolet)
                            Text("Gemini analyzing stage & music...", style = MaterialTheme.typography.bodySmall, color = NeonViolet)
                        }
                    }
                    is GeminiDirectorState.Streaming -> {
                        Text(gState.partialNote, style = MaterialTheme.typography.bodySmall, color = NeonViolet)
                    }
                    is GeminiDirectorState.Success -> {
                        Text(
                            text = gState.recommendation.directorNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = ElectricCyan,
                        )
                    }
                    is GeminiDirectorState.Error -> {
                        Text(
                            text = gState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = CrimsonEnergy,
                        )
                    }
                    GeminiDirectorState.Idle -> Unit
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportAndPlaybackTabContent(
    state: StudioUiState,
    onTogglePlayPause: () -> Unit,
    onBpmChange: (Int) -> Unit,
    onBounceChange: (Int) -> Unit,
    onGrooveStyleChange: (GrooveStyle) -> Unit,
    onExportVideo: () -> Unit,
    onExportPng: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StudioSliderRow(
            label = "Tempo (BPM)",
            valueText = "${state.bpm} BPM",
            value = state.bpm.toFloat(),
            range = 60f..200f,
            testTag = "bpm_slider",
            onValueChange = { onBpmChange(it.toInt()) },
        )

        StudioSliderRow(
            label = "Bounce Intensity",
            valueText = "${state.bounceIntensity}%",
            value = state.bounceIntensity.toFloat(),
            range = 0f..100f,
            testTag = "bounce_slider",
            onValueChange = { onBounceChange(it.toInt()) },
        )

        Text("Groove Style (1–4)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GrooveStyle.entries.forEach { style ->
                FilterChip(
                    selected = state.grooveStyle == style,
                    onClick = { onGrooveStyleChange(style) },
                    label = { Text("${style.index}. ${style.label}", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("groove_style_${style.index}"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricCyanContainer,
                        selectedLabelColor = ElectricCyan,
                    ),
                )
            }
        }

        val isExporting = state.exportState is ExportState.Exporting
        if (state.exportState is ExportState.Exporting) {
            LinearProgressIndicator(
                progress = { state.exportState.progress },
                modifier = Modifier.fillMaxWidth(),
                color = ElectricCyan,
            )
            Text(state.exportState.message, style = MaterialTheme.typography.bodySmall, color = ElectricCyan)
        } else if (state.exportState is ExportState.Error) {
            Text(state.exportState.message, style = MaterialTheme.typography.bodySmall, color = CrimsonEnergy)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("tab_play_pause_button"),
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.cd_play_pause),
                    tint = ElectricCyan,
                )
            }

            Button(
                onClick = onExportVideo,
                enabled = !isExporting,
                modifier = Modifier
                    .weight(1.3f)
                    .height(48.dp)
                    .testTag("download_video_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = ObsidianSurfaceSolid,
                ),
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Download Video", fontWeight = FontWeight.Bold, maxLines = 1)
            }

            OutlinedButton(
                onClick = onExportPng,
                enabled = !isExporting,
                modifier = Modifier
                    .weight(0.9f)
                    .height(48.dp)
                    .testTag("save_png_button"),
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.Image, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save PNG", color = TextPrimary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    testTag: String,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = ElectricCyan,
                activeTrackColor = ElectricCyan,
                inactiveTrackColor = ObsidianBorder,
            ),
        )
    }
}
