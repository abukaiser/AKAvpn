package com.akavpn.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateLogicTest {

    @Test
    fun comparesVersionsNumerically() {
        assertTrue(UpdateLogic.compareVersions("1.1.12", "1.1.9") > 0)
        assertTrue(UpdateLogic.compareVersions("1.1.2", "1.0.40") > 0)
        assertTrue(UpdateLogic.compareVersions("v1.1.10", "1.1.10") == 0)
        assertTrue(UpdateLogic.compareVersions("1.1.10", "1.2") < 0)
    }

    @Test
    fun marketingVersionDropsTheBuildNumber() {
        assertEquals("1.1", UpdateLogic.marketingVersion("1.1.12"))
        assertEquals("1.1", UpdateLogic.marketingVersion("v1.1.0"))
    }

    @Test
    fun picksTheSingleUniversalApk() {
        val apk = ReleaseAsset("AKAvpn-1.1.12.apk", "u", 10, "universal")
        val sum = ReleaseAsset("AKAvpn-1.1.12.apk.sha256", "s", 1)
        assertEquals(apk, UpdateLogic.pickApk(listOf(sum, apk), listOf("arm64-v8a", "armeabi-v7a")))
        // Without the manifest's abi field (GitHub API fallback) the APK is still found by its name.
        assertEquals("AKAvpn-1.1.12.apk", UpdateLogic.pickApk(listOf(sum, apk.copy(abi = null)), listOf("x86_64"))?.name)
        assertNull(UpdateLogic.pickApk(listOf(sum), listOf("arm64-v8a")))
    }

    @Test
    fun automaticCheckIsDueOnceADay() {
        val day = 24 * 60 * 60 * 1000L
        assertTrue(UpdateLogic.isCheckDue(day * 100, 0))
        assertTrue(UpdateLogic.isCheckDue(day * 100, day * 99))
        assertFalse(UpdateLogic.isCheckDue(day * 100, day * 99 + 1))
        assertTrue("clock set back", UpdateLogic.isCheckDue(day * 100, day * 101))
    }

    /** The real password is deliberately not written here. */
    @Test
    fun wrongPasswordsAreRefused() {
        for (typed in listOf("", " ", "0000", "password")) assertFalse(typed, UpdateLogic.isSendPassword(typed))
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest("AKAvpn:abc".toByteArray()).joinToString("") { "%02x".format(it) }
        assertTrue(UpdateLogic.isSendPassword(" abc ", hash))
    }

    @Test
    fun parsesWhatsNew() {
        val notes = UpdateLogic.parseWhatsNew("# Title\n\nIntro text\n\n## 1.1\n- One\n- Two\n\n## 1.0\n- Old\n")
        assertEquals(listOf("1.1", "1.0"), notes.map { it.version })
        assertEquals(listOf("One", "Two"), notes[0].items)
    }

    /** The cloud build takes the release notes from this section; it fails without one. */
    @Test
    fun whatsNewStartsWithTheAppVersion() {
        val gradle = File("build.gradle.kts").readText()
        val appVersion = Regex("""versionName = "([0-9.]+)\.\$""").find(gradle)!!.groupValues[1]
        val notes = UpdateLogic.parseWhatsNew(File("src/main/assets/whats_new.md").readText())
        assertEquals(appVersion, notes.first().version)
        assertTrue(notes.first().items.isNotEmpty())
    }
}
