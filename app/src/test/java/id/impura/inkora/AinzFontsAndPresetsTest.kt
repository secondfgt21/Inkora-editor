package id.impura.inkora

import id.impura.inkora.editor.BubbleStyleData
import id.impura.inkora.editor.BubbleStyleStore
import id.impura.inkora.editor.InkoraFontManager
import id.impura.inkora.nativebridge.BubbleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AinzFontsAndPresetsTest {

    private fun resolveAssetsDir(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets")
        )
        return candidates.first { it.isDirectory }
    }

    @Test
    fun ainzStylesJson_isValid_hasExact14Presets_andAllReferencedFontFilesExist() {
        val assetsDir = resolveAssetsDir()
        val presetFile = File(assetsDir, "presets/ainz-styles.json")
        assertTrue("ainz-styles.json wajib ada di assets/presets/", presetFile.isFile)

        val fontsDir = File(assetsDir, "fonts")
        assertTrue("Folder assets/fonts/ wajib ada", fontsDir.isDirectory)

        val rawJson = presetFile.readText()
        val store = BubbleStyleStore(storageFile = null)
        val added = store.mergePresetPack(rawJson).getOrThrow()

        assertEquals("Total preset Ainz harus tepat 14", 14, added)
        assertEquals(8, store.listFor(BubbleKind.DIALOG).size)
        assertEquals(1, store.listFor(BubbleKind.THOUGHT).size)
        assertEquals(2, store.listFor(BubbleKind.NARRATION).size)
        assertEquals(1, store.listFor(BubbleKind.SYSTEM).size)
        assertEquals(2, store.listFor(BubbleKind.SFX).size)

        // Pastikan urutan 0 (Gaya Utama default) sesuai tabel
        assertEquals("Biasa - CCMightymouth Regular", store.primaryStyleFor(BubbleKind.DIALOG)?.name)
        assertEquals("Dalam Hati - CCMightyMouth Italic", store.primaryStyleFor(BubbleKind.THOUGHT)?.name)
        assertEquals("Kotak - SS Rosehip reg", store.primaryStyleFor(BubbleKind.NARRATION)?.name)
        assertEquals("Sistem - FriendorFoeTallBB", store.primaryStyleFor(BubbleKind.SYSTEM)?.name)
        assertEquals("SFX - Crudex", store.primaryStyleFor(BubbleKind.SFX)?.name)

        // Cek allCaps pada preset Audio, Ngeri, dan Sistem
        val dialogEntries = store.listFor(BubbleKind.DIALOG)
        assertTrue(dialogEntries.first { it.name.startsWith("Audio") }.style.allCaps)
        assertTrue(dialogEntries.first { it.name.startsWith("Ngeri") }.style.allCaps)
        assertTrue(store.primaryStyleFor(BubbleKind.SYSTEM)!!.style.allCaps)

        // Pastikan setiap file font yang dirujuk benar-benar ada di assets/fonts/
        for (kind in BubbleKind.entries) {
            for (entry in store.listFor(kind)) {
                val fontFile = File(fontsDir, entry.style.fontFamily)
                assertTrue(
                    "File font '${entry.style.fontFamily}' (preset '${entry.name}') tidak ditemukan di assets/fonts/",
                    fontFile.isFile
                )
            }
        }
        // Pastikan ke-11 file font di AINZ_FONTS semuanya ada di assets/fonts/
        assertEquals(11, InkoraFontManager.AINZ_FONTS.size)
        for (spec in InkoraFontManager.AINZ_FONTS) {
            assertTrue("Font '${spec.fileName}' wajib ada di assets/fonts/", File(fontsDir, spec.fileName).isFile)
        }
    }

    @Test
    fun mergePresetPack_isIdempotent_andPreservesUserPrimaryStyle() {
        val rawJson = File(resolveAssetsDir(), "presets/ainz-styles.json").readText()
        val store = BubbleStyleStore(storageFile = null)

        // User sudah punya gaya pribadi di dialog
        assertTrue(store.saveStyle(BubbleKind.DIALOG, "Gaya Pribadi User", BubbleStyleData(size = 40)))

        val firstAdd = store.mergePresetPack(rawJson).getOrThrow()
        assertEquals(14, firstAdd)
        // Gaya utama user di dialog tidak boleh tergeser
        assertEquals("Gaya Pribadi User", store.primaryStyleFor(BubbleKind.DIALOG)?.name)
        assertEquals(9, store.listFor(BubbleKind.DIALOG).size)

        // Muat ulang ke-2 kali harus idempoten (0 ditambahkan, tidak ada duplikat)
        val secondAdd = store.mergePresetPack(rawJson).getOrThrow()
        assertEquals(0, secondAdd)
        assertEquals(9, store.listFor(BubbleKind.DIALOG).size)
    }

    @Test
    fun ainzFontManager_displayLabels_realNames_andTolerantAliases() {
        val expected = listOf(
            Triple("CCMightyMouth Regular.otf", "Biasa", "CCMightyMouth Regular"),
            Triple("Sez-You-Regular.otf", "Teriak", "CCSezYou"),
            Triple("SS Rosehip.otf", "Kotak", "SS Rosehip"),
            Triple("Friend Or Foe Tall.otf", "Sistem", "FriendorFoeTallBB"),
            Triple("orangefizz.ttf", "Narasi", "Orange Fizz"),
            Triple("Hand Of Sean Regular.ttf", "ST", "Hand Of Sean"),
            Triple("DK Downward Fall.otf", "Other 2", "DK Downward Fall"),
            Triple("CCUltimatum Regular Italic.otf", "Audio", "CC Ultimatum Italic"),
            Triple("CCPascualFerry.otf", "Getar", "CCPascualFerry"),
            Triple("DK Boarding House III.otf", "Ngeri", "DK Boarding House III"),
            Triple("Crudex.ttf", "SFX", "Crudex")
        )
        for ((fileName, displayName, realName) in expected) {
            assertEquals(displayName, InkoraFontManager.displayLabel(fileName))
            assertEquals(realName, InkoraFontManager.realNameSublabel(fileName))
            assertEquals(fileName, InkoraFontManager.resolveAinzFont(realName)?.spec?.fileName)
            assertEquals(fileName, InkoraFontManager.resolveAinzFont(displayName)?.spec?.fileName)
        }

        // Alias khusus & fallback sementara
        val mightyItalic = InkoraFontManager.resolveAinzFont("CCMightyMouth-Italic")
        assertNotNull(mightyItalic)
        assertEquals("CCMightyMouth Regular.otf", mightyItalic!!.spec.fileName)
        assertTrue("CCMightyMouth-Italic harus mengaktifkan forceItalic", mightyItalic.forceItalic)

        val mightyRegular = InkoraFontManager.resolveAinzFont("CCMightyMouth-Regular")
        assertEquals("CCMightyMouth Regular.otf", mightyRegular?.spec?.fileName)
        assertFalse(mightyRegular?.forceItalic == true)

        assertEquals("SS Rosehip.otf", InkoraFontManager.resolveAinzFont("SSRosehip-Regular")?.spec?.fileName)
        assertEquals("Hand Of Sean Regular.ttf", InkoraFontManager.resolveAinzFont("Beatific Margella")?.spec?.fileName)
        assertEquals("Crudex.ttf", InkoraFontManager.resolveAinzFont("Arnold 2.1")?.spec?.fileName)
        assertEquals("DK Boarding House III.otf", InkoraFontManager.resolveAinzFont("DKBoardingHouseIII-Regular")?.spec?.fileName)

        // Font bawaan Inkora lama & font impor mengembalikan nama normalnya tanpa sublabel Ainz
        assertEquals("Inkora Comic", InkoraFontManager.displayLabel("Inkora Comic"))
        assertNull(InkoraFontManager.realNameSublabel("Inkora Comic"))
    }
}
