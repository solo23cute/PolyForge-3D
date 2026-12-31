package com.example

import com.example.export.ModelExporter
import com.example.mesh.MeshBuilder
import com.example.mesh.SkinRecolorEngine
import com.example.model.BlueprintPart
import com.example.model.CustomTextureMap
import com.example.model.DetailLevel
import com.example.model.ModelBlueprint
import com.example.model.PrimitiveShape
import com.example.model.Vec3
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
/**
 * Tests for the UV Scan Skin Maker recolor engine port ([SkinRecolorEngine]).
 *
 * The exact expected pixel arrays below were produced by running the
 * original JavaScript engine from UV-texture-app (`renderSkinFromScan`)
 * on this same hand-built 8×4 scan, so the Kotlin port is checked against
 * the source implementation, not against a re-derivation of it.
 */
class SkinRecolorEngineTest {

    private val scanWidth = 8
    private val scanHeight = 4

    // Row 0: fur purple, eye white, pupil, mid grey, pure red, light fur,
    // dark fur, fur at 50% alpha. Row 2 starts with two boundary pixels:
    // a near-white purple (lightness > 0.90) and a dark desaturated pixel
    // (lightness < 0.14) that must survive every skin untouched.
    private val scanPixels = intArrayOf(
        0xFFA878DF.toInt(), 0xFFFFFFFF.toInt(), 0xFF110A1A.toInt(), 0xFF808080.toInt(),
        0xFFFF0000.toInt(), 0xFFFFDC78.toInt(), 0xFF3C1E5A.toInt(), 0x80A878DF.toInt(),
        0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(),
        0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(),
        0xFFF0E6FA.toInt(), 0xFF1E1E28.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(),
        0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(),
        0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(),
        0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFFA878DF.toInt(), 0xFF0A0A0A.toInt()
    )

    // Original JS engine output for the "fire" palette on the scan above.
    private val fireExpected = intArrayOf(
        0xFFF55C47.toInt(), 0xFFFFFFFF.toInt(), 0xFF110A1A.toInt(), 0xFF808080.toInt(),
        0xFFE52106.toInt(), 0xFFFB715E.toInt(), 0xFF5F190F.toInt(), 0x80F55C47.toInt(),
        0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(),
        0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(),
        0xFFF0E6FA.toInt(), 0xFF1E1E28.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(),
        0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(),
        0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(),
        0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFFF55C47.toInt(), 0xFF0A0A0A.toInt()
    )

    // Original JS engine output for the "rainbow" palette on the scan above.
    private val rainbowExpected = intArrayOf(
        0xFFF76767.toInt(), 0xFFFFFFFF.toInt(), 0xFF110A1A.toInt(), 0xFF808080.toInt(),
        0xFF0BF98E.toInt(), 0xFF83E5FC.toInt(), 0xFF11206A.toInt(), 0x80AA67F7.toInt(),
        0xFFF7C867.toInt(), 0xFFCAF767.toInt(), 0xFF6EF767.toInt(), 0xFF67F7BB.toInt(),
        0xFF67D6F7.toInt(), 0xFF677BF7.toInt(), 0xFFAF67F7.toInt(), 0xFFF767E3.toInt(),
        0xFFF0E6FA.toInt(), 0xFF1E1E28.toInt(), 0xFF67F7C1.toInt(), 0xFF67D1F7.toInt(),
        0xFF6776F7.toInt(), 0xFFB467F7.toInt(), 0xFFF767DD.toInt(), 0xFFF76782.toInt(),
        0xFF67F76B.toInt(), 0xFF67F7C6.toInt(), 0xFF67CCF7.toInt(), 0xFF6770F7.toInt(),
        0xFFBA67F7.toInt(), 0xFFF767D8.toInt(), 0xFFF7677D.toInt(), 0xFF0A0A0A.toInt()
    )

    // Indices of the non-fur "eye island" / boundary pixels in the scan.
    private val preservedIndices = listOf(1, 2, 3, 16, 17, 31)

    private fun skin(id: String) = SkinRecolorEngine.SKINS.first { it.id == id }

    @Test
    fun paletteTableCarriesAll25SkinsInSourceOrder() {
        val expectedIds = listOf(
            "original", "fire", "sunset", "electric", "nature", "mint", "ice",
            "crystal", "berry", "cosmic", "shadow", "rainbow", "lava", "peach",
            "amber", "lime", "forest", "teal", "sky", "ocean", "violet",
            "magenta", "rose", "slate", "neon"
        )
        assertEquals(expectedIds, SkinRecolorEngine.SKINS.map { it.id })
        assertEquals(25, SkinRecolorEngine.SKINS.size)
        assertEquals(25, SkinRecolorEngine.SKINS.map { it.name }.distinct().size)

        val fire = skin("fire")
        assertEquals("Fire Red", fire.name)
        assertEquals(0.02, fire.hue, 0.0)
        assertEquals(1.45, fire.satMult, 0.0)
        assertEquals(0.92, fire.lightMult, 0.0)

        assertTrue(skin("original").original)
        assertTrue(skin("rainbow").rainbow)
        val neon = skin("neon")
        assertEquals(0.16, neon.hue, 0.0)
        assertEquals(1.60, neon.satMult, 0.0)
        assertEquals(1.15, neon.lightMult, 0.0)
    }

