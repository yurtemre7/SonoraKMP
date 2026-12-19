package de.yurtemre.sonora.shared.library

import android.content.Context
import android.net.Uri
import de.yurtemre.sonora.shared.model.AlbumSort
import de.yurtemre.sonora.shared.model.ArtistSort
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongSort
import de.yurtemre.sonora.shared.scan.DirectoryScanner
import de.yurtemre.sonora.shared.scan.EmbeddedArtStore
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import de.yurtemre.sonora.shared.scan.HiddenLyricsStore
import de.yurtemre.sonora.shared.scan.LyricsFiles
import de.yurtemre.sonora.shared.scan.LyricsFlagCache
import de.yurtemre.sonora.shared.scan.LyricsFlagPass
import de.yurtemre.sonora.shared.scan.LyricsLocator
import de.yurtemre.sonora.shared.scan.LyricsResolver
import de.yurtemre.sonora.shared.scan.ArtworkPolicy
import de.yurtemre.sonora.shared.scan.SidecarLookup
import de.yurtemre.sonora.shared.scan.TagReader
import de.yurtemre.sonora.shared.scan.TreeFile
import de.yurtemre.sonora.shared.scan.TreeSidecarIndex
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.text.Normalizer
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * End-to-end simulation of a 600-file library: real MP3 (ID3v2.4) and FLAC (Vorbis comment) files with embedded
 * covers, folder art and `.lrc`/`.txt` sidecars are written to a temp dir, scanned by the real [DirectoryScanner]
 * (jaudiotagger tag reading, [EmbeddedArtStore] cover extraction, sidecar lookup), then searched with the real
 * [LibrarySearchIndex]. Every query's expected result set is computed by an independent reference matcher (the
 * intended semantics from the [LibrarySearchIndex] KDoc plus Turkish ı/ß/final-sigma folding) over the generator's
 * ground truth, not over the scanned rows.
 *
 * Mismatches that are real gaps of the search are listed in [KNOWN_ISSUES] and printed, never asserted away; every
 * other case must pass. The test also prints per-stage timings (median / p95 over warm runs) for the scan and for
 * search at 600 and 20k songs.
 */
class SearchSimulationTest {
    private val root: File = Files.createTempDirectory("search-sim").toFile()
    private val out = StringBuilder()

    @AfterTest fun cleanUp() { root.deleteRecursively() }

    private fun log(s: String = "") { println(s); out.appendLine(s) }

    // ---------------------------------------------------------------------------------------------------------
    // Ground truth
    // ---------------------------------------------------------------------------------------------------------

    private enum class Lyr(val sidecarExt: String?, val displayable: Boolean) {
        NONE(null, false),
        LRC_SYNCED("lrc", true),
        LRC_TRANSLATED("lrc", true),
        TXT_PLAIN("txt", true),
        PH_ZH("lrc", false), // 纯音乐，请欣赏
        PH_INSTRUMENTAL("txt", false), // "Instrumental"
        PH_CREDITS("lrc", false), // credits only
        ONE_LINE_ZH("lrc", true), // a real one-line Chinese lyric
        UPPER_LRC("LRC", true), // `Song.LRC` (upper-case extension)
        EMBEDDED(null, true), // ID3 USLT / Vorbis LYRICS, no sidecar
        PH_PLUS_EMBEDDED("lrc", true), // placeholder sidecar, real embedded lyrics
    }

    private sealed interface Art {
        data class Embedded(val bytes: ByteArray, val png: Boolean) : Art
        /** A folder image named [name], in the album dir or (when [inArtistDir]) in the artist dir. */
        data class Folder(val name: String, val inArtistDir: Boolean) : Art
        data object None : Art
    }

    private class Gt(
        val title: String,
        val artist: String,
        val albumArtist: String,
        val album: String,
        val track: Int,
        val year: Int,
        val genre: String,
        val ext: String,
        val art: Art,
        var lyr: Lyr,
        var hidden: Boolean = false,
    ) {
        lateinit var path: String
        /** Text of the first line the lyrics view should show (null = no lyrics). */
        var firstLine: String? = null
        var secondLine: String? = null
        val fields get() = listOf(title, artist, album, albumArtist, genre)
    }

    private val artists = listOf(
        "Beyoncé", "Sigur Rós", "Mötley Crüe", "Łona", "Barış Manço", "IŞIK", "İstanbul Senfoni", "Die Straßenmusikanten",
        "宇多田ヒカル", "ハイスクール・バンド", "周杰倫", "王菲", "방탄소년단", "Кино", "Μίκης Θεοδωράκης", "AC/DC",
        "Guns N' Roses", "Queen", "R.E.M.", "Simon & Garfunkel", "The Beatles", "The The", "Prince", "Green Day",
        "Daft Punk", "ＭＡＸ Ｏｒｃｈｅｓｔｒａ", "Adele", "Björk", "Sinéad O'Connor", "Motörhead", "Céline Dion",
        "Eminem", "Ólafur Arnalds", "Zoë Keating", "Ñu", "Tiësto", "浜崎あゆみ", "Ελένη Καραΐνδρου", "Земфира", "Mary J. Blige",
    )

    private val genres = mapOf(
        "Beyoncé" to "R&B", "Sigur Rós" to "Post-Rock", "Mötley Crüe" to "Metal", "Łona" to "Hip-Hop", "Barış Manço" to "Türkçe Rock",
        "IŞIK" to "Türkçe Pop", "İstanbul Senfoni" to "Classical", "Die Straßenmusikanten" to "Volksmusik", "宇多田ヒカル" to "J-Pop",
        "ハイスクール・バンド" to "J-Rock", "周杰倫" to "Mandopop", "王菲" to "Mandopop", "방탄소년단" to "K-Pop", "Кино" to "Рок",
        "Μίκης Θεοδωράκης" to "Έντεχνο", "AC/DC" to "Hard Rock", "Guns N' Roses" to "Hard Rock", "Queen" to "Rock", "R.E.M." to "Alternative",
        "Simon & Garfunkel" to "Folk", "The Beatles" to "Rock", "The The" to "Post-Punk", "Prince" to "Funk", "Green Day" to "Punk",
        "Daft Punk" to "Electronic", "ＭＡＸ Ｏｒｃｈｅｓｔｒａ" to "Jazz", "Adele" to "Pop", "Björk" to "Electronic", "Sinéad O'Connor" to "Pop",
        "Motörhead" to "Metal", "Céline Dion" to "Pop", "Eminem" to "Hip-Hop", "Ólafur Arnalds" to "Classical", "Zoë Keating" to "Classical",
        "Ñu" to "Heavy Metal", "Tiësto" to "Trance", "浜崎あゆみ" to "J-Pop", "Ελένη Καραΐνδρου" to "Soundtrack", "Земфира" to "Рок",
        "Mary J. Blige" to "R&B",
    )

