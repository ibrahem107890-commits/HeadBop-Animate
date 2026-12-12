package com.example.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.example.model.CharacterPreset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class HeadTransform(
    val bobY: Float,
    val swayX: Float,
    val tiltDeg: Float,
    val scaleX: Float,
    val scaleY: Float,
)

data class PresetBodyMetrics(
    val headCenterX: Float,
    val headCenterY: Float,
    val rightHandX: Float,
    val rightHandY: Float,
    val leftHandX: Float,
    val leftHandY: Float,
    val auraColor: Int,
)

/**
 * Draws crisp, spill-free layered anime-style character presets onto any [Canvas].
 * Every character has a grounded torso/legs layer and an independent head layer
 * pivoting around the neck joint so headbobs look snappy and organic.
 */
object CharacterPresetPainter {

    private data class Palette(
        val skin: Int,
        val skinShadow: Int,
        val hairMain: Int,
        val hairHighlight: Int,
        val outfitPrimary: Int,
        val outfitSecondary: Int,
        val accent: Int,
        val eyeColor: Int,
        val outline: Int = 0xFF10131C.toInt(),
    )

    private fun paletteFor(preset: CharacterPreset, combat: Boolean): Palette = when (preset) {
        CharacterPreset.KURO -> if (!combat) {
            Palette(
                skin = 0xFFF7D5C2.toInt(),
                skinShadow = 0xFFDFB098.toInt(),
                hairMain = 0xFF1A1F2E.toInt(),
                hairHighlight = 0xFF394666.toInt(),
                outfitPrimary = 0xFF1E2436.toInt(),
                outfitSecondary = 0xFF2B354F.toInt(),
                accent = 0xFF00E5FF.toInt(),
                eyeColor = 0xFF00E5FF.toInt(),
            )
        } else {
            Palette(
                skin = 0xFFF3CCB8.toInt(),
                skinShadow = 0xFFD99E86.toInt(),
                hairMain = 0xFF111522.toInt(),
                hairHighlight = 0xFF00E5FF.toInt(),
                outfitPrimary = 0xFF101522.toInt(),
                outfitSecondary = 0xFF25324E.toInt(),
                accent = 0xFF00F5FF.toInt(),
                eyeColor = 0xFF00FFFF.toInt(),
            )
        }

        CharacterPreset.AKIRA -> if (!combat) {
            Palette(
                skin = 0xFFF5D0BC.toInt(),
                skinShadow = 0xFFDCAA90.toInt(),
                hairMain = 0xFF2A141E.toInt(),
                hairHighlight = 0xFF8C243D.toInt(),
                outfitPrimary = 0xFFB81D3A.toInt(),
                outfitSecondary = 0xFF211C24.toInt(),
                accent = 0xFFFF4769.toInt(),
                eyeColor = 0xFFFF4769.toInt(),
            )
        } else {
            Palette(
                skin = 0xFFF2C5AE.toInt(),
                skinShadow = 0xFFD4967D.toInt(),
                hairMain = 0xFF220C14.toInt(),
                hairHighlight = 0xFFFF5C2B.toInt(),
                outfitPrimary = 0xFF8F1228.toInt(),
                outfitSecondary = 0xFF18141B.toInt(),
                accent = 0xFFFF6E2E.toInt(),
                eyeColor = 0xFFFF842E.toInt(),
            )
        }

        CharacterPreset.NOVA -> if (!combat) {
            Palette(
                skin = 0xFFFCE0D2.toInt(),
                skinShadow = 0xFFE3B8A4.toInt(),
                hairMain = 0xFFE8EAFA.toInt(),
                hairHighlight = 0xFFC084FC.toInt(),
                outfitPrimary = 0xFF2A1D4E.toInt(),
                outfitSecondary = 0xFF432C7A.toInt(),
                accent = 0xFFA855F7.toInt(),
                eyeColor = 0xFFC084FC.toInt(),
            )
        } else {
            Palette(
                skin = 0xFFF8D8C8.toInt(),
                skinShadow = 0xFFDFAD96.toInt(),
                hairMain = 0xFFFFF2CC.toInt(),
                hairHighlight = 0xFFFFD147.toInt(),
                outfitPrimary = 0xFF211347.toInt(),
                outfitSecondary = 0xFFD49B24.toInt(),
                accent = 0xFFFFD147.toInt(),
                eyeColor = 0xFFFFD84D.toInt(),
            )
        }

        CharacterPreset.VEX -> if (!combat) {
            Palette(
                skin = 0xFFCE9472.toInt(),
                skinShadow = 0xFFA86F50.toInt(),
                hairMain = 0xFF181A24.toInt(),
                hairHighlight = 0xFF38BDF8.toInt(),
                outfitPrimary = 0xFF202A3D.toInt(),
                outfitSecondary = 0xFF141824.toInt(),
                accent = 0xFF38BDF8.toInt(),
                eyeColor = 0xFF38BDF8.toInt(),
            )
        } else {
            Palette(
                skin = 0xFFC78B69.toInt(),
                skinShadow = 0xFF9F6547.toInt(),
                hairMain = 0xFF12131C.toInt(),
                hairHighlight = 0xFFFF2E93.toInt(),
                outfitPrimary = 0xFF1A1F33.toInt(),
                outfitSecondary = 0xFF311B3D.toInt(),
                accent = 0xFFFF2E93.toInt(),
                eyeColor = 0xFFFF49A1.toInt(),
            )
        }
    }

