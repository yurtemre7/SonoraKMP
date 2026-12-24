package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.metadata.TrackTitles.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Song titles decide whether a release is this album (D-135): wrong records are caught, loose spellings are not. */
class TrackTitlesTest {
    private val blue = listOf(
        "My Name Is Jonas", "No One Else", "The World Has Turned and Left Me Here", "Buddy Holly", "Undone – The Sweater Song",
        "Surf Wax America", "Say It Ain’t So", "In the Garage", "Holiday", "Only in Dreams",
    )
    private val green = listOf(
        "Don’t Let Go", "Photograph", "Hash Pipe", "Island in the Sun", "Crab",
        "Knock-Down Drag-Out", "Smile", "Simple Pages", "Glorious Day", "O Girlfriend",
    )

    private fun remote(titles: List<String>) = titles.mapIndexed { i, t -> MbTrack(1, i + 1, t) }
    private fun tagged(titles: List<String>) = titles.mapIndexed { i, t -> LocalTrack(i + 1L, t, 1, i + 1) }
    private fun untagged(titles: List<String>) = titles.mapIndexed { i, t -> LocalTrack(i + 1L, t, null, null) }
    private fun match(local: List<String>, release: List<String>) = AlbumLookup.matchTracks(tagged(local), remote(release))

    private fun assertVerified(local: List<String>, release: List<String>) {
        val m = assertIs<TrackMatch.Matched>(match(local, release), "$local")
        assertTrue(m.verified, "agreeing ${m.agreeing} of $local")
        assertEquals(MatchQuality.Strong, AlbumLookup.quality(MatchQuality.Strong, m))
    }

    private fun assertUnverified(local: List<String>, release: List<String>) {
        val m = assertIs<TrackMatch.Matched>(match(local, release), "$local")
        assertFalse(m.verified, "agreeing ${m.agreeing} of $local")
        assertEquals(MatchQuality.Good, AlbumLookup.quality(MatchQuality.Strong, m))
    }

    // Wrong records

    @Test fun anotherAlbumOfTheSameNameIsNoMatch() {
        val m = assertIs<TrackMatch.TitlesDiffer>(match(blue, green))
        assertEquals("Don’t Let Go", m.titles[1L]) // kept only for an explicit "apply anyway"
        assertEquals(MatchQuality.Weak, AlbumLookup.quality(MatchQuality.Strong, m))
        assertIs<TrackMatch.TitlesDiffer>(AlbumLookup.matchTracks(untagged(blue), remote(green)))
        assertIs<TrackMatch.TitlesDiffer>(match(List(10) { "Track ${it + 1}" }.toMutableList().also { it[3] = "Buddy Holly"; it[8] = "Holiday" }, green))
    }

    @Test fun anotherAlbumWithADifferentTrackCountIsNoMatchEither() {
        val m = assertIs<TrackMatch.TitlesDiffer>(match(blue.take(4), green))
        assertTrue(m.titles.isEmpty()) // nothing lines up, so there is nothing to apply
        assertIs<TrackMatch.TitlesDiffer>(match(blue + "Mykel and Carli", green))
    }

    @Test fun aTitleTrackNamedLikeTheArtistDoesNotHideAWrongRecord() {
        val files = listOf("Paranoid", "Iron Man", "Planet Caravan", "War Pigs").map { "Black Sabbath - $it" }
        assertIs<TrackMatch.TitlesDiffer>(match(files, listOf("Black Sabbath", "The Wizard", "N.I.B.", "Warning")))
    }

    @Test fun aSingleWithAnotherBSideIsNoMatch() {
        assertIs<TrackMatch.TitlesDiffer>(match(listOf("Buddy Holly", "Jamie"), listOf("Buddy Holly", "Holiday")))
    }

    // The right record, loosely tagged

    @Test fun spellingPunctuationAndFileNamesStillMatch() {
        assertVerified(blue, blue)
        assertVerified(
            listOf(
                "my name is jonas", "No-one Else", "The World Has Turned", "Budy Holly", "Undone",
                "Surf Wax America (Remastered)", "Say It Aint So", "In The Garage [2004 Remaster]", "09 - Holiday", "Weezer - Only In Dreams",
            ),
            blue,
        )
        assertVerified(listOf("Rock and Roll Is King", "Song II"), listOf("Rock & Roll Is King", "Song II"))
    }

    @Test fun turkishTitlesMatchWithoutTheirDiacritics() {
        assertVerified(listOf("Isigin Yansimasi", "GULPEMBE", "Dağlar Dağlar"), listOf("Işığın Yansıması", "Gülpembe", "Dağlar dağlar"))
        assertIs<TrackMatch.TitlesDiffer>(match(listOf("Gülpembe", "Dağlar Dağlar"), listOf("Arkadaşım Eşek", "Sarı Çizmeli Mehmet Ağa")))
    }

