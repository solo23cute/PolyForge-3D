package com.example.mesh

import com.example.model.CustomTextureMap
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One named recolor palette from the UV Scan Skin Maker (UV-texture-app).
 *
 * [hue] is the target HSL hue (0..1) forced onto fur pixels, [satMult] and
 * [lightMult] scale the pixel's own saturation and lightness. The [original]
 * palette returns the scan untouched; the [rainbow] palette sweeps the hue
 * across the image instead of using a single target hue.
 */
data class SkinPalette(
    val id: String,
    val name: String,
    val hue: Double,
    val satMult: Double,
    val lightMult: Double,
    val original: Boolean = false,
    val rainbow: Boolean = false
)

/**
 * Kotlin port of the UV Scan Skin Maker recolor engine
 * (UV-texture-app, `app/www/index.html`: `SKINS` + `renderSkinFromScan`).
 *
 * The engine recolors only "fur" pixels — saturated, mid-lightness pixels
 * (HSL saturation > 0.11 and lightness in 0.14..0.90). Desaturated or very
 * dark/bright pixels are copied through untouched, which deliberately
 * preserves the white sclera and black pupils of eye UV islands painted
 * into a texture. Each fur pixel keeps its alpha, gets the palette hue,
 * its saturation scaled by the palette multiplier (capped at 0.95) and its
 * lightness scaled and clamped to 0.06..0.92 — exactly the source rules.
 *
 * Like [TextureUpscaler], results are new [CustomTextureMap]s with fresh ids
 * and `pngBytes = null`; callers that need PNG bytes (GLB export) encode them
 * afterwards, the same flow the upscaler uses.
 */
object SkinRecolorEngine {

    /** The 25 palettes, in the same order as the UV Scan Skin Maker table. */
    val SKINS: List<SkinPalette> = listOf(
        SkinPalette("original", "Original Purple", 0.76, 1.00, 1.00, original = true),
        SkinPalette("fire", "Fire Red", 0.02, 1.45, 0.92),
        SkinPalette("sunset", "Coral Sunset", 0.07, 1.40, 1.00),
        SkinPalette("electric", "Electric Gold", 0.13, 1.45, 1.05),
        SkinPalette("nature", "Clover Green", 0.34, 1.25, 0.96),
        SkinPalette("mint", "Mint Pastel", 0.46, 1.15, 1.06),
        SkinPalette("ice", "Frost Blue", 0.56, 1.25, 1.04),
        SkinPalette("crystal", "Crystal Cyan", 0.52, 1.35, 1.12),
        SkinPalette("berry", "Berry Pink", 0.91, 1.35, 1.02),
        SkinPalette("cosmic", "Cosmic Indigo", 0.69, 1.40, 0.72),
        SkinPalette("shadow", "Shadow Dark", 0.75, 0.45, 0.34),
        SkinPalette("rainbow", "Rainbow Prism", 0.00, 1.45, 1.02, rainbow = true),
        SkinPalette("lava", "Lava Orange", 0.05, 1.50, 0.88),
        SkinPalette("peach", "Peach Cream", 0.09, 1.10, 1.10),
        SkinPalette("amber", "Amber Honey", 0.11, 1.30, 1.02),
        SkinPalette("lime", "Lime Zest", 0.22, 1.35, 1.00),
        SkinPalette("forest", "Forest Deep", 0.30, 1.20, 0.80),
        SkinPalette("teal", "Teal Wave", 0.48, 1.30, 0.95),
        SkinPalette("sky", "Sky Blue", 0.58, 1.20, 1.08),
        SkinPalette("ocean", "Ocean Deep", 0.62, 1.35, 0.85),
        SkinPalette("violet", "Violet Bloom", 0.78, 1.40, 0.90),
        SkinPalette("magenta", "Magenta Pop", 0.86, 1.45, 1.00),
        SkinPalette("rose", "Rose Blush", 0.95, 1.25, 1.05),
        SkinPalette("slate", "Slate Grey", 0.60, 0.25, 0.55),
        SkinPalette("neon", "Neon Glow", 0.16, 1.60, 1.15)
    )

    fun skinById(id: String): SkinPalette? = SKINS.firstOrNull { it.id == id }