    fun drawPresetCharacter(
        canvas: Canvas,
        preset: CharacterPreset,
        centerX: Float,
        groundY: Float,
        scaleUnit: Float,
        headTx: HeadTransform,
        torsoDipY: Float,
        torsoSwayX: Float,
        combatBlend: Float,
        hasRightHandOrb: Boolean,
        beatPulse: Float,
    ): PresetBodyMetrics {
        val isCombat = combatBlend >= 0.5f
        val pal = paletteFor(preset, isCombat)
        val u = scaleUnit

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = pal.outline
            strokeWidth = (u * 0.018f).coerceAtLeast(2f)
        }

        val crouchFactor = combatBlend
        val stanceSpread = u * (0.20f + 0.14f * crouchFactor)
        val hipY = groundY - u * (0.64f - 0.10f * crouchFactor) + torsoDipY * 0.65f
        val shoulderY = hipY - u * (0.50f - 0.04f * crouchFactor) + torsoDipY * 0.35f
        val torsoCenterX = centerX + torsoSwayX

        // --- 1. GROUNDED LEGS & BOOTS ---
        val leftFootX = centerX - stanceSpread
        val rightFootX = centerX + stanceSpread
        val leftKneeX = leftFootX - u * 0.04f * crouchFactor
        val rightKneeX = rightFootX + u * 0.04f * crouchFactor
        val kneeY = (hipY + groundY) * 0.52f + u * 0.03f * crouchFactor

        drawLeg(canvas, torsoCenterX - u * 0.10f, hipY, leftKneeX, kneeY, leftFootX, groundY, u, pal, fillPaint, strokePaint)
        drawLeg(canvas, torsoCenterX + u * 0.10f, hipY, rightKneeX, kneeY, rightFootX, groundY, u, pal, fillPaint, strokePaint)

        // --- 2. TORSO & OUTFIT ---
        val torsoHalfWTop = u * (0.21f + 0.03f * crouchFactor)
        val torsoHalfWBot = u * 0.15f
        val torsoPath = Path().apply {
            moveTo(torsoCenterX - torsoHalfWTop, shoulderY)
            lineTo(torsoCenterX + torsoHalfWTop, shoulderY)
            lineTo(torsoCenterX + torsoHalfWBot, hipY + u * 0.05f)
            lineTo(torsoCenterX - torsoHalfWBot, hipY + u * 0.05f)
            close()
        }
        fillPaint.shader = LinearGradient(
            torsoCenterX, shoulderY, torsoCenterX, hipY,
            pal.outfitPrimary, pal.outfitSecondary, Shader.TileMode.CLAMP
        )
        canvas.drawPath(torsoPath, fillPaint)
        fillPaint.shader = null
        canvas.drawPath(torsoPath, strokePaint)

        // Jacket / Armor / Cloak trim
        drawOutfitDetails(canvas, preset, torsoCenterX, shoulderY, hipY, torsoHalfWTop, u, pal, isCombat, fillPaint, strokePaint)

