package com.stoneofhope.stoneofhope.data.notes

import com.stoneofhope.stoneofhope.data.bible.BibleBookMatcher

/** iOS `CommentPart`: the words of a comment, and the verses written into it. */
sealed interface CommentPart {
    data class Words(val text: String) : CommentPart
    data class Verse(val reference: String, val text: String) : CommentPart

    companion object {
        private val label = Regex("[0-9]+:[0-9]+(-[0-9]+)? ")
        private val versionTag = Regex(" \\[[^\\[\\]]+\\]$")

        /**
         * Reads back what `NoteRepository.writingOutVerses` wrote: "Psalms 91:1 He that … [KJV]", with one line
         * per verse for Psalms and one "91:1 … [CUV]" block for each further version.
         */
        fun parts(content: String): List<CommentPart> {
            val lines = content.split("\n")
            val parts = mutableListOf<CommentPart>()
            val words = mutableListOf<String>()
            var index = 0

            fun closeWords() {
                val text = words.joinToString("\n").trim()
                if (text.isNotEmpty()) parts += Words(text)
                words.clear()
            }

            // The last line of the version block starting at `start`: the one ending "[KJV]".
            fun blockEnd(start: Int, chapter: String): Int? {
                for (i in start until lines.size) {
                    if (i > start && !lines[i].startsWith("$chapter:")) return null
                    if (versionTag.containsMatchIn(lines[i])) return i
                }
                return null
            }

            while (index < lines.size) {
                val line = lines[index]
                val match = label.find(line)
                val book = match?.let { line.substring(0, it.range.first).trim() }.orEmpty()
                val chapter = match?.value?.substringBefore(':').orEmpty()
                var end = if (book.isNotEmpty() && BibleBookMatcher.bookOrd(book) != null) blockEnd(index, chapter) else null
                if (match == null || end == null) {
                    words += line
                    index++
                    continue
                }
                var blocks = listOf((listOf(line.substring(match.range.first)) + lines.subList(index + 1, end + 1)).joinToString("\n"))
                while (end!! + 2 < lines.size && lines[end + 1].isEmpty() && lines[end + 2].startsWith("$chapter:")) {
                    val next = blockEnd(end + 2, chapter) ?: break
                    blocks = blocks + lines.subList(end + 2, next + 1).joinToString("\n")
                    end = next
                }

                // "91:1" or "91:1-3", from the verse numbers in the first version's text.
                val numbers = Regex("(?<![0-9:])$chapter:([0-9]+)(?:-([0-9]+))?").findAll(blocks[0])
                    .flatMap { it.groupValues.drop(1) }.mapNotNull { it.toIntOrNull() }.toList()
                val first = numbers.firstOrNull() ?: 0
                val last = numbers.maxOrNull() ?: first
                if (first == last) blocks = blocks.map { it.removePrefix("$chapter:$first ") }
                closeWords()
                parts += Verse("$book $chapter:$first" + if (last > first) "-$last" else "", blocks.joinToString("\n\n"))
                index = end + 1
            }
            closeWords()
            return parts
        }

        fun startsWithVerse(content: String): Boolean = parts(content).firstOrNull() is Verse
    }
}
