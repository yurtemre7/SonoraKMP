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
}
