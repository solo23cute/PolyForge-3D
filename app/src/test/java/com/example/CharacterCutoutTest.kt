package com.example

import com.example.mesh.CharacterCutout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterCutoutTest {
    private fun argb(r: Int, g: Int, b: Int, a: Int = 255) =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test fun characterLiftedOffWhitePaper() {
        val w = 40; val h = 40
        val pixels = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            if ((x - 20) * (x - 20) + (y - 20) * (y - 20) < 100) argb(220, 30, 40)
            else argb(255, 255, 255)
        }
        val cut = CharacterCutout.extract(pixels, w, h)
        assertTrue(cut.ok)
        assertEquals(false, cut.mask[0])
        assertEquals(true, cut.mask[20 * w + 20])
        assertTrue("coverage ${cut.coverage} must not be the paper rectangle", cut.coverage < 0.35f)
        assertEquals(0, cut.alpha[0])
    }

    @Test fun gradientBackdropAndDetachedHat() {
        val w = 40; val h = 40
        val pixels = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            when {
                x in 17..23 && y in 4..7 -> argb(20, 180, 60)
                x in 14..26 && y in 14..34 -> argb(40, 60, 220)
                else -> argb(200 + y, 210, 235)
            }
        }
        val cut = CharacterCutout.extract(pixels, w, h)
        assertEquals(true, cut.mask[5 * w + 20])
        assertEquals(true, cut.mask[24 * w + 20])
        assertEquals(false, cut.mask[2 * w + 2])
        assertEquals(4, cut.minY)
    }

    @Test fun transparentAlphaHonoured() {
        val w = 20; val h = 20
        val pixels = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            if (x in 6..14 && y in 6..14) argb(10, 200, 10) else argb(0, 0, 0, 0)
        }
        val cut = CharacterCutout.extract(pixels, w, h)
        assertEquals(false, cut.mask[0])
        assertEquals(true, cut.mask[10 * w + 10])
    }
}
