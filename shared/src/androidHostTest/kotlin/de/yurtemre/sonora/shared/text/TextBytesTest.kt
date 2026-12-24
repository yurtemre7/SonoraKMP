package de.yurtemre.sonora.shared.text

import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals

class TextBytesTest {
    private fun roundTrip(text: String, charset: String) =
        assertEquals(text, decodeText(text.toByteArray(Charset.forName(charset))), charset)

    private val japanese = "[00:12.00]沈むように溶けてゆくように\n[00:18.50]二人だけの空が広がる夜に"
    private val turkish = "[00:10.00]Bir şarkı söyle bana, güneş doğmadan\n[00:15.00]İçimde bir çığlık"
    private val french = "[00:10.00]Été, café – « déjà vu »\n[00:15.00]Pérez n’a pas oublié Noël"

    @Test fun utf8() = listOf(japanese, turkish, french, "plain", "").forEach { roundTrip(it, "UTF-8") }

    @Test fun shiftJis() = roundTrip(japanese, "Shift_JIS")

    @Test fun shiftJisNamesWithoutKana() = roundTrip("Music/東京事変/閃光.mp3", "Shift_JIS")

    @Test fun turkishWindows() {
        roundTrip(turkish, "windows-1254")
        // Every byte here is also valid Shift-JIS (a half-width kana).
        roundTrip("İLK ŞARKI", "windows-1254")
    }

    @Test fun westernWindows() {
        roundTrip(french, "windows-1252")
        // Pairs that Shift-JIS would read as one kanji.
        roundTrip("Pérez", "windows-1252")
    }

    @Test fun icelandicIsNotTakenForTurkish() = roundTrip("Það er sól í dag, þú ert hér", "windows-1252")

    @Test fun utf16WithByteOrderMark() {
        assertEquals(japanese, decodeText(byteArrayOf(-1, -2) + japanese.toByteArray(Charsets.UTF_16LE)))
        assertEquals(turkish, decodeText(byteArrayOf(-2, -1) + turkish.toByteArray(Charsets.UTF_16BE)))
    }

    @Test fun oneDamagedByteDoesNotTurnAUtf8FileIntoAnotherEncoding() {
        val bytes = japanese.toByteArray()
        assertEquals(japanese.dropLast(1) + "\uFFFD", decodeText(bytes.copyOf(bytes.size - 1)))
    }
}
