package com.chencohensolution.journal.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull

class AppUpdateTest {
    private val sha = "ab".repeat(32)
    private val url = "https://github.com/chencohensolutions/journal-client-kmp/releases/download/v2026.12.26.2/journal-android.apk"

    private fun release(
        tag: String = "v2026.12.26.2",
        prerelease: Boolean = false,
        name: String = "journal-android.apk",
        digest: String? = "sha256:$sha",
        address: String = url,
    ) = """{"tag_name":"$tag","prerelease":$prerelease,"draft":false,"body":"words","assets":[
        {"name":"$name.sha256","size":86,"digest":"sha256:${"cd".repeat(32)}","browser_download_url":"$address.sha256"},
        {"name":"$name","size":35879912,"digest":${digest?.let { "\"$it\"" }},"browser_download_url":"$address"}]}"""

    @Test
    fun aNewerReleaseIsOffered() {
        assertEquals(AppRelease("2026.12.26.2", url, 35879912, sha), AppUpdate.offer(release(), 2026122600))
    }

    @Test
    fun theSameOrAnOlderOneIsNot() {
        assertNull(AppUpdate.offer(release(), 2026122602))
        assertNull(AppUpdate.offer(release(), 2026122700))
    }

    @Test
    fun aReleaseThatCannotBeCheckedOrIsNotOneIsNot() {
        assertNull(AppUpdate.offer(release(digest = null), 1))
        assertNull(AppUpdate.offer(release(digest = "sha256:12"), 1))
        assertNull(AppUpdate.offer(release(address = "http://example.com/a.apk"), 1))
        assertNull(AppUpdate.offer(release(name = "journal-debug.apk"), 1))
        assertNull(AppUpdate.offer(release(tag = "debug-latest"), 1))
        assertNull(AppUpdate.offer(release(prerelease = true), 1))
        assertFails { AppUpdate.offer("<html>Sign in to this Wi-Fi</html>", 1) }
    }

    @Test
    fun versionCodesCountTheDayAndItsNumber() {
        assertEquals(2026111400, AppUpdate.versionCode("2026.11.14"))
        assertEquals(2026111402, AppUpdate.versionCode("2026.11.14.2"))
        assertEquals(2026111412, AppUpdate.versionCode("2026.11.14.12"))
        assertNull(AppUpdate.versionCode("2026.11.21-tags3"))
        assertNull(AppUpdate.versionCode("1.0"))
    }
}
