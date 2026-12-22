// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Pure-JVM unit tests for [AppUpdater]. Covers repository slug validation,
 * semantic version comparison, trusted download host validation, release
 * JSON parsing and SHA-256 digest computation. No Android dependencies
 * and no network access required.
 */
class AppUpdaterTest {

    // ------------------------------------------------------------------
    // isValidRepoSlug
    // ------------------------------------------------------------------

    @Test
    fun isValidRepoSlug_validOwnerRepo_returnsTrue() {
        assertTrue(AppUpdater.isValidRepoSlug("owner/repo"))
        assertTrue(AppUpdater.isValidRepoSlug("waywake/waywake"))
    }

    @Test
    fun isValidRepoSlug_allowsDotsUnderscoresAndHyphens_returnsTrue() {
        assertTrue(AppUpdater.isValidRepoSlug("my-owner.name_1/repo-2.0_final"))
    }

    @Test
    fun isValidRepoSlug_rejectsFullUrls_returnsFalse() {
        assertFalse(AppUpdater.isValidRepoSlug("https://github.com/owner/repo"))
        assertFalse(AppUpdater.isValidRepoSlug("http://github.com/owner/repo"))
        assertFalse(AppUpdater.isValidRepoSlug("github.com/owner/repo"))
    }

    @Test
    fun isValidRepoSlug_rejectsDotDotTraversal_returnsFalse() {
        assertFalse(AppUpdater.isValidRepoSlug("owner/../repo"))
        assertFalse(AppUpdater.isValidRepoSlug("../repo"))
        assertFalse(AppUpdater.isValidRepoSlug("owner/.."))
        assertFalse(AppUpdater.isValidRepoSlug(".."))
    }

    @Test
    fun isValidRepoSlug_rejectsWhitespace_returnsFalse() {
        assertFalse(AppUpdater.isValidRepoSlug("ow ner/repo"))
        assertFalse(AppUpdater.isValidRepoSlug("owner/re po"))
        assertFalse(AppUpdater.isValidRepoSlug("owner/repo "))
        assertFalse(AppUpdater.isValidRepoSlug(" owner/repo"))
        assertFalse(AppUpdater.isValidRepoSlug("owner\t/repo"))
    }

    @Test
    fun isValidRepoSlug_rejectsEmptyAndBlank_returnsFalse() {
        assertFalse(AppUpdater.isValidRepoSlug(""))
        assertFalse(AppUpdater.isValidRepoSlug("   "))
    }

    @Test
    fun isValidRepoSlug_rejectsWrongSlashCount_returnsFalse() {
        assertFalse(AppUpdater.isValidRepoSlug("owner/repo/extra"))
        assertFalse(AppUpdater.isValidRepoSlug("ownerrepo"))
        assertFalse(AppUpdater.isValidRepoSlug("/repo"))
        assertFalse(AppUpdater.isValidRepoSlug("owner/"))
        assertFalse(AppUpdater.isValidRepoSlug("/"))
    }

    // ------------------------------------------------------------------
    // compareSemver
    // ------------------------------------------------------------------

    @Test
    fun compareSemver_minorBump_returnsNegative() {
        assertTrue(AppUpdater.compareSemver("4.0.0", "4.1.0") < 0)
        assertTrue(AppUpdater.compareSemver("4.1.0", "4.0.0") > 0)
    }

    @Test
    fun compareSemver_leadingV_ignored_returnsZero() {
        assertEquals(0, AppUpdater.compareSemver("v4.0.0", "4.0.0"))
        assertEquals(0, AppUpdater.compareSemver("V4.0.0", "4.0.0"))
        assertEquals(0, AppUpdater.compareSemver("4.0.0", "v4.0.0"))
    }

    @Test
    fun compareSemver_majorBump_returnsNegative() {
        assertTrue(AppUpdater.compareSemver("3.2.0", "4.0.0") < 0)
        assertTrue(AppUpdater.compareSemver("4.0.0", "3.2.0") > 0)
    }

