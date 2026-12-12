package com.example.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.model.CustomCutoutData
import com.example.model.DynamicBackgroundEffect
import com.example.model.GrooveStyle
import com.example.model.HandOrbMode
import com.example.model.StageRenderParams
import com.example.model.SubjectSelection
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Deterministic renderer used identically by:
 * 1) Live Jetpack Compose preview Canvas
 * 2) MP4 Video Exporter (MediaCodec)
 * 3) PNG Snapshot Exporter
 *
 * Guarantees a completely flat, solid #00FF00 chroma-key green screen background with
 * zero stage glow, zero drop shadows, and zero green spill on skin/hair/outfit.
 */
object ChromaStageRenderer {

    const val CHROMA_GREEN_INT: Int = 0xFF00FF00.toInt()
    private const val EYELASH_OFF_WHITE: Int = 0xFFE6E1D5.toInt()

    fun drawStage(
        canvas: Canvas,
        width: Float,
        height: Float,
        params: StageRenderParams,
    ) {
        // 1. Flat, solid chroma-key green background (#00FF00) - ZERO glow, ZERO shadow, ZERO vignette
        canvas.drawColor(CHROMA_GREEN_INT)

        val unit = min(width * 0.56f, height * 0.44f)
        val centerX = width * 0.5f
        val groundY = height * 0.86f

        val intensity = params.bounceIntensity.coerceIn(0f, 1f)
        val reactiveBoost = 1f + (params.audioBass * 0.48f + params.audioMid * 0.22f)
        val effectiveIntensity = (intensity * reactiveBoost).coerceIn(0f, 1.45f)

        val beatRad = params.beatPhase * 2f * PI.toFloat()
        val headTx = computeHeadTransform(params.grooveStyle, beatRad, params.beatPhase, effectiveIntensity, unit)
        val torsoDipY = computeTorsoDip(params.grooveStyle, beatRad, effectiveIntensity, unit)
        val torsoSwayX = if (params.grooveStyle == GrooveStyle.SIDE_SWAY) {
            sin(beatRad * 0.5f) * unit * 0.032f * effectiveIntensity
        } else 0f

        // Approximate character body bounds for non-overlapping Anime Eyes & behind-body FX
        val approxHeadX = centerX + torsoSwayX + headTx.swayX
        val approxHeadY = groundY - unit * (1.28f - 0.12f * params.combatBlend) + torsoDipY + headTx.bobY
        val bodyCenterY = groundY - unit * 0.78f

        // 2. Dynamic Background Effects (strictly BEHIND the character)
        when (params.backgroundEffect) {
            DynamicBackgroundEffect.NONE -> Unit
            DynamicBackgroundEffect.ANIME_EYES -> drawAnimeEyesEffect(
                canvas = canvas,
                width = width,
                height = height,
                centerX = centerX,
                bodyCenterY = bodyCenterY,
                targetX = approxHeadX,
                targetY = approxHeadY,
                unit = unit,
                timeSec = params.timeSec,
                beatPhase = params.beatPhase,
                pulse = params.audioBass,
            )
            DynamicBackgroundEffect.MERGING_ORBS -> drawMergingOrbsEffect(
                canvas = canvas,
                cx = centerX,
                cy = bodyCenterY - unit * 0.08f,
                unit = unit,
                timeSec = params.timeSec,
                pulse = params.audioBass + params.audioMid * 0.5f,
            )
        }

        // 3. Signature Aura (Standard Mode only, behind character so character pixels have zero spill)
        val activeAuraAlpha = if (!params.combatMode) params.auraBlend else 0f
        if (activeAuraAlpha > 0.02f) {
            val auraColor = when (val subj = params.subject) {
                is SubjectSelection.Preset -> subj.preset.accentColorInt
                is SubjectSelection.Custom -> 0xFF00E5FF.toInt()
            }
            drawSignatureAura(
                canvas = canvas,
                cx = centerX + torsoSwayX,
                cy = bodyCenterY,
                unit = unit,
                colorInt = auraColor,
                alphaFactor = activeAuraAlpha,
                timeSec = params.timeSec,
                beatPulse = params.audioBass,
            )
        }

        // 4. Combat Mode Ambient Aura & Grounded Stance Energy (behind arms/character)
        if (params.combatBlend > 0.02f) {
            val combatColor = when (val subj = params.subject) {
                is SubjectSelection.Preset -> subj.preset.combatColorInt
                is SubjectSelection.Custom -> 0xFFFF4D2E.toInt()
            }
            drawCombatAuraBackdrop(
                canvas = canvas,
                cx = centerX + torsoSwayX,
                cy = bodyCenterY + unit * 0.06f,
                unit = unit,
                colorInt = combatColor,
                alphaFactor = params.combatBlend,
                timeSec = params.timeSec,
            )
        }

        // 5. Character Rendering (Presets or Custom Uploaded Cutout with Head-to-Neck Split)
        val hasOrb = !params.combatMode && params.handOrbMode != HandOrbMode.NONE
        val bodyMetrics: PresetBodyMetrics = when (val subj = params.subject) {
            is SubjectSelection.Preset -> CharacterPresetPainter.drawPresetCharacter(
                canvas = canvas,
                preset = subj.preset,
                centerX = centerX,
                groundY = groundY,
                scaleUnit = unit,
                headTx = headTx,
                torsoDipY = torsoDipY,
                torsoSwayX = torsoSwayX,
                combatBlend = params.combatBlend,
                hasRightHandOrb = hasOrb,
                beatPulse = params.beatPhase,
            )

            is SubjectSelection.Custom -> drawCustomSubjectWithNeckSplit(
                canvas = canvas,
                data = subj.data,
                centerX = centerX,
                groundY = groundY,
                unit = unit,
                headTx = headTx,
                torsoDipY = torsoDipY,
                torsoSwayX = torsoSwayX,
                combatBlend = params.combatBlend,
                hasRightHandOrb = hasOrb,
                beatPhase = params.beatPhase,
            )
        }

        // 6. Combat Mode Raised Energy Fists Overlay (for Custom images or extra punchy combat energy on presets)
        if (params.combatBlend > 0.05f) {
            val combatColor = bodyMetrics.auraColor
            drawCombatFistEnergy(
                canvas = canvas,
                x = bodyMetrics.leftHandX,
                y = bodyMetrics.leftHandY,
                unit = unit,
                colorInt = combatColor,
                alphaFactor = params.combatBlend,
                timeSec = params.timeSec,
            )
            drawCombatFistEnergy(
                canvas = canvas,
                x = bodyMetrics.rightHandX,
                y = bodyMetrics.rightHandY,
                unit = unit,
                colorInt = combatColor,
                alphaFactor = params.combatBlend,
                timeSec = params.timeSec,
            )
        }

        // 7. Standard Mode Hand Energy Orb (automatically disabled in Combat Mode)
        if (hasOrb) {
            val orbColor = when (params.handOrbMode) {
                HandOrbMode.RED -> 0xFFFF2442.toInt()
                HandOrbMode.BLUE -> 0xFF1A8CFF.toInt()
                HandOrbMode.CUSTOM -> params.customOrbColorInt
                HandOrbMode.NONE -> 0
            }
            drawHandEnergyOrb(
                canvas = canvas,
                cx = bodyMetrics.rightHandX,
                cy = bodyMetrics.rightHandY - unit * 0.06f,
                unit = unit,
                orbColor = orbColor,
                timeSec = params.timeSec,
                pulse = params.audioTreble + params.audioBass * 0.5f,
            )
        }
    }

