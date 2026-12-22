package com.materialmate.app.data.update

import android.content.Context
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

/**
 * Device-side checks for the Android platform seam of the updater:
 * the FileProvider exposes only the cache/updates directory, and the production
 * verifier reads the real APK manifest/signing certificate and rejects a wrong
 * digest, a mismatched versionName and an APK that is not newer than this build.
 */
@RunWith(AndroidJUnit4::class)
class AndroidUpdatePlatformTest {

    private lateinit var context: Context
    private lateinit var updateDirectory: File
    private val filesToClean = mutableListOf<File>()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        updateDirectory = File(context.cacheDir, "updates").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        filesToClean.forEach { runCatching { it.delete() } }
    }

    @Test
    fun fileProviderExposesUpdateCacheThroughTemporaryContentUri() {
        val apk = File(updateDirectory, "ready-provider-test.apk").also { filesToClean += it }
        val expected = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x11, 0x22)
        apk.writeBytes(expected)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk
        )
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.fileprovider", uri.authority)
        assertTrue("Update URI should be scoped under the updates directory", uri.path.orEmpty().contains("updates"))

        val actual = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        assertArrayEquals(expected, actual)
    }

    @Test
    fun fileProviderRejectsApkOutsideUpdateCache() {
        val outside = File(context.cacheDir, "outside-updates-test.apk").also { filesToClean += it }
        outside.writeBytes(byteArrayOf(1, 2, 3))
        val failed = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outside)
        }.isFailure
        assertTrue("Files outside cache/updates must never be exposed", failed)
    }

    @Test
    fun productionVerifierChecksDigestVersionNameAndNewerVersion() {
        val apk = File(updateDirectory, "verify-self-test.apk").also { filesToClean += it }
        val sourceApk = File(context.applicationInfo.sourceDir)
        sourceApk.copyTo(apk, overwrite = true)
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val versionName = packageInfo.versionName.orEmpty()
        val release = UpdateRelease(
            versionName = versionName,
            tagName = "v$versionName",
            title = "v$versionName",
            notes = "",
            releaseUrl = "https://github.com/GuoDaiYi/MaterialMate/releases/tag/v$versionName",
            assetName = "MaterialMate-v$versionName-debug.apk",
            downloadUrl = "https://github.com/GuoDaiYi/MaterialMate/releases/download/v$versionName/MaterialMate-v$versionName-debug.apk",
            sizeBytes = apk.length(),
            sha256 = sha256Hex(apk)
        )
        val verifier = AndroidUpdateVerifier(context)

        // Same version as the installed app: digest, manifest and certificate
        // checks pass, then the strictly-newer versionCode gate rejects it.
        val sameVersion = verifier.verify(apk, release) as ApkVerification.Invalid
        assertEquals("安装包版本不高于当前版本，无需安装", sameVersion.message)

        val tampered = verifier.verify(apk, release.copy(sha256 = "00".repeat(32))) as ApkVerification.Invalid
        assertTrue(tampered.message.contains("完整性校验失败"))

        val wrongMetadata = verifier.verify(apk, release.copy(versionName = "99.0")) as ApkVerification.Invalid
        assertTrue(wrongMetadata.message.contains("版本与发布信息不一致"))

        val wrongSize = verifier.verify(apk, release.copy(sizeBytes = release.sizeBytes + 1)) as ApkVerification.Invalid
        assertTrue(wrongSize.message.contains("大小与发布信息不一致"))
        assertFalse(apk.length() == 0L)
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
