package com.example.mesh

import com.example.model.CustomTextureMap
import java.util.UUID
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Enlarges a generated ARGB texture map without external libraries.
 *
 * Uses Catmull-Rom bicubic sampling with wrap-around addressing so a seamless
 * tile stays seamless after the upscale, followed by an optional unsharp pass
 * that restores edge contrast lost by interpolation.
 */
object TextureUpscaler {

    const val MAX_DIMENSION = 1024

    /** Largest factor that still fits both sides inside [MAX_DIMENSION]. */
    fun effectiveFactor(texture: CustomTextureMap, factor: Int): Int {
        if (factor < 2 || texture.width < 2 || texture.height < 2) return 1
        val maxFactor = max(1, MAX_DIMENSION / max(texture.width, texture.height))
        return factor.coerceAtMost(maxFactor)
    }

    fun upscale(
        texture: CustomTextureMap,
        factor: Int,
        sharpenAmount: Float = 0.28f
    ): CustomTextureMap {
        val srcW = texture.width
        val srcH = texture.height
        if (texture.argbPixels.size != srcW * srcH) return texture

        val appliedFactor = effectiveFactor(texture, factor)
        if (appliedFactor < 2) return texture

        val dstW = srcW * appliedFactor
        val dstH = srcH * appliedFactor
        val pixels = bicubicResample(texture.argbPixels, srcW, srcH, dstW, dstH)
        if (sharpenAmount > 0f) {
            applyUnsharpInPlace(pixels, dstW, dstH, sharpenAmount)
        }

        return texture.copy(
            id = UUID.randomUUID().toString(),
            width = dstW,
            height = dstH,
            argbPixels = pixels,
            pngBytes = null
        )
    }

    private fun bicubicResample(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int
    ): IntArray {
        val out = IntArray(dstW * dstH)
        val scaleX = srcW.toFloat() / dstW.toFloat()
        val scaleY = srcH.toFloat() / dstH.toFloat()

        val xs = IntArray(dstW)
        val ys = IntArray(dstH)
        val fx = FloatArray(dstW)
        val fy = FloatArray(dstH)
        for (x in 0 until dstW) {
            val sx = (x + 0.5f) * scaleX - 0.5f
            val base = floor(sx).toInt()
            xs[x] = base
            fx[x] = sx - base
        }
        for (y in 0 until dstH) {
            val sy = (y + 0.5f) * scaleY - 0.5f
            val base = floor(sy).toInt()
            ys[y] = base
            fy[y] = sy - base
        }

        for (dy in 0 until dstH) {
            val y0 = ys[dy]
            val ty = fy[dy]
            val y1 = y0 + 1
            val y2 = y0 + 2
            val y3 = y0 + 3
            val row0 = wrap(y0, srcH) * srcW
            val row1 = wrap(y1, srcH) * srcW
            val row2 = wrap(y2, srcH) * srcW
            val row3 = wrap(y3, srcH) * srcW
            val outRow = dy * dstW

            for (dx in 0 until dstW) {
                val x0 = xs[dx]
                val tx = fx[dx]
                val x1 = x0 + 1
                val x2 = x0 + 2
                val x3 = x0 + 3
                val cx0 = wrap(x0, srcW)
                val cx1 = wrap(x1, srcW)
                val cx2 = wrap(x2, srcW)
                val cx3 = wrap(x3, srcW)

                val c00 = src[row0 + cx0]; val c01 = src[row0 + cx1]; val c02 = src[row0 + cx2]; val c03 = src[row0 + cx3]
                val c10 = src[row1 + cx0]; val c11 = src[row1 + cx1]; val c12 = src[row1 + cx2]; val c13 = src[row1 + cx3]
                val c20 = src[row2 + cx0]; val c21 = src[row2 + cx1]; val c22 = src[row2 + cx2]; val c23 = src[row2 + cx3]
                val c30 = src[row3 + cx0]; val c31 = src[row3 + cx1]; val c32 = src[row3 + cx2]; val c33 = src[row3 + cx3]

                val a = cubic(c00, c01, c02, c03, tx)
                val b = cubic(c10, c11, c12, c13, tx)
                val c = cubic(c20, c21, c22, c23, tx)
                val d = cubic(c30, c31, c32, c33, tx)

                val chA = cubicChannel(
                    a ushr 24 and 0xFF,
                    b ushr 24 and 0xFF,
                    c ushr 24 and 0xFF,
                    d ushr 24 and 0xFF,
                    ty
                )
                val chR = cubicChannel(a ushr 16 and 0xFF, b ushr 16 and 0xFF, c ushr 16 and 0xFF, d ushr 16 and 0xFF, ty)
                val chG = cubicChannel(a ushr 8 and 0xFF, b ushr 8 and 0xFF, c ushr 8 and 0xFF, d ushr 8 and 0xFF, ty)
                val chB = cubicChannel(a and 0xFF, b and 0xFF, c and 0xFF, d and 0xFF, ty)

                out[outRow + dx] =
                    (chA.coerceIn(0, 255) shl 24) or
                        (chR.coerceIn(0, 255) shl 16) or
                        (chG.coerceIn(0, 255) shl 8) or
                        chB.coerceIn(0, 255)
            }
        }
        return out
    }