    @Test
    fun furPixelsRecolorExactlyLikeTheOriginalEngine() {
        val out = SkinRecolorEngine.recolorPixels(scanPixels, scanWidth, scanHeight, skin("fire"))
        assertArrayEquals(fireExpected, out)
        // The source array is never mutated.
        assertEquals(0xFFA878DF.toInt(), scanPixels[0])
    }

    @Test
    fun eyeIslandsAndBoundaryPixelsSurviveEverySkin() {
        for (palette in SkinRecolorEngine.SKINS) {
            val out = SkinRecolorEngine.recolorPixels(scanPixels, scanWidth, scanHeight, palette)
            assertEquals(scanPixels.size, out.size)
            for (idx in preservedIndices) {
                assertEquals(
                    "Skin ${palette.id} must not touch preserved pixel $idx",
                    scanPixels[idx],
                    out[idx]
                )
            }
        }
    }

    @Test
    fun originalSkinReturnsAnIdenticalCopy() {
        val out = SkinRecolorEngine.recolorPixels(scanPixels, scanWidth, scanHeight, skin("original"))
        assertArrayEquals(scanPixels, out)
        assertTrue(out !== scanPixels)
    }

    @Test
    fun rainbowSkinSweepsHueAcrossTheImage() {
        val out = SkinRecolorEngine.recolorPixels(scanPixels, scanWidth, scanHeight, skin("rainbow"))
        assertArrayEquals(rainbowExpected, out)
        // Same fur color at different positions lands on different hues.
        val furOutputs = listOf(out[0], out[8], out[13], out[24]).distinct()
        assertTrue("Rainbow skin should vary by position", furOutputs.size >= 3)
    }

    @Test
    fun everyPaletteProducesOutputAndRecolorsFur() {
        for (palette in SkinRecolorEngine.SKINS) {
            val out = SkinRecolorEngine.recolorPixels(scanPixels, scanWidth, scanHeight, palette)
            assertEquals("Skin ${palette.id} output size", scanPixels.size, out.size)
            if (!palette.original) {
                assertNotEquals(
                    "Skin ${palette.id} should recolor the fur pixel",
                    scanPixels[0],
                    out[0]
                )
            }
        }
        // Spot-check the darkening palette against the original engine.
        val shadow = SkinRecolorEngine.recolorPixels(scanPixels, scanWidth, scanHeight, skin("shadow"))
        assertEquals(0xFF3A2A4A.toInt(), shadow[0])
    }

    @Test
    fun alphaIsPreservedOnRecoloredPixels() {
        for (palette in SkinRecolorEngine.SKINS) {
            val out = SkinRecolorEngine.recolorPixels(scanPixels, scanWidth, scanHeight, palette)
            assertEquals("Skin ${palette.id} alpha", 0x80, out[7] ushr 24)
        }
        val fire = SkinRecolorEngine.recolorPixels(scanPixels, scanWidth, scanHeight, skin("fire"))
        assertEquals(0x80F55C47.toInt(), fire[7])
    }

    @Test
    fun makeSkinsBuilds25NamedVariantsOfATexture() {
        val source = CustomTextureMap(
            id = "scan_1",
            prompt = "Purple Puffle Scan",
            width = scanWidth,
            height = scanHeight,
            argbPixels = scanPixels,
            pngBytes = byteArrayOf(9, 9, 9),
            tileScale = 3.0f
        )

        val skins = SkinRecolorEngine.makeSkins(source)
        assertEquals(25, skins.size)
        assertEquals(25, skins.map { it.id }.distinct().size)
        skins.forEachIndexed { idx, variant ->
            val palette = SkinRecolorEngine.SKINS[idx]
            assertEquals(scanWidth, variant.width)
            assertEquals(scanHeight, variant.height)
            assertEquals(3.0f, variant.tileScale)
            assertTrue(variant.prompt.endsWith(palette.name))
            // PNG bytes are the caller's job, mirroring the upscaler flow.
            assertNull(variant.pngBytes)
        }
        assertArrayEquals(fireExpected, skins[1].argbPixels)
        assertArrayEquals(rainbowExpected, skins[11].argbPixels)
        assertArrayEquals(scanPixels, skins[0].argbPixels)
    }

