package com.example.processing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.example.model.BackgroundRemovalMode
import com.example.model.CustomCutoutData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object BackgroundCutoutProcessor {

    private const val MAX_DIMENSION = 640

    suspend fun decodeFromUri(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return@withContext null

        var sampleSize = 1
        while (origW / sampleSize > MAX_DIMENSION * 2 || origH / sampleSize > MAX_DIMENSION * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream: InputStream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return@withContext null

        normalizeBitmapSize(decoded)
    }

    fun normalizeBitmapSize(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val maxSide = max(w, h)
        val scaled = if (maxSide > MAX_DIMENSION) {
            val scale = MAX_DIMENSION.toFloat() / maxSide.toFloat()
            Bitmap.createScaledBitmap(
                source,
                max(1, (w * scale).toInt()),
                max(1, (h * scale).toInt()),
                true
            )
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        }
        return if (scaled.config != Bitmap.Config.ARGB_8888) {
            scaled.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            scaled
        }
    }

    suspend fun processCutout(
        originalBitmap: Bitmap,
        mode: BackgroundRemovalMode,
        tolerance: Int,
        neckSplitRatio: Float,
        sourceUri: Uri? = null,
        displayName: String = "Custom Image",
    ): CustomCutoutData = withContext(Dispatchers.Default) {
        val w = originalBitmap.width
        val h = originalBitmap.height
        val pixels = IntArray(w * h)
        originalBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val resultPixels = when (mode) {
            BackgroundRemovalMode.ORIGINAL -> pixels.copyOf()
            BackgroundRemovalMode.AUTO_CUT -> removeBackgroundEdgeFloodFill(pixels, w, h, tolerance, portraitBias = false)
            BackgroundRemovalMode.PORTRAIT_CUTOUT -> removeBackgroundEdgeFloodFill(pixels, w, h, tolerance, portraitBias = true)
        }

        val fullProcessed = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(resultPixels, 0, w, 0, 0, w, h)
        }

        val cropped = if (mode == BackgroundRemovalMode.ORIGINAL) {
            fullProcessed
        } else {
            cropToVisibleBounds(fullProcessed)
        }

        val (headBmp, torsoBmp) = splitHeadAndTorso(cropped, neckSplitRatio)

        CustomCutoutData(
            sourceUri = sourceUri,
            displayName = displayName,
            originalBitmap = originalBitmap,
            processedBitmap = cropped,
            headBitmap = headBmp,
            torsoBitmap = torsoBmp,
            neckSplitRatio = neckSplitRatio.coerceIn(0.20f, 0.60f),
            removalMode = mode,
            tolerance = tolerance,
        )
    }

    private fun removeBackgroundEdgeFloodFill(
        pixels: IntArray,
        w: Int,
        h: Int,
        tolerance: Int,
        portraitBias: Boolean,
    ): IntArray {
        val out = pixels.copyOf()
        val n = w * h
        val visited = BooleanArray(n)
        val isBg = BooleanArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0

        // Sample corner & edge palette to estimate background
        val edgeSamples = mutableListOf<Int>()
        for (x in 0 until w step max(1, w / 16)) {
            edgeSamples.add(pixels[x])
            edgeSamples.add(pixels[(h - 1) * w + x])
        }
        for (y in 0 until h step max(1, h / 16)) {
            edgeSamples.add(pixels[y * w])
            edgeSamples.add(pixels[y * w + (w - 1)])
        }

        var avgR = 0L
        var avgG = 0L
        var avgB = 0L
        var opaqueCount = 0
        for (c in edgeSamples) {
            if (Color.alpha(c) > 20) {
                avgR += Color.red(c)
                avgG += Color.green(c)
                avgB += Color.blue(c)
                opaqueCount++
            }
        }
        val bgR = if (opaqueCount > 0) (avgR / opaqueCount).toInt() else 255
        val bgG = if (opaqueCount > 0) (avgG / opaqueCount).toInt() else 255
        val bgB = if (opaqueCount > 0) (avgB / opaqueCount).toInt() else 255

        val baseThreshold = tolerance.toFloat() * 2.55f + 12f

        fun enqueueIfBg(idx: Int) {
            if (visited[idx]) return
            visited[idx] = true
            val px = pixels[idx]
            val a = Color.alpha(px)
            if (a < 25) {
                isBg[idx] = true
                queue[tail++] = idx
                return
            }
            val x = idx % w
            val y = idx / w
            val dist = colorDist(px, bgR, bgG, bgB)
            val effectiveThreshold = if (portraitBias) {
                val nx = abs((x.toFloat() / w) - 0.5f) * 2f // 0 center, 1 edge
                val ny = (y.toFloat() / h)
                val centerProtect = if (nx < 0.34f && ny in 0.12f..0.88f) 0.62f else 1.12f
                baseThreshold * centerProtect
            } else {
                baseThreshold
            }

            if (dist <= effectiveThreshold) {
                isBg[idx] = true
                queue[tail++] = idx
            }
        }

        // Seed all 4 borders
        for (x in 0 until w) {
            enqueueIfBg(x)
            enqueueIfBg((h - 1) * w + x)
        }
        for (y in 0 until h) {
            enqueueIfBg(y * w)
            enqueueIfBg(y * w + (w - 1))
        }

        // Flood fill contiguous background regions using local neighbor similarity + global bg similarity
        while (head < tail) {
            val cur = queue[head++]
            val cx = cur % w
            val cy = cur / w
            val curPx = pixels[cur]

            val neighbors = arrayOf(
                if (cx > 0) cur - 1 else -1,
                if (cx < w - 1) cur + 1 else -1,
                if (cy > 0) cur - w else -1,
                if (cy < h - 1) cur + w else -1,
            )

            for (nb in neighbors) {
                if (nb < 0 || visited[nb]) continue
                val nPx = pixels[nb]
                val nAlpha = Color.alpha(nPx)
                if (nAlpha < 25) {
                    visited[nb] = true
                    isBg[nb] = true
                    queue[tail++] = nb
                    continue
                }
                val nx = nb % w
                val ny = nb / w
                val distBg = colorDist(nPx, bgR, bgG, bgB)
                val distLocal = colorDist(nPx, Color.red(curPx), Color.green(curPx), Color.blue(curPx))

                var thresh = baseThreshold
                if (portraitBias) {
                    val centerDistX = abs((nx.toFloat() / w) - 0.5f) * 2f
                    val inSubjectCore = centerDistX < 0.32f && ny > h * 0.14f && ny < h * 0.90f
                    if (inSubjectCore) thresh *= 0.60f
                }

                if (distBg <= thresh || (distLocal <= thresh * 0.42f && distBg <= thresh * 1.45f)) {
                    visited[nb] = true
                    isBg[nb] = true
                    queue[tail++] = nb
                }
            }
        }

        // Clear background & apply 2-pass soft alpha feather + green-spill suppression on edges
        val distToBg = IntArray(n) { 3 }
        for (i in 0 until n) {
            if (isBg[i]) {
                out[i] = Color.TRANSPARENT
                distToBg[i] = 0
            }
        }

        // Compute 1-pixel and 2-pixel edge border distance for soft feathering
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                if (!isBg[i]) {
                    if (isBg[i - 1] || isBg[i + 1] || isBg[i - w] || isBg[i + w]) {
                        distToBg[i] = 1
                    }
                }
            }
        }
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                if (distToBg[i] > 1) {
                    if (distToBg[i - 1] == 1 || distToBg[i + 1] == 1 || distToBg[i - w] == 1 || distToBg[i + w] == 1) {
                        distToBg[i] = 2
                    }
                }
            }
        }

        for (i in 0 until n) {
            val d = distToBg[i]
            if (d == 1 || d == 2) {
                val px = out[i]
                val a = Color.alpha(px)
                if (a > 0) {
                    var r = Color.red(px)
                    var g = Color.green(px)
                    var b = Color.blue(px)
                    // Green-spill suppression on edge pixels
                    val maxRb = max(r, b)
                    if (g > maxRb) {
                        g = (g + maxRb) / 2
                    }
                    val factor = if (d == 1) 0.45f else 0.82f
                    out[i] = Color.argb((a * factor).toInt().coerceIn(0, 255), r, g, b)
                }
            }
        }
        return out
    }

    private fun colorDist(px: Int, r2: Int, g2: Int, b2: Int): Float {
        val dr = (Color.red(px) - r2).toFloat()
        val dg = (Color.green(px) - g2).toFloat()
        val db = (Color.blue(px) - b2).toFloat()
        return sqrt(dr * dr + dg * dg + db * db)
    }

    private fun cropToVisibleBounds(bmp: Bitmap): Bitmap {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (Color.alpha(px[y * w + x]) > 14) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX <= minX || maxY <= minY) return bmp
        val pad = 4
        val left = max(0, minX - pad)
        val top = max(0, minY - pad)
        val right = min(w, maxX + pad + 1)
        val bottom = min(h, maxY + pad + 1)
        return Bitmap.createBitmap(bmp, left, top, right - left, bottom - top)
    }

    fun splitHeadAndTorso(bmp: Bitmap, neckSplitRatio: Float): Pair<Bitmap, Bitmap> {
        val w = bmp.width
        val h = bmp.height
        val clampedRatio = neckSplitRatio.coerceIn(0.20f, 0.60f)
        val splitY = (h * clampedRatio).toInt().coerceIn(8, max(9, h - 8))
        val feather = max(4, (h * 0.025f).toInt())

        val headH = min(h, splitY + feather)
        val headPixels = IntArray(w * headH)
        bmp.getPixels(headPixels, 0, w, 0, 0, w, headH)
        for (y in max(0, splitY - feather) until headH) {
            val t = (headH - 1 - y).toFloat() / max(1, headH - (splitY - feather)).toFloat()
            val factor = t.coerceIn(0f, 1f)
            for (x in 0 until w) {
                val idx = y * w + x
                val c = headPixels[idx]
                val a = (Color.alpha(c) * factor).toInt()
                headPixels[idx] = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
            }
        }
        val headBmp = Bitmap.createBitmap(w, headH, Bitmap.Config.ARGB_8888).apply {
            setPixels(headPixels, 0, w, 0, 0, w, headH)
        }

        val torsoStartY = max(0, splitY - feather)
        val torsoH = max(1, h - torsoStartY)
        val torsoPixels = IntArray(w * torsoH)
        bmp.getPixels(torsoPixels, 0, w, 0, torsoStartY, w, torsoH)
        for (y in 0 until min(torsoH, feather * 2)) {
            val factor = (y.toFloat() / max(1, feather * 2).toFloat()).coerceIn(0f, 1f)
            for (x in 0 until w) {
                val idx = y * w + x
                val c = torsoPixels[idx]
                val a = (Color.alpha(c) * factor).toInt()
                torsoPixels[idx] = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
            }
        }
        val torsoBmp = Bitmap.createBitmap(w, torsoH, Bitmap.Config.ARGB_8888).apply {
            setPixels(torsoPixels, 0, w, 0, 0, w, torsoH)
        }

        return headBmp to torsoBmp
    }
}
