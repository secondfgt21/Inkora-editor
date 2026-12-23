package id.impura.inkora

import id.impura.inkora.editor.AutoCleanScope
import id.impura.inkora.editor.MultiRegionManager
import id.impura.inkora.editor.QueuedRegion
import id.impura.inkora.editor.ScriptEntryKind
import id.impura.inkora.editor.ScriptFormat
import id.impura.inkora.editor.ScriptParser
import id.impura.inkora.nativebridge.BubbleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptMarkersAndAutoCleanTest {

    @Test
    fun parseEntries_allFiveMarkers_leadingAndInlineContinuation() {
        val raw = """
            - satu banding tiga?
            [Bab 12]
            [ Sistem aktif
            < Pesan masuk
            ** bisik pelan
            - taruhan ini baru dimulai hari ini...
            // rasio tertinggi untuk keberhasilanmu...
            A // B // C
            [Kotak 1
            // Kotak 2
            Dialog tanpa awalan
        """.trimIndent()

        val entries = ScriptParser.parseEntries(raw, ScriptFormat.TXT)
        assertEquals(13, entries.size)

        // 1. - satu banding tiga?
        assertEquals("satu banding tiga?", entries[0].text)
        assertEquals(ScriptEntryKind.BALLOON, entries[0].kind)
        assertFalse(entries[0].isContinuation)
        assertEquals("Balon", entries[0].displayBadge)

        // 2. [Bab 12] & 3. [ Sistem aktif
        assertEquals("Bab 12", entries[1].text)
        assertEquals(ScriptEntryKind.BOX, entries[1].kind)
        assertEquals("Kotak", entries[1].displayBadge)

        assertEquals("Sistem aktif", entries[2].text)
        assertEquals(ScriptEntryKind.BOX, entries[2].kind)

        // 4. < Pesan masuk
        assertEquals("Pesan masuk", entries[3].text)
        assertEquals(ScriptEntryKind.OUTSIDE, entries[3].kind)
        assertEquals("Luar", entries[3].displayBadge)

        // 5. ** bisik pelan
        assertEquals("bisik pelan", entries[4].text)
        assertEquals(ScriptEntryKind.SMALL, entries[4].kind)
        assertEquals("Kecil", entries[4].displayBadge)

        // 6 & 7. Leading // inherits BALLOON from previous line
        assertEquals("taruhan ini baru dimulai hari ini...", entries[5].text)
        assertEquals(ScriptEntryKind.BALLOON, entries[5].kind)
        assertFalse(entries[5].isContinuation)

        assertEquals("rasio tertinggi untuk keberhasilanmu...", entries[6].text)
        assertEquals(ScriptEntryKind.BALLOON, entries[6].kind)
        assertTrue(entries[6].isContinuation)
        assertEquals("Sambung", entries[6].displayBadge)

        // 8, 9, 10. Inline A // B // C
        assertEquals("A", entries[7].text)
        assertFalse(entries[7].isContinuation)
        assertEquals("B", entries[8].text)
        assertTrue(entries[8].isContinuation)
        assertEquals("C", entries[9].text)
        assertTrue(entries[9].isContinuation)

        // 11 & 12. Leading // inherits BOX
        assertEquals("Kotak 1", entries[10].text)
        assertEquals(ScriptEntryKind.BOX, entries[10].kind)
        assertEquals("Kotak 2", entries[11].text)
        assertEquals(ScriptEntryKind.BOX, entries[11].kind)
        assertTrue(entries[11].isContinuation)

        // 13. Plain line defaults to BALLOON
        assertEquals("Dialog tanpa awalan", entries[12].text)
        assertEquals(ScriptEntryKind.BALLOON, entries[12].kind)
        assertFalse(entries[12].isContinuation)
    }

    @Test
    fun filterAutoCleanScope_balloonsOnlyVsAll() {
        val regions = listOf(
            QueuedRegion(x = 100.0, y = 100.0, w = 120.0, h = 80.0, kind = BubbleKind.DIALOG),
            QueuedRegion(x = 200.0, y = 100.0, w = 120.0, h = 80.0, kind = BubbleKind.JOINED),
            QueuedRegion(x = 300.0, y = 100.0, w = 120.0, h = 80.0, kind = BubbleKind.THOUGHT),
            QueuedRegion(x = 100.0, y = 300.0, w = 200.0, h = 80.0, kind = BubbleKind.NARRATION),
            QueuedRegion(x = 100.0, y = 450.0, w = 220.0, h = 90.0, kind = BubbleKind.SYSTEM),
            QueuedRegion(x = 300.0, y = 450.0, w = 90.0, h = 60.0, kind = BubbleKind.SFX)
        )

        val balloonsOnly = MultiRegionManager.filterAutoCleanScope(regions, AutoCleanScope.BALLOONS_ONLY)
        assertEquals(3, balloonsOnly.size)
        assertTrue(balloonsOnly.all { it.kind in setOf(BubbleKind.DIALOG, BubbleKind.JOINED, BubbleKind.THOUGHT) })

        val all = MultiRegionManager.filterAutoCleanScope(regions, AutoCleanScope.ALL)
        assertEquals(6, all.size)
    }

    @Test
    fun planAutoFill_outsideDoesNotShiftBalloons_joinedPairsContinuation_smallUsesSmallScale() {
        val rDialog1 = QueuedRegion(id = "D1", x = 150.0, y = 100.0, w = 150.0, h = 100.0, kind = BubbleKind.DIALOG)
        val rJoined1 = QueuedRegion(id = "J1", x = 150.0, y = 260.0, w = 140.0, h = 90.0, kind = BubbleKind.JOINED)
        val rJoined2 = QueuedRegion(id = "J2", x = 180.0, y = 340.0, w = 140.0, h = 90.0, kind = BubbleKind.JOINED)
        val rBox1 = QueuedRegion(id = "B1", x = 150.0, y = 480.0, w = 220.0, h = 80.0, kind = BubbleKind.NARRATION)
        val rSmallLeftover = QueuedRegion(id = "D2", x = 320.0, y = 560.0, w = 80.0, h = 50.0, kind = BubbleKind.DIALOG)

        val script = """
            - Halo pertama
            < Layar ponsel: 10:30
            ** bisik kecil
            - Bagian satu
            // Bagian dua
            [Narasi penutup]
        """.trimIndent()

        val entries = ScriptParser.parseEntries(script, ScriptFormat.TXT)
        val planDefault = MultiRegionManager.planAutoFill(
            regions = listOf(rDialog1, rJoined1, rJoined2, rBox1, rSmallLeftover),
            entries = entries,
            rtl = false,
            matchSmallToRemainingBalloons = false
        )

        // D1 <- Halo pertama; J1/J2 <- Bagian satu / Bagian dua; B1 <- Narasi penutup
        assertEquals(4, planDefault.assignments.size)
        assertEquals("D1", planDefault.assignments[0].region.id)
        assertEquals("Halo pertama", planDefault.assignments[0].entry.text)
        assertEquals("J1", planDefault.assignments[1].region.id)
        assertEquals("Bagian satu", planDefault.assignments[1].entry.text)
        assertEquals("J2", planDefault.assignments[2].region.id)
        assertEquals("Bagian dua", planDefault.assignments[2].entry.text)
        assertEquals("B1", planDefault.assignments[3].region.id)
        assertEquals("Narasi penutup", planDefault.assignments[3].entry.text)

        // `<` and `**` both go to manualPending without shifting `-`
        assertEquals(2, planDefault.manualPending.size)
        assertEquals(ScriptEntryKind.OUTSIDE, planDefault.manualPending[0].entry.kind)
        assertEquals(ScriptEntryKind.SMALL, planDefault.manualPending[1].entry.kind)

        // When matchSmallToRemainingBalloons = true, `**` matches D2 with SMALL_TEXT_SCALE
        val planWithSmall = MultiRegionManager.planAutoFill(
            regions = listOf(rDialog1, rJoined1, rJoined2, rBox1, rSmallLeftover),
            entries = entries,
            rtl = false,
            matchSmallToRemainingBalloons = true
        )
        assertEquals(5, planWithSmall.assignments.size)
        val smallAssign = planWithSmall.assignments.first { it.entry.kind == ScriptEntryKind.SMALL }
        assertEquals("D2", smallAssign.region.id)
        assertEquals(MultiRegionManager.SMALL_TEXT_SCALE, smallAssign.sizeScale, 1e-6)
        assertEquals(1, planWithSmall.manualPending.size) // Only `<` remains manual
    }
}
