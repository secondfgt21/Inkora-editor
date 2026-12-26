package id.impura.inkora

import android.graphics.PorterDuff
import id.impura.inkora.editor.BubbleStyleData
import id.impura.inkora.editor.BubbleStyleStore
import id.impura.inkora.editor.CloneStampMath
import id.impura.inkora.editor.LayerBlendMode
import id.impura.inkora.editor.PanelCornerStyle
import id.impura.inkora.editor.PanelLayer
import id.impura.inkora.editor.ProjectPageSnapshot
import id.impura.inkora.editor.ProjectSnapshot
import id.impura.inkora.editor.ProjectStorage
import id.impura.inkora.editor.RepairDirectionLine
import id.impura.inkora.editor.RepairDirectionMath
import id.impura.inkora.editor.ScriptQueueState
import id.impura.inkora.editor.TextEffectLimits
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.nativebridge.MaskMorphResult
import id.impura.inkora.nativebridge.MaskSelectionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

class EngineV2Test {

    @Test
    fun legacyInkoraProjectWithoutPanelsOrV2FieldsLoadsSafely() {
        val tmpDir = Files.createTempDirectory("inkora_v2_legacy").toFile()
        try {
            // JSON format lama (tanpa `panels`, `stroke2`, `glow`, `extrudeSteps`, `blendMode`, `horizontalScale`, dll.)
            val legacyJson = """
                {
                  "inkoraMobile": 1,
                  "title": "Proyek Lama V1",
                  "at": 0,
                  "script": "- Halo dunia",
                  "line": 0,
                  "pages": [
                    {
                      "name": "Halaman 1",
                      "w": 800,
                      "h": 1200,
                      "src": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==",
                      "layers": [
                        {
                          "id": "layer-1",
                          "text": "TEKS LAMA",
                          "x": 240.0,
                          "y": 320.0,
                          "w": 200.0,
                          "font": "CCMightyMouth Regular.otf",
                          "size": 26
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent()

            val loaded = ProjectStorage.readProjectStreaming(
                ByteArrayInputStream(legacyJson.toByteArray(StandardCharsets.UTF_8)),
                tmpDir
            ).getOrThrow()

            assertEquals(1, loaded.pages.size)
            val page = loaded.pages.first()
            assertTrue(page.panels.isEmpty())
            assertEquals(1, page.layers.size)

            val layer = page.layers.first()
            assertEquals("TEKS LAMA", layer.text)
            assertFalse(layer.stroke2)
            assertFalse(layer.glow)
            assertFalse(layer.gradientMidEnabled)
            assertEquals(0, layer.extrudeSteps)
            assertEquals(LayerBlendMode.NORMAL, layer.blendMode)
            assertEquals(1f, layer.horizontalScale, 1e-4f)
            assertEquals(1f, layer.verticalScale, 1e-4f)
            assertEquals(0f, layer.skewX, 1e-4f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun v2ProjectRoundTripPreservesAdvancedTextEffectsAndSystemPanels() {
        val tmpDir = Files.createTempDirectory("inkora_v2_roundtrip").toFile()
        try {
            val imgFile = File(tmpDir, "dummy.png").apply {
                writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4))
            }
            val skillLayer = TextLayer(
                id = "skill-1",
                text = "SHADOW MONARCH DOMAIN",
                x = 400.0,
                y = 620.0,
                w = 340.0,
                fontFamily = "Friend Or Foe Tall.otf",
                size = 42,
                allCaps = true,
                opacity = 92,
                colorArgb = 0xFFFFF3B0.toInt(),
                gradient = true,
                gradientMidEnabled = true,
                gradientMidArgb = 0xFF38BDF8.toInt(),
                gradientToArgb = 0xFF1D4ED8.toInt(),
                gradientAngle = 115f,
                stroke = true,
                strokeSize = 3,
                strokeColorArgb = 0xFFFFFFFF.toInt(),
                stroke2 = true,
                stroke2Size = 6,
                stroke2ColorArgb = 0xFF090D16.toInt(),
                glow = true,
                glowColorArgb = 0xFF00E5FF.toInt(),
                glowRadius = 18f,
                glowOpacity = 80,
                extrudeSteps = 10,
                extrudeOffsetX = 2.0f,
                extrudeOffsetY = 2.5f,
                extrudeColorArgb = 0xFF0B132B.toInt(),
                blendMode = LayerBlendMode.SCREEN,
                horizontalScale = 0.84f,
                verticalScale = 1.16f,
                skewX = -0.15f
            )
            val panel = PanelLayer(
                id = "panel-sys-1",
                x = 400.0,
                y = 620.0,
                w = 520.0,
                h = 240.0,
                cornerStyle = PanelCornerStyle.BEVEL_45,
                cornerRadius = 22f,
                colorTopArgb = 0xFF143D73.toInt(),
                colorBottomArgb = 0xFF081A38.toInt(),
                gradientAngle = 95f,
                glassOpacity = 78,
                borderWidth = 3.0f,
                borderColorArgb = 0xFF38BDF8.toInt(),
                glowRadius = 14f,
                glowColorArgb = 0xFF0EA5E9.toInt(),
                glowOpacity = 72,
                scanlineEnabled = true,
                scanlineSpacing = 5,
                scanlineOpacity = 20
            )
            val snapshot = ProjectSnapshot(
                title = "Tes Engine V2",
                activePageIndex = 0,
                scriptQueue = ScriptQueueState(listOf("[ Sistem Aktif")),
                pages = listOf(
                    ProjectPageSnapshot(
                        title = "Hal 1",
                        width = 800,
                        height = 1280,
                        imageFile = imgFile,
                        layers = listOf(skillLayer),
                        panels = listOf(panel)
                    )
                )
            )

            val baos = ByteArrayOutputStream()
            ProjectStorage.writeProjectStreaming(snapshot, baos).getOrThrow()

            val loaded = ProjectStorage.readProjectStreaming(
                ByteArrayInputStream(baos.toByteArray()),
                tmpDir
            ).getOrThrow()

            val p = loaded.pages.single()
            val l = p.layers.single()
            assertEquals("SHADOW MONARCH DOMAIN", l.text)
            assertTrue(l.gradient)
            assertTrue(l.gradientMidEnabled)
            assertEquals(0xFF38BDF8.toInt(), l.gradientMidArgb)
            assertTrue(l.stroke2)
            assertEquals(6, l.stroke2Size)
            assertEquals(0xFF090D16.toInt(), l.stroke2ColorArgb)
            assertTrue(l.glow)
            assertEquals(18f, l.glowRadius, 1e-3f)
            assertEquals(80, l.glowOpacity)
            assertEquals(10, l.extrudeSteps)
            assertEquals(2.0f, l.extrudeOffsetX, 1e-3f)
            assertEquals(2.5f, l.extrudeOffsetY, 1e-3f)
            assertEquals(LayerBlendMode.SCREEN, l.blendMode)
            assertEquals(0.84f, l.horizontalScale, 1e-3f)
            assertEquals(1.16f, l.verticalScale, 1e-3f)
            assertEquals(-0.15f, l.skewX, 1e-3f)

            val rp = p.panels.single()
            assertEquals("panel-sys-1", rp.id)
            assertEquals(PanelCornerStyle.BEVEL_45, rp.cornerStyle)
            assertEquals(22f, rp.cornerRadius, 1e-3f)
            assertEquals(0xFF143D73.toInt(), rp.colorTopArgb)
            assertEquals(0xFF081A38.toInt(), rp.colorBottomArgb)
            assertEquals(78, rp.glassOpacity)
            assertEquals(3.0f, rp.borderWidth, 1e-3f)
            assertEquals(14f, rp.glowRadius, 1e-3f)
            assertTrue(rp.scanlineEnabled)
            assertEquals(5, rp.scanlineSpacing)
            assertEquals(20, rp.scanlineOpacity)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun bubbleStyleStorePreservesAinzCompatibilityAndV2Effects() {
        val store = BubbleStyleStore()
        val ainzFile = File("src/main/assets/presets/ainz-styles.json").let {
            if (it.isFile) it else File("app/src/main/assets/presets/ainz-styles.json")
        }
        assertTrue("ainz-styles.json harus tetap ada dan utuh", ainzFile.isFile)
        val added = store.mergePresetPack(ainzFile.readText()).getOrThrow()
        assertEquals(14, added)

        val customLayer = TextLayer(
            text = "SKILL",
            x = 100.0,
            y = 100.0,
            fontFamily = "Friend Or Foe Tall.otf",
            gradient = true,
            gradientMidEnabled = true,
            gradientMidArgb = 0xFF00E5FF.toInt(),
            stroke = true,
            strokeSize = 3,
            stroke2 = true,
            stroke2Size = 5,
            stroke2ColorArgb = 0xFF111827.toInt(),
            glow = true,
            glowRadius = 15f,
            glowOpacity = 90,
            extrudeSteps = 8,
            blendMode = LayerBlendMode.ADD,
            horizontalScale = 0.85f,
            skewX = -0.12f
        )
        assertTrue(store.saveStyle(BubbleKind.SYSTEM, "Sistem Neon V2", BubbleStyleData.fromLayer(customLayer)))
        val exported = store.exportJson()

        val store2 = BubbleStyleStore()
        store2.importJson(exported).getOrThrow()
        val primary = store2.primaryStyleFor(BubbleKind.SYSTEM)
        assertNotNull(primary)
        assertEquals("Sistem Neon V2", primary!!.name)

        val applied = primary.style.applyToLayer(TextLayer(x = 50.0, y = 50.0), BubbleKind.SYSTEM)
        assertTrue(applied.gradientMidEnabled)
        assertTrue(applied.stroke2)
        assertEquals(5, applied.stroke2Size)
        assertTrue(applied.glow)
        assertEquals(15f, applied.glowRadius, 1e-3f)
        assertEquals(8, applied.extrudeSteps)
        assertEquals(LayerBlendMode.ADD, applied.blendMode)
        assertEquals(0.85f, applied.horizontalScale, 1e-3f)
        assertEquals(-0.12f, applied.skewX, 1e-3f)
    }

    @Test
    fun clampingAndPorterDuffApi26MappingAreSafe() {
        assertEquals(0, TextEffectLimits.clampOpacity(-15))
        assertEquals(100, TextEffectLimits.clampOpacity(180))
        assertEquals(0, TextEffectLimits.clampFeatherPct(-10))
        assertEquals(100, TextEffectLimits.clampFeatherPct(250))
        assertEquals(0.4f, TextEffectLimits.clampScale(0.05f), 1e-4f)
        assertEquals(2.5f, TextEffectLimits.clampScale(9f), 1e-4f)
        assertEquals(1f, TextEffectLimits.clampScale(Float.NaN), 1e-4f)
        assertEquals(-0.85f, TextEffectLimits.clampSkewX(-3f), 1e-4f)
        assertEquals(32, TextEffectLimits.clampExtrudeSteps(99))
        assertEquals(24, TextEffectLimits.clampSearchRadius(4))
        assertEquals(96, TextEffectLimits.clampSearchRadius(300))
        assertEquals(90, TextEffectLimits.normalizeRotation90(450))
        assertEquals(270, TextEffectLimits.normalizeRotation90(-90))
        assertEquals(0, TextEffectLimits.normalizeRotation90(45))

        assertEquals(PorterDuff.Mode.SRC_OVER, LayerBlendMode.NORMAL.toPorterDuffMode())
        assertEquals(PorterDuff.Mode.SCREEN, LayerBlendMode.SCREEN.toPorterDuffMode())
        assertEquals(PorterDuff.Mode.ADD, LayerBlendMode.ADD.toPorterDuffMode())
        assertEquals(PorterDuff.Mode.MULTIPLY, LayerBlendMode.MULTIPLY.toPorterDuffMode())
        assertEquals(PorterDuff.Mode.OVERLAY, LayerBlendMode.OVERLAY.toPorterDuffMode())
    }

    @Test
    fun cloneStampAlignedFixedFlipRotateAndDirectionAngleWorkCorrectly() {
        // Aligned mempertahankan anchor sapuan pertama, Fixed mereset ke awal sapuan baru
        val firstStart = 100f to 200f
        val secondStart = 160f to 240f
        assertEquals(firstStart, CloneStampMath.resolveAnchorDst(aligned = true, existingAnchor = firstStart, strokeStart = secondStart))
        assertEquals(secondStart, CloneStampMath.resolveAnchorDst(aligned = false, existingAnchor = firstStart, strokeStart = secondStart))

        // Flip H: geser tujuan +10 ke kanan -> sumber geser -10 ke kiri
        val flippedH = CloneStampMath.mapSourcePoint(
            targetX = 110f,
            targetY = 100f,
            dstOriginX = 100f,
            dstOriginY = 100f,
            srcOriginX = 50f,
            srcOriginY = 50f,
            imgW = 200,
            imgH = 200,
            flipH = true
        )!!
        assertEquals(40f, flippedH.first, 1e-4f)
        assertEquals(50f, flippedH.second, 1e-4f)

        // Rotasi 90° searah jarum jam: (dx=+10, dy=0) -> sumber (u=0, v=-10)
        val rot90 = CloneStampMath.mapSourcePoint(
            targetX = 110f,
            targetY = 100f,
            dstOriginX = 100f,
            dstOriginY = 100f,
            srcOriginX = 50f,
            srcOriginY = 50f,
            imgW = 200,
            imgH = 200,
            rotationDeg = 90
        )!!
        assertEquals(50f, rot90.first, 1e-4f)
        assertEquals(40f, rot90.second, 1e-4f)

        // Feather radial: pusat = 1, luar radius = 0, tepi = antara 0..1
        assertEquals(1f, CloneStampMath.radialFeatherAlpha(0f, 20f, 60), 1e-4f)
        assertEquals(0f, CloneStampMath.radialFeatherAlpha(20f, 20f, 60), 1e-4f)
        val midAlpha = CloneStampMath.radialFeatherAlpha(15f, 20f, 80)
        assertTrue(midAlpha > 0.05f && midAlpha < 0.95f)

        // Sudut arah directional inpaint
        assertEquals(0f, RepairDirectionMath.computeAngleDeg(10f, 10f, 50f, 10f), 1e-3f)
        assertEquals(90f, RepairDirectionMath.computeAngleDeg(10f, 10f, 10f, 40f), 1e-3f)
        assertEquals(-45f, RepairDirectionLine(0f, 20f, 20f, 0f).angleDeg, 1e-3f)
    }

    @Test
    fun nativeV2DtoJsonParsersWorkCorrectly() {
        val sel = id.impura.inkora.nativebridge.NativeJsonParser.parseMaskSelection(
            """{"status":0,"selectedPixels":1420}"""
        )
        assertTrue(sel is id.impura.inkora.nativebridge.EngineResult.Success)
        assertEquals(1420, (sel as id.impura.inkora.nativebridge.EngineResult.Success).data.selectedPixels)

        val morph = id.impura.inkora.nativebridge.NativeJsonParser.parseMaskMorph(
            """{"status":0,"activePixels":1680}"""
        )
        assertTrue(morph is id.impura.inkora.nativebridge.EngineResult.Success)
        assertEquals(1680, (morph as id.impura.inkora.nativebridge.EngineResult.Success).data.activePixels)
    }
}
