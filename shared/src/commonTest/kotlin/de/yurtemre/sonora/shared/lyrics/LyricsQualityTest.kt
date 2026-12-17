package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.model.LyricLine
import de.yurtemre.sonora.shared.model.Lyrics
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LyricsQualityTest {
    private fun plain(vararg lines: String) = Lyrics(lines.map { LyricLine(0, it) }, isSynchronized = false)
    private fun flagged(text: String) = LyricsQuality.isPlaceholderText(text)

    @Test fun nullAndEmptyAreNoLyrics() {
        assertTrue(LyricsQuality.isPlaceholder(null))
        assertTrue(LyricsQuality.isPlaceholder(Lyrics(emptyList(), false)))
        assertTrue(LyricsQuality.isPlaceholder(plain("", "   ", "♪")))
    }

    @Test fun simplifiedChinesePlaceholders() {
        assertTrue(LyricsQuality.isPlaceholder(plain("纯音乐，请欣赏")))
        assertTrue(LyricsQuality.isPlaceholder(plain("此歌曲为没有填词的纯音乐，请您欣赏")))
        assertTrue(LyricsQuality.isPlaceholder(plain("纯音乐 请欣赏 ")))
        assertTrue(LyricsQuality.isPlaceholder(plain("暂无歌词")))
    }

    @Test fun traditionalChinesePlaceholders() {
        assertTrue(LyricsQuality.isPlaceholder(plain("純音樂，請欣賞")))
        assertTrue(LyricsQuality.isPlaceholder(plain("此歌曲為沒有填詞的純音樂，請您欣賞")))
        assertTrue(LyricsQuality.isPlaceholder(plain("暫無歌詞")))
    }

    @Test fun englishAndOtherPlaceholders() {
        for (s in listOf("instrumental", "Instrumental", "(instrumental)", "[Instrumental]", "INSTRUMENTAL.", "No lyrics", "no lyrics available", "Instrumental, please enjoy", "インスト", "Enstrümantal")) {
            assertTrue(LyricsQuality.isPlaceholder(plain(s)), s)
        }
    }

    @Test fun creditOnlyLyricsAreFlagged() {
        assertTrue(LyricsQuality.isPlaceholder(plain("作词 : 某某", "作曲 : 某某")))
        assertTrue(LyricsQuality.isPlaceholder(plain("作詞：甲", "编曲：乙", "制作人：丙")))
        assertTrue(LyricsQuality.isPlaceholder(plain("Lyrics by: Jane Doe", "Composed by John Roe")))
        assertTrue(LyricsQuality.isPlaceholder(plain("Music: A", "Producer: B")))
    }

    @Test fun creditsPlusPlaceholderIsFlagged() {
        assertTrue(flagged("[00:00.00]作词 : 甲\n[00:01.00]作曲 : 乙\n[00:02.00]纯音乐，请欣赏"))
        assertTrue(flagged("[ti:Song]\n[ar:Artist]\n[00:05.00]Instrumental"))
    }

    @Test fun realOneLineChineseLyricIsNotFlagged() {
        assertFalse(LyricsQuality.isPlaceholder(plain("我爱你中国")))
        assertFalse(LyricsQuality.isPlaceholder(plain("月亮代表我的心")))
        assertFalse(LyricsQuality.isPlaceholder(plain("愛你一萬年")))
    }

    @Test fun realSyncedLyricIsNotFlagged() {
        val text = "[ti:Song]\n[00:01.00]作词 : 甲\n[00:12.50]Hello darkness my old friend\n[00:20.00]I've come to talk with you again"
        assertFalse(flagged(text))
        assertFalse(flagged("[00:10.00]春风十里\n[00:15.00]不如你"))
    }

    @Test fun oneRealLineAmongPlaceholdersIsKept() {
        assertFalse(LyricsQuality.isPlaceholder(plain("纯音乐，请欣赏", "Hello world")))
        assertFalse(LyricsQuality.isPlaceholder(plain("Instrumental", "La la la")))
    }

    @Test fun realLineMentioningInstrumentalIsNotFlagged() {
        assertFalse(LyricsQuality.isPlaceholder(plain("I play the instrumental all night long")))
        assertFalse(LyricsQuality.isPlaceholder(plain("Music is my escape")))
    }

    @Test fun textHelperHandlesUnparsable() {
        assertTrue(flagged(""))
        assertTrue(flagged("[ti:Only a tag]"))
    }
}
