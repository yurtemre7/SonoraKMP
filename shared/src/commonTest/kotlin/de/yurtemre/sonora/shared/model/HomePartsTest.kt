package de.yurtemre.sonora.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomePartsTest {
    private val all = HomeSentence.entries

    @Test fun missingTextGivesEverythingInDefaultOrder() {
        for (raw in listOf(null, "", "garbage")) assertEquals(HomeParts.default(all), HomeParts.parse(raw, all))
    }

    @Test fun storesOrderAndVisibility() {
        val parts = HomeParts.default(all).reversed().mapIndexed { i, s -> s.copy(visible = i % 3 != 0) }
        assertEquals(parts, HomeParts.parse(HomeParts.serialize(parts), all))
    }

    @Test fun dropsUnknownAndRepeatedKeysAndAppendsNewParts() {
        val parts = HomeParts.parse("weekly:0,nope:1,weekly:1,week:1", all)
        assertEquals(listOf(HomeSentence.Weekly, HomeSentence.Week), parts.take(2).map { it.part })
        assertEquals(false, parts.first().visible)
        assertEquals(all.toSet(), parts.map { it.part }.toSet())
        assertEquals(all.size, parts.size)
    }

    @Test fun whatWasHiddenOnTheOldHomeStaysHidden() {
        val old = "jump_back:1,dust_off:0,glance:0,tiles:1"
        assertEquals(setOf(HomeSentence.UsedToLove, HomeSentence.Week), HomeParts.fromLegacy(old, all).filterNot { it.visible }.map { it.part }.toSet())
        assertEquals(listOf(HomeShelf.Forgotten), HomeParts.fromLegacy(old, HomeShelf.entries).filterNot { it.visible }.map { it.part })
        assertTrue(HomeParts.fromLegacy(null, all).all { it.visible })
    }

    @Test fun albumRefsKeepNamesWithPunctuation() {
        val refs = listOf(AlbumRef("A, B: C|D", "X; Y"), AlbumRef("夜の港", "青木渚"))
        assertEquals(refs, AlbumRef.parse(AlbumRef.serialize(refs)))
        assertEquals(emptyList(), AlbumRef.parse(null))
        assertEquals(1, AlbumRef.parse(AlbumRef.serialize(refs.take(1) + refs.take(1))).size)
    }
}
