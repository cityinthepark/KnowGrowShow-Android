package com.stoneofhope.stoneofhope.data.bible.text

import com.stoneofhope.stoneofhope.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** iOS `APIBibleConstants`: the licensed on-demand versions (NIV, NKJV) and API.Bible's ids. */
object ApiBibleConstants {
    const val BASE_URL = "https://api.scripture.api.bible/v1"

    /** iOS `cacheTTL`: 30 days. */
    const val CACHE_TTL_MILLIS = 30L * 24 * 60 * 60 * 1000

    /** `bibleId` values licensed for the app's API.Bible key (same as iOS). */
    private val bibleIdByVersion = mapOf("NIV" to "78a9f6124f344018-01", "NKJV" to "63097d2a0a2f7db3-01")

    /** `bookOrd` 1…66 → API.Bible book id. */
    private val bookIds = listOf(
        "GEN", "EXO", "LEV", "NUM", "DEU",
        "JOS", "JDG", "RUT", "1SA", "2SA", "1KI", "2KI", "1CH", "2CH", "EZR", "NEH", "EST",
        "JOB", "PSA", "PRO", "ECC", "SNG",
        "ISA", "JER", "LAM", "EZK", "DAN",
        "HOS", "JOL", "AMO", "OBA", "JON", "MIC", "NAM", "HAB", "ZEP", "HAG", "ZEC", "MAL",
        "MAT", "MRK", "LUK", "JHN", "ACT",
        "ROM", "1CO", "2CO", "GAL", "EPH", "PHP", "COL", "1TH", "2TH", "1TI", "2TI", "TIT", "PHM",
        "HEB", "JAS", "1PE", "2PE", "1JN", "2JN", "3JN", "JUD", "REV",
    )

    fun bibleId(versionAbbr: String): String? = bibleIdByVersion[versionAbbr.trim().uppercase()]

    fun chapterId(bookOrd: Int, chapterOrd: Int): String? = bookIds.getOrNull(bookOrd - 1)?.let { "$it.$chapterOrd" }
}

/** iOS `APIBibleChapterParser`: a chapter payload → verse number → plain text (no verse numbers). */
object ApiBibleChapterParser {

    fun verses(content: String): Map<Int, String> {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return emptyMap()
        if ("data-verse-id=" in trimmed || "data-vid=" in trimmed) {
            val html = parseHtml(trimmed)
            if (html.isNotEmpty()) return html
        }
        return parsePlainText(trimmed)
    }

    private val verseSpan = Regex("""data-(?:verse-id|vid)="[^"]*\.(\d+)"[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)

    /** include-verse-spans: every `<span data-verse-id="JHN.3.16">` of a verse (a verse can be split by poetry lines) joins with a space. */
    private fun parseHtml(html: String): Map<Int, String> {
        val parts = linkedMapOf<Int, MutableList<String>>()
        for (m in verseSpan.findAll(html)) {
            val ord = m.groupValues[1].toIntOrNull() ?: continue
            val text = normalize(stripHtml(m.groupValues[2]))
            if (text.isNotEmpty()) parts.getOrPut(ord) { mutableListOf() }.add(text)
        }
        return parts.mapValues { it.value.joinToString(" ") }
    }

    private val numberedLine = Regex("""(?m)^\s*\[?(\d{1,3})]?\s+(.+)$""")

    private fun parsePlainText(text: String): Map<Int, String> {
        val result = linkedMapOf<Int, String>()
        for (m in numberedLine.findAll(text)) {
            val ord = m.groupValues[1].toIntOrNull() ?: continue
            val verse = normalize(m.groupValues[2])
            if (verse.isNotEmpty()) result[ord] = verse
        }
        return result
    }

    /** Strips a leading verse number ("16 For God…" / "[16] For God…"). */
    fun normalize(raw: String): String = raw.trim().replace(Regex("""^\[?\d{1,3}]?\s+"""), "").trim()

    private fun stripHtml(raw: String): String = decodeEntities(raw.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

    private fun decodeEntities(s: String): String = s
        .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}

/** One chapter of a licensed version from API.Bible; null when it can't be had (no key, offline, an error). */
fun interface ApiBibleClient {
    suspend fun fetchChapter(versionAbbr: String, bookOrd: Int, chapterOrd: Int): Map<Int, String>?
}

/** iOS `APIBibleClient.fetchChapter`: the key goes in the `api-key` header (it comes from `secrets.properties`). */
@Singleton
class HttpApiBibleClient @Inject constructor() : ApiBibleClient {

    override suspend fun fetchChapter(versionAbbr: String, bookOrd: Int, chapterOrd: Int): Map<Int, String>? = withContext(Dispatchers.IO) {
        val key = BuildConfig.API_BIBLE_KEY.trim()
        if (key.isEmpty()) return@withContext null
        val bibleId = ApiBibleConstants.bibleId(versionAbbr) ?: return@withContext null
        val chapterId = ApiBibleConstants.chapterId(bookOrd, chapterOrd) ?: return@withContext null
        val url = "${ApiBibleConstants.BASE_URL}/bibles/$bibleId/chapters/$chapterId" +
            "?content-type=html&include-verse-spans=true&include-verse-numbers=false&include-titles=false" +
            "&include-chapter-numbers=false&include-notes=false"
        runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("api-key", key)
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val content = (Json.parseToJsonElement(body).jsonObject["data"] as? JsonObject)?.get("content")?.jsonPrimitive?.contentOrNull
                ApiBibleChapterParser.verses(content.orEmpty()).takeIf { it.isNotEmpty() }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}

/**
 * NIV / NKJV text from API.Bible (iOS `FetchedVerseCacheManager.ensureChapterCached`): a whole chapter per request,
 * kept in memory for 30 days so a verse range, or the next verse of the chapter, doesn't ask again. Failures
 * (no key, offline) read as "no text", so the verse anchor is still saved, as on iOS offline.
 */
@Singleton
class ApiBibleVerseSource @Inject constructor(private val client: ApiBibleClient) : OnDemandVerseSource {

    private class Entry(val fetchedAt: Long, val verses: Map<Int, String>)

    private val cache = ConcurrentHashMap<String, Entry>()

    override suspend fun verses(versionAbbr: String, bookOrd: Int, chapterOrd: Int, verseRange: IntRange): Map<Int, String> {
        if (ApiBibleConstants.bibleId(versionAbbr) == null) return emptyMap()
        val key = "${versionAbbr.trim().uppercase()}|$bookOrd|$chapterOrd"
        val now = System.currentTimeMillis()
        val chapter = cache[key]?.takeIf { now - it.fetchedAt <= ApiBibleConstants.CACHE_TTL_MILLIS }?.verses
            ?: client.fetchChapter(versionAbbr, bookOrd, chapterOrd)?.also { cache[key] = Entry(now, it) }
            ?: return emptyMap()
        return chapter.filterKeys { it in verseRange }
    }
}