        // --- 3. NECK (anchored to torso so head sits seamlessly above it) ---
        val neckBaseY = shoulderY + u * 0.02f
        val neckTopY = shoulderY - u * 0.13f
        val neckRect = RectF(
            torsoCenterX - u * 0.068f,
            neckTopY,
            torsoCenterX + u * 0.068f,
            neckBaseY
        )
        fillPaint.color = pal.skinShadow
        canvas.drawRoundRect(neckRect, u * 0.04f, u * 0.04f, fillPaint)
        canvas.drawRoundRect(neckRect, u * 0.04f, u * 0.04f, strokePaint)

        // --- 4. ARMS (Standard Idle/Orb vs Combat Guard Fists) ---
        val leftShoulderX = torsoCenterX - torsoHalfWTop
        val rightShoulderX = torsoCenterX + torsoHalfWTop

        val leftElbowX: Float
        val leftElbowY: Float
        val leftHandX: Float
        val leftHandY: Float

        val rightElbowX: Float
        val rightElbowY: Float
        val rightHandX: Float
        val rightHandY: Float

        if (isCombat) {
            // Grounded combat guard: both fists raised in front of torso/chin
            val punchBob = sin(beatPulse * PI.toFloat()) * u * 0.02f
            leftElbowX = leftShoulderX - u * 0.11f
            leftElbowY = shoulderY + u * 0.20f
            leftHandX = torsoCenterX - u * 0.15f
            leftHandY = shoulderY + u * 0.02f + punchBob

            rightElbowX = rightShoulderX + u * 0.12f
            rightElbowY = shoulderY + u * 0.22f
            rightHandX = torsoCenterX + u * 0.18f
            rightHandY = shoulderY + u * 0.06f - punchBob
        } else {
            // Standard mode: relaxed left arm + raised right hand if holding Energy Orb
            leftElbowX = leftShoulderX - u * 0.08f
            leftElbowY = shoulderY + u * 0.21f
            leftHandX = leftShoulderX - u * 0.04f
            leftHandY = hipY + u * 0.02f

            if (hasRightHandOrb) {
                rightElbowX = rightShoulderX + u * 0.13f
                rightElbowY = shoulderY + u * 0.16f
                rightHandX = rightShoulderX + u * 0.23f
                rightHandY = shoulderY - u * 0.03f + torsoDipY * 0.4f
            } else {
                rightElbowX = rightShoulderX + u * 0.08f
                rightElbowY = shoulderY + u * 0.21f
                rightHandX = rightShoulderX + u * 0.04f
                rightHandY = hipY + u * 0.02f
            }
        }

        drawArm(canvas, leftShoulderX, shoulderY + u * 0.03f, leftElbowX, leftElbowY, leftHandX, leftHandY, u, pal, isCombat, fillPaint, strokePaint)
        drawArm(canvas, rightShoulderX, shoulderY + u * 0.03f, rightElbowX, rightElbowY, rightHandX, rightHandY, u, pal, isCombat, fillPaint, strokePaint)

        // --- 5. INDEPENDENT HEAD LAYER (pivoting at neck joint) ---
        val neckPivotX = torsoCenterX
        val neckPivotY = neckTopY + u * 0.03f
        val headCenterX = neckPivotX + headTx.swayX
        val headCenterY = neckPivotY - u * 0.21f + headTx.bobY

        canvas.save()
        canvas.translate(headCenterX, headCenterY)
        canvas.rotate(headTx.tiltDeg)
        canvas.scale(headTx.scaleX, headTx.scaleY)

        drawHead(canvas, preset, u, pal, isCombat, fillPaint, strokePaint)

        canvas.restore()

