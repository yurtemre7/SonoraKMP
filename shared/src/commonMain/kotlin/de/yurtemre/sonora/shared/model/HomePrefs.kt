package de.yurtemre.sonora.shared.model

import de.yurtemre.sonora.shared.home.Jukebox
import de.yurtemre.sonora.shared.home.WordMix

/** The home screens to choose from (`home_style`), in the order they are offered. */
enum class HomeStyle(override val storageName: String) : StorageEnum {
    /** Cards of every size: where an album was left, mixes, the week, favourites. The Home of 1.31 and before, grown up. */
    Cards("cards"),
    /** Albums as record spines side by side; the one pulled out opens below. */
    Shelf("shelf"),
    /** A few printed sentences about the library; some of their words can be changed. */
    Page("page"),
    /** Today from top to bottom: what was played when, what fits now, and what usually comes later. */
    Day("day"),
    /** Ten or twenty albums and playlists, each with a code to press. */
    Jukebox("jukebox"),
    ;

    companion object {
        /**
         * Counts up when there is something new to choose from; Home then asks once more, also those who chose before.
         * 1 = the four styles of 1.32.0, 2 = [Cards] came back.
         */
        const val OFFER = 2
    }
}

/** A part of a home screen that can be moved and hidden; [key] is what is stored. */
interface HomePart { val key: String }

/** The shelves of [HomeStyle.Shelf], in their default order. */
enum class HomeShelf(override val key: String) : HomePart {
    Handpicked("handpicked"), GoOn("go_on"), Mixes("mixes"), Forgotten("forgotten"), NewHere("new_here"),
    Unheard("unheard"), Colours("colours"),
}

/** The sentences of [HomeStyle.Page], in their default order. */
enum class HomeSentence(override val key: String) : HomePart {
    LeftOff("left_off"), Words("words"), UsedToLove("used_to_love"), OneLeft("one_left"), ThisHour("this_hour"),
    Weekly("weekly"), Week("week"), YearAgo("year_ago"), Lists("lists"), Library("library"),
}

/**
 * The cards of [HomeStyle.Cards], in their default order. The first Home (`home_layout`) had nine of them under the same
 * keys, so an arrangement made there still counts.
 */
enum class HomeCard(override val key: String) : HomePart {
    LeftOff("left_off"), JumpBack("jump_back"), Glance("glance"), Week("week"), Favorite("favorite"), Tiles("tiles"),
    Today("today"), Favorites("favorites"), Recommended("recommended"), TimeMix("time_mix"), Weekly("weekly"),
    NewHere("new_here"), YearAgo("year_ago"), OneLeft("one_left"), Playlists("playlists"), DustOff("dust_off"),
}

/** How the cards are drawn (`home_cards_look`). */
enum class CardsLook(override val storageName: String) : StorageEnum {
    /** Every card has its own size, shape and colour. */
    Mixed("mixed"),
    /** Quiet cards one below the other, as on the first Home. */
    Classic("classic"),
    /** One line for each card, most on a screen. */
    Compact("compact");

    companion object { fun fromStorage(value: String?): CardsLook = enumFromStorage(value, Mixed) }
}

/** One row of a home screen's arrangement: a [part] and whether it is shown. */
data class HomePartState<T : HomePart>(val part: T, val visible: Boolean = true)

/**
 * The arrangement of a home screen, stored as `key:1,key:0` in display order. Unknown keys and repeats are dropped;
 * parts missing from the text (a later version added them) come last, shown.
 */
object HomeParts {
    fun <T : HomePart> default(all: List<T>): List<HomePartState<T>> = all.map { HomePartState(it) }

    fun <T : HomePart> parse(raw: String?, all: List<T>): List<HomePartState<T>> {
        val byKey = all.associateBy { it.key }
        val out = LinkedHashMap<T, HomePartState<T>>()
        raw.orEmpty().split(',').forEach { entry ->
            val part = byKey[entry.substringBefore(':').trim()] ?: return@forEach
            if (part !in out) out[part] = HomePartState(part, entry.substringAfter(':', "1").trim() != "0")
        }
        all.forEach { if (it !in out) out[it] = HomePartState(it) }
        return out.values.toList()
    }