    @Test
    fun compareSemver_prereleaseAndBuildSuffix_ignored_returnsZero() {
        assertEquals(0, AppUpdater.compareSemver("4.0.0-beta", "4.0.0"))
        assertEquals(0, AppUpdater.compareSemver("4.0.0", "4.0.0-rc1"))
        assertEquals(0, AppUpdater.compareSemver("4.0.0+build5", "4.0.0"))
    }

    @Test
    fun compareSemver_multiDigitComponents_comparesNumericallyNotLexicographically() {
        assertTrue(AppUpdater.compareSemver("10.0.0", "2.9.9") > 0)
        assertTrue(AppUpdater.compareSemver("2.9.9", "10.0.0") < 0)
    }

    @Test
    fun compareSemver_missingComponents_treatedAsZero() {
        assertEquals(0, AppUpdater.compareSemver("4.0", "4.0.0"))
        assertEquals(0, AppUpdater.compareSemver("4", "4.0.0"))
        assertTrue(AppUpdater.compareSemver("4.0.1", "4.0") > 0)
    }

    // ------------------------------------------------------------------
    // isTrustedDownloadUrl
    // ------------------------------------------------------------------

    @Test
    fun isTrustedDownloadUrl_githubHttps_returnsTrue() {
        assertTrue(
            AppUpdater.isTrustedDownloadUrl(
                "https://github.com/owner/repo/releases/download/v4.1.0/app.apk"
            )
        )
        assertTrue(AppUpdater.isTrustedDownloadUrl("HTTPS://GITHUB.COM/owner/repo/app.apk"))
    }

