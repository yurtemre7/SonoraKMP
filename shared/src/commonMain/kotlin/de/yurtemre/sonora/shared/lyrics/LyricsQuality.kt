package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.model.Lyrics

/**
 * Spots lyrics that carry no lyrics: the single "instrumental, please enjoy" line many NetEase / QQ Music rips embed,
 * or a file that only lists credits (lyricist, composer, ...). Such lyrics are treated like no lyrics at all. A short
 * but real line (also in Chinese) is never flagged: only known placeholder phrases and credit lines are ignored.
 * Pure and never throws.
 */
object LyricsQuality {
    /** True when [lyrics] is null or, once credit and placeholder lines are dropped, nothing real is left. */
    fun isPlaceholder(lyrics: Lyrics?): Boolean {
        if (lyrics == null) return true
        return lyrics.lines.none { isReal(it.text) }
    }

    /** True when the whole [text] (an LRC or plain lyric file body) has no real lyric line; parses it first. */
    fun isPlaceholderText(text: String): Boolean = LyricsParser.parse(text).let { it == null || isPlaceholder(it) }

    private fun isReal(raw: String): Boolean {
        val line = raw.trim()
        if (line.isEmpty() || isCredit(line)) return false
        val key = normalize(line)
        if (key.isEmpty()) return false // punctuation, music notes
        return !isInstrumentalNote(key)
    }

    private fun isCredit(line: String): Boolean = creditZh.containsMatchIn(line) || creditEn.containsMatchIn(line) || creditEnBy.containsMatchIn(line)

    private fun isInstrumentalNote(key: String): Boolean =
        key in exactPhrases || (key.length <= MAX_NOTE_LENGTH && cjkMarkers.any { key.contains(it) })

    /** Lowercase letters and digits only: drops whitespace, punctuation (full-width too), brackets and music notes. */
    private fun normalize(s: String): String = buildString {
        for (c in s) if (c.isLetterOrDigit()) append(c.lowercaseChar())
    }

    private const val MAX_NOTE_LENGTH = 24

    private val creditZh = Regex(
        "^(作词|作詞|作曲|编曲|編曲|制作人|製作人|制作|製作|监制|監製|填词|填詞|词|詞|曲|演唱|歌手|原唱|混音|录音|錄音|母带|母帶|" +
            "和声|和聲|吉他|贝斯|貝斯|鼓|策划|策劃|出品|发行|發行|歌名|专辑|專輯|歌曲|编辑|編輯|文案|封面|翻译|翻譯|OP|SP)\\s*[:：]",
        RegexOption.IGNORE_CASE,
    )
    private val creditEn = Regex(
        "^(lyrics?|words|music|composer|lyricist|arranger|producer|vocals?|mixing|mastering|artist|title|album|written|composed|arranged|produced|mixed|mastered|translated)" +
            "(\\s+(by|and|&)\\s+\\w+)?\\s*[:：]",
        RegexOption.IGNORE_CASE,
    )
    private val creditEnBy = Regex(
        "^(lyrics|words|music|composed|written|arranged|produced|mixed|mastered|performed|recorded|engineered|translated)\\s+by\\b",
        RegexOption.IGNORE_CASE,
    )

    private val cjkMarkers = listOf(
        "纯音乐", "純音樂", "轻音乐", "輕音樂", "暂无歌词", "暫無歌詞", "没有歌词", "沒有歌詞", "无歌词", "無歌詞",
    )

    private val exactPhrases = setOf(
        "instrumental", "instrumentalmusic", "instrumentaltrack", "instrumentalversion", "pureinstrumental", "puremusic",
        "nolyrics", "nolyricsavailable", "lyricsnotavailable", "lyricsnotfound", "nolyricsfound", "novocals",
        "instrumentalpleaseenjoy", "puremusicpleaseenjoy", "thisisaninstrumental", "thisisaninstrumentaltrack",
        "thissongisaninstrumental", "thissongisaninstrumentaltrack",
        "インスト", "インストゥルメンタル", "インストゥルメンタル曲", "歌詞なし",
        "enstrümantal", "sözsüz",
    )
}
