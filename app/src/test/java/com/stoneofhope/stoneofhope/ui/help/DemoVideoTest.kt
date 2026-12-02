package com.stoneofhope.stoneofhope.ui.help

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DemoVideoTest {
    private val files = File("src/main/assets/demo").list().orEmpty().toSet()
    private val suffixes = listOf("", "_zh-Hans", "_zh-Hant")

    @Test
    fun picksTheLocalizedClipThenEnglish() {
        val some = setOf("demo_pinned.mp4", "demo_pinned_zh-Hans.mp4")
        assertEquals("demo_pinned_zh-Hans.mp4", DemoVideo.fileName(DemoVideo.Pinned, false, "_zh-Hans", some))
        assertEquals("demo_pinned.mp4", DemoVideo.fileName(DemoVideo.Pinned, false, "_zh-Hant", some))
        assertNull(DemoVideo.fileName(DemoVideo.Script, true, "", some))
    }

    @Test
    fun theWebManifestListsOnlyPlainClipFiles() {
        val json = """{"files": ["demo_quickAdd.mp4", "demo_quickAdd_zh-Hans.mp4", "../evil.mp4", "notes.txt", "a/b.mp4"]}"""
        assertEquals(setOf("demo_quickAdd.mp4", "demo_quickAdd_zh-Hans.mp4"), DemoCatalog.parse(json))
        assertNull(DemoCatalog.parse("not json"))
        assertNull(DemoCatalog.parse("""{"clips": []}"""))
    }

    @Test
    fun theFullClipIsPreferredOnlyWhenAskedFor() {
        val some = setOf("demo_photoOCR.mp4", "demo_photoOCR_full.mp4", "demo_photoOCR_zh-Hant.mp4")
        assertEquals("demo_photoOCR_full.mp4", DemoVideo.fileName(DemoVideo.PhotoOCR, true, "_zh-Hant", some))
        assertEquals("demo_photoOCR_zh-Hant.mp4", DemoVideo.fileName(DemoVideo.PhotoOCR, false, "_zh-Hant", some))
    }

    @Test
    fun everyEntryButScriptHasItsOwnClipInEveryLanguage() {
        for (video in DemoVideo.entries - DemoVideo.Script) {
            for (suffix in suffixes) {
                assertEquals("demo_${video.id}$suffix.mp4", DemoVideo.fileName(video, false, suffix, files))
                assertNotNull(DemoVideo.fileName(video, true, suffix, files))
            }
        }
        for (video in DemoVideo.welcome) {
            for (suffix in suffixes) {
                assertEquals("demo_${video.id}_full$suffix.mp4", DemoVideo.fileName(video, true, suffix, files))
            }
        }
    }
}
