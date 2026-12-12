package com.example.mesh

import kotlin.math.roundToInt

object SeamlessTextureProcessor {

    /**
     * Smoothly blends the outer border strip of an AI-generated texture image with its
     * opposite wrapped edges so UV tiling repeats without hard boundary seams.
     */
    fun applyToroidalSeamlessBlend(
        pixels: IntArray,
        width: Int,
        height: Int,
        blendFraction: Float = 0.08f
    ): IntArray {
        if (width < 8 || height < 8 || pixels.size != width * height) return pixels

        val marginX = (width * blendFraction).roundToInt().coerceIn(2, width / 4)
        val marginY = (height * blendFraction).roundToInt().coerceIn(2, height / 4)

        val horiz = IntArray(pixels.size)
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                val c = pixels[rowOff + x]
                if (x < marginX) {
                    val oppX = (width - 1) - x
                    val opp = pixels[rowOff + oppX]
                    val t = x.toFloat() / marginX.toFloat()
                    val alpha = 0.5f + 0.5f * t
                    horiz[rowOff + x] = lerpArgb(opp, c, alpha)
                } else if (x >= width - marginX) {
                    val distFromEdge = (width - 1) - x
                    val oppX = distFromEdge
                    val opp = pixels[rowOff + oppX]
                    val t = distFromEdge.toFloat() / marginX.toFloat()
                    val alpha = 0.5f + 0.5f * t
                    horiz[rowOff + x] = lerpArgb(opp, c, alpha)
                } else {
                    horiz[rowOff + x] = c
                }
            }
        }

        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            val rowOff = y * width
            if (y < marginY) {
                val oppY = (height - 1) - y
                val oppOff = oppY * width
                val t = y.toFloat() / marginY.toFloat()
                val alpha = 0.5f + 0.5f * t
                for (x in 0 until width) {
                    out[rowOff + x] = lerpArgb(horiz[oppOff + x], horiz[rowOff + x], alpha)
                }
            } else if (y >= height - marginY) {
                val distFromEdge = (height - 1) - y
                val oppY = distFromEdge
                val oppOff = oppY * width
                val t = distFromEdge.toFloat() / marginY.toFloat()
                val alpha = 0.5f + 0.5f * t
                for (x in 0 until width) {
                    out[rowOff + x] = lerpArgb(horiz[oppOff + x], horiz[rowOff + x], alpha)
                }
            } else {
                System.arraycopy(horiz, rowOff, out, rowOff, width)
            }
        }
        return out
    }

    private fun lerpArgb(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val ar = (a ushr 16) and 0xFF
        val ag = (a ushr 8) and 0xFF
        val ab = a and 0xFF

        val br = (b ushr 16) and 0xFF
        val bg = (b ushr 8) and 0xFF
        val bb = b and 0xFF

        val rr = (ar + (br - ar) * k).roundToInt().coerceIn(0, 255)
        val rg = (ag + (bg - ag) * k).roundToInt().coerceIn(0, 255)
        val rb = (ab + (bb - ab) * k).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (rr shl 16) or (rg shl 8) or rb
    }
}