    /** Builds the full set of 25 skin variants of [texture], in table order. */
    fun makeSkins(texture: CustomTextureMap): List<CustomTextureMap> =
        SKINS.map { skin -> recolor(texture, skin) }

    /** Recolors [texture] with a single [skin] palette. */
    fun recolor(texture: CustomTextureMap, skin: SkinPalette): CustomTextureMap {
        if (texture.argbPixels.size != texture.width * texture.height) return texture
        val pixels = recolorPixels(texture.argbPixels, texture.width, texture.height, skin)
        return texture.copy(
            id = UUID.randomUUID().toString(),
            prompt = "${texture.prompt} · ${skin.name}",
            argbPixels = pixels,
            pngBytes = null
        )
    }

    /**
     * Core per-pixel port of `renderSkinFromScan`. Returns a new array; the
     * source pixels are never modified. A malformed pixel array (size not
     * equal to width × height) is returned as a copy, untouched.
     */
    fun recolorPixels(argbPixels: IntArray, width: Int, height: Int, skin: SkinPalette): IntArray {
        val out = argbPixels.copyOf()
        if (argbPixels.size != width * height) return out
        if (skin.original) return out

        for (i in out.indices) {
            val px = argbPixels[i]
            val a = px ushr 24 and 0xFF
            val r = px ushr 16 and 0xFF
            val g = px ushr 8 and 0xFF
            val b = px and 0xFF
            val hsl = rgbToHsl(r, g, b)
            val sat = hsl[1]
            val lum = hsl[2]

            // Colored fur patches vs desaturated white sclera / black pupils.
            val isFur = sat > 0.11 && lum > 0.14 && lum < 0.90
            if (!isFur) continue

            var targetHue = skin.hue
            if (skin.rainbow) {
                val pxX = i % width
                val pxY = i / width
                targetHue = ((pxX.toDouble() / width) * 0.85 + (pxY.toDouble() / height) * 0.45) % 1.0
            }

            val newSat = min(0.95, sat * skin.satMult)
            val newLum = max(0.06, min(0.92, lum * skin.lightMult))
            val rgb = hslToRgb(targetHue, newSat, newLum)
            out[i] = (a shl 24) or (rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2]
        }
        return out
    }

    /** Direct port of the source `rgbToHsl`: channels 0..255 → [h, s, l] in 0..1. */
    internal fun rgbToHsl(r: Int, g: Int, b: Int): DoubleArray {
        val rd = r / 255.0
        val gd = g / 255.0
        val bd = b / 255.0
        val maxC = max(rd, max(gd, bd))
        val minC = min(rd, min(gd, bd))
        var h = 0.0
        var s = 0.0
        val l = (maxC + minC) / 2.0
        if (maxC != minC) {
            val d = maxC - minC
            s = if (l > 0.5) d / (2.0 - maxC - minC) else d / (maxC + minC)
            h = when {
                maxC == rd -> (gd - bd) / d + (if (gd < bd) 6.0 else 0.0)
                maxC == gd -> (bd - rd) / d + 2.0
                else -> (rd - gd) / d + 4.0
            }
            h /= 6.0
        }
        return doubleArrayOf(h, s, l)
    }

    /** Direct port of the source `hslToRgb`: [h, s, l] in 0..1 → channels 0..255. */
    internal fun hslToRgb(h: Double, s: Double, l: Double): IntArray {
        var r: Double
        var g: Double
        var b: Double
        if (s == 0.0) {
            r = l
            g = l
            b = l
        } else {
            fun hue2rgb(p: Double, q: Double, tIn: Double): Double {
                var t = tIn
                if (t < 0) t += 1
                if (t > 1) t -= 1
                if (t < 1.0 / 6.0) return p + (q - p) * 6.0 * t
                if (t < 1.0 / 2.0) return q
                if (t < 2.0 / 3.0) return p + (q - p) * (2.0 / 3.0 - t) * 6.0
                return p
            }
            val q = if (l < 0.5) l * (1.0 + s) else l + s - l * s
            val p = 2.0 * l - q
            r = hue2rgb(p, q, h + 1.0 / 3.0)
            g = hue2rgb(p, q, h)
            b = hue2rgb(p, q, h - 1.0 / 3.0)
        }
        return intArrayOf(
            (r * 255).roundToInt(),
            (g * 255).roundToInt(),
            (b * 255).roundToInt()
        )
    }
}