    private fun computeHeadTransform(
        style: GrooveStyle,
        beatRad: Float,
        beatPhase: Float,
        intensity: Float,
        unit: Float,
    ): HeadTransform {
        val rawSin = sin(beatRad)
        val snapDown = ((1f - cos(beatRad)) * 0.5f).pow(1.6f) // crisp down-beat nod

        return when (style) {
            GrooveStyle.CLASSIC_NOD -> {
                val bob = snapDown * unit * 0.095f * intensity
                val tilt = snapDown * 6.5f * intensity
                val squashY = 1f - snapDown * 0.055f * intensity
                val squashX = 1f + snapDown * 0.042f * intensity
                HeadTransform(bobY = bob, swayX = 0f, tiltDeg = tilt, scaleX = squashX, scaleY = squashY)
            }
            GrooveStyle.SIDE_SWAY -> {
                val halfWave = sin(beatRad * 0.5f)
                val bob = absSin(beatRad) * unit * 0.065f * intensity
                val sway = halfWave * unit * 0.085f * intensity
                val tilt = halfWave * 11f * intensity
                HeadTransform(bobY = bob, swayX = sway, tiltDeg = tilt, scaleX = 1f, scaleY = 1f - absSin(beatRad) * 0.03f * intensity)
            }
            GrooveStyle.ENERGETIC_BOUNCE -> {
                val dbl = absSin(beatRad * 1.5f)
                val bob = dbl * unit * 0.11f * intensity
                val sway = sin(beatRad) * unit * 0.045f * intensity
                val tilt = sin(beatRad) * 9f * intensity
                val squashY = 1f - dbl * 0.075f * intensity
                val squashX = 1f + dbl * 0.06f * intensity
                HeadTransform(bobY = bob, swayX = sway, tiltDeg = tilt, scaleX = squashX, scaleY = squashY)
            }
            GrooveStyle.HEAVY_BASS_BOB -> {
                val slam = ((beatPhase % 1f).let { p -> if (p < 0.25f) sin(p / 0.25f * PI.toFloat() * 0.5f) else cos((p - 0.25f) / 0.75f * PI.toFloat() * 0.5f) }).coerceIn(0f, 1f)
                val bob = slam * unit * 0.145f * intensity
                val tilt = slam * 11f * intensity
                val squashY = 1f - slam * 0.095f * intensity
                val squashX = 1f + slam * 0.08f * intensity
                HeadTransform(bobY = bob, swayX = rawSin * unit * 0.02f * intensity, tiltDeg = tilt, scaleX = squashX, scaleY = squashY)
            }
        }
    }