    private val specialTitles: Map<String, List<String>> = mapOf(
        "Beyoncé" to listOf("Halo", "Crazy in Love (feat. Jay-Z)", "Intro"),
        "Sigur Rós" to listOf("Hoppípolla", "Svefn-g-englar"),
        "Mötley Crüe" to listOf("Kickstart My Heart"),
        "Łona" to listOf("Łódź nocą"),
        "Barış Manço" to listOf("Dönence", "Gülpembe"),
        "IŞIK" to listOf("IŞIKLAR", "ılık rüzgar", "Işıklı Yol"),
        "İstanbul Senfoni" to listOf("İstanbul'u Dinliyorum", "Istanbul (Not Constantinople)"),
        "Die Straßenmusikanten" to listOf("Straße der Träume", "Großstadtnacht", "STRASSENFEST"),
        "宇多田ヒカル" to listOf("First Love", "花束を君に", "traveling"),
        "ハイスクール・バンド" to listOf("ハイスクール", "ﾊｲｽｸｰﾙ ﾗﾗﾊﾞｲ"),
        "周杰倫" to listOf("晴天", "稻香", "說好的幸福呢"),
        "王菲" to listOf("红豆", "紅豆", "Intro"),
        "방탄소년단" to listOf("봄날", "Dynamite"),
        "Кино" to listOf("Группа крови", "Звезда по имени Солнце"),
        "Μίκης Θεοδωράκης" to listOf("Ζορμπάς"),
        "AC/DC" to listOf("Highway to Hell", "Back in Black", "T.N.T."),
        "Guns N' Roses" to listOf("Sweet Child o' Mine", "Don't Cry"),
        "Queen" to listOf("Don't Stop Me Now", "Bohemian Rhapsody", "We Are the Champions"),
        "R.E.M." to listOf("Losing My Religion", "It's the End of the World as We Know It (And I Feel Fine)"),
        "Simon & Garfunkel" to listOf("The Sound of Silence", "Mrs. Robinson"),
        "The Beatles" to listOf("Hello, Goodbye", "Yesterday", "Let It Be", "Intro"),
        "Prince" to listOf("1999", "Purple Rain"),
        "Green Day" to listOf("21 Guns", "Basket Case"),
        "Daft Punk" to listOf("Get Lucky 🍀", "One More Time 🔥"),
        "Adele" to listOf("Hello", "Someone Like You", "HELLO WORLD"),
        "Björk" to listOf("Jóga"),
        "Sinéad O'Connor" to listOf("Nothing Compares 2 U"),
        "Motörhead" to listOf("Ace of Spades"),
        "Céline Dion" to listOf("My Heart Will Go On"),
        "Eminem" to listOf("Hello", "hello world", "Intro"),
        "Ólafur Arnalds" to listOf(
            "This Is a Very Long Title That Keeps Going On and On Through the Night Until the Morning Light Finally " +
                "Arrives Over the Quiet Harbour Version Two Thousand",
        ),
        "Ñu" to listOf("Yesterday"),
        "Tiësto" to listOf("Adagio (Remix) [Live] *Bonus* \$100 ^_^ a+b .* C:\\Path?"),
        "浜崎あゆみ" to listOf("evolution", "Intro"),
        "Mary J. Blige" to listOf("Family Affair"),
    )

    /** Track artists that differ from the album artist. */
    private val featArtist = mapOf(
        "Crazy in Love (feat. Jay-Z)" to "Beyoncé feat. Jay-Z",
        "Get Lucky 🍀" to "Daft Punk ft. Pharrell Williams",
    )

    private val specialAlbums: Map<String, List<String>> = mapOf(
        "AC/DC" to listOf("Back in Black", "Highway to Hell"),
        "Queen" to listOf("A Night at the Opera", "Jazz"),
        "The Beatles" to listOf("Abbey Road"),
        "Guns N' Roses" to listOf("Appetite for Destruction", "Use Your Illusion"),
        "Simon & Garfunkel" to listOf("Rock & Roll Hall", "Bookends"),
        "周杰倫" to listOf("葉惠美", "魔杰座"),
        "宇多田ヒカル" to listOf("First Love", "Fantôme"),
        "Barış Manço" to listOf("Değmesin Yağlı Boya", "Darısı Başınıza"),
        "Die Straßenmusikanten" to listOf("Weiße Straßen", "Nachtmusik"),
    )

    private val adjectives = listOf("Velvet", "Morning", "River", "Silver", "Paper", "Glass", "Midnight", "Summer", "Golden",
        "Northern", "Electric", "Quiet", "Distant", "Broken", "Ocean", "Neon", "Winter", "Copper", "Marble", "Amber")
    private val nouns = listOf("Lights", "Dreams", "Road", "Sky", "Lines", "Waves", "Garden", "Signal", "Fire", "Rooms",
        "Hours", "Letters", "Island", "Avenue", "Static", "Engines", "Harbor", "Echoes", "Tides", "Mirrors")

    private fun generate(): List<Gt> {
        val rnd = Random(20261218)
        val out = ArrayList<Gt>(600)
        val usedFiller = HashSet<String>()
        fun filler(): String {
            while (true) {
                val t = adjectives[rnd.nextInt(adjectives.size)] + " " + nouns[rnd.nextInt(nouns.size)]
                if (usedFiller.size >= 380 || usedFiller.add(t)) return t
            }
        }
        var folderKind = 0
        val folderNames = listOf(
            "folder.jpg" to false, "cover.jpg" to false, "Cover.PNG" to false, "front.jpg" to false, "cover.jpg" to true,
            "folder.jpg" to false, "cover.jpg" to false, "Folder.jpg" to false, "cover.webp" to false,
        )
        for (a in 0 until 60) {
            val artistIdx = if (a < 40) a / 2 else 20 + (a - 40)
            val artist = artists[artistIdx]
            val albumNo = if (a < 40) a % 2 else 0
            val album = specialAlbums[artist]?.getOrNull(albumNo)
                ?: "${adjectives[(a * 7) % 20]} ${nouns[(a * 3 + 1) % 20]} Sessions ${a + 1}"
            val year = 1965 + (a * 37) % 60
            val ext = if (a % 5 == 2) "flac" else "mp3"
            val art: Art = when (a % 20) {
                in 0..13 -> Art.Embedded(image(a, png = a % 4 == 1), png = a % 4 == 1)
                in 14..16 -> folderNames[folderKind++ % folderNames.size].let { (n, up) -> Art.Folder(n, up) }
                else -> Art.None
            }
            val specials = specialTitles[artist].orEmpty()
            for (t in 1..10) {
                // An artist with two albums puts its special titles on the first one, then the second.
                val specialIdx = albumNo * 10 + (t - 1)
                val title = specials.getOrNull(specialIdx) ?: filler()
                val trackArtist = featArtist[title] ?: artist
                out += Gt(title, trackArtist, artist, album, t, year, genres.getValue(artist), ext, art, Lyr.NONE)
            }
        }
        // Lyrics: ~40 % sidecars (incl. placeholders), ~3 % embedded only.
        for (g in out) {
            val r = rnd.nextDouble()
            g.lyr = when {
                r < 0.40 -> rnd.nextDouble().let { s ->
                    when {
                        s < 0.50 -> Lyr.LRC_SYNCED
                        s < 0.63 -> Lyr.LRC_TRANSLATED
                        s < 0.76 -> Lyr.TXT_PLAIN
                        s < 0.82 -> Lyr.PH_ZH
                        s < 0.87 -> Lyr.PH_INSTRUMENTAL
                        s < 0.91 -> Lyr.PH_CREDITS
                        s < 0.95 -> Lyr.ONE_LINE_ZH
                        else -> Lyr.UPPER_LRC
                    }
                }
                r < 0.43 -> Lyr.EMBEDDED
                else -> Lyr.NONE
            }
        }
        // Three songs the user hid ("remove bad lyrics"), two placeholder sidecars over real embedded lyrics.
        out.filter { it.lyr == Lyr.LRC_SYNCED }.take(3).forEach { it.hidden = true }
        out.filter { it.lyr == Lyr.NONE }.take(2).forEach { it.lyr = Lyr.PH_PLUS_EMBEDDED }
        return out
    }