    fun <T : HomePart> serialize(parts: List<HomePartState<T>>): String =
        parts.joinToString(",") { "${it.part.key}:${if (it.visible) 1 else 0}" }

    /**
     * What was hidden on the single Home of earlier versions (`home_layout`) stays hidden where a new part shows the
     * same thing. Only read until the new arrangement is stored.
     */
    fun <T : HomePart> fromLegacy(legacy: String?, all: List<T>): List<HomePartState<T>> {
        val hidden = legacy.orEmpty().split(',').filter { it.substringAfter(':', "1").trim() == "0" }
            .mapNotNullTo(HashSet()) { LEGACY[it.substringBefore(':').trim()] }.flatten()
        return all.map { HomePartState(it, it.key !in hidden) }
    }

    private val LEGACY = mapOf(
        "dust_off" to listOf(HomeShelf.Forgotten.key, HomeSentence.UsedToLove.key),
        "glance" to listOf(HomeSentence.Week.key),
        "time_mix" to listOf(HomeSentence.ThisHour.key),
        "weekly" to listOf(HomeSentence.Weekly.key),
        "tiles" to listOf(HomeSentence.Library.key),
    )
}

/** What makes a spine on the shelf wide (`home_spine_width`). */
enum class SpineWidth(override val storageName: String) : StorageEnum {
    Length("length"), Plays("plays"), Even("even");

    companion object { fun fromStorage(value: String?): SpineWidth = enumFromStorage(value, Length) }
}

/** An album the user put on their own shelf, by name: ids change when files are scanned again. */
data class AlbumRef(val name: String, val artist: String) {
    val key: String get() = AlbumGroup.albumKey(name, artist)

    companion object {
        private const val UNIT = '\u001F'
        private const val RECORD = '\u001E'

        fun parse(raw: String?): List<AlbumRef> = raw.orEmpty().split(RECORD).mapNotNull {
            if (UNIT !in it) null else AlbumRef(it.substringBefore(UNIT), it.substringAfter(UNIT))
        }.distinctBy { it.key }

        fun serialize(refs: List<AlbumRef>): String = refs.joinToString(RECORD.toString()) { "${it.name}$UNIT${it.artist}" }
    }
}

/** Everything the user decides about Home (KMP-only keys `home_*`, per device, not in backups). */
data class HomePrefs(
    /** Null until the user chose one; Home then offers the choice and shows [HomeStyle.Shelf] behind it. */
    val style: HomeStyle? = null,
    /** The [HomeStyle.OFFER] the user has answered; 0 = none that was noted. */
    val answeredOffer: Int = 0,
    val cards: List<HomePartState<HomeCard>> = HomeParts.default(HomeCard.entries),
    val cardsLook: CardsLook = CardsLook.Mixed,
    /** The cards below the first one change places every day. */
    val cardsDaily: Boolean = false,
    val shelves: List<HomePartState<HomeShelf>> = HomeParts.default(HomeShelf.entries),
    val sentences: List<HomePartState<HomeSentence>> = HomeParts.default(HomeSentence.entries),
    /** The shelf's own name; empty = the localized default. */
    val shelfName: String = "",
    /** Records lie on top of each other instead of standing side by side. Large text always lays them down. */
    val shelfLying: Boolean = false,
    val spineWidth: SpineWidth = SpineWidth.Length,
    /** Spines, blocks and plates take the colour of their cover; off = the colours of the app theme. */
    val spineCoverColours: Boolean = true,
    /** The page in large print. */
    val pageLarge: Boolean = false,
    /** The albums of [HomeShelf.Handpicked], in the user's order. */
    val handpicked: List<AlbumRef> = emptyList(),
    /** The words last chosen on the page; null = the default for this library. */
    val words: WordMix.Choice? = null,
    /** The day also shows what is usually played later. */
    val dayLater: Boolean = true,
    /** What each place of the jukebox holds, see [Jukebox]: the key of an album or of a mix; null = still empty. */
    val jukebox: List<String?> = emptyList(),
    val jukeboxTwenty: Boolean = false,
    /** The letter and number keys under the plates. */
    val jukeboxKeys: Boolean = true,
    /** The jukebox's own name; empty = the localized default. */
    val jukeboxName: String = "",
) {
    /** Home asks which style to use. */
    val asks: Boolean get() = style == null || answeredOffer < HomeStyle.OFFER
}