    private fun computeTorsoDip(style: GrooveStyle, beatRad: Float, intensity: Float, unit: Float): Float {
        return when (style) {
            GrooveStyle.CLASSIC_NOD -> ((1f - cos(beatRad)) * 0.5f) * unit * 0.025f * intensity
            GrooveStyle.SIDE_SWAY -> absSin(beatRad) * unit * 0.02f * intensity
            GrooveStyle.ENERGETIC_BOUNCE -> absSin(beatRad * 1.5f) * unit * 0.042f * intensity
            GrooveStyle.HEAVY_BASS_BOB -> ((1f - cos(beatRad)) * 0.5f).pow(1.4f) * unit * 0.055f * intensity
        }
    }

    private fun absSin(rad: Float): Float = kotlin.math.abs(sin(rad))

    private fun drawCustomSubjectWithNeckSplit(
        canvas: Canvas,
        data: CustomCutoutData,
        centerX: Float,
        groundY: Float,
        unit: Float,
        headTx: HeadTransform,
        torsoDipY: Float,
        torsoSwayX: Float,
        combatBlend: Float,
        hasRightHandOrb: Boolean,
        beatPhase: Float,
    ): PresetBodyMetrics {
        val fullBmp = data.processedBitmap
        val targetHeight = unit * (1.42f - 0.10f * combatBlend)
        val aspect = fullBmp.width.toFloat() / max(1, fullBmp.height).toFloat()
        val targetWidth = targetHeight * aspect

        val crouchScaleX = 1f + 0.10f * combatBlend
        val crouchScaleY = 1f - 0.07f * combatBlend

        val drawWidth = targetWidth * crouchScaleX
        val drawHeight = targetHeight * crouchScaleY
        val left = centerX + torsoSwayX - drawWidth * 0.5f
        val top = groundY - drawHeight + torsoDipY
        val splitY = top + drawHeight * data.neckSplitRatio

        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // 1. Grounded Torso Bitmap (from neck line down to groundY)
        val torsoDest = RectF(left, splitY - drawHeight * 0.03f, left + drawWidth, groundY + torsoDipY * 0.25f)
        canvas.drawBitmap(data.torsoBitmap, null, torsoDest, bmpPaint)

        // 2. Independent Head Bitmap (pivots & bobs above the neck joint!)
        val headDestHeight = drawHeight * data.neckSplitRatio + drawHeight * 0.04f
        val headPivotX = centerX + torsoSwayX
        val headPivotY = splitY

        canvas.save()
        canvas.translate(headPivotX + headTx.swayX, headPivotY + headTx.bobY)
        canvas.rotate(headTx.tiltDeg)
        canvas.scale(headTx.scaleX, headTx.scaleY)
        val headLocalRect = RectF(-drawWidth * 0.5f, -headDestHeight, drawWidth * 0.5f, drawHeight * 0.025f)
        canvas.drawBitmap(data.headBitmap, null, headLocalRect, bmpPaint)
        canvas.restore()

        val handOffset = drawWidth.coerceAtLeast(unit * 0.45f) * 0.42f
        val punchBob = sin(beatPhase * PI.toFloat()) * unit * 0.02f
        val leftHandX = if (combatBlend > 0.5f) centerX - unit * 0.20f else centerX - handOffset
        val leftHandY = if (combatBlend > 0.5f) splitY + unit * 0.24f + punchBob else splitY + unit * 0.36f
        val rightHandX = if (combatBlend > 0.5f) centerX + unit * 0.20f else if (hasRightHandOrb) centerX + handOffset + unit * 0.14f else centerX + handOffset
        val rightHandY = if (combatBlend > 0.5f) splitY + unit * 0.20f - punchBob else if (hasRightHandOrb) splitY + unit * 0.16f else splitY + unit * 0.36f

        // In Combat Mode for custom images, draw raised glowing guard gauntlets so the stance feels unmistakably battle-ready
        if (combatBlend > 0.05f) {
            val gauntletPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((220 * combatBlend).toInt(), 28, 32, 48)
                style = Paint.Style.FILL
            }
            val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((255 * combatBlend).toInt(), 255, 82, 46)
                style = Paint.Style.STROKE
                strokeWidth = unit * 0.016f
            }
            val r = unit * 0.072f
            canvas.drawCircle(leftHandX, leftHandY, r, gauntletPaint)
            canvas.drawCircle(leftHandX, leftHandY, r, rimPaint)
            canvas.drawCircle(rightHandX, rightHandY, r, gauntletPaint)
            canvas.drawCircle(rightHandX, rightHandY, r, rimPaint)
        }

        return PresetBodyMetrics(
            headCenterX = headPivotX + headTx.swayX,
            headCenterY = headPivotY - headDestHeight * 0.48f + headTx.bobY,
            rightHandX = rightHandX,
            rightHandY = rightHandY,
            leftHandX = leftHandX,
            leftHandY = leftHandY,
            auraColor = if (combatBlend > 0.5f) 0xFFFF522E.toInt() else 0xFF00E5FF.toInt(),
        )
    }

    /**
     * Multiple large glowing anime eyes opening close around the character without overlapping their body,
     * staring directly at the character with visible, soft off-white eyelashes (#E6E1D5).
     */
    private fun drawAnimeEyesEffect(
        canvas: Canvas,
        width: Float,
        height: Float,
        centerX: Float,
        bodyCenterY: Float,
        targetX: Float,
        targetY: Float,
        unit: Float,
        timeSec: Float,
        beatPhase: Float,
        pulse: Float,
    ) {
        // Safe perimeter anchor offsets around character silhouette (never overlapping central body)
        val safeSideOffset = max(unit * 0.56f, width * 0.29f).coerceAtMost(width * 0.41f)
        val eyeSpecs = listOf(
            EyeSpec(centerX - safeSideOffset, bodyCenterY - unit * 0.44f, unit * 0.165f, 0.0f),
            EyeSpec(centerX + safeSideOffset, bodyCenterY - unit * 0.40f, unit * 0.155f, 0.9f),
            EyeSpec(centerX - safeSideOffset * 1.04f, bodyCenterY + unit * 0.02f, unit * 0.185f, 1.7f),
            EyeSpec(centerX + safeSideOffset * 1.04f, bodyCenterY + unit * 0.05f, unit * 0.175f, 2.4f),
            EyeSpec(centerX - safeSideOffset * 0.72f, (bodyCenterY - unit * 0.80f).coerceAtLeast(height * 0.14f), unit * 0.135f, 3.1f),
            EyeSpec(centerX + safeSideOffset * 0.72f, (bodyCenterY - unit * 0.76f).coerceAtLeast(height * 0.14f), unit * 0.135f, 3.9f),
        )

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val lashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = EYELASH_OFF_WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        eyeSpecs.forEach { spec ->
            // Organic periodic blink & open animation
            val cycle = (timeSec * 0.75f + spec.phaseOffset) % 4.5f
            val blinkOpen = when {
                cycle < 0.22f -> (cycle / 0.22f)
                cycle > 4.25f -> ((4.5f - cycle) / 0.25f)
                else -> 1f
            }.coerceIn(0.08f, 1f)

            val eyeW = spec.radius * 1.25f
            val eyeH = spec.radius * 0.76f * blinkOpen * (1f + pulse * 0.08f)

            // Crisp dark-violet sclera frame so soft off-white eyelashes (#E6E1D5) are clearly visible
            val eyeBounds = RectF(spec.x - eyeW, spec.y - eyeH, spec.x + eyeW, spec.y + eyeH)
            fillPaint.color = 0xFF140D26.toInt()
            canvas.drawOval(eyeBounds, fillPaint)

            // Inner glowing iris staring directly at character's head
            val dx = targetX - spec.x
            val dy = targetY - spec.y
            val angle = atan2(dy, dx)
            val lookDist = spec.radius * 0.34f
            val pupilX = spec.x + cos(angle) * lookDist
            val pupilY = spec.y + sin(angle) * lookDist * blinkOpen

            val irisR = spec.radius * 0.48f * min(1f, blinkOpen * 1.2f)
            fillPaint.shader = RadialGradient(
                pupilX, pupilY, irisR.coerceAtLeast(4f),
                intArrayOf(0xFFFFE57F.toInt(), 0xFFFF3D7F.toInt(), 0xFF6B1D9E.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.save()
            val clipPath = Path().apply { addOval(eyeBounds, Path.Direction.CW) }
            canvas.clipPath(clipPath)
            canvas.drawCircle(pupilX, pupilY, irisR, fillPaint)
            fillPaint.shader = null

            // Slit pupil
            fillPaint.color = 0xFF0A0614.toInt()
            canvas.drawOval(
                RectF(pupilX - irisR * 0.24f, pupilY - irisR * 0.65f, pupilX + irisR * 0.24f, pupilY + irisR * 0.65f),
                fillPaint
            )
            // Specular gleam
            fillPaint.color = EYELASH_OFF_WHITE
            canvas.drawCircle(pupilX - irisR * 0.25f, pupilY - irisR * 0.28f, irisR * 0.14f, fillPaint)
            canvas.restore()

            // Soft off-white eyelashes (#E6E1D5) - upper lid curve, flared lashes, and lower lid curve
            lashPaint.strokeWidth = (spec.radius * 0.11f).coerceAtLeast(3f)
            val upperLid = Path().apply {
                moveTo(spec.x - eyeW * 1.06f, spec.y + eyeH * 0.05f)
                quadTo(spec.x, spec.y - eyeH * 1.25f, spec.x + eyeW * 1.06f, spec.y + eyeH * 0.05f)
            }
            canvas.drawPath(upperLid, lashPaint)

            // Individual distinct anime eyelashes in #E6E1D5
            lashPaint.strokeWidth = (spec.radius * 0.075f).coerceAtLeast(2.2f)
            for (i in -3..3) {
                val t = i / 3.5f
                val bx = spec.x + eyeW * t * 0.92f
                val by = spec.y - eyeH * (1f - t * t * 0.72f) * 0.96f
                val tipX = bx + t * spec.radius * 0.26f
                val tipY = by - spec.radius * 0.34f * (1f - kotlin.math.abs(t) * 0.25f)
                canvas.drawLine(bx, by, tipX, tipY, lashPaint)
            }

            // Subtle lower #E6E1D5 lash rim
            lashPaint.strokeWidth = (spec.radius * 0.065f).coerceAtLeast(2f)
            val lowerLid = Path().apply {
                moveTo(spec.x - eyeW * 0.92f, spec.y + eyeH * 0.22f)
                quadTo(spec.x, spec.y + eyeH * 1.15f, spec.x + eyeW * 0.92f, spec.y + eyeH * 0.22f)
            }
            canvas.drawPath(lowerLid, lashPaint)
        }
    }

    private data class EyeSpec(val x: Float, val y: Float, val radius: Float, val phaseOffset: Float)

    /**
     * Two opposing energy orbs (Red & Blue) merging behind the character into a
     * glowing purple sphere that spins steadily in place.
     */
    private fun drawMergingOrbsEffect(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        unit: Float,
        timeSec: Float,
        pulse: Float,
    ) {
        val sphereRadius = unit * (0.48f + pulse * 0.05f)
        val spinDeg = (timeSec * 96f) % 360f
        val orbitOffset = unit * 0.30f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        // Central merged glowing purple sphere (stationary center, steady internal spin)
        fillPaint.shader = RadialGradient(
            cx, cy, sphereRadius * 1.25f,
            intArrayOf(0xFFF3D9FF.toInt(), 0xFFA855F7.toInt(), 0xFF6B21A8.toInt(), 0x006B21A8),
            floatArrayOf(0f, 0.42f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, sphereRadius * 1.25f, fillPaint)
        fillPaint.shader = null

        // Opposing Red & Blue energy orbs feeding and merging into the purple sphere
        val redX = cx - cos(Math.toRadians(spinDeg.toDouble())).toFloat() * orbitOffset
        val redY = cy - sin(Math.toRadians(spinDeg.toDouble())).toFloat() * orbitOffset * 0.35f
        val blueX = cx + cos(Math.toRadians(spinDeg.toDouble())).toFloat() * orbitOffset
        val blueY = cy + sin(Math.toRadians(spinDeg.toDouble())).toFloat() * orbitOffset * 0.35f

        val subOrbR = unit * 0.24f
        fillPaint.shader = RadialGradient(
            redX, redY, subOrbR,
            intArrayOf(0xFFFFD6DC.toInt(), 0xFFFF1E42.toInt(), 0x00FF1E42),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(redX, redY, subOrbR, fillPaint)

        fillPaint.shader = RadialGradient(
            blueX, blueY, subOrbR,
            intArrayOf(0xFFD6F0FF.toInt(), 0xFF1A8CFF.toInt(), 0x001A8CFF),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(blueX, blueY, subOrbR, fillPaint)
        fillPaint.shader = null

        // Steady spinning orbital vortex rings around the purple sphere
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(spinDeg)

        arcPaint.strokeWidth = unit * 0.028f
        arcPaint.color = 0xFFFF3358.toInt()
        canvas.drawArc(
            RectF(-sphereRadius * 0.88f, -sphereRadius * 0.88f, sphereRadius * 0.88f, sphereRadius * 0.88f),
            0f, 130f, false, arcPaint
        )
        arcPaint.color = 0xFF2997FF.toInt()
        canvas.drawArc(
            RectF(-sphereRadius * 0.88f, -sphereRadius * 0.88f, sphereRadius * 0.88f, sphereRadius * 0.88f),
            180f, 130f, false, arcPaint
        )
        arcPaint.strokeWidth = unit * 0.02f
        arcPaint.color = 0xFFE9D5FF.toInt()
        canvas.drawArc(
            RectF(-sphereRadius * 0.62f, -sphereRadius * 0.62f, sphereRadius * 0.62f, sphereRadius * 0.62f),
            45f, 110f, false, arcPaint
        )
        canvas.drawArc(
            RectF(-sphereRadius * 0.62f, -sphereRadius * 0.62f, sphereRadius * 0.62f, sphereRadius * 0.62f),
            225f, 110f, false, arcPaint
        )
        canvas.restore()
    }

    private fun drawSignatureAura(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        unit: Float,
        colorInt: Int,
        alphaFactor: Float,
        timeSec: Float,
        beatPulse: Float,
    ) {
        val r = Color.red(colorInt)
        val g = Color.green(colorInt)
        val b = Color.blue(colorInt)
        val pulseR = unit * (0.72f + sin(timeSec * 5f) * 0.04f + beatPulse * 0.08f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(
            cx, cy, pulseR,
            intArrayOf(
                Color.argb((190 * alphaFactor).toInt(), r, g, b),
                Color.argb((110 * alphaFactor).toInt(), r, g, b),
                Color.argb(0, r, g, b)
            ),
            floatArrayOf(0.25f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawOval(RectF(cx - pulseR * 0.72f, cy - pulseR * 1.05f, cx + pulseR * 0.72f, cy + pulseR * 0.95f), paint)
        paint.shader = null

        // Rising crisp energy wisps
        val wispPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((210 * alphaFactor).toInt(), r, g, b)
            style = Paint.Style.STROKE
            strokeWidth = unit * 0.02f
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0 until 6) {
            val side = if (i % 2 == 0) -1f else 1f
            val xOff = side * unit * (0.24f + (i / 2) * 0.09f)
            val rise = ((timeSec * 1.4f + i * 0.37f) % 1f)
            val yStart = cy + unit * 0.45f - rise * unit * 0.95f
            val yEnd = yStart - unit * 0.22f
            canvas.drawLine(cx + xOff, yStart, cx + xOff * 0.92f, yEnd, wispPaint)
        }
    }

    private fun drawCombatAuraBackdrop(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        unit: Float,
        colorInt: Int,
        alphaFactor: Float,
        timeSec: Float,
    ) {
        val r = Color.red(colorInt)
        val g = Color.green(colorInt)
        val b = Color.blue(colorInt)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = unit * 0.025f
            color = Color.argb((220 * alphaFactor).toInt(), r, g, b)
        }
        // Jagged combat energy burst lines behind crouched warrior
        for (i in 0 until 8) {
            val angle = Math.toRadians((i * 45.0) + (timeSec * 40.0) % 45.0)
            val inner = unit * 0.34f
            val outer = unit * (0.68f + (i % 2) * 0.14f)
            canvas.drawLine(
                cx + cos(angle).toFloat() * inner,
                cy + sin(angle).toFloat() * inner,
                cx + cos(angle).toFloat() * outer,
                cy + sin(angle).toFloat() * outer,
                paint
            )
        }
    }

    private fun drawCombatFistEnergy(
        canvas: Canvas,
        x: Float,
        y: Float,
        unit: Float,
        colorInt: Int,
        alphaFactor: Float,
        timeSec: Float,
    ) {
        val r = Color.red(colorInt)
        val g = Color.green(colorInt)
        val b = Color.blue(colorInt)
        val radius = unit * (0.14f + sin(timeSec * 14f) * 0.015f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(
            x, y, radius,
            intArrayOf(
                Color.argb((240 * alphaFactor).toInt(), 255, 255, 255),
                Color.argb((210 * alphaFactor).toInt(), r, g, b),
                Color.argb(0, r, g, b),
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius, paint)
    }

    private fun drawHandEnergyOrb(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        unit: Float,
        orbColor: Int,
        timeSec: Float,
        pulse: Float,
    ) {
        val r = Color.red(orbColor)
        val g = Color.green(orbColor)
        val b = Color.blue(orbColor)
        val orbRadius = unit * (0.135f + pulse * 0.025f + sin(timeSec * 8f) * 0.008f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(
            cx, cy, orbRadius * 1.45f,
            intArrayOf(
                Color.WHITE,
                Color.argb(245, r, g, b),
                Color.argb(140, r, g, b),
                Color.argb(0, r, g, b)
            ),
            floatArrayOf(0f, 0.34f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, orbRadius * 1.45f, paint)
        paint.shader = null

        // Orbiting energy ring
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(230, min(255, r + 60), min(255, g + 60), min(255, b + 60))
            strokeWidth = unit * 0.014f
        }
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate((timeSec * 140f) % 360f)
        canvas.drawOval(RectF(-orbRadius * 1.1f, -orbRadius * 0.42f, orbRadius * 1.1f, orbRadius * 0.42f), ringPaint)
        canvas.restore()
    }
}
