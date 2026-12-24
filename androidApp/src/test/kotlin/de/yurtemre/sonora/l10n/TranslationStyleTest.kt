package de.yurtemre.sonora.l10n

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/** The rules of docs/TRANSLATING.md a script can check: Turkish says *sen*, Japanese uses full-width punctuation. */
class TranslationStyleTest {

    private val res = File("src/main/res").also { check(it.isDirectory) { "run from the androidApp module dir" } }

    /** "key: text" of every string and plural form in [dir]. */
    private fun texts(dir: String): List<Pair<String, String>> {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        return File(res, dir).listFiles { f -> f.name.matches(Regex("strings.*\\.xml")) }.orEmpty().flatMap { file ->
            val root = builder.parse(file).documentElement
            listOf("string", "item").flatMap { tag ->
                val nodes = root.getElementsByTagName(tag)
                (0 until nodes.length).map { nodes.item(it) as Element }.map { e ->
                    val owner = if (tag == "item") e.parentNode as Element else e
                    owner.getAttribute("name") to e.textContent
                }
            }
        }
    }

    private fun offenders(dir: String, pattern: Regex, except: Set<String> = emptySet()): List<String> =
        texts(dir).filter { (key, text) -> key !in except && pattern.containsMatchIn(text) }
            .map { (key, text) -> "$key: \"${pattern.find(text)!!.value}\" in $text" }

    @Test
    fun turkishAddressesOnePersonInformally() {
        val possessive = "\\p{L}+[ıiuü]n[ıiuü]z\\p{L}*" // telefonunuz, dosyalarınıza, istediğiniz
        val conditional = "\\p{L}+s[ae]n[ıi]z" // verirseniz
        val pronoun = "siz(i|e|in|den|de)?"
        val imperative = "(aç|ayarla|bağla|çal|çek|çıkar|dene|doğrult|dokun|duraklat|ekle|aktar|gir|izle|kapat|kaydet|kayded|" +
            "kilitle|onayla|seç|sil|tut|ver|yaz|yükle)y?[ıiuü]n"
        // "Verin senin" is "your data is yours", not "give".
        val formal = Regex("(?<!\\p{L})($possessive|$conditional|$pronoun|$imperative)(?!\\p{L}| senin)", RegexOption.IGNORE_CASE)
        assertEquals(emptyList<String>(), offenders("values-tr", formal))
    }

    @Test
    fun turkishNeverInflectsAPlaceholder() {
        assertEquals(emptyList<String>(), offenders("values-tr", Regex("%\\d\\\$[sd]\\\\?['’]")))
    }

    @Test
    fun japanesePunctuationIsFullWidth() {
        val ja = "[\\u3040-\\u30ff\\u4e00-\\u9fff々）」]"
        val halfWidth = Regex("$ja\\s?[?!(:]|$ja\\.\\.\\.")
        val except = setOf(
            "devicesync_manual_field", "jam_manual_field", "jam_manual_invalid", // the address is typed with a half-width colon
            "settings_filter_features_subtitle", "settings_filter_video_tags_subtitle", // quoted from song titles
            "info2_ffmpeg_source", // a web address follows
        )
        assertEquals(emptyList<String>(), offenders("values-ja", halfWidth, except))
    }
}