        return PresetBodyMetrics(
            headCenterX = headCenterX,
            headCenterY = headCenterY,
            rightHandX = rightHandX,
            rightHandY = rightHandY,
            leftHandX = leftHandX,
            leftHandY = leftHandY,
            auraColor = pal.accent,
        )
    }

    private fun drawLeg(
        canvas: Canvas,
        hipX: Float,
        hipY: Float,
        kneeX: Float,
        kneeY: Float,
        footX: Float,
        groundY: Float,
        u: Float,
        pal: Palette,
        fillPaint: Paint,
        strokePaint: Paint,
    ) {
        val legPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path().apply {
            moveTo(hipX, hipY)
            lineTo(kneeX, kneeY)
            lineTo(footX, groundY - u * 0.05f)
        }
        legPaint.color = pal.outline
        legPaint.strokeWidth = u * 0.135f
        canvas.drawPath(path, legPaint)

        legPaint.color = pal.outfitSecondary
        legPaint.strokeWidth = u * 0.105f
        canvas.drawPath(path, legPaint)

        // Boot / sneaker
        val bootDir = if (footX >= kneeX) 1f else -1f
        val bootRect = RectF(
            footX - u * 0.08f,
            groundY - u * 0.09f,
            footX + u * 0.11f * bootDir.coerceAtLeast(0.75f),
            groundY
        )
        fillPaint.color = pal.outfitPrimary
        canvas.drawRoundRect(bootRect, u * 0.035f, u * 0.035f, fillPaint)
        canvas.drawRoundRect(bootRect, u * 0.035f, u * 0.035f, strokePaint)

        // Accent sole stripe
        fillPaint.color = pal.accent
        canvas.drawRect(
            bootRect.left + u * 0.01f,
            bootRect.bottom - u * 0.022f,
            bootRect.right - u * 0.01f,
            bootRect.bottom - u * 0.005f,
            fillPaint
        )
    }

    private fun drawArm(
        canvas: Canvas,
        sx: Float,
        sy: Float,
        ex: Float,
        ey: Float,
        hx: Float,
        hy: Float,
        u: Float,
        pal: Palette,
        isCombat: Boolean,
        fillPaint: Paint,
        strokePaint: Paint,
    ) {
        val armPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
            lineTo(hx, hy)
        }
        armPaint.color = pal.outline
        armPaint.strokeWidth = u * 0.11f
        canvas.drawPath(path, armPaint)

        armPaint.color = pal.outfitPrimary
        armPaint.strokeWidth = u * 0.082f
        canvas.drawPath(path, armPaint)

        // Fist / Hand
        val fistR = u * (if (isCombat) 0.068f else 0.056f)
        fillPaint.color = if (isCombat) pal.outfitSecondary else pal.skin
        canvas.drawCircle(hx, hy, fistR, fillPaint)
        canvas.drawCircle(hx, hy, fistR, strokePaint)

        if (isCombat) {
            fillPaint.color = pal.accent
            canvas.drawCircle(hx, hy, fistR * 0.48f, fillPaint)
        }
    }

    private fun drawOutfitDetails(
        canvas: Canvas,
        preset: CharacterPreset,
        cx: Float,
        shoulderY: Float,
        hipY: Float,
        halfW: Float,
        u: Float,
        pal: Palette,
        isCombat: Boolean,
        fillPaint: Paint,
        strokePaint: Paint,
    ) {
        // Center chest emblem / V-stripe
        fillPaint.color = pal.accent
        val stripe = Path().apply {
            moveTo(cx - u * 0.045f, shoulderY)
            lineTo(cx + u * 0.045f, shoulderY)
            lineTo(cx + u * 0.02f, hipY + u * 0.02f)
            lineTo(cx - u * 0.02f, hipY + u * 0.02f)
            close()
        }
        canvas.drawPath(stripe, fillPaint)

        // Collar / shoulder armor in Combat Mode
        if (isCombat) {
            fillPaint.color = pal.outfitSecondary
            val leftPad = RectF(cx - halfW - u * 0.06f, shoulderY - u * 0.05f, cx - halfW + u * 0.11f, shoulderY + u * 0.08f)
            val rightPad = RectF(cx + halfW - u * 0.11f, shoulderY - u * 0.05f, cx + halfW + u * 0.06f, shoulderY + u * 0.08f)
            canvas.drawRoundRect(leftPad, u * 0.04f, u * 0.04f, fillPaint)
            canvas.drawRoundRect(leftPad, u * 0.04f, u * 0.04f, strokePaint)
            canvas.drawRoundRect(rightPad, u * 0.04f, u * 0.04f, fillPaint)
            canvas.drawRoundRect(rightPad, u * 0.04f, u * 0.04f, strokePaint)
        }

        // Preset-specific chest motif
        when (preset) {
            CharacterPreset.NOVA -> {
                // Astral diamond crest
                val crest = Path().apply {
                    moveTo(cx, shoulderY + u * 0.09f)
                    lineTo(cx + u * 0.06f, shoulderY + u * 0.16f)
                    lineTo(cx, shoulderY + u * 0.23f)
                    lineTo(cx - u * 0.06f, shoulderY + u * 0.16f)
                    close()
                }
                fillPaint.color = pal.accent
                canvas.drawPath(crest, fillPaint)
                canvas.drawPath(crest, strokePaint)
            }
            CharacterPreset.VEX -> {
                // Soundbar chest equalizer
                fillPaint.color = pal.accent
                for (i in -2..2) {
                    val h = u * (0.04f + (2 - kotlin.math.abs(i)) * 0.022f)
                    canvas.drawRoundRect(
                        RectF(cx + i * u * 0.032f - u * 0.008f, shoulderY + u * 0.19f - h, cx + i * u * 0.032f + u * 0.008f, shoulderY + u * 0.19f),
                        4f, 4f, fillPaint
                    )
                }
            }
            CharacterPreset.KURO, CharacterPreset.AKIRA -> {
                // Belt & sash buckle
                fillPaint.color = pal.outline
                canvas.drawRect(cx - u * 0.15f, hipY - u * 0.04f, cx + u * 0.15f, hipY + u * 0.01f, fillPaint)
                fillPaint.color = pal.accent
                canvas.drawRoundRect(RectF(cx - u * 0.04f, hipY - u * 0.045f, cx + u * 0.04f, hipY + u * 0.015f), 4f, 4f, fillPaint)
            }
        }
    }

    private fun drawHead(
        canvas: Canvas,
        preset: CharacterPreset,
        u: Float,
        pal: Palette,
        isCombat: Boolean,
        fillPaint: Paint,
        strokePaint: Paint,
    ) {
        val headRx = u * 0.22f
        val headRy = u * 0.24f

        // Back hair volume
        fillPaint.color = pal.hairMain
        canvas.drawCircle(0f, -u * 0.03f, headRx * 1.16f, fillPaint)
        canvas.drawCircle(0f, -u * 0.03f, headRx * 1.16f, strokePaint)

        // Face oval with slight anime chin taper
        val facePath = Path().apply {
            moveTo(-headRx * 0.92f, -headRy * 0.35f)
            quadTo(-headRx * 0.95f, headRy * 0.55f, 0f, headRy * 0.96f)
            quadTo(headRx * 0.95f, headRy * 0.55f, headRx * 0.92f, -headRy * 0.35f)
            quadTo(0f, -headRy * 1.05f, -headRx * 0.92f, -headRy * 0.35f)
            close()
        }
        fillPaint.color = pal.skin
        canvas.drawPath(facePath, fillPaint)
        canvas.drawPath(facePath, strokePaint)

        // Anime Eyes (sharp & expressive)
        val eyeY = u * 0.03f
        val eyeOffsetX = u * 0.095f
        for (dir in listOf(-1f, 1f)) {
            val ex = dir * eyeOffsetX
            // Sclera
            fillPaint.color = Color.WHITE
            val eyeRect = RectF(ex - u * 0.048f, eyeY - u * 0.036f, ex + u * 0.048f, eyeY + u * 0.036f)
            canvas.drawOval(eyeRect, fillPaint)
            // Iris
            fillPaint.color = pal.eyeColor
            canvas.drawCircle(ex, eyeY, u * 0.029f, fillPaint)
            // Pupil
            fillPaint.color = 0xFF0A0C12.toInt()
            canvas.drawCircle(ex, eyeY, u * 0.014f, fillPaint)
            // Specular highlight
            fillPaint.color = Color.WHITE
            canvas.drawCircle(ex - u * 0.011f, eyeY - u * 0.012f, u * 0.009f, fillPaint)
            // Brow / Combat fierce brow
            val browAngle = if (isCombat) dir * -0.025f else dir * -0.008f
            val browPaint = Paint(strokePaint).apply { strokeWidth = u * 0.018f }
            canvas.drawLine(
                ex - u * 0.052f,
                eyeY - u * 0.052f - browAngle,
                ex + u * 0.052f,
                eyeY - u * 0.052f + browAngle,
                browPaint
            )
        }

        // Mouth (confident smirk or fierce combat grit)
        val mouthPaint = Paint(strokePaint).apply { strokeWidth = u * 0.014f }
        if (isCombat) {
            fillPaint.color = Color.WHITE
            val mouthRect = RectF(-u * 0.042f, u * 0.12f, u * 0.042f, u * 0.155f)
            canvas.drawRoundRect(mouthRect, 6f, 6f, fillPaint)
            canvas.drawRoundRect(mouthRect, 6f, 6f, mouthPaint)
        } else {
            val mouthPath = Path().apply {
                moveTo(-u * 0.035f, u * 0.135f)
                quadTo(0f, u * 0.16f, u * 0.045f, u * 0.13f)
            }
            canvas.drawPath(mouthPath, mouthPaint)
        }

        // Spiky front bangs & hair silhouette
        val bangsPath = Path().apply {
            moveTo(-headRx * 1.12f, -u * 0.02f)
            lineTo(-headRx * 0.95f, -headRy * 0.95f)
            lineTo(-headRx * 0.42f, -headRy * 1.24f)
            lineTo(0f, -headRy * 1.05f)
            lineTo(headRx * 0.45f, -headRy * 1.26f)
            lineTo(headRx * 0.95f, -headRy * 0.92f)
            lineTo(headRx * 1.12f, -u * 0.02f)
            lineTo(headRx * 0.72f, -u * 0.09f)
            lineTo(headRx * 0.35f, -u * 0.01f)
            lineTo(0f, -u * 0.10f)
            lineTo(-headRx * 0.36f, -u * 0.00f)
            lineTo(-headRx * 0.74f, -u * 0.09f)
            close()
        }
        fillPaint.color = pal.hairMain
        canvas.drawPath(bangsPath, fillPaint)
        canvas.drawPath(bangsPath, strokePaint)

        // Hair highlight streak
        fillPaint.color = pal.hairHighlight
        val streak = Path().apply {
            moveTo(-headRx * 0.35f, -headRy * 0.78f)
            lineTo(0f, -headRy * 0.32f)
            lineTo(headRx * 0.18f, -headRy * 0.75f)
            close()
        }
        canvas.drawPath(streak, fillPaint)

        // Preset Accessories
        when (preset) {
            CharacterPreset.VEX -> {
                // Studio Headphones
                val bandPaint = Paint(strokePaint).apply {
                    color = pal.accent
                    strokeWidth = u * 0.036f
                }
                canvas.drawArc(
                    RectF(-headRx * 1.18f, -headRy * 1.16f, headRx * 1.18f, headRy * 0.6f),
                    185f, 170f, false, bandPaint
                )
                fillPaint.color = pal.outfitPrimary
                for (dir in listOf(-1f, 1f)) {
                    val cup = RectF(dir * headRx * 1.06f - u * 0.055f, -u * 0.08f, dir * headRx * 1.06f + u * 0.055f, u * 0.08f)
                    canvas.drawRoundRect(cup, u * 0.03f, u * 0.03f, fillPaint)
                    canvas.drawRoundRect(cup, u * 0.03f, u * 0.03f, strokePaint)
                    fillPaint.color = pal.accent
                    canvas.drawCircle(dir * headRx * 1.06f, 0f, u * 0.024f, fillPaint)
                    fillPaint.color = pal.outfitPrimary
                }
            }
            CharacterPreset.KURO -> {
                if (isCombat) {
                    // Cyber-Oni glowing visor across eyes
                    fillPaint.color = Color.argb(180, 0, 229, 255)
                    val visor = RectF(-headRx * 0.78f, eyeY - u * 0.042f, headRx * 0.78f, eyeY + u * 0.036f)
                    canvas.drawRoundRect(visor, u * 0.025f, u * 0.025f, fillPaint)
                    canvas.drawRoundRect(visor, u * 0.025f, u * 0.025f, strokePaint)
                }
            }
            CharacterPreset.AKIRA -> {
                // Headband with flowing knot tail
                fillPaint.color = pal.accent
                val band = RectF(-headRx * 0.98f, -u * 0.14f, headRx * 0.98f, -u * 0.075f)
                canvas.drawRoundRect(band, u * 0.02f, u * 0.02f, fillPaint)
                canvas.drawRoundRect(band, u * 0.02f, u * 0.02f, strokePaint)
            }
            CharacterPreset.NOVA -> {
                if (isCombat) {
                    // Celestial crown halo
                    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        color = pal.accent
                        strokeWidth = u * 0.024f
                    }
                    canvas.drawOval(RectF(-headRx * 0.85f, -headRy * 1.48f, headRx * 0.85f, -headRy * 1.18f), haloPaint)
                }
            }
        }
    }
}
