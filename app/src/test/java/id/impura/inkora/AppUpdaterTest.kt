package id.impura.inkora

import id.impura.inkora.editor.AppUpdater
import id.impura.inkora.editor.ExportManager
import id.impura.inkora.editor.RemoteVersionInfo
import id.impura.inkora.editor.UpdateCheckResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppUpdaterTest {

    private val validSha256 = "a".repeat(64)

    @Test
    fun parseVersionJson_validMetadata_succeeds() {
        val json = """
            {
              "versionCode": 42,
              "versionName": "1.0.32",
              "apkUrl": "https://github.com/secondfgt21/Inkora-editor/releases/download/latest-build/Inkora-Mobile-arm64-v8a-release.apk",
              "apkSize": 18500000,
              "sha256": "$validSha256",
              "notes": "feat(updater): tambah cek update otomatis",
              "updatedAt": "2026-12-23T06:50:00Z"
            }
        """.trimIndent()

        val parsed = AppUpdater.parseVersionJson(json).getOrThrow()
        assertEquals(42, parsed.versionCode)
        assertEquals("1.0.32", parsed.versionName)
        assertEquals(18500000L, parsed.apkSize)
        assertEquals(validSha256, parsed.sha256)
        assertEquals("feat(updater): tambah cek update otomatis", parsed.notes)
        assertEquals("2026-12-23T06:50:00Z", parsed.updatedAt)
    }

    @Test
    fun parseVersionJson_corruptOrIncomplete_returnsFailure() {
        val malformed = "{not valid json"
        assertTrue(AppUpdater.parseVersionJson(malformed).isFailure)

        val missingSha = """
            {
              "versionCode": 25,
              "versionName": "1.0.15",
              "apkUrl": "https://github.com/secondfgt21/Inkora-editor/releases/download/latest-build/app.apk",
              "apkSize": 1024
            }
        """.trimIndent()
        assertTrue(AppUpdater.parseVersionJson(missingSha).isFailure)

        val nonHttpsUrl = """
            {
              "versionCode": 25,
              "versionName": "1.0.15",
              "apkUrl": "http://example.com/app.apk",
              "apkSize": 1024,
              "sha256": "$validSha256"
            }
        """.trimIndent()
        assertTrue(AppUpdater.parseVersionJson(nonHttpsUrl).isFailure)

        val badSha = """
            {
              "versionCode": 25,
              "versionName": "1.0.15",
              "apkUrl": "https://example.com/app.apk",
              "apkSize": 1024,
              "sha256": "12345"
            }
        """.trimIndent()
        assertTrue(AppUpdater.parseVersionJson(badSha).isFailure)
    }

    @Test
    fun evaluateUpdate_handlesNewerEqualOlderAndSkipVersion() {
        val remote = RemoteVersionInfo(
            versionCode = 20,
            versionName = "1.0.10",
            apkUrl = "https://example.com/app.apk",
            apkSize = 10_000_000L,
            sha256 = validSha256,
            notes = "Perbaikan stabilitas",
            updatedAt = "2026-12-23T00:00:00Z"
        )

        // Newer version available
        val newer = AppUpdater.evaluateUpdate(remote, currentVersionCode = 19, skippedVersionCode = 0, ignoreSkipped = false)
        assertTrue(newer is UpdateCheckResult.Available)

        // Same or older version -> UpToDate
        assertEquals(
            UpdateCheckResult.UpToDate,
            AppUpdater.evaluateUpdate(remote, currentVersionCode = 20, skippedVersionCode = 0, ignoreSkipped = false)
        )
        assertEquals(
            UpdateCheckResult.UpToDate,
            AppUpdater.evaluateUpdate(remote, currentVersionCode = 25, skippedVersionCode = 0, ignoreSkipped = false)
        )

        // Skipped version suppressed on auto check, shown on manual check
        assertEquals(
            UpdateCheckResult.Skipped,
            AppUpdater.evaluateUpdate(remote, currentVersionCode = 19, skippedVersionCode = 20, ignoreSkipped = false)
        )
        assertTrue(
            AppUpdater.evaluateUpdate(remote, currentVersionCode = 19, skippedVersionCode = 20, ignoreSkipped = true)
                is UpdateCheckResult.Available
        )
    }

    @Test
    fun verifyFileSha256_matchesAndRejectsMismatch() {
        val tmpDir = Files.createTempDirectory("inkora_sha_test").toFile()
        try {
            val file = File(tmpDir, "sample.apk")
            file.writeText("inkora-mobile-apk-test-payload")

            val actualHash = AppUpdater.computeFileSha256(file)
            assertEquals(64, actualHash.length)
            assertTrue(AppUpdater.verifyFileSha256(file, actualHash))
            assertTrue(AppUpdater.verifyFileSha256(file, actualHash.uppercase()))

            val wrongHash = if (actualHash.startsWith("0")) "1" + actualHash.drop(1) else "0" + actualHash.drop(1)
            assertFalse(AppUpdater.verifyFileSha256(file, wrongHash))
            assertFalse(AppUpdater.verifyFileSha256(file, "not-a-hash"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun cleanupOrphanCaches_preservesRecentUpdateApk_deletesExpiredOnes() {
        val tmpCache = Files.createTempDirectory("inkora_cache_test").toFile()
        try {
            val updateDir = File(tmpCache, AppUpdater.UPDATE_CACHE_DIR).apply { mkdirs() }
            val recentApk = File(updateDir, "recent.apk").apply { writeText("new") }
            val expiredApk = File(updateDir, "expired.apk").apply { writeText("old") }
            val shareDir = File(tmpCache, "inkora_share").apply { mkdirs() }
            File(shareDir, "temp.png").writeText("share")

            val now = 1_700_000_000_000L
            recentApk.setLastModified(now - 2L * 60L * 60L * 1000L) // 2 jam lalu
            expiredApk.setLastModified(now - 26L * 60L * 60L * 1000L) // 26 jam lalu

            ExportManager.cleanupOrphanCaches(tmpCache, nowMs = now)

            assertTrue("APK baru (< 24 jam) wajib dipertahankan", recentApk.exists())
            assertFalse("APK lama (> 24 jam) wajib dibersihkan", expiredApk.exists())
            assertFalse("Folder inkora_share tetap dibersihkan", shareDir.exists())
        } finally {
            tmpCache.deleteRecursively()
        }
    }
}
