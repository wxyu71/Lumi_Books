package com.huangder.lumibooks.util

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun `prefers the GitHub APK for the configured release`() {
        val release = "https://github.com/wxyu71/Lumi_Books/releases/tag/Dream"
        val apk = "https://github.com/wxyu71/Lumi_Books/releases/download/Dream/app-universal-release.apk"
        val update = JSONObject().put("download_url", release).put("github_apk_url", apk)
        assertEquals(apk, UpdateChecker.resolveUpdateDownloadUrl(update, ""))
    }

    @Test
    fun `preserves old update links when direct download is unavailable or invalid`() {
        val release = "https://github.com/wxyu71/Lumi_Books/releases/tag/Dream"
        val artifact = "/wxyu71/Lumi_Books/releases/download/Dream/app-universal-release.apk"
        val update = JSONObject().put("download_url", release)
        assertEquals(release, UpdateChecker.resolveUpdateDownloadUrl(update, ""))
        assertEquals(release, UpdateChecker.resolveUpdateDownloadUrl(null, release))
        for (url in listOf(
            JSONObject.NULL,
            "http://github.com$artifact",
            "https://github.com.example.com$artifact",
            "https://elsewhere@github.com$artifact",
            "https://github.com/${artifact.removePrefix("/").replace("wxyu71", "another-owner")}",
            "https://github.com${artifact.replace("/Dream/", "/Other/")}",
            "https://github.com${artifact.replace(".apk", ".zip")}"
        )) {
            assertEquals(release, UpdateChecker.resolveUpdateDownloadUrl(update.put("github_apk_url", url), ""))
        }
    }


    @Test
    fun `reads optional photo alongside notice text`() {
        val notice = UpdateChecker.parseNotice(noticeJson().put("image_url", " https://example.com/photo.jpg "))!!

        assertEquals("通知正文", notice.message)
        assertEquals("https://example.com/photo.jpg", notice.imageUrl)
    }

    @Test
    fun `missing or invalid photo preserves text-only notice`() {
        val textOnly = UpdateChecker.parseNotice(noticeJson())!!
        assertNull(textOnly.imageUrl)
        assertEquals("通知正文", textOnly.message)

        for (invalid in listOf(JSONObject.NULL, 123, "", "https:photo.jpg", "file:///photo.jpg", "http://example.com/photo.jpg")) {
            assertEquals(textOnly, UpdateChecker.parseNotice(noticeJson().put("image_url", invalid)))
        }
    }

    @Test
    fun `does not report a remote older version as an update`() {
        assertFalse(evaluateAppUpdate(remoteVersion = "1.0.03", currentVersion = "1.0.06"))
    }

    @Test
    fun `does not report an equal version as an update`() {
        assertFalse(evaluateAppUpdate(remoteVersion = "1.0.06", currentVersion = "1.0.06"))
    }

    @Test
    fun `reports a remote newer version as an update`() {
        assertTrue(evaluateAppUpdate(remoteVersion = "1.0.07", currentVersion = "1.0.06"))
    }

    @Test
    fun `accepts a v-prefixed remote version`() {
        assertTrue(evaluateAppUpdate(remoteVersion = "v1.1.0", currentVersion = "1.0.99"))
    }

    @Test
    fun `matches blocked catalog urls after normalizing host default port and trailing slash`() {
        assertTrue(
            UpdateChecker.isOpdsUrlBlocked(
                "HTTPS://Catalog.Example:443/opds/",
                listOf("https://catalog.example/opds")
            )
        )
    }

    @Test
    fun `does not block a different catalog path`() {
        assertFalse(
            UpdateChecker.isOpdsUrlBlocked(
                "https://catalog.example/other",
                listOf("https://catalog.example/opds")
            )
        )
    }

    @Test
    fun `embedded credentials do not bypass a blocked catalog url`() {
        assertTrue(
            UpdateChecker.isOpdsUrlBlocked(
                "https://reader:secret@catalog.example/opds",
                listOf("https://catalog.example/opds")
            )
        )
    }

    @Test
    fun `policy revisions prompt existing users without an app update`() {
        val result = evaluatePolicies(acceptedTerms = 2, acceptedPrivacy = 3)

        assertTrue(result.hasTermsUpdate)
        assertTrue(result.hasPrivacyUpdate)
        assertEquals(3, result.termsVersion)
        assertEquals(4, result.privacyVersion)
        assertFalse(result.hasAppUpdate)
        assertFalse(result.isForceUpdate)
    }

    @Test
    fun `accepted policy revisions do not prompt again`() {
        val result = evaluatePolicies(acceptedTerms = 3, acceptedPrivacy = 4)

        assertFalse(result.hasTermsUpdate)
        assertFalse(result.hasPrivacyUpdate)
    }

    @Test
    fun `policy acceptance is tracked independently for each document`() {
        val privacyOnly = evaluatePolicies(acceptedTerms = 3, acceptedPrivacy = 3)
        assertFalse(privacyOnly.hasTermsUpdate)
        assertTrue(privacyOnly.hasPrivacyUpdate)

        val termsOnly = evaluatePolicies(acceptedTerms = 2, acceptedPrivacy = 4)
        assertTrue(termsOnly.hasTermsUpdate)
        assertFalse(termsOnly.hasPrivacyUpdate)
    }

    @Test
    fun `pending app update still returns an eligible notice for archiving`() {
        val notice = UpdateChecker.parseNotice(noticeJson()
            .put("min_version_code", 17)
            .put("max_version_code", 17))!!
        val config = UpdateChecker.UpdateConfig(
            latestVersion = "2.3.12",
            latestVersionCode = 18,
            releaseUrl = "",
            updateTitle = "",
            updateMessage = "",
            changelog = "",
            forceUpdateBelowVersionCode = 18,
            termsVersion = 0,
            privacyVersion = 0,
            notice = notice
        )
        val result = UpdateChecker.evaluate(config, "2.3.11", 17, 0, 0)
        assertTrue(result.isForceUpdate)
        assertEquals(notice, result.notice)
        assertNull(UpdateChecker.evaluate(config, "2.3.10", 16, 0, 0).notice)
        assertNull(UpdateChecker.evaluate(config.copy(notice = notice.copy(enabled = false)), "2.3.11", 17, 0, 0).notice)
    }

    @Test
    fun `legacy channel values cannot switch the Community release stream`() {
        for (stored in listOf(null, "stable", "beta", "nightly")) {
            assertEquals(UpdateChecker.Channel.BETA, UpdateChecker.Channel.fromStorage(stored))
        }
        val published = UpdateChecker.selectLatestPublishedBeta(
            JSONArray().put(betaRelease("v2.3.12-beta.8"))
        )!!
        val config = UpdateChecker.UpdateConfig(
            latestVersion = published.version,
            latestVersionCode = 0,
            releaseUrl = published.releaseUrl,
            updateTitle = "", updateMessage = "", changelog = published.notes,
            forceUpdateBelowVersionCode = 0, termsVersion = 0, privacyVersion = 0, notice = null
        )
        for (channel in UpdateChecker.Channel.entries) {
            val available = UpdateChecker.evaluate(config, "2.3.12-beta.7", 25, 0, 0, channel)
            assertTrue(available.hasAppUpdate)
            assertTrue(available.isBeta)
            assertEquals("2.3.12-beta.8", available.appVersion)
            assertEquals(published.releaseUrl, available.releaseUrl)
            assertFalse(UpdateChecker.evaluate(config, "2.3.12-beta.8", 26, 0, 0, channel).hasAppUpdate)
            assertFalse(UpdateChecker.evaluate(config, "2.3.12-beta.9", 27, 0, 0, channel).hasAppUpdate)
        }
    }

    @Test
    fun `official manifest or incomplete release cannot advertise a Community download`() {
        val validTag = "v2.3.12-beta.8"
        val officialAsset = JSONObject().put("name", "app-universal-release.apk")
            .put("state", "uploaded").put("size", 1000)
        val incorrect = betaRelease(validTag, withApk = false)
        incorrect.getJSONArray("assets").put(officialAsset)
        assertNull(UpdateChecker.selectLatestPublishedBeta(JSONArray().put(incorrect)))
        val valid = betaRelease(validTag)
        val asset = valid.getJSONArray("assets").getJSONObject(0)
        asset.put("state", "new")
        assertNull(UpdateChecker.selectLatestPublishedBeta(JSONArray().put(valid)))
        asset.put("state", "uploaded").put("size", 0)
        assertNull(UpdateChecker.selectLatestPublishedBeta(JSONArray().put(valid)))
        assertNull(UpdateChecker.selectLatestPublishedBeta(JSONArray().put(betaRelease("Glow-beta1"))))
        assertNull(UpdateChecker.selectLatestPublishedBeta(JSONArray().put(betaRelease(validTag, draft = true))))
        assertNull(UpdateChecker.selectLatestPublishedBeta(JSONArray().put(betaRelease(validTag, prerelease = false))))
    }

    @Test
    fun `published beta requires correct signed community asset and is numerically ordered`() {
        val releases = JSONArray()
            .put(betaRelease("v2.3.12-beta.2", withApk = false))
            .put(betaRelease("v2.3.12-beta.1"))
            .put(betaRelease("v2.3.12-beta.10", draft = true))
            .put(betaRelease("v2.3.12-beta.3", prerelease = false))
            .put(betaRelease("v2.3.12-beta.4", withApk = false))
            .put(betaRelease("v2.3.12-beta.2"))
        val actual = UpdateChecker.selectLatestPublishedBeta(releases)!!
        assertEquals("2.3.12-beta.2", actual.version)
        assertEquals(
            "https://github.com/wxyu71/Lumi_Books/releases/tag/v2.3.12-beta.2",
            actual.releaseUrl
        )
        assertNull(UpdateChecker.selectLatestPublishedBeta(JSONArray()))
    }

    @Test
    fun `beta update comparison respects prerelease ordinal and stable version precedence`() {
        assertTrue(evaluateAppUpdate("2.3.12-beta.2", "2.3.12-beta.1"))
        assertFalse(evaluateAppUpdate("2.3.12-beta.1", "2.3.12-beta.2"))
        assertFalse(evaluateAppUpdate("2.3.12-beta.2", "2.3.12"))
        assertTrue(evaluateAppUpdate("2.3.12", "2.3.12-beta.2"))
        assertFalse(evaluateAppUpdate("2.3.12-beta.2", "2.3.12"))
        assertTrue(evaluateAppUpdate("2.3.13-beta.1", "2.3.12"))
    }

    @Test
    fun `selects matching ARM asset and rejects incomplete ARM publication`() {
        val tag = "v2.3.12-beta.8"
        val release = betaRelease(tag, withApk = false)
        val assets = release.getJSONArray("assets")
        fun add(name: String) {
            assets.put(JSONObject().put("name", name).put("state", "uploaded").put("size", 1000))
        }
        add("Lumi-Community-$tag-arm64-v8a.apk")
        val releases = JSONArray().put(release)
        assertNull(UpdateChecker.selectLatestPublishedBeta(releases, listOf("arm64-v8a")))
        add("Lumi-Community-$tag-armeabi-v7a.apk")
        add("SHA256SUMS.txt")
        val base = "https://github.com/wxyu71/Lumi_Books/releases"
        for (abi in listOf("arm64-v8a", "armeabi-v7a")) {
            assertEquals("$base/download/$tag/Lumi-Community-$tag-$abi.apk",
                UpdateChecker.selectLatestPublishedBeta(releases, listOf(abi))!!.releaseUrl)
        }
        assertEquals("$base/tag/$tag",
            UpdateChecker.selectLatestPublishedBeta(releases, listOf("x86_64"))!!.releaseUrl)
        assertEquals("$base/download/$tag/Lumi-Community-$tag-arm64-v8a.apk",
            UpdateChecker.selectLatestPublishedBeta(releases, listOf("arm64-v8a", "armeabi-v7a"))!!.releaseUrl)
    }

    private fun betaRelease(
        tag: String,
        draft: Boolean = false,
        prerelease: Boolean = true,
        withApk: Boolean = true
    ): JSONObject {
        val assets = JSONArray()
        if (withApk) {
            assets.put(JSONObject()
                .put("name", "Lumi-Community-$tag-universal.apk")
                .put("state", "uploaded")
                .put("size", 1000))
        }
        return JSONObject()
            .put("tag_name", tag)
            .put("draft", draft)
            .put("prerelease", prerelease)
            .put("body", "Release notes")
            .put("assets", assets)
    }

    private fun noticeJson() = JSONObject()
        .put("id", "notice-test")
        .put("enabled", true)
        .put("title", "通知")
        .put("message", "通知正文")

    private fun evaluatePolicies(acceptedTerms: Int, acceptedPrivacy: Int): UpdateChecker.CheckResult {
        return UpdateChecker.evaluate(
            config = UpdateChecker.UpdateConfig(
                latestVersion = "1.0.06",
                latestVersionCode = 0,
                releaseUrl = "",
                updateTitle = "",
                updateMessage = "",
                changelog = "",
                forceUpdateBelowVersionCode = 0L,
                termsVersion = 3,
                privacyVersion = 4,
                notice = null
            ),
            currentVersion = "1.0.06",
            acceptedTerms = acceptedTerms,
            acceptedPrivacy = acceptedPrivacy
        )
    }

    private fun evaluateAppUpdate(remoteVersion: String, currentVersion: String): Boolean {
        return UpdateChecker.evaluate(
            config = UpdateChecker.UpdateConfig(
                latestVersion = remoteVersion,
                latestVersionCode = 0,
                releaseUrl = "",
                updateTitle = "",
                updateMessage = "",
                changelog = "",
                forceUpdateBelowVersionCode = 0L,
                termsVersion = 0,
                privacyVersion = 0,
                notice = null
            ),
            currentVersion = currentVersion,
            acceptedTerms = 0,
            acceptedPrivacy = 0
        ).hasAppUpdate
    }
}