    private fun image(seed: Int, png: Boolean): ByteArray {
        val img = BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color((seed * 53) % 256, (seed * 97) % 256, (seed * 151) % 256)
        g.fillRect(0, 0, 8, 8)
        g.color = Color.WHITE
        g.fillRect(0, 0, 1 + seed % 7, 1)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, if (png) "png" else "jpg", it) }.toByteArray()
    }

    // ---------------------------------------------------------------------------------------------------------
    // File writers (ID3v2.4 + MPEG frames, FLAC + Vorbis comment)
    // ---------------------------------------------------------------------------------------------------------

    private fun syncsafe(v: Int) = byteArrayOf(((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(), ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte())
    private fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte(), (v ushr 24).toByte())
    private fun be24(v: Int) = byteArrayOf((v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    private fun id3Frame(id: String, body: ByteArray) = id.encodeToByteArray() + syncsafe(body.size) + byteArrayOf(0, 0) + body
    private fun id3Text(id: String, s: String) = id3Frame(id, byteArrayOf(3) + s.encodeToByteArray())

    private fun mp3(g: Gt, picture: ByteArray?, png: Boolean, lyrics: String?): ByteArray {
        var frames = id3Text("TIT2", g.title) + id3Text("TPE1", g.artist) + id3Text("TALB", g.album) +
            id3Text("TPE2", g.albumArtist) + id3Text("TRCK", "${g.track}/10") + id3Text("TDRC", g.year.toString()) +
            id3Text("TCON", g.genre)
        if (picture != null) {
            val mime = if (png) "image/png" else "image/jpeg"
            frames += id3Frame("APIC", byteArrayOf(0) + mime.encodeToByteArray() + byteArrayOf(0, 3, 0) + picture)
        }
        if (lyrics != null) frames += id3Frame("USLT", byteArrayOf(3) + "eng".encodeToByteArray() + byteArrayOf(0) + lyrics.encodeToByteArray())
        val payload = frames + ByteArray(64)
        val tag = "ID3".encodeToByteArray() + byteArrayOf(4, 0, 0) + syncsafe(payload.size) + payload
        // MPEG1 layer III, 128 kbps, 44.1 kHz: 417-byte frames.
        val frame = ByteArray(417).also { it[0] = 0xFF.toByte(); it[1] = 0xFB.toByte(); it[2] = 0x90.toByte(); it[3] = 0x44 }
        val audio = ByteArrayOutputStream().apply { repeat(40) { write(frame) } }.toByteArray()
        return tag + audio
    }

    private fun flac(g: Gt, picture: ByteArray?, png: Boolean, lyrics: String?): ByteArray {
        fun block(type: Int, last: Boolean, body: ByteArray) = byteArrayOf(((if (last) 0x80 else 0) or type).toByte()) + be24(body.size) + body
        val totalSamples = 44100L * 2
        val si = ByteArray(34)
        si[0] = 0x10; si[1] = 0x00; si[2] = 0x10; si[3] = 0x00 // min/max block size 4096
        // sample rate (20) | channels-1 (3) | bps-1 (5) | total samples (36)
        val packed = (44100L shl 44) or (1L shl 41) or (15L shl 36) or totalSamples
        for (i in 0 until 8) si[10 + i] = (packed ushr (56 - 8 * i)).toByte()
        val comments = buildList {
            add("TITLE=${g.title}"); add("ARTIST=${g.artist}"); add("ALBUM=${g.album}"); add("ALBUMARTIST=${g.albumArtist}")
            add("TRACKNUMBER=${g.track}"); add("DATE=${g.year}"); add("GENRE=${g.genre}")
            if (lyrics != null) add("LYRICS=$lyrics")
        }
        val vendor = "sim".encodeToByteArray()
        var vc = le32(vendor.size) + vendor + le32(comments.size)
        for (c in comments) c.encodeToByteArray().let { vc += le32(it.size) + it }
        var blocks = block(0, false, si) + block(4, false, vc)
        if (picture != null) {
            val mime = (if (png) "image/png" else "image/jpeg").encodeToByteArray()
            val pic = be32(3) + be32(mime.size) + mime + be32(0) + be32(8) + be32(8) + be32(24) + be32(0) + be32(picture.size) + picture
            blocks += block(6, false, pic)
        }
        blocks += block(1, true, ByteArray(64))
        return "fLaC".encodeToByteArray() + blocks + ByteArray(4096).also { it[0] = 0xFF.toByte(); it[1] = 0xF8.toByte() }
    }

    /** File names keep their Unicode when the JVM encodes file names as UTF-8 (as Android does); else ASCII only. */
    private val utf8Names = System.getProperty("sun.jnu.encoding").equals("UTF-8", ignoreCase = true)

    private fun safe(s: String) = s.replace(Regex("""[/\\:*?"<>|]"""), "_")
        .let { if (utf8Names) it else it.map { c -> if (c.code in 32..126) c else '_' }.joinToString("") }

    /** Writes the tree; fills [Gt.path], [Gt.firstLine] and [Gt.secondLine]. */
    private fun writeLibrary(gt: List<Gt>, music: File) {
        for ((i, g) in gt.withIndex()) {
            val artistDir = File(music, safe(g.albumArtist) + if (utf8Names) "" else " ${artists.indexOf(g.albumArtist)}")
            val albumDir = File(artistDir, safe(g.album) + if (utf8Names) "" else " ${i / 10}").apply { mkdirs() }
            val file = File(albumDir, "%02d - %s.%s".format(g.track, safe(g.title), g.ext))
            g.path = file.absolutePath
            val embeddedLyrics = when (g.lyr) {
                Lyr.EMBEDDED, Lyr.PH_PLUS_EMBEDDED -> "Embedded line one of song $i\nEmbedded line two"
                else -> null
            }
            val (pic, png) = (g.art as? Art.Embedded)?.let { it.bytes to it.png } ?: (null to false)
            file.writeBytes(if (g.ext == "mp3") mp3(g, pic, png, embeddedLyrics) else flac(g, pic, png, embeddedLyrics))
            (g.art as? Art.Folder)?.let { f ->
                val dir = if (f.inArtistDir) artistDir else albumDir
                val img = File(dir, f.name)
                if (!img.exists()) img.writeBytes(image(1000 + i, png = f.name.lowercase().endsWith(".png")))
            }
            val base = file.absolutePath.substringBeforeLast('.')
            val sidecar = g.lyr.sidecarExt?.let { File("$base.$it") }
            val text: String? = when (g.lyr) {
                Lyr.LRC_SYNCED, Lyr.UPPER_LRC -> "[ti:${g.title}]\n[ar:${g.artist}]\n[al:${g.album}]\n[by:sim]\n[length:03:30]\n" +
                    "[00:01.00]Synced line one of song $i\n[00:05.50]Synced line two\n[00:10.00]Synced line three"
                Lyr.LRC_TRANSLATED -> "[ti:${g.title}]\n[00:01.00]Original line of song $i\n[00:01.00]翻译行 $i\n" +
                    "[00:04.00]Second original\n[00:04.00]第二行"
                Lyr.TXT_PLAIN -> "Plain line one of song $i\nPlain line two\n\nPlain chorus"
                Lyr.PH_ZH -> "[00:00.00]纯音乐，请欣赏"
                Lyr.PH_INSTRUMENTAL -> "Instrumental"
                Lyr.PH_CREDITS -> "[00:00.00]作词 : 某人\n[00:00.50]作曲 : 某人\n[00:01.00]编曲 : 某人"
                Lyr.ONE_LINE_ZH -> "我爱你中国"
                Lyr.PH_PLUS_EMBEDDED -> "[00:00.00]此歌曲为没有填词的纯音乐，请您欣赏"
                else -> null
            }
            if (sidecar != null && text != null) sidecar.writeText(text)
            if (g.lyr.displayable && !g.hidden) {
                when (g.lyr) {
                    Lyr.LRC_SYNCED, Lyr.UPPER_LRC -> { g.firstLine = "Synced line one of song $i"; g.secondLine = "Synced line two" }
                    Lyr.LRC_TRANSLATED -> { g.firstLine = "Original line of song $i"; g.secondLine = "Second original" }
                    Lyr.TXT_PLAIN -> { g.firstLine = "Plain line one of song $i"; g.secondLine = "Plain line two" }
                    Lyr.ONE_LINE_ZH -> g.firstLine = "我爱你中国"
                    Lyr.EMBEDDED, Lyr.PH_PLUS_EMBEDDED -> { g.firstLine = "Embedded line one of song $i"; g.secondLine = "Embedded line two" }
                    else -> Unit
                }
            }
        }
    }

    private class HostContext(private val files: File) : android.content.ContextWrapper(null) {
        override fun getFilesDir(): File = files.apply { mkdirs() }
        override fun getCacheDir(): File = File(files, "cache").apply { mkdirs() }
        override fun getApplicationContext(): Context = this
    }

    // ---------------------------------------------------------------------------------------------------------
    // Independent reference matcher (intended semantics)
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Compatibility decomposition, marks dropped (except the kana voicing marks, so パ ≠ ハ), root lowercase, Turkish
     * ı→i, ß→ss, final ς→σ, letters without a decomposition (ł ø đ ð æ œ þ) spelled out, ’→', katakana→hiragana.
     */
    private fun refFold(s: String): String {
        val d = Normalizer.normalize(s, Normalizer.Form.NFKD)
        val sb = StringBuilder()
        var i = 0
        while (i < d.length) {
            val cp = d.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            val voicing = cp == 0x3099 || cp == 0x309A
            if (!voicing && (type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt())) continue
            val lower = String(Character.toChars(cp)).lowercase(Locale.ROOT)
            for (c in lower) when (c) {
                'ı' -> sb.append('i')
                'ß' -> sb.append("ss")
                'ς' -> sb.append('σ')
                'ł' -> sb.append('l')
                'ø' -> sb.append('o')
                'đ', 'ð' -> sb.append('d')
                'æ' -> sb.append("ae")
                'œ' -> sb.append("oe")
                'þ' -> sb.append("th")
                '’', 'ʼ' -> sb.append('\'')
                in '\u30A1'..'\u30F6' -> sb.append(c - 0x60)
                else -> sb.append(c)
            }
        }
        return Normalizer.normalize(sb, Normalizer.Form.NFC)
    }

    private fun refSquash(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) appendCodePoint(cp)
            i += Character.charCount(cp)
        }
    }

    private fun refTerms(q: String): List<String> {
        val all = refFold(q).split(Regex("\\s+")).filter { it.isNotEmpty() }
        return all.filter { refSquash(it).isNotEmpty() }.ifEmpty { all }
    }

    private val CJK_SCRIPTS = setOf(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
    )

    /** Word starts of [f]: offset 0 and every letter/digit right after a separator. */
    private fun refWordStarts(f: String): List<Int> = f.indices.filter { i ->
        Character.isLetterOrDigit(f.codePointAt(i)) && (i == 0 || !Character.isLetterOrDigit(f.codePointBefore(i)))
    }

    /**
     * A term matches a field as a substring, or with punctuation dropped from both. Punctuation-free matches that
     * span words must start at a word unless the term has punctuation, ≥ 4 letters, or ≥ 2 Han/kana/Hangul
     * characters ("eh" ≠ "The Hives", "多田ひ" = "宇多田・ヒカル"). Genre
     * only matches as a whole field or at a word start. A four-digit term also matches the year.
     */
    private fun refMatches(g: Gt, q: String): Boolean {
        val terms = refTerms(q)
        if (terms.isEmpty()) return true
        val folded = g.fields.map { refFold(it) }
        val genre = refFold(g.genre)
        return terms.all { t ->
            val ts = refSquash(t)
            val cjk = ts.codePoints().anyMatch { Character.UnicodeScript.of(it) in CJK_SCRIPTS }
            val anywhere = t != ts || ts.length >= 4 || (cjk && ts.codePointCount(0, ts.length) >= 2)
            fun atWord(f: String) = refWordStarts(f).any { f.startsWith(t, it) || (ts.isNotEmpty() && refSquash(f.substring(it)).startsWith(ts)) } ||
                f.startsWith(t) || (ts.isNotEmpty() && refSquash(f) == ts)
            folded.dropLast(1).any { f ->
                f.contains(t) || (ts.isNotEmpty() && (if (anywhere) refSquash(f).contains(ts) else atWord(f)))
            } || atWord(genre) || (t.length == 4 && t.all { it in '0'..'9' } && t == g.year.toString())
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Query table
    // ---------------------------------------------------------------------------------------------------------

    /**
     * [mustInclude] is extra intent the reference matcher cannot express (e.g. simplified ↔ traditional Chinese);
     * [top] says the first results must be exactly the ground-truth songs it selects (in any order among themselves).
     */
    private class Case(
        val query: String,
        val note: String,
        val mustInclude: ((Gt) -> Boolean)? = null,
        val top: ((Gt) -> Boolean)? = null,
        val filter: Set<SearchQuickFilter> = emptySet(),
        val exactOrder: Boolean = false,
    )

    private fun cases(): List<Case> {
        fun artist(a: String): (Gt) -> Boolean = { it.albumArtist == a }
        fun title(t: String): (Gt) -> Boolean = { it.title == t }
        return listOf(
            // exact, prefix, substring
            Case("Hello", "exact title, duplicate across artists", top = title("Hello")),
            Case("yesterday", "duplicate title, two artists", top = title("Yesterday")),
            Case("1999", "numeric title", top = title("1999")),
            Case("21 Guns", "number + word", top = title("21 Guns")),
            Case("21", "number substring"),
            Case("Bohemian Rhapsody", "exact two-word title", top = title("Bohemian Rhapsody")),
            Case("bohem", "title prefix", top = title("Bohemian Rhapsody")),
            Case("rhaps", "inside a word"),
            Case("Purple", "title prefix"),
            Case("intro", "five songs titled Intro", top = title("Intro")),
            Case("HELLO WORLD", "case variant pair", top = { it.title.equals("hello world", true) }),
            Case("hello world", "case variant pair (lower)", top = { it.title.equals("hello world", true) }),
            Case("ｈｅｌｌｏ", "full-width Latin query", top = title("Hello")),
            Case("this is a very long", "very long title prefix"),
            Case("harbour version two thousand", "very long title, tail words"),
            // artist / album / genre
            Case("queen", "artist", mustInclude = artist("Queen")),
            Case("the beatles", "leading The", mustInclude = artist("The Beatles")),
            Case("beatles", "artist without The", mustInclude = artist("The Beatles")),
            Case("the the", "band called The The", mustInclude = artist("The The")),
            Case("abbey road", "album"),
            Case("opera night", "album words in any order", mustInclude = { it.album == "A Night at the Opera" }),
            Case("hell highway", "title words in any order", top = title("Highway to Hell")),
            Case("black back", "two terms reversed", mustInclude = title("Back in Black")),
            Case("jazz", "genre and an album named Jazz"),
            Case("hard rock", "genre two words", mustInclude = { it.genre == "Hard Rock" }),
            Case("adele hello", "artist + title", top = { it.albumArtist == "Adele" && it.title == "Hello" }),
            Case("eminem intro", "artist + duplicate title", top = { it.albumArtist == "Eminem" && it.title == "Intro" }),
            // punctuation
            Case("acdc", "punctuation-insensitive", mustInclude = artist("AC/DC")),
            Case("AC/DC", "literal punctuation", mustInclude = artist("AC/DC")),
            Case("ac dc", "split on the slash", mustInclude = artist("AC/DC")),
            Case("ＡＣ／ＤＣ", "full-width punctuation", mustInclude = artist("AC/DC")),
            Case("guns n roses", "apostrophe dropped", mustInclude = artist("Guns N' Roses")),
            Case("guns n' roses", "apostrophe kept", mustInclude = artist("Guns N' Roses")),
            Case("dont stop", "contraction without apostrophe", top = title("Don't Stop Me Now")),
            Case("don't stop me now", "exact with apostrophe", top = title("Don't Stop Me Now")),
            Case("rem", "R.E.M. without dots", mustInclude = artist("R.E.M.")),
            Case("r.e.m.", "R.E.M. with dots", mustInclude = artist("R.E.M.")),
            Case("tnt", "T.N.T. without dots", mustInclude = title("T.N.T.")),
            Case("simon & garfunkel", "ampersand term", mustInclude = artist("Simon & Garfunkel")),
            Case("simon garfunkel", "ampersand dropped", mustInclude = artist("Simon & Garfunkel")),
            Case("&", "ampersand only"),
            Case("rock & roll", "ampersand in an album"),
            Case("feat", "feat. in title/artist"),
            Case("jay-z", "hyphenated featured artist", mustInclude = { it.title.startsWith("Crazy in Love") }),
            Case("jayz", "hyphen dropped", mustInclude = { it.title.startsWith("Crazy in Love") }),
            Case("ft. pharrell", "ft. abbreviation", mustInclude = { it.title.startsWith("Get Lucky") }),
            Case("sinead oconnor", "accent + apostrophe", mustInclude = artist("Sinéad O'Connor")),
            Case("nothing compares 2 u", "digits and single letters", top = title("Nothing Compares 2 U")),
            // Latin diacritics
            Case("beyonce", "accent-insensitive", mustInclude = artist("Beyoncé")),
            Case("BEYONCÉ", "upper case with accent", mustInclude = artist("Beyoncé")),
            Case("beyonce\u0301", "decomposed é in query", mustInclude = artist("Beyoncé")),
            Case("sigur ros", "ó", mustInclude = artist("Sigur Rós")),
            Case("hoppipolla", "í", top = title("Hoppípolla")),
            Case("motley crue", "ö ü", mustInclude = artist("Mötley Crüe")),
            Case("motorhead", "ö", mustInclude = artist("Motörhead")),
            Case("bjork", "ö", mustInclude = artist("Björk")),
            Case("tiesto", "ë", mustInclude = artist("Tiësto")),
            Case("nu", "Ñ (and much else)"),
            Case("olafur", "Ó", mustInclude = artist("Ólafur Arnalds")),
            Case("lona", "Polish Ł (no decomposition)", mustInclude = artist("Łona")),
            Case("lodz", "Ł ó ź", mustInclude = title("Łódź nocą")),
            // Turkish
            Case("baris manco", "ş ç", mustInclude = artist("Barış Manço")),
            Case("istanbul", "İ → i", mustInclude = { it.title.contains("stanbul") || it.albumArtist == "İstanbul Senfoni" }),
            Case("İSTANBUL", "dotted capital İ in the query", mustInclude = { it.albumArtist == "İstanbul Senfoni" }),
            Case("ıstanbul", "dotless ı typed on a Turkish keyboard", mustInclude = { it.albumArtist == "İstanbul Senfoni" }),
            Case("ışık", "lower-case Turkish for IŞIK", mustInclude = artist("IŞIK")),
            Case("isik", "ASCII for IŞIK", mustInclude = artist("IŞIK")),
            Case("işıklı", "Turkish word, mixed ı", mustInclude = title("Işıklı Yol")),
            Case("ILIK", "upper-case ASCII for ılık", mustInclude = title("ılık rüzgar")),
            Case("dönence", "ö", top = title("Dönence")),
            Case("türkçe", "genre with ü ç"),
            // German ß
            Case("straße", "ß as typed"),
            Case("strasse", "ß spelled ss", mustInclude = { it.title == "Straße der Träume" || it.title == "STRASSENFEST" }),
            Case("grossstadt", "ß spelled ss in a title", mustInclude = title("Großstadtnacht")),
            Case("träume", "ä"),
            // Japanese
            Case("宇多田", "kanji artist", mustInclude = artist("宇多田ヒカル")),
            Case("ヒカル", "katakana", mustInclude = artist("宇多田ヒカル")),
            Case("ひかる", "hiragana for katakana", mustInclude = artist("宇多田ヒカル")),
            Case("ﾋｶﾙ", "half-width katakana", mustInclude = artist("宇多田ヒカル")),
            Case("はいすくーる", "hiragana for ハイスクール", mustInclude = { it.title == "ハイスクール" || it.title.startsWith("ﾊｲｽｸｰﾙ") }),
            Case("ハイスクール", "full-width katakana finds half-width title", mustInclude = { it.title.startsWith("ﾊｲｽｸｰﾙ") }),
            Case("花束", "kanji title", top = title("花束を君に")),
            Case("あゆみ", "hiragana artist", mustInclude = artist("浜崎あゆみ")),
            // Chinese
            Case("周杰倫", "traditional as stored", mustInclude = artist("周杰倫")),
            Case("周杰伦", "simplified for traditional", mustInclude = artist("周杰倫")),
            Case("红豆", "simplified title, traditional twin", mustInclude = { it.title == "红豆" || it.title == "紅豆" }),
            Case("說好", "traditional substring", top = title("說好的幸福呢")),
            // Korean, Cyrillic, Greek
            Case("봄날", "Hangul title", top = title("봄날")),
            Case("방탄", "Hangul artist prefix", mustInclude = artist("방탄소년단")),
            Case("кино", "Cyrillic lower case", mustInclude = artist("Кино")),
            Case("КРОВИ", "Cyrillic upper case", mustInclude = title("Группа крови")),
            Case("звезда солнце", "Cyrillic two terms", top = title("Звезда по имени Солнце")),
            Case("ζορμπας", "Greek without tonos", top = title("Ζορμπάς")),
            Case("ζορμπασ", "Greek σ typed for final ς", mustInclude = title("Ζορμπάς")),
            Case("ΘΕΟΔΩΡΑΚΗΣ", "Greek upper case (final sigma)", mustInclude = artist("Μίκης Θεοδωράκης")),
            Case("καραινδρου", "Greek diaeresis + tonos", mustInclude = artist("Ελένη Καραΐνδρου")),
            // emoji, full-width
            Case("🔥", "emoji only", top = title("One More Time 🔥")),
            Case("get lucky", "title that ends with an emoji", top = title("Get Lucky 🍀")),
            Case("max orchestra", "full-width artist, ASCII query", mustInclude = artist("ＭＡＸ Ｏｒｃｈｅｓｔｒａ")),
            // regex-ish
            Case("(remix)", "parentheses"),
            Case(".*", "regex wildcard literal"),
            Case("[live]", "brackets"),
            Case("a+b", "plus"),
            Case("\$100", "dollar"),
            Case("^_^", "caret / underscore"),
            Case("c:\\path?", "backslash and question mark"),
            // short / broad / none
            Case("a", "one letter"),
            Case("lo", "common two-letter prefix"),
            Case("xyzzyqq", "no match"),
            // empty
            Case("", "empty query = all songs by title", exactOrder = true),
            Case("   ", "whitespace query = all songs by title", exactOrder = true),
            Case("\t\n ", "tabs and newlines", exactOrder = true),
            // filters
            Case("", "Has lyrics filter over the whole library", filter = setOf(SearchQuickFilter.HasLyrics)),
            Case("intro", "Has lyrics filter on a query", filter = setOf(SearchQuickFilter.HasLyrics)),
            Case("", "Lossless filter", filter = setOf(SearchQuickFilter.Lossless)),
            // a four-digit term also matches the year
            Case("1985", "year as a query", mustInclude = { it.year == 1985 }),
        )
    }

    /**
     * Cases expected to fail because of a real search gap; printed, never asserted. Key = query + filter. Fixed and
     * now required to pass: Turkish ı (baris manco, ıstanbul, ışık, ILIK), Ł (lona, lodz), ß (strasse, grossstadt),
     * final sigma (ζορμπασ) and the year (1985); the *Has lyrics* filter (`|HasLyrics`, `intro|HasLyrics`), now that
     * `has_lyrics` follows the lyrics content.
     */
    private val KNOWN_ISSUES: Map<String, String> = run {
        val hanzi = "no simplified ↔ traditional Chinese folding (needs a mapping table; SearchNormalizer.android.kt)"
        mapOf("周杰伦|" to hanzi, "红豆|" to hanzi)
    }

    private fun caseKey(c: Case) = c.query + "|" + c.filter.joinToString(",")

    // ---------------------------------------------------------------------------------------------------------
    // The test
    // ---------------------------------------------------------------------------------------------------------

    @Test fun simulate600FileLibrary() {
        val gt = generate()
        val music = File(root, "Music").apply { mkdirs() }
        val tWrite = System.nanoTime()
        writeLibrary(gt, music)
        log("== Search simulation: ${gt.size} files, ${gt.map { it.album }.distinct().size} albums, " +
            "${gt.map { it.albumArtist }.distinct().size} artists; written in ${(System.nanoTime() - tWrite) / 1_000_000} ms; " +
            "file names ${if (utf8Names) "UTF-8" else "ASCII fallback (sun.jnu.encoding=${System.getProperty("sun.jnu.encoding")})"} ==")
        val hidden = HiddenLyricsStore(File(root, "app/lyrics-hidden.txt"))
        val fetched = FetchedLyricsStore(File(root, "app/lyrics"))
        gt.filter { it.hidden }.forEach { hidden.hide(it.path) }
        val resolver = LyricsResolver(fetched, hidden)

        // ---- real scanner ----
        val scanner = DirectoryScanner(HostContext(File(root, "app")))
        val t0 = System.nanoTime()
        val scan = scanner.scan(music.absolutePath, null, emptyList()) ?: fail("scan returned null")
        log("Real DirectoryScanner.scan (cold, first run in this JVM): ${(System.nanoTime() - t0) / 1_000_000} ms, " +
            "${scan.songs.size} songs, reparsed ${scan.reparsedCount}")
        assertEquals(gt.size, scan.songs.size, "every file must be found")
        val byPath = scan.songs.associateBy { it.filePath }
        val songOf = HashMap<Gt, Song>()
        for (g in gt) songOf[g] = byPath[g.path] ?: fail("missing ${g.path}")

        // The enrichment pass as AndroidLibraryScanner runs it (LyricsFlagPass over the cache the scan just filled).
        val cache = LyricsFlagCache(File(root, "app/${LyricsFiles.FLAGS}"))
        val pass = LyricsFlagPass(fetched::has, hidden.all(), cache.read())
        val lookup = SidecarLookup()
        val enriched = gt.filter { g ->
            val s = songOf.getValue(g)
            pass.flag(s.filePath, s.lastModifiedMs ?: 0L, s.fileSize ?: 0L, lookup.find(s.filePath))
        }.mapTo(HashSet()) { it.path }
        cache.commit(pass.facts, gt.mapTo(HashSet()) { it.path }, pass.cached)
        log("Enrichment lyrics pass after the scan: ${pass.sidecarsParsed} sidecars parsed (the scan stored the facts of all)")
        if (pass.sidecarsParsed != 0) realFailures += "enrichment re-parsed ${pass.sidecarsParsed} sidecars the scan had just read"

        verifyScan(gt, songOf, scanner, resolver, enriched)

        // The library as the app holds it after the enrichment pass.
        val library = gt.map { g -> songOf.getValue(g).copy(hasLyrics = g.path in enriched) }
        val gtById = gt.associateBy { songOf.getValue(it).id }
        runQueries(library, gt, gtById, resolver)
        searchGroups(library)

        timings(gt, music, library, resolver)
        File("build/reports").mkdirs()
        runCatching { File("build/reports/search-simulation.txt").writeText(out.toString()) }
        assertTrue(realFailures.isEmpty(), "unexpected failures:\n" + realFailures.joinToString("\n"))
    }

    private val realFailures = ArrayList<String>()

    private fun verifyScan(gt: List<Gt>, songOf: Map<Gt, Song>, scanner: DirectoryScanner, resolver: LyricsResolver,
                           enriched: Set<String>) {
        log()
        log("== Scan verification ==")
        var tagErrors = 0
        for (g in gt) {
            val s = songOf.getValue(g)
            val problems = buildList {
                if (s.title != g.title) add("title '${s.title}'")
                if (s.artist != g.artist) add("artist '${s.artist}'")
                if (s.album != g.album) add("album '${s.album}'")
                if (s.albumArtist != g.albumArtist) add("albumArtist '${s.albumArtist}'")
                if (s.trackNumber != g.track) add("track ${s.trackNumber}")
                if (s.year != g.year) add("year ${s.year}")
                if (s.genre != g.genre) add("genre '${s.genre}'")
                if (s.format != g.ext) add("format ${s.format}")
            }
            if (problems.isNotEmpty()) {
                tagErrors++
                if (tagErrors <= 10) log("  TAG MISMATCH ${g.path.substringAfter("/Music/")}: $problems")
            }
        }
        log("Tags: ${gt.size - tagErrors}/${gt.size} files read exactly (title, artist, album, album artist, track, year, genre, format)")
        if (tagErrors > 0) realFailures += "$tagErrors files with tag mismatches"

        // Covers
        val artRows = LinkedHashMap<String, IntArray>() // kind → [total, ok]
        val artIssues = ArrayList<String>()
        for (g in gt) {
            val s = songOf.getValue(g)
            val albumDir = File(g.path).parentFile
            val (kind, ok, why) = when (val a = g.art) {
                is Art.Embedded -> {
                    val p = s.artworkPath
                    val good = p != null && File(p).parentFile == scanner.artStore.dir && File(p).readBytes().contentEquals(a.bytes)
                    Triple(if (a.png) "embedded PNG" else "embedded JPEG", good, "artworkPath=$p")
                }
                is Art.Folder -> {
                    val expected = File(if (a.inArtistDir) albumDir.parentFile else albumDir, a.name).absolutePath
                    Triple("folder ${a.name}${if (a.inArtistDir) " (artist dir)" else ""}", s.artworkPath == expected, "artworkPath=${s.artworkPath}")
                }
                Art.None -> Triple("no art", s.artworkPath == null, "artworkPath=${s.artworkPath}")
            }
            artRows.getOrPut(kind) { IntArray(2) }.let { it[0]++; if (ok) it[1]++ }
            if (!ok) artIssues += "$kind: ${g.album} → $why"
        }
        log("Covers (expected: embedded picture extracted byte-exact; folder image found; none → null):")
        for ((k, v) in artRows) log("  %-34s %3d/%3d ok".format(k, v[1], v[0]))
        artIssues.distinct().take(12).forEach { log("    miss: $it") }
        // Required: every kind of cover, folder names in any case, and an album's own image over the artist folder's.
        if (artIssues.isNotEmpty()) realFailures += "${artIssues.size} songs with a wrong cover: ${artIssues.distinct().take(5)}"
        val stored = scanner.artStore.dir.listFiles()?.size ?: 0
        log("  embedded_art files written: $stored (one per song with an embedded picture: ${gt.count { it.art is Art.Embedded }})")

        // Lyrics
        log("Lyrics (per kind: count | scan flag true | enrichment flag true | LyricsResolver shows | first line right):")
        var lyricErrors = 0
        var flagErrors = 0
        for (kind in Lyr.entries) {
            for (hiddenGroup in listOf(false, true)) {
                val group = gt.filter { it.lyr == kind && it.hidden == hiddenGroup }
                if (group.isEmpty()) continue
                var scanFlag = 0; var enrichFlag = 0; var shown = 0; var firstOk = 0
                for (g in group) {
                    if (songOf.getValue(g).hasLyrics) scanFlag++
                    if (g.path in enriched) enrichFlag++
                    val r = resolver.load(g.path)
                    if (r != null) shown++
                    // Required: has_lyrics equals what the lyrics view shows, straight from the scan and after enrichment.
                    if (songOf.getValue(g).hasLyrics != (r != null) || (g.path in enriched) != (r != null)) flagErrors++
                    val good = if (g.firstLine == null) r == null else
                        r != null && r.lyrics.lines.first().text == g.firstLine &&
                            (g.secondLine == null || r.lyrics.lines.getOrNull(1)?.text == g.secondLine)
                    if (good) firstOk++ else lyricErrors++
                    if (kind == Lyr.LRC_TRANSLATED && r != null && r.lyrics.lines.first().secondaryText == null) {
                        log("    translation line not attached: ${g.path.substringAfter("/Music/")}")
                    }
                }
                val label = kind.name + if (hiddenGroup) " (hidden by user)" else ""
                val intent = if (kind.displayable && !hiddenGroup) "should show" else "should NOT show"
                log("  %-28s n=%3d  scan=%3d  enrich=%3d  shown=%3d  correct=%3d   [%s]".format(label, group.size, scanFlag, enrichFlag, shown, firstOk, intent))
            }
        }
        if (lyricErrors > 0) realFailures += "$lyricErrors songs whose LyricsResolver output differs from the ground truth"
        if (flagErrors > 0) realFailures += "$flagErrors songs whose has_lyrics flag differs from what LyricsResolver shows"
    }

    private fun titles(list: Collection<Gt>, max: Int = 4) =
        list.take(max).joinToString("; ") { "${it.title.take(28)} — ${it.albumArtist}" } + if (list.size > max) " …(+${list.size - max})" else ""

    private fun runQueries(library: List<Song>, gt: List<Gt>, gtById: Map<Long, Gt>, resolver: LyricsResolver) {
        val index = LibrarySearchIndex(library)
        val shows = gt.associateWith { resolver.load(it.path) != null }
        log()
        log("== Query table (expected = independent reference matcher over ground truth; PASS / FAIL / KNOWN) ==")
        log("%-4s %-32s %-44s %5s %5s  %s".format("#", "query", "what", "exp", "act", "result"))
        var pass = 0; var known = 0; var fixedKnown = 0
        val details = ArrayList<String>()
        for ((n, c) in cases().withIndex()) {
            val actualSongs = SearchFilters.apply(index.searchSongs(c.query), c.filter, emptySet(), emptySet())
            val actual = actualSongs.map { gtById.getValue(it.id) }
            var expected = gt.filter { refMatches(it, c.query) }
            if (SearchQuickFilter.HasLyrics in c.filter) expected = expected.filter { shows.getValue(it) }
            if (SearchQuickFilter.Lossless in c.filter) expected = expected.filter { it.ext == "flac" }
            val mustExtra = c.mustInclude?.let { p -> gt.filter(p).filter { it !in expected } }.orEmpty()
            val expSet = (expected + mustExtra).toSet()
            val actSet = actual.toSet()
            val missing = expSet - actSet
            val extra = actSet - expSet
            val problems = ArrayList<String>()
            if (missing.isNotEmpty()) problems += "missing ${missing.size}: ${titles(missing)}"
            if (extra.isNotEmpty()) problems += "unexpected ${extra.size}: ${titles(extra)}"
            c.top?.let { p ->
                val want = gt.filter(p).filter { it in actSet }
                val head = actual.take(want.size)
                if (want.isEmpty()) problems += "top: expected songs not in results"
                else if (head.toSet() != want.toSet()) problems += "top ${want.size} should be ${titles(want)} but are ${titles(head)}"
            }
            if (c.exactOrder) {
                val want = library.sortedWith(compareBy<Song> { it.title.lowercase() }.thenBy { it.id }).map { gtById.getValue(it.id) }
                if (want != actual) problems += "order differs from title-then-id order"
            }
            val key = caseKey(c)
            val knownWhy = KNOWN_ISSUES[key]
            val verdict = when {
                problems.isEmpty() && knownWhy != null -> { fixedKnown++; "PASS (listed as known, now fixed?)" }
                problems.isEmpty() -> { pass++; "PASS" }
                knownWhy != null -> { known++; "KNOWN" }
                else -> { realFailures += "query '${c.query}' ${c.filter}: $problems"; "FAIL" }
            }
            val qShown = c.query.replace("\t", "\\t").replace("\n", "\\n").let { if (c.filter.isEmpty()) "'$it'" else "'$it' +${c.filter.joinToString()}" }
            log("%-4d %-32s %-44s %5d %5d  %s".format(n + 1, qShown.take(32), c.note.take(44), expSet.size, actSet.size, verdict))
            if (problems.isNotEmpty()) details += "#${n + 1} $qShown [$verdict]${knownWhy?.let { " — $it" } ?: ""}\n      " + problems.joinToString("\n      ")
        }
        // The single-pass ranking must order every case exactly like the old filter → sort → stable score sort.
        var orderChecks = 0
        for (c in cases()) for (sort in SongSort.entries) for (asc in listOf(true, false)) {
            val want = LegacySearch.songs(library, c.query, sort, asc).map { it.id }
            val got = index.searchSongs(c.query, sort, asc).map { it.id }
            if (want != got) realFailures += "order differs from the old ranking for '${c.query}' $sort asc=$asc"
            orderChecks++
        }
        log("Order check: $orderChecks query × sort × direction combinations compared with the old two-sort ranking")
        log("Summary: ${cases().size} cases, $pass pass, $known known issues, ${realFailures.count { it.startsWith("query") }} unexpected failures, $fixedKnown known-but-passing")
        if (details.isNotEmpty()) {
            log("Details of non-passing cases:")
            details.forEach { log("  $it") }
        }
    }

    private fun searchGroups(library: List<Song>) {
        val albums = AlbumGrouper.build(library)
        val artistsG = ArtistGrouper.build(library, albums)
        val idx = LibrarySearchIndex(library)
        log()
        log("== Album / artist search (spot checks) ==")
        fun check(label: String, got: List<String>, want: String) {
            val ok = got.firstOrNull() == want
            if (!ok) realFailures += "$label: first=${got.firstOrNull()} want=$want"
            log("  %-40s first=%-28s %s".format(label, got.firstOrNull(), if (ok) "PASS" else "FAIL"))
        }
        check("albums 'abbey'", idx.searchAlbums(albums, "abbey").map { it.name }, "Abbey Road")
        check("albums 'opera night'", idx.searchAlbums(albums, "opera night").map { it.name }, "A Night at the Opera")
        check("albums '葉惠美'", idx.searchAlbums(albums, "葉惠美").map { it.name }, "葉惠美")
        check("artists 'beyonce'", idx.searchArtists(artistsG, "beyonce").map { it.name }, "Beyoncé")
        check("artists 'acdc'", idx.searchArtists(artistsG, "acdc").map { it.name }, "AC/DC")
        check("artists 'ひかる'", idx.searchArtists(artistsG, "ひかる").map { it.name }, "宇多田ヒカル")
        log("  album groups: ${albums.size}, artist groups: ${artistsG.size}")
    }

    // ---------------------------------------------------------------------------------------------------------
    // Timings
    // ---------------------------------------------------------------------------------------------------------

    private val threadMx = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private fun allocated(): Long = runCatching { threadMx.getThreadAllocatedBytes(Thread.currentThread().id) }.getOrDefault(-1L)

    private class Stat(val nanos: List<Long>, val bytes: List<Long>) {
        val median get() = nanos.sorted()[nanos.size / 2]
        val p95 get() = nanos.sorted()[((nanos.size - 1) * 0.95).toInt().coerceAtMost(nanos.size - 1)]
        val bytesMedian get() = bytes.sorted()[bytes.size / 2]
    }

    private inline fun measure(warmup: Int, runs: Int, block: () -> Unit): Stat {
        repeat(warmup) { block() }
        val t = ArrayList<Long>(runs); val b = ArrayList<Long>(runs)
        repeat(runs) {
            val a0 = allocated(); val t0 = System.nanoTime()
            block()
            t += System.nanoTime() - t0; b += allocated() - a0
        }
        return Stat(t, b)
    }

    private fun ms(n: Long) = "%.3f".format(n / 1e6)
    private fun kb(b: Long) = if (b < 0) "n/a" else "%.1f".format(b / 1024.0)

    private fun row(label: String, s: Stat, per: Int = 0) {
        val perItem = if (per > 0) "  (%.1f µs/item)".format(s.median / 1e3 / per) else ""
        log("  %-58s median %9s ms   p95 %9s ms   alloc %10s KB%s".format(label, ms(s.median), ms(s.p95), kb(s.bytesMedian), perItem))
    }

    private var uriError: Throwable? = null

    private fun uriStub(): Uri? = runCatching {
        val f = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = f.get(null)
        unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Class.forName("android.net.Uri\$StringUri")) as Uri
    }.onFailure { uriError = it }.getOrNull()

    private fun timings(gt: List<Gt>, music: File, library: List<Song>, resolver: LyricsResolver) {
        val warm = 3; val runs = 9
        log()
        log("== Scan timings, ${gt.size} files (JVM host, local disk/tmpfs; $warm warm-up + $runs measured runs) ==")
        val files = gt.map { File(it.path) }
        var walked = 0
        row("directory walk (listFiles + stat, as DirectoryScanner.walkFiles)", measure(warm, runs) {
            walked = 0
            val stack = ArrayDeque<File>().apply { add(music) }
            while (stack.isNotEmpty()) {
                val d = stack.removeLast()
                for (f in d.listFiles() ?: continue) {
                    if (Files.isSymbolicLink(f.toPath())) continue
                    if (f.isDirectory) stack.add(f) else { f.lastModified(); f.length(); walked++ }
                }
            }
        }, walked)
        row("tag parsing: TagReader.read(withPicture = true)", measure(1, 5) { files.forEach { TagReader.read(it, true) } }, files.size)
        row("tag parsing: TagReader.read(withPicture = false)", measure(1, 5) { files.forEach { TagReader.read(it, false) } }, files.size)
        val pics = gt.mapNotNull { (it.art as? Art.Embedded)?.bytes }
        var dirN = 0
        row("embedded cover write, cold (EmbeddedArtStore.write, new dir)", measure(warm, runs) {
            val store = EmbeddedArtStore(File(root, "artbench/${dirN++}"))
            pics.forEachIndexed { i, b -> store.write(i.toLong(), b) }
        }, pics.size)
        val warmStore = EmbeddedArtStore(File(root, "artbench/warm")).also { s -> pics.forEachIndexed { i, b -> s.write(i.toLong(), b) } }
        row("embedded cover write, unchanged (hash + exists check)", measure(warm, runs) {
            pics.forEachIndexed { i, b -> warmStore.write(i.toLong(), b) }
        }, pics.size)
        row("  of which SHA-256 stamp only", measure(warm, runs) { pics.forEach { EmbeddedArtStore.stamp(it) } }, pics.size)
        row("folder-art lookup per song (dir.list + ArtworkPolicy.pickFolderArt)", measure(warm, runs) {
            files.forEach { f -> f.parentFile.list()?.let { ArtworkPolicy.pickFolderArt(it.toList()) } }
        }, files.size)
        val uri = uriStub()
        if (uri != null) {
            val treeFiles = ArrayList<TreeFile>()
            music.walkTopDown().filter { it.isFile }.forEach { treeFiles += TreeFile(it.absolutePath, uri, it.lastModified(), it.length()) }
            row("sidecar index build: TreeSidecarIndex.build(${treeFiles.size} tree files)", measure(warm, runs) { TreeSidecarIndex.build(treeFiles) }, treeFiles.size)
        } else {
            // android.jar has no concrete Uri on the host, so time the same classification TreeSidecarIndex.add does.
            val paths = music.walkTopDown().filter { it.isFile }.map { it.absolutePath }.toList()
            val exts = setOf("jpg", "jpeg", "png", "webp")
            row("sidecar index build (replica of TreeSidecarIndex.add, ${paths.size} files)", measure(warm, runs) {
                val lyrics = HashMap<String, String>(); val images = HashMap<String, String>()
                for (p in paths) when (p.substringAfterLast('.', "").lowercase()) {
                    "lrc", "txt" -> lyrics[p] = p
                    in exts -> images[p] = p
                }
            }, paths.size)
        }
        row("sidecar existence check: LyricsLocator.hasLyrics (scan flag)", measure(warm, runs) { files.forEach { LyricsLocator.hasLyrics(it.path) } }, files.size)
        row("lyrics resolve + placeholder check: LyricsResolver.load", measure(warm, runs) { gt.forEach { resolver.load(it.path) } }, gt.size)
        var ctxN = 0
        var last: List<Song> = emptyList()
        row("FULL DirectoryScanner.scan, cold (fresh app dir, nothing cached)", measure(1, 5) {
            last = DirectoryScanner(HostContext(File(root, "appbench/${ctxN++}"))).scan(music.absolutePath, null, emptyList())!!.songs
        }, gt.size)
        val incScanner = DirectoryScanner(HostContext(File(root, "appbench/inc")))
        val prev = incScanner.scan(music.absolutePath, null, emptyList())!!.songs
        row("FULL DirectoryScanner.scan, rescan with nothing changed", measure(warm, runs) {
            incScanner.scan(music.absolutePath, null, prev)
        }, gt.size)
        check(last.size == gt.size)

        // ---- search ----
        searchTimings("600 real scanned songs", library, warm = 20, runs = 41)
        val big = synth(library, 20_000)
        searchTimings("20k synthetic songs (600 scanned rows ×34, ids/titles varied)", big, warm = 5, runs = 21)
    }

    private fun synth(base: List<Song>, n: Int): List<Song> {
        val rnd = Random(9)
        return List(n) { i ->
            val s = base[i % base.size]
            val v = i / base.size
            s.copy(id = 1_000_000L + i, title = if (v == 0) s.title else "${s.title} ${adjectives[rnd.nextInt(20)]} $v",
                album = if (v == 0) s.album else "${s.album} $v", filePath = s.filePath + "#$i")
        }
    }

    /**
     * Before (the old index, kept as [LegacySearch]) and after, side by side in one JVM: median / p95 / allocated
     * bytes per call. Prints only; nothing here is asserted.
     */
    private fun searchTimings(label: String, songs: List<Song>, warm: Int, runs: Int) {
        log()
        log("== Search timings: $label (${songs.size}; $warm warm-up + $runs measured; before = old index, after = new) ==")
        val coldRuns = if (songs.size > 1000) 7 else 15
        fun pair(what: String, before: Stat, after: Stat) {
            log("  %-44s before %8s ms (p95 %8s) %9s KB   after %8s ms (p95 %8s) %9s KB".format(
                what, ms(before.median), ms(before.p95), kb(before.bytesMedian), ms(after.median), ms(after.p95), kb(after.bytesMedian)))
        }
        // A favourite toggle: every row is a new object, searchable fields unchanged.
        val toggled = songs.mapIndexed { i, s -> if (i == 0) s.copy(isFavorite = !s.isFavorite) else s.copy() }
        val base = LibrarySearchIndex(songs)
        pair("first query 'a' after build", measure(2, coldRuns) { LegacySearch.Index(songs).searchSongs("a") },
            measure(2, coldRuns) { LibrarySearchIndex(songs).searchSongs("a") })
        pair("rebuild after favourite toggle + query 'a'", measure(2, coldRuns) { LegacySearch.Index(toggled).searchSongs("a") },
            measure(2, coldRuns) { LibrarySearchIndex.build(toggled, base).searchSongs("a") })
        pair("build alone (after: eager fold, off main)", measure(2, coldRuns) { LegacySearch.Index(songs) },
            measure(2, coldRuns) { LibrarySearchIndex(songs) })
        pair("rebuild alone after favourite toggle", measure(2, coldRuns) { LegacySearch.Index(toggled) },
            measure(2, coldRuns) { LibrarySearchIndex.build(toggled, base) })
        val shapes = listOf(
            "1 char" to "a", "2-3 letter prefix" to "lo", "2 terms" to "golden river", "CJK" to "周杰倫",
            "no match" to "xyzzyqq", "exact title" to "bohemian rhapsody", "blank" to "",
        )
        val old = LegacySearch.Index(songs).also { it.searchSongs("a") }
        val new = LibrarySearchIndex(songs).also { it.searchSongs("") }
        for ((shape, q) in shapes) {
            check(old.searchSongs(q).map { it.id } == new.searchSongs(q).map { it.id }) { "order differs for '$q'" }
            pair("warm '$q' ($shape, ${new.searchSongs(q).size} hits)", measure(warm, runs) { old.searchSongs(q) }, measure(warm, runs) { new.searchSongs(q) })
        }
        val albums = AlbumGrouper.build(songs)
        val artistsG = ArtistGrouper.build(songs, albums)
        val albumMatcher = SearchTargetCache.albums().matcher(LibrarySorter.sortAlbums(albums, AlbumSort.Name, true))
        val artistMatcher = SearchTargetCache.artists().matcher(LibrarySorter.sortArtists(artistsG, ArtistSort.Name, true))
        for (q in listOf("a", "lo", "the")) {
            pair("albums keystroke '$q' (${albums.size} albums)", measure(warm, runs) { LegacySearch.albums(albums, q, AlbumSort.Name, true) },
                measure(warm, runs) { albumMatcher.search(q) })
            pair("artists keystroke '$q' (${artistsG.size} artists)", measure(warm, runs) { LegacySearch.artists(artistsG, q, ArtistSort.Name, true) },
                measure(warm, runs) { artistMatcher.search(q) })
        }
        log("  (after: album/artist groups are folded once per library change, not per keystroke)")
    }
}
