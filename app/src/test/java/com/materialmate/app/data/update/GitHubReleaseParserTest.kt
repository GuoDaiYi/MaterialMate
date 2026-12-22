package com.materialmate.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GitHubReleaseParserTest {

    @Test
    fun parsesLatestReleaseWithDigestNotesAndDebugAsset() {
        val release = GitHubReleaseParser.parse(
            payload(
                tag = "v5.7",
                assets = """
                    {"name":"MaterialMate-v5.7-debug.apk","size":20240000,
                     "digest":"sha256:${"AB".repeat(32)}",
                     "browser_download_url":"https://github.com/GuoDaiYi/MaterialMate/releases/download/v5.7/MaterialMate-v5.7-debug.apk"}
                """,
                body = "修复 \\\"离线\\\" 更新\\n第二行 \\u4e2d\\u6587"
            )
        )
        assertEquals("5.7", release.versionName)
        assertEquals("v5.7", release.tagName)
        assertEquals("v5.7", release.title)
        assertEquals("修复 \"离线\" 更新\n第二行 中文", release.notes)
        assertEquals("MaterialMate-v5.7-debug.apk", release.assetName)
        assertEquals(20_240_000L, release.sizeBytes)
        assertEquals("ab".repeat(32), release.sha256)
        assertEquals(
            "https://github.com/GuoDaiYi/MaterialMate/releases/download/v5.7/MaterialMate-v5.7-debug.apk",
            release.downloadUrl
        )
        assertEquals("https://github.com/GuoDaiYi/MaterialMate/releases/tag/v5.7", release.releaseUrl)
    }

    @Test
    fun missingDigestIsAllowedForOlderReleases() {
        val release = GitHubReleaseParser.parse(
            payload(
                assets = """
                    {"name":"MaterialMate-v5.7.apk","size":12345,
                     "browser_download_url":"https://github.com/GuoDaiYi/MaterialMate/releases/download/v5.7/MaterialMate-v5.7.apk"}
                """
            )
        )
        assertNull(release.sha256)
        assertEquals("MaterialMate-v5.7.apk", release.assetName)
    }

    @Test
    fun prefersSignedAssetOverDebugWhenBothArePublished() {
        val release = GitHubReleaseParser.parse(
            payload(
                assets = """
                    {"name":"MaterialMate-v5.7-debug.apk","size":200,"digest":null,
                     "browser_download_url":"https://github.com/GuoDaiYi/MaterialMate/releases/download/v5.7/MaterialMate-v5.7-debug.apk"},
                    {"name":"MaterialMate-v5.7.apk","size":180,"digest":null,
                     "browser_download_url":"https://github.com/GuoDaiYi/MaterialMate/releases/download/v5.7/MaterialMate-v5.7.apk"}
                """
            )
        )
        assertEquals("MaterialMate-v5.7.apk", release.assetName)
        assertEquals(180L, release.sizeBytes)
    }

    @Test
    fun fallsBackToMaterialMateApkAssetButNeverToSourceZip() {
        val release = GitHubReleaseParser.parse(
            payload(
                assets = """
                    {"name":"Source code (zip)","size":100,
                     "browser_download_url":"https://github.com/GuoDaiYi/MaterialMate/archive/refs/tags/v5.7.zip"},
                    {"name":"MaterialMate-release.apk","size":100,"digest":null,
                     "browser_download_url":"https://github.com/GuoDaiYi/MaterialMate/releases/download/v5.7/MaterialMate-release.apk"}
                """
            )
        )
        assertEquals("MaterialMate-release.apk", release.assetName)
    }

    @Test
    fun rejectsDraftPrereleaseAndUnsafeOrIncompletePayloads() {
        assertFormatError("草稿", payload(draft = true))
        assertFormatError("预发布", payload(prerelease = true))
        assertFormatError("版本标签", payload(tag = "nightly"))
        assertFormatError("HTTPS", payload(assets = assetWithUrl("http://example.com/app.apk")))
        assertFormatError("未提供 APK", payload(assets = """{"name":"notes.txt","size":1}"""))
        assertFormatError("摘要", payload(assets = assetWithDigest("md5:1234")))
        assertFormatError("大小", payload(assets = assetWithSize(0)))
        assertFormatError("大小", payload(assets = assetWithSize(UPDATE_MAX_APK_BYTES + 1)))
    }

    @Test
    fun malformedJsonFailsWithFormatError() {
        assertThrows(UpdateFormatException::class.java) {
            GitHubReleaseParser.parse("""{"tag_name":"v5.7","assets":[}""")
        }
        assertThrows(UpdateFormatException::class.java) {
            GitHubReleaseParser.parse("[]")
        }
    }

    private fun assertFormatError(expectedMessagePart: String, json: String) {
        val error = assertThrows(UpdateFormatException::class.java) {
            GitHubReleaseParser.parse(json)
        }
        org.junit.Assert.assertTrue(
            "Expected message containing '$expectedMessagePart' but got '${error.message}'",
            error.message.orEmpty().contains(expectedMessagePart)
        )
    }

    private fun assetWithUrl(url: String): String = """
        {"name":"MaterialMate-v5.7.apk","size":100,"digest":null,"browser_download_url":"$url"}
    """.trimIndent()

    private fun assetWithDigest(digest: String): String = """
        {"name":"MaterialMate-v5.7.apk","size":100,"digest":"$digest",
         "browser_download_url":"https://github.com/GuoDaiYi/MaterialMate/releases/download/v5.7/MaterialMate-v5.7.apk"}
    """.trimIndent()

    private fun assetWithSize(size: Long): String = """
        {"name":"MaterialMate-v5.7.apk","size":$size,"digest":null,
         "browser_download_url":"https://github.com/GuoDaiYi/MaterialMate/releases/download/v5.7/MaterialMate-v5.7.apk"}
    """.trimIndent()

    private fun payload(
        tag: String = "v5.7",
        draft: Boolean = false,
        prerelease: Boolean = false,
        body: String = "更新说明",
        assets: String = """
            {"name":"MaterialMate-$tag-debug.apk","size":12345,"digest":null,
             "browser_download_url":"https://github.com/GuoDaiYi/MaterialMate/releases/download/$tag/MaterialMate-$tag-debug.apk"}
        """.trimIndent()
    ): String = """
        {
          "tag_name":"$tag",
          "name":"v5.7",
          "body":"$body",
          "html_url":"https://github.com/GuoDaiYi/MaterialMate/releases/tag/$tag",
          "draft":$draft,
          "prerelease":$prerelease,
          "assets":[$assets]
        }
    """.trimIndent()
}
