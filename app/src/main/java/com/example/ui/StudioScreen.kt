package com.example.ui

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.ExportState
import com.example.model.StudioPanelTab
import com.example.render.ChromaStageRenderer
import com.example.ui.theme.ChromaGreen
import com.example.ui.theme.CrimsonEnergy
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.StudioViewModel

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StudioScreen(viewModel: StudioViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Restore controls on system Back when controls are hidden
    BackHandler(enabled = state.controlsHidden) {
        viewModel.setControlsHidden(false)
    }

    // Smooth mid-animation transitions for Aura & Combat Mode
    val auraBlend by animateFloatAsState(
        targetValue = if (state.signatureAura && !state.combatMode) 1f else 0f,
        animationSpec = tween(durationMillis = 360),
        label = "auraBlend",
    )
    val combatBlend by animateFloatAsState(
        targetValue = if (state.combatMode) 1f else 0f,
        animationSpec = tween(durationMillis = 360),
        label = "combatBlend",
    )

    // Continuous 60fps animation clock synced to BPM
    var timeSec by remember { mutableFloatStateOf(0f) }
    var beatPhase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(state.isPlaying, state.bpm) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L && state.isPlaying) {
                    val dt = ((frameNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    timeSec += dt
                    beatPhase += dt * (state.bpm / 60f)
                }
                lastNs = frameNs
            }
        }
    }

    // Zero-permission Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri: Uri? -> uri?.let { viewModel.importCustomImageUri(it) } }
    )

    // Document Image File Picker
    val imageFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri: Uri? -> uri?.let { viewModel.importCustomImageUri(it) } }
    )

    // Audio MP3 / MP4 Picker
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri: Uri? -> uri?.let { viewModel.loadAudioTrack(it) } }
    )

    // Runtime Microphone Permission
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            if (granted) viewModel.setMicSyncEnabled(true)
            else viewModel.onMicPermissionDenied()
        }
    )

    // Drag & Drop support onto the stage canvas
    val dragAndDropTarget = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val clipData = event.toAndroidDragEvent().clipData ?: return false
                for (i in 0 until clipData.itemCount) {
                    val uri = clipData.getItemAt(i).uri
                    if (uri != null) {
                        viewModel.importCustomImageUri(uri)
                        return true
                    }
                }
                return false
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ChromaGreen) // Pure flat #00FF00 background
            .dragAndDropTarget(
                shouldStartDragAndDrop = { event ->
                    event.mimeTypes().any { it.startsWith("image/") }
                },
                target = dragAndDropTarget,
            )
    ) {
        val isWideScreen = maxWidth >= 700.dp

        // 1. FULL-BLEED PURE #00FF00 CHROMA-KEY STAGE CANVAS
        Canvas(modifier = Modifier.fillMaxSize()) {
            val renderParams = viewModel.buildRenderParams(
                timeSec = timeSec,
                beatPhase = beatPhase,
                auraBlend = auraBlend,
                combatBlend = combatBlend,
            )
            drawIntoCanvas { canvas ->
                ChromaStageRenderer.drawStage(
                    canvas = canvas.nativeCanvas,
                    width = size.width,
                    height = size.height,
                    params = renderParams,
                )
            }
        }

        // 2. FLOATING TOP HUD BAR (Hidden cleanly when controlsHidden == true)
        AnimatedVisibility(
            visible = !state.controlsHidden,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(
                        onClick = { viewModel.togglePlayPause() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("play_pause_button"),
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = ElectricCyan,
                        )
                    }

                    Text(
                        text = "${state.bpm} BPM",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                    )

                    Spacer(Modifier.width(4.dp))

                    Surface(
                        onClick = { viewModel.setCombatMode(!state.combatMode) },
                        shape = CircleShape,
                        color = if (state.combatMode) CrimsonEnergy else ObsidianBorderSubtle,
                        modifier = Modifier
                            .height(36.dp)
                            .testTag("quick_combat_pill"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (state.combatMode) "COMBAT" else "STANDARD",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                            )
                        }
                    }

                    IconButton(
                        onClick = { viewModel.setControlsHidden(true) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("hide_controls_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VisibilityOff,
                            contentDescription = stringResource(R.string.cd_hide_controls),
                            tint = TextSecondary,
                        )
                    }
                }
            }
        }

        // 3. TINY CORNER RESTORE ICON WHEN CONTROLS ARE HIDDEN
        if (state.controlsHidden) {
            IconButton(
                onClick = { viewModel.setControlsHidden(false) },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(10.dp)
                    .size(48.dp)
                    .testTag("restore_controls_button"),
            ) {
                Surface(
                    shape = CircleShape,
                    color = ObsidianSurface.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, ObsidianBorder),
                ) {
                    Box(
                        modifier = Modifier.size(34.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Visibility,
                            contentDescription = stringResource(R.string.cd_restore_controls),
                            tint = TextPrimary.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // 4. FLOATING OBSIDIAN-GLASS CONTROL PANEL (Bottom dock on phone, Side dock on tablet/landscape)
        AnimatedVisibility(
            visible = !state.controlsHidden,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(220)),
            modifier = if (isWideScreen) {
                Modifier
                    .align(Alignment.CenterEnd)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(end = 16.dp, top = 68.dp, bottom = 16.dp)
                    .width(370.dp)
                    .fillMaxHeight()
            } else {
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .fillMaxWidth()
            },
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header bar with collapse/expand toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "HEADBOP STUDIO",
                                style = MaterialTheme.typography.titleSmall,
                                color = ElectricCyan,
                            )
                            Text(
                                text = "Chroma #00FF00 • ${state.grooveStyle.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                        IconButton(
                            onClick = { viewModel.togglePanelExpanded() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("toggle_panel_expand"),
                        ) {
                            Icon(
                                imageVector = if (state.isPanelExpanded) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                contentDescription = stringResource(R.string.cd_toggle_panel),
                                tint = TextPrimary,
                            )
                        }
                    }

                    if (state.isPanelExpanded) {
                        ScrollableTabRow(
                            selectedTabIndex = state.selectedTab.ordinal,
                            containerColor = androidx.compose.ui.graphics.Color.Transparent,
                            contentColor = ElectricCyan,
                            edgePadding = 12.dp,
                            divider = {},
                        ) {
                            StudioPanelTab.entries.forEach { tab ->
                                Tab(
                                    selected = state.selectedTab == tab,
                                    onClick = { viewModel.setSelectedTab(tab) },
                                    modifier = Modifier.testTag("tab_${tab.name.lowercase()}"),
                                    text = {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (state.selectedTab == tab) ElectricCyan else TextSecondary,
                                        )
                                    },
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isWideScreen) Modifier.weight(1f) else Modifier.heightIn(max = 310.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            when (state.selectedTab) {
                                StudioPanelTab.CHARACTER -> CharacterTabContent(
                                    state = state,
                                    onSelectPreset = viewModel::selectPreset,
                                    onSwitchToCustom = viewModel::switchToCustomSubject,
                                    onPickPhoto = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    onPickFile = {
                                        imageFileLauncher.launch(arrayOf("image/*"))
                                    },
                                    onPasteClipboard = {
                                        pasteImageFromClipboard(context, viewModel)
                                    },
                                    onSelectRemovalMode = viewModel::setRemovalMode,
                                    onToleranceChange = viewModel::setCutoutTolerance,
                                    onNeckSplitChange = viewModel::setNeckSplitRatio,
                                )

                                StudioPanelTab.FX_MODE -> FxAndStanceTabContent(
                                    state = state,
                                    onCombatModeChange = viewModel::setCombatMode,
                                    onSignatureAuraChange = viewModel::setSignatureAura,
                                    onHandOrbModeChange = viewModel::setHandOrbMode,
                                    onCustomOrbColorChange = viewModel::setCustomOrbColor,
                                    onBackgroundEffectChange = viewModel::setBackgroundEffect,
                                )

                                StudioPanelTab.AUDIO_AI -> AudioAndAiTabContent(
                                    state = state,
                                    onUploadAudio = {
                                        audioPickerLauncher.launch(arrayOf("audio/*", "video/mp4"))
                                    },
                                    onToggleMute = viewModel::toggleAudioMute,
                                    onRemoveAudio = viewModel::removeAudioTrack,
                                    onToggleMicSync = { enable ->
                                        if (enable) {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            viewModel.setMicSyncEnabled(false)
                                        }
                                    },
                                    onAskGemini = viewModel::askGeminiDirector,
                                )

                                StudioPanelTab.EXPORT -> ExportAndPlaybackTabContent(
                                    state = state,
                                    onTogglePlayPause = viewModel::togglePlayPause,
                                    onBpmChange = viewModel::setBpm,
                                    onBounceChange = viewModel::setBounceIntensity,
                                    onGrooveStyleChange = viewModel::setGrooveStyle,
                                    onExportVideo = {
                                        viewModel.exportGreenScreenVideo(auraBlend, combatBlend)
                                    },
                                    onExportPng = {
                                        viewModel.exportPngSnapshot(timeSec, beatPhase, auraBlend, combatBlend)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. IN-PAGE EXPORT PREVIEW & SAVE MODAL
        when (val exportState = state.exportState) {
            is ExportState.VideoReady -> ExportPreviewModal(
                uri = exportState.uri,
                fileName = exportState.fileName,
                isVideo = true,
                onDismiss = viewModel::dismissExportState,
            )
            is ExportState.PngSaved -> ExportPreviewModal(
                uri = exportState.uri,
                fileName = exportState.fileName,
                isVideo = false,
                onDismiss = viewModel::dismissExportState,
            )
            else -> Unit
        }
    }
}

private fun pasteImageFromClipboard(context: Context, viewModel: StudioViewModel) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = clipboard?.primaryClip
    if (clip == null || clip.itemCount == 0) {
        Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
        return
    }
    val item = clip.getItemAt(0)
    val uri = item.uri
    if (uri != null) {
        viewModel.importCustomImageUri(uri)
        return
    }
    // Attempt opening clipboard stream if MIME is image/*
    val desc = clip.description
    if (desc != null && (0 until desc.mimeTypeCount).any { desc.getMimeType(it).startsWith("image/") }) {
        val intentUri = item.intent?.data
        if (intentUri != null) {
            viewModel.importCustomImageUri(intentUri)
            return
        }
        val textUri = item.text?.toString()?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (textUri != null && textUri.scheme in listOf("content", "file")) {
            viewModel.importCustomImageUri(textUri)
            return
        }
    }
    Toast.makeText(context, "Copy an image or image URI to paste", Toast.LENGTH_SHORT).show()
}
