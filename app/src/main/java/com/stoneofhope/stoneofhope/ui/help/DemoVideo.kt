package com.stoneofhope.stoneofhope.ui.help

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.notes.NoteBadges
import com.stoneofhope.stoneofhope.ui.theme.AppColors
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The icon the app itself uses for a feature. */
sealed interface DemoIcon {
    data class Emoji(val text: String) : DemoIcon
    data class Symbol(val image: ImageVector, val tint: (AppColors) -> Color) : DemoIcon
}

/**
 * iOS `DemoVideo`: the short silent clips on the Welcome page (first three) and in Settings > Feature Guide.
 * Files are `assets/demo/demo_<id>[_full][_zh-Hans|_zh-Hant].mp4`; an entry without a file shows its icon.
 */
enum class DemoVideo(
    val id: String,
    @param:StringRes val title: Int,
    @param:StringRes val description: Int,
    val icon: DemoIcon,
) {
    SermonVerse(
        "sermonVerse", R.string.demo_sermon_verse_title, R.string.demo_sermon_verse_desc,
        DemoIcon.Emoji(NoteBadges.typeIcon(NoteType.SermonNote)),
    ),
    PhotoOCR(
        "photoOCR", R.string.demo_photo_ocr_title, R.string.demo_photo_ocr_desc,
        DemoIcon.Symbol(Icons.Filled.PhotoCamera) { it.blue100 },
    ),
    ChapterSermons(
        "chapterSermons", R.string.demo_chapter_sermons_title, R.string.demo_chapter_sermons_desc,
        DemoIcon.Symbol(Icons.AutoMirrored.Filled.MenuBook) { it.red80 },
    ),
    Script(
        "script", R.string.demo_script_title, R.string.demo_script_desc,
        DemoIcon.Symbol(Icons.Filled.PostAdd) { it.blue100 },
    ),
    YoutubeSermon(
        "youtubeSermon", R.string.demo_youtube_sermon_title, R.string.demo_youtube_sermon_desc,
        DemoIcon.Emoji(NoteBadges.typeIcon(NoteType.YouTubeVideo)),
    ),
    ChurchImport(
        "churchImport", R.string.demo_church_import_title, R.string.demo_church_import_desc,
        DemoIcon.Symbol(Icons.Filled.AccountBalance) { it.blue100 },
    ),
    QuickAdd(
        "quickAdd", R.string.demo_quick_add_title, R.string.demo_quick_add_desc,
        DemoIcon.Symbol(Icons.Filled.LibraryAdd) { it.blue100 },
    ),
    Flashcard(
        "flashcard", R.string.demo_flashcard_title, R.string.demo_flashcard_desc,
        DemoIcon.Emoji(NoteBadges.typeIcon(NoteType.FlashCard)),
    ),
    AnsweredPrayer(
        "answeredPrayer", R.string.demo_answered_prayer_title, R.string.demo_answered_prayer_desc,
        DemoIcon.Emoji("🙌"),
    ),
    Pinned(
        "pinned", R.string.demo_pinned_title, R.string.demo_pinned_desc,
        DemoIcon.Emoji("📌"),
    ),
    Moments(
        "moments", R.string.demo_moments_title, R.string.demo_moments_desc,
        DemoIcon.Symbol(Icons.Filled.AutoAwesome) { it.blue100 },
    ),
    ReadingProgress(
        "readingProgress", R.string.demo_reading_progress_title, R.string.demo_reading_progress_desc,
        DemoIcon.Symbol(Icons.AutoMirrored.Filled.MenuBook) { it.blue100 },
    ),
    VerseInput(
        "verseInput", R.string.demo_verse_input_title, R.string.demo_verse_input_desc,
        DemoIcon.Emoji(NoteBadges.BIBLE_ICON),
    );

    /** Feature Guide name; the Welcome-page title when there is no guide-specific one (iOS `guideTitle`). */
    val guideTitle: Int
        get() = when (this) {
            SermonVerse -> R.string.guide_sermon_verse_title
            PhotoOCR -> R.string.guide_photo_ocr_title
            Script -> R.string.guide_script_title
            YoutubeSermon -> R.string.guide_youtube_sermon_title
            QuickAdd -> R.string.guide_quick_add_title
            else -> title
        }

    /** The card picture (a piece of the real screen; zh variants come from the drawable-b+zh+* folders), if any. */
    @get:DrawableRes
    val cardImage: Int?
        get() = when (this) {
            SermonVerse -> R.drawable.guide_card_sermonverse
            PhotoOCR -> R.drawable.guide_card_photoocr
            ChapterSermons -> R.drawable.guide_card_chaptersermons
            Script -> R.drawable.guide_card_script
            YoutubeSermon -> R.drawable.guide_card_youtubesermon
            ChurchImport -> R.drawable.guide_card_churchimport
            QuickAdd -> R.drawable.guide_card_quickadd
            Flashcard -> null
            AnsweredPrayer -> R.drawable.guide_card_answeredprayer
            Pinned -> R.drawable.guide_card_pinned
            Moments -> R.drawable.guide_card_moments
            ReadingProgress -> R.drawable.guide_card_readingprogress
            VerseInput -> R.drawable.guide_card_verseinput
        }

    companion object {
        const val DIRECTORY = "demo"

        /** Shown on the Welcome page. */
        val welcome = listOf(SermonVerse, PhotoOCR, ChapterSermons)

        /**
         * The file for [video] among [files], or null. [suffix] is the UI language's file suffix ("" for English).
         * [full] prefers the full-height clip (Feature Guide); a localized clip beats the English one.
         */
        fun fileName(video: DemoVideo, full: Boolean, suffix: String, files: Set<String>): String? {
            val short = "demo_${video.id}"
            val names = if (full) listOf("${short}_full", short) else listOf(short)
            return names.flatMap { listOf("$it$suffix.mp4", "$it.mp4") }.firstOrNull { it in files }
        }
    }
}

/**
 * Clips that are not in the app are streamed from [BASE_URL] (iOS `DemoCatalog`). `manifest.json` there lists the
 * files that exist: `{"files": ["demo_quickAdd.mp4", "demo_quickAdd_zh-Hans.mp4", ...]}`. Without a network the entry
 * shows its icon.
 */
object DemoCatalog {
    const val BASE_URL = "https://stoneofhope.app/demo/"

    @Volatile
    private var cache: Set<String>? = null

    /** File names from a manifest, or null when it is not one. */
    fun parse(json: String): Set<String>? = try {
        Json.parseToJsonElement(json).jsonObject["files"]?.jsonArray
            ?.map { it.jsonPrimitive.content }
            ?.filter { it.endsWith(".mp4") && '/' !in it }
            ?.toSet()
    } catch (_: Exception) {
        null
    }

    /** The web address of the clip for [video], or null when the manifest is unreachable or has no such clip. */
    suspend fun url(video: DemoVideo, full: Boolean, suffix: String): String? {
        val files = manifest() ?: return null
        return DemoVideo.fileName(video, full, suffix, files)?.let { BASE_URL + it }
    }

    /** Fetched once per launch; a failure is not remembered, so the next entry tries again. */
    private suspend fun manifest(): Set<String>? {
        cache?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val connection = (URL(BASE_URL + "manifest.json").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                }
                try {
                    if (connection.responseCode != 200) null else parse(connection.inputStream.bufferedReader().readText())
                } finally {
                    connection.disconnect()
                }
            } catch (_: Exception) {
                null
            }
        }?.also { cache = it }
    }
}