    @Test
    fun skinTextureSurvivesGlbExportRoundTrip() {
        // 1. Build a simple two-section model.
        val blueprint = ModelBlueprint(
            title = "Skin Proof Puffle",
            description = "End-to-end skin export proof",
            category = "Creature",
            detailLevel = DetailLevel.LOW_POLY,
            parts = listOf(
                BlueprintPart(
                    "body", PrimitiveShape.SPHERE,
                    Vec3(0f, 1f, 0f), Vec3(0f, 0f, 0f), Vec3(1f, 1f, 1f), "#A878DF"
                ),
                BlueprintPart(
                    "base", PrimitiveShape.BOX,
                    Vec3(0f, 0.2f, 0f), Vec3(0f, 0f, 0f), Vec3(1.4f, 0.4f, 1.4f), "#334155"
                )
            )
        )
        val mesh = MeshBuilder.compile(blueprint)
        assertEquals(2, mesh.partCount)

        // 2. Generate the 25 skins from the scan texture and pick Fire Red.
        val source = CustomTextureMap(
            id = "scan_1",
            prompt = "Purple Puffle Scan",
            width = scanWidth,
            height = scanHeight,
            argbPixels = scanPixels,
            pngBytes = encodePng(scanPixels, scanWidth, scanHeight),
            tileScale = 2.0f
        )
        val fire = SkinRecolorEngine.makeSkins(source)[1]
        assertEquals("Fire Red", SkinRecolorEngine.SKINS[1].name)
        // The app encodes PNG bytes from the recolored pixels (ViewModel
        // encodePng via Bitmap); the test does the same with ImageIO.
        val fireWithPng = fire.copy(pngBytes = encodePng(fire.argbPixels, fire.width, fire.height))

        // 3. Apply the skin to section 0 only, then export a GLB.
        val textured = mesh.copy(
            materials = mesh.materials.mapIndexed { idx, mat ->
                if (idx == 0) mat.copy(customTexture = fireWithPng) else mat
            }
        )
        val glb = ModelExporter.buildGlbBinary(textured)

        // 4. Parse the GLB back and pull the embedded texture out of the BIN chunk.
        val embeddedPng = extractBaseColorPng(glb, expectedMaterialIndex = 0)

        // The exporter embeds the texture bytes verbatim...
        assertArrayEquals(fireWithPng.pngBytes, embeddedPng)
        // ...and those bytes decode to exactly the engine's recolored pixels:
        // fur recolored to Fire Red, eye white and pupil preserved.
        val decoded = decodePng(embeddedPng, scanWidth, scanHeight)
        assertArrayEquals(fireExpected, decoded)
        assertEquals(0xFFF55C47.toInt(), decoded[0])
        assertEquals(0xFFFFFFFF.toInt(), decoded[1])
        assertEquals(0xFF110A1A.toInt(), decoded[2])
    }

    /** Lossless PNG encode of ARGB pixels, standing in for the app's Bitmap encode. */
    private fun encodePng(pixels: IntArray, width: Int, height: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, width, height, pixels, 0, width)
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    private fun decodePng(png: ByteArray, width: Int, height: Int): IntArray {
        val image = ImageIO.read(ByteArrayInputStream(png))
        return image.getRGB(0, 0, width, height, null, 0, width)
    }

    /**
     * Walks material → baseColorTexture → texture → image → bufferView and
     * returns the PNG bytes stored in the GLB BIN chunk for that material.
     * Also asserts the other material carries no texture.
     */
    private fun extractBaseColorPng(glb: ByteArray, expectedMaterialIndex: Int): ByteArray {
        val header = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546C67, header.getInt(0)) // 'glTF'
        assertEquals(2, header.getInt(4))
        assertEquals(glb.size, header.getInt(8))

        val jsonLen = header.getInt(12)
        val jsonType = header.getInt(16)
        assertEquals(0x4E4F534A, jsonType) // 'JSON'
        val root = JSONObject(String(glb, 20, jsonLen, Charsets.UTF_8))

        val binHeaderAt = 20 + jsonLen
        val binLen = header.getInt(binHeaderAt)
        val binType = header.getInt(binHeaderAt + 4)
        assertEquals(0x004E4942, binType) // 'BIN\0'
        val binStart = binHeaderAt + 8
        assertTrue(binStart + binLen <= glb.size)

        val materials = root.getJSONArray("materials")
        var foundPng: ByteArray? = null
        for (m in 0 until materials.length()) {
            val pbr = materials.getJSONObject(m).getJSONObject("pbrMetallicRoughness")
            if (m == expectedMaterialIndex) {
                val texIndex = pbr.getJSONObject("baseColorTexture").getInt("index")
                val imageIndex = root.getJSONArray("textures").getJSONObject(texIndex).getInt("source")
                val image = root.getJSONArray("images").getJSONObject(imageIndex)
                assertEquals("image/png", image.getString("mimeType"))
                val view = root.getJSONArray("bufferViews").getJSONObject(image.getInt("bufferView"))
                val offset = view.getInt("byteOffset")
                val length = view.getInt("byteLength")
                foundPng = glb.copyOfRange(binStart + offset, binStart + offset + length)
            } else {
                assertTrue("Material $m should have no baseColorTexture", !pbr.has("baseColorTexture"))
            }
        }
        return foundPng ?: error("No base color texture found for material $expectedMaterialIndex")
    }
}