    @Test
    fun isTrustedDownloadUrl_objectsGithubUsercontent_returnsTrue() {
        assertTrue(
            AppUpdater.isTrustedDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset-2e65be/123/abc?sig=xyz"
            )
        )
    }

    @Test
    fun isTrustedDownloadUrl_releaseAssetsGithubUsercontent_returnsTrue() {
        assertTrue(
            AppUpdater.isTrustedDownloadUrl(
                "https://release-assets.githubusercontent.com/github-production-release-asset/123/abc"
            )
        )
    }

    @Test
    fun isTrustedDownloadUrl_plainHttp_returnsFalse() {
        assertFalse(AppUpdater.isTrustedDownloadUrl("http://github.com/owner/repo/app.apk"))
        assertFalse(
            AppUpdater.isTrustedDownloadUrl("http://objects.githubusercontent.com/asset/123/abc")
        )
    }

    @Test
    fun isTrustedDownloadUrl_untrustedHost_returnsFalse() {
        assertFalse(AppUpdater.isTrustedDownloadUrl("https://evil.com/app.apk"))
        assertFalse(AppUpdater.isTrustedDownloadUrl("https://example.com/app.apk"))
    }

    @Test
    fun isTrustedDownloadUrl_lookalikeHost_returnsFalse() {
        assertFalse(AppUpdater.isTrustedDownloadUrl("https://github.com.evil.com/app.apk"))
        assertFalse(AppUpdater.isTrustedDownloadUrl("https://notgithub.com/app.apk"))
        assertFalse(
            AppUpdater.isTrustedDownloadUrl("https://objects.githubusercontent.com.evil.com/x")
        )
    }

    @Test
    fun isTrustedDownloadUrl_userInfo_returnsFalse() {
        assertFalse(AppUpdater.isTrustedDownloadUrl("https://user:pass@github.com/app.apk"))
        assertFalse(AppUpdater.isTrustedDownloadUrl("https://github.com@evil.com/app.apk"))
    }

    @Test
    fun isTrustedDownloadUrl_malformedUrl_returnsFalse() {
        assertFalse(AppUpdater.isTrustedDownloadUrl("not a url"))
        assertFalse(AppUpdater.isTrustedDownloadUrl(""))
        assertFalse(AppUpdater.isTrustedDownloadUrl("https://"))
    }

    // ------------------------------------------------------------------
    // parseReleaseJson
    // ------------------------------------------------------------------

    @Test
    fun parseReleaseJson_newerReleaseWithApkAndBodyDigest_returnsUpdateAvailable() {
        val expectedDigest = "0123456789abcdef".repeat(4)
        val json = """
            {
              "tag_name": "v4.1.0",
              "name": "WayWake 4.1.0",
              "html_url": "https://github.com/owner/repo/releases/tag/v4.1.0",
              "body": "Bugfixes and improvements.\nSHA-256: ${expectedDigest.uppercase()}",
              "assets": [
                {
                  "name": "waywake-4.1.0.apk",
                  "browser_download_url": "https://github.com/owner/repo/releases/download/v4.1.0/waywake-4.1.0.apk"
                },
                {
                  "name": "waywake-4.1.0.apk.sha256",
                  "browser_download_url": "https://github.com/owner/repo/releases/download/v4.1.0/waywake-4.1.0.apk.sha256"
                }
              ]
            }
        """.trimIndent()

        val result = AppUpdater.parseReleaseJson(json, "4.0.0")

        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val release = (result as UpdateCheckResult.UpdateAvailable).release
        assertEquals("v4.1.0", release.tagName)
        assertEquals("4.1.0", release.versionName)
        assertEquals("https://github.com/owner/repo/releases/tag/v4.1.0", release.htmlUrl)
        assertEquals(
            "https://github.com/owner/repo/releases/download/v4.1.0/waywake-4.1.0.apk",
            release.apkDownloadUrl
        )
        assertEquals(expectedDigest, release.sha256Hex)
        assertTrue(release.releaseNotes.contains("Bugfixes"))
    }

    @Test
    fun parseReleaseJson_detachedSha256Asset_usesChecksumAssetUrl() {
        val json = """
            {
              "tag_name": "v4.1.0",
              "html_url": "https://github.com/owner/repo/releases/tag/v4.1.0",
              "body": "Release notes without any digest.",
              "assets": [
                {
                  "name": "app.apk",
                  "browser_download_url": "https://github.com/owner/repo/releases/download/v4.1.0/app.apk"
                },
                {
                  "name": "app.apk.sha256",
                  "browser_download_url": "https://github.com/owner/repo/releases/download/v4.1.0/app.apk.sha256"
                }
              ]
            }
        """.trimIndent()

        val result = AppUpdater.parseReleaseJson(json, "4.0.0")

        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val release = (result as UpdateCheckResult.UpdateAvailable).release
        assertEquals(
            "https://github.com/owner/repo/releases/download/v4.1.0/app.apk",
            release.apkDownloadUrl
        )
        assertEquals(
            "https://github.com/owner/repo/releases/download/v4.1.0/app.apk.sha256",
            release.sha256Hex
        )
    }

    @Test
    fun parseReleaseJson_assetDigest_preferredOverBodyDigest() {
        val assetDigest = "0123456789abcdef".repeat(4)
        val bodyDigest = "fedcba9876543210".repeat(4)
        val json = """
            {
              "tag_name": "v4.1.0",
              "body": "Checksum: $bodyDigest",
              "assets": [
                {
                  "name": "app.apk",
                  "browser_download_url": "https://github.com/owner/repo/releases/download/v4.1.0/app.apk",
                  "digest": "sha256:$assetDigest"
                }
              ]
            }
        """.trimIndent()

        val result = AppUpdater.parseReleaseJson(json, "4.0.0")

        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val release = (result as UpdateCheckResult.UpdateAvailable).release
        assertEquals(assetDigest, release.sha256Hex)
    }

    @Test
    fun parseReleaseJson_sameOrOlderVersion_returnsUpToDate() {
        val sameVersionJson = """{"tag_name": "v4.0.0", "body": "x", "assets": []}"""
        val olderVersionJson = """{"tag_name": "v3.9.9", "body": "x", "assets": []}"""

        val sameResult = AppUpdater.parseReleaseJson(sameVersionJson, "4.0.0")
        val olderResult = AppUpdater.parseReleaseJson(olderVersionJson, "4.0.0")

        assertTrue(sameResult is UpdateCheckResult.UpToDate)
        assertEquals("4.0.0", (sameResult as UpdateCheckResult.UpToDate).currentVersion)
        assertTrue(olderResult is UpdateCheckResult.UpToDate)
        assertEquals("4.0.0", (olderResult as UpdateCheckResult.UpToDate).currentVersion)
    }

    @Test
    fun parseReleaseJson_newerReleaseWithoutApkAsset_returnsUpdateWithNullApkUrl() {
        val json = """{"tag_name": "v4.1.0", "body": "notes", "assets": []}"""

        val result = AppUpdater.parseReleaseJson(json, "4.0.0")

        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val release = (result as UpdateCheckResult.UpdateAvailable).release
        assertEquals("4.1.0", release.versionName)
        assertNull(release.apkDownloadUrl)
        assertNull(release.sha256Hex)
    }

    @Test
    fun parseReleaseJson_missingTagName_fallsBackToName() {
        val json = """{"name": "v4.2.0", "body": "notes", "assets": []}"""

        val result = AppUpdater.parseReleaseJson(json, "4.0.0")

        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val release = (result as UpdateCheckResult.UpdateAvailable).release
        assertEquals("v4.2.0", release.tagName)
        assertEquals("4.2.0", release.versionName)
    }

    @Test
    fun parseReleaseJson_emptyOrBlankInput_returnsError() {
        assertTrue(AppUpdater.parseReleaseJson("", "4.0.0") is UpdateCheckResult.Error)
        assertTrue(AppUpdater.parseReleaseJson("   ", "4.0.0") is UpdateCheckResult.Error)
        assertTrue(AppUpdater.parseReleaseJson("\n\n", "4.0.0") is UpdateCheckResult.Error)
    }

    @Test
    fun parseReleaseJson_malformedJson_returnsError() {
        assertTrue(
            AppUpdater.parseReleaseJson("{ this is not json", "4.0.0")
                is UpdateCheckResult.Error
        )
        assertTrue(
            AppUpdater.parseReleaseJson("{\"tag_name\": \"v4.1.0\"", "4.0.0")
                is UpdateCheckResult.Error
        )
        assertTrue(
            AppUpdater.parseReleaseJson("{'tag_name': 'v4.1.0'}", "4.0.0")
                is UpdateCheckResult.Error
        )
    }

    @Test
    fun parseReleaseJson_missingOrBlankTag_returnsError() {
        assertTrue(AppUpdater.parseReleaseJson("{}", "4.0.0") is UpdateCheckResult.Error)
        assertTrue(
            AppUpdater.parseReleaseJson("{\"body\": \"no tag here\"}", "4.0.0")
                is UpdateCheckResult.Error
        )
        assertTrue(
            AppUpdater.parseReleaseJson("{\"tag_name\": \"   \"}", "4.0.0")
                is UpdateCheckResult.Error
        )
    }

    @Test
    fun parseReleaseJson_nonObjectJson_returnsError() {
        assertTrue(AppUpdater.parseReleaseJson("[1, 2, 3]", "4.0.0") is UpdateCheckResult.Error)
        assertTrue(
            AppUpdater.parseReleaseJson("\"just a string\"", "4.0.0")
                is UpdateCheckResult.Error
        )
        assertTrue(AppUpdater.parseReleaseJson("null", "4.0.0") is UpdateCheckResult.Error)
    }

    // ------------------------------------------------------------------
    // sha256Hex
    // ------------------------------------------------------------------

    @Test
    fun sha256Hex_abcContent_matchesKnownDigest() {
        withTempFile("abc".encodeToByteArray()) { file ->
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                AppUpdater.sha256Hex(file)
            )
        }
    }

    @Test
    fun sha256Hex_emptyFile_matchesKnownDigest() {
        withTempFile(ByteArray(0)) { file ->
            assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                AppUpdater.sha256Hex(file)
            )
        }
    }

    @Test
    fun sha256Hex_largeFile_matchesJdkReferenceDigest() {
        val content = ByteArray(100_000) { index -> (index * 31 % 251).toByte() }
        val expectedHex = MessageDigest.getInstance("SHA-256")
            .digest(content)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

        withTempFile(content) { file ->
            assertEquals(expectedHex, AppUpdater.sha256Hex(file))
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private fun withTempFile(content: ByteArray, block: (File) -> Unit) {
        val file = File.createTempFile("waywake-app-updater-test", ".tmp")
        try {
            file.writeBytes(content)
            block(file)
        } finally {
            file.delete()
        }
    }
}
