package de.yurtemre.sonora.shared.model

import de.yurtemre.sonora.shared.model.SongMoment.Kind
import kotlin.test.Test
import kotlin.test.assertEquals

class DropMarksTest {
    private val found = listOf(SongMoment(60_000, Kind.Rise), SongMoment(100_000, Kind.Maybe), SongMoment(200_000, Kind.Break))

    private fun DropMarks.kinds() = applyTo(found).map { it.positionMs to it.kind }

    @Test fun yesNoAndAnotherPlaceAnswerTheQuestion() {
        assertEquals(found, DropMarks().applyTo(found))
        val yes = DropMarks().withDrop(100_000)
        assertEquals(listOf(60_000L to Kind.Rise, 100_000L to Kind.Drop, 200_000L to Kind.Break), yes.kinds())
        val no = listOf(60_000L to Kind.Rise, 100_000L to Kind.Rise, 200_000L to Kind.Break)
        assertEquals(no, DropMarks().withoutDrop(100_000).kinds())
        assertEquals(no + (250_000L to Kind.Drop), DropMarks().withDrop(250_000).kinds())
    }

    @Test fun markingCloseByMovesTheDropAndTheLastWordCounts() {
        assertEquals(DropMarks(listOf(103_000)), DropMarks().withDrop(100_000).withDrop(103_000))
        assertEquals(DropMarks(emptyList(), listOf(100_000)), DropMarks().withDrop(100_000).withoutDrop(100_000))
        assertEquals(DropMarks(listOf(100_000)), DropMarks().withoutDrop(100_000).withDrop(100_000))
        assertEquals(DropMarks(listOf(50_000, 100_000)), DropMarks().withDrop(100_000).withDrop(50_000))
    }

    @Test fun encodesAndSkipsWhatItDoesNotKnow() {
        val marks = DropMarks(listOf(5, 7_000), listOf(90_000))
        assertEquals(marks, DropMarks.decode(marks.encode()))
        assertEquals(DropMarks(listOf(5)), DropMarks.decode("d5,z9,dx,,"))
        assertEquals(DropMarks(), DropMarks.decode(""))
    }

    @Test fun theIntroAndOutroStandForTheChangeTheyBelongToButNotForADrop() {
        val moments = listOf(SongMoment(20_000, Kind.Rise), SongMoment(60_000, Kind.Break), SongMoment(180_000, Kind.Drop))
        fun ends(marks: DropMarks, intro: Long?, outro: Long?) = marks.withEnds(moments, intro, outro).map { it.positionMs to it.kind }
        val rest = listOf(60_000L to Kind.Break, 180_000L to Kind.Drop)
        assertEquals(listOf(20_000L to Kind.Intro) + rest + (180_000L to Kind.Outro), ends(DropMarks(), 22_000, 178_000))
        assertEquals(moments.map { it.positionMs to it.kind }, ends(DropMarks(), null, null))
        // What the user said counts more, to the second.
        assertEquals(listOf(21_000L to Kind.Intro) + rest, ends(DropMarks().withIntroEnd(21_000).withOutroStart(null), 40_000, 178_000))
        val marks = DropMarks(listOf(5)).withIntroEnd(21_000).withOutroStart(null)
        assertEquals(marks, DropMarks.decode(marks.encode()))
        assertEquals(marks, marks.sanitized())
        assertEquals(listOf(5L, 90_000L), marks.withDrop(90_000).drops)
        assertEquals(21_000, marks.withDrop(90_000).introEnd)
    }

    @Test fun whatLeadsStraightIntoADropIsNoIntro() {
        fun ends(marks: DropMarks, vararg moments: SongMoment) = marks.withEnds(moments.toList(), 34_000, null).map { it.positionMs to it.kind }
        val drop = SongMoment(35_000, Kind.Drop)
        assertEquals(listOf(35_000L to Kind.Drop), ends(DropMarks(), drop))
        assertEquals(listOf(35_000L to Kind.Maybe), ends(DropMarks(), drop.copy(kind = Kind.Maybe)))
        // An intro before the build-up is one.
        assertEquals(listOf(18_000L to Kind.Intro, 35_000L to Kind.Drop), ends(DropMarks(), SongMoment(18_000, Kind.Rise), drop))
        // The user knows better.
        assertEquals(listOf(34_000L to Kind.Intro, 35_000L to Kind.Drop), ends(DropMarks().withIntroEnd(34_000), drop))
    }
}