    @Test fun japaneseTitlesMatchAcrossKanaAndWidth() {
        assertVerified(listOf("ｻｸﾗ", "夜に駆ける", "夢"), listOf("さくら", "夜に駆ける (Album Version)", "夢"))
        assertIs<TrackMatch.TitlesDiffer>(match(listOf("夜に駆ける", "夢"), listOf("群青", "怪物")))
    }

    // Nothing to compare: still offered, but not as a sure match

    @Test fun placeholderTitlesAreNoEvidence() {
        val sets = listOf(
            List(10) { "Track ${(it + 1).toString().padStart(2, '0')}" },
            List(10) { "track_${it + 1}" }, List(10) { "AudioTrack ${it + 1}" }, List(10) { "${it + 1}" },
            List(10) { "" }, List(10) { "トラック${it + 1}" }, List(10) { "Parça ${it + 1}" }, List(10) { "Şarkı ${it + 1}" },
            List(10) { "Unknown" }, List(10) { "AUD-20190203-WA000$it" },
        )
        for (s in sets) assertUnverified(s, green)
    }

    @Test fun aRomanisedOrTranslatedTitleListIsNotCalledWrong() {
        assertUnverified(listOf("Yoru ni Kakeru", "Gunjou"), listOf("夜に駆ける", "群青"))
        assertUnverified(listOf("よるにかける", "ぐんじょう"), listOf("夢", "群青"))
        assertVerified(listOf("Yoru ni Kakeru", "HALZION", "Encore"), listOf("夜に駆ける", "HALZION", "Encore"))
    }

    @Test fun aFewDifferentTitlesAreOfferedButNotAsASureMatch() {
        val m = assertIs<TrackMatch.Matched>(match(blue.dropLast(1) + "Mykel and Carli", blue))
        assertFalse(m.verified)
        assertEquals(9, m.agreeing)
    }

    @Test fun mostlyPlaceholdersAreNotVerifiedByOneTitle() {
        assertUnverified(List(10) { if (it == 3) "Buddy Holly" else "Track ${it + 1}" }, blue)
    }

    // The right songs in another order

    @Test fun swappedSongsMeanAnotherOrder() {
        val swapped = blue.toMutableList().also { it[2] = blue[3]; it[3] = blue[2] }
        assertEquals(TrackMatch.OrderDiffers, match(swapped, blue))
        // Files without track numbers are listed by name, not in album order.
        assertEquals(TrackMatch.OrderDiffers, AlbumLookup.matchTracks(untagged(blue.map { "Weezer - $it" }.sorted()), remote(blue)))
        assertEquals(TrackMatch.OrderDiffers, match(listOf("Echoes II", "Echoes I"), listOf("Echoes I", "Echoes II")))
    }

    @Test fun repeatedTitlesAreNotASwap() {
        assertVerified(listOf("Intro", "Sun", "Sun (Reprise)", "Intro"), listOf("Intro", "Sun", "Sun (Reprise)", "Intro"))
        assertVerified(listOf("Sun", "Sun"), listOf("Sun", "Sun (Reprise)"))
    }

    @Test fun aMissingSongOnTheRightAlbumOnlyDiffersInCount() {
        val m = assertIs<TrackMatch.CountDiffers>(match(blue.take(8), blue))
        assertTrue(m.verified)
        assertEquals(MatchQuality.Strong, AlbumLookup.quality(MatchQuality.Strong, m)) // its cover is right
        val unknown = assertIs<TrackMatch.CountDiffers>(match(List(8) { "Track ${it + 1}" }, blue))
        assertEquals(MatchQuality.Good, AlbumLookup.quality(MatchQuality.Strong, unknown))
    }

    @Test fun withoutATrackListNothingIsStrong() {
        assertEquals(MatchQuality.Good, AlbumLookup.quality(MatchQuality.Strong, null))
        assertEquals(MatchQuality.Weak, AlbumLookup.quality(MatchQuality.Weak, match(blue, blue)))
    }

    // Single titles

    @Test fun verdicts() {
        fun v(a: String, b: String) = TrackTitles.compare(a, b)
        assertEquals(Verdict.Agree, v("1979", "1979"))
        assertEquals(Verdict.Agree, v("???", "???"))
        assertEquals(Verdict.Agree, v("桜", "桜 / Sakura"))
        assertEquals(Verdict.Agree, v("One More Time (feat. Romanthony)", "One More Time"))
        assertEquals(Verdict.Differ, v("Part 1", "Part 2"))
        assertEquals(Verdict.Differ, v("Shine On, Part II", "Shine On, Part III"))
        assertEquals(Verdict.Differ, v("Mother", "Another"))
        assertEquals(Verdict.Differ, v("Crab", "Scrabble"))
        assertEquals(Verdict.Differ, v("22", "Red"))
        assertEquals(Verdict.Unknown, v("Song", "[untitled]"))
        assertEquals(Verdict.Unknown, v("Kalinka", "Калинка"))
    }
}