    /** Catmull-Rom interpolation of the four packed ARGB taps at weight t. */
    private fun cubic(p0: Int, p1: Int, p2: Int, p3: Int, t: Float): Int {
        val a = cubicChannel(p0 ushr 24 and 0xFF, p1 ushr 24 and 0xFF, p2 ushr 24 and 0xFF, p3 ushr 24 and 0xFF, t)
        val r = cubicChannel(p0 ushr 16 and 0xFF, p1 ushr 16 and 0xFF, p2 ushr 16 and 0xFF, p3 ushr 16 and 0xFF, t)
        val g = cubicChannel(p0 ushr 8 and 0xFF, p1 ushr 8 and 0xFF, p2 ushr 8 and 0xFF, p3 ushr 8 and 0xFF, t)
        val b = cubicChannel(p0 and 0xFF, p1 and 0xFF, p2 and 0xFF, p3 and 0xFF, t)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun cubicChannel(p0: Int, p1: Int, p2: Int, p3: Int, t: Float): Int {
        val t2 = t * t
        val t3 = t2 * t
        val value = 0.5f * (
            2f * p1 +
                (-p0 + p2) * t +
                (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                (-p0 + 3f * p1 - 3f * p2 + p3) * t3
            )
        return value.roundToInt().coerceIn(0, 255)
    }

    private fun applyUnsharpInPlace(pixels: IntArray, width: Int, height: Int, amount: Float) {
        val blurred = boxBlur(pixels, width, height)
        val a = amount.coerceIn(0f, 1f)
        for (i in pixels.indices) {
            val src = pixels[i]
            val low = blurred[i]
            val r = sharpChannel(src ushr 16 and 0xFF, low ushr 16 and 0xFF, a)
            val g = sharpChannel(src ushr 8 and 0xFF, low ushr 8 and 0xFF, a)
            val b = sharpChannel(src and 0xFF, low and 0xFF, a)
            pixels[i] = (src and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun sharpChannel(original: Int, blurred: Int, amount: Float): Int {
        val value = original + (original - blurred) * amount
        return value.roundToInt().coerceIn(0, 255)
    }

    private fun boxBlur(pixels: IntArray, width: Int, height: Int): IntArray {
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            val rowUp = wrap(y - 1, height) * width
            val row = y * width
            val rowDown = wrap(y + 1, height) * width
            for (x in 0 until width) {
                val xl = wrap(x - 1, width)
                val xr = wrap(x + 1, width)
                var r = 0
                var g = 0
                var b = 0

                var px = pixels[rowUp + xl]
                r += px ushr 16 and 0xFF; g += px ushr 8 and 0xFF; b += px and 0xFF
                px = pixels[rowUp + x]
                r += px ushr 16 and 0xFF; g += px ushr 8 and 0xFF; b += px and 0xFF
                px = pixels[rowUp + xr]
                r += px ushr 16 and 0xFF; g += px ushr 8 and 0xFF; b += px and 0xFF

                px = pixels[row + xl]
                r += px ushr 16 and 0xFF; g += px ushr 8 and 0xFF; b += px and 0xFF
                px = pixels[row + x]
                r += px ushr 16 and 0xFF; g += px ushr 8 and 0xFF; b += px and 0xFF
                px = pixels[row + xr]
                r += px ushr 16 and 0xFF; g += px ushr 8 and 0xFF; b += px and 0xFF

                px = pixels[rowDown + xl]
                r += px ushr 16 and 0xFF; g += px ushr 8 and 0xFF; b += px and 0xFF
                px = pixels[rowDown + x]
                r += px ushr 16 and 0xFF; g += px ushr 8 and 0xFF; b += px and 0xFF
                px = pixels[rowDown + xr]
                r += px ushr 16 and 0xFF; g += px ushr 8 and 0xFF; b += px and 0xFF

                out[row + x] = (0xFF shl 24) or ((r / 9) shl 16) or ((g / 9) shl 8) or (b / 9)
            }
        }
        return out
    }

    private fun wrap(index: Int, size: Int): Int {
        val m = index % size
        return if (m < 0) m + size else m
    }
}
