package de.yurtemre.sonora.shared.jam

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The "pass the aux" handoff: who holds it, who may then add or control, and the additive wire field. */
class JamAuxTest {
    private fun jam(n: Int) = JamSong("T$n", "A", "B", 100_000)
    private fun host(settings: JamSettings = JamSettings(guestsCanAdd = false, guestsCanControl = false)) =
        JamHostState.initial(settings)
    private fun JamHostState.join(vararg ids: String) = ids.fold(this) { s, id -> s.apply(JamEvent.GuestJoined(id, "n$id")) }
    private fun JamHostState.act(a: HostAction) = apply(JamEvent.HostAction(a))
    private fun JamHostState.withQueue() = act(HostAction.SetQueue(listOf(jam(1), jam(2), jam(3)), 0)).act(HostAction.Play(0, 0))

    @Test fun nobodyHoldsTheAuxAtFirst() {
        val s = host().join("1")
        assertNull(s.state.auxGuestId)
        assertNull(s.auxHolder)
        assertFalse(s.mayAdd("1"))
        assertFalse(s.mayControl("1"))
    }

    @Test fun passingGivesAddAndControlEvenWhenSettingsForbidThem() {
        var s = host().join("1", "2").withQueue().act(HostAction.PassAux("1"))
        assertEquals("1", s.state.auxGuestId)
        assertEquals("1", s.auxHolder)
        assertTrue(s.mayAdd("1"))
        assertTrue(s.mayControl("1"))
        assertFalse(s.mayAdd("2"))
        assertFalse(s.mayControl("2"))

        s = s.apply(JamEvent.AddRequest("1", jam(9)))
        assertEquals(4, s.state.queue.size)
        s = s.apply(JamEvent.Control("1", JamAction.Next, 50))
        assertEquals(1, s.state.index)
        // Another guest is still refused.
        assertEquals(s, s.apply(JamEvent.Control("2", JamAction.Next, 60)))
        assertEquals(s, s.apply(JamEvent.AddRequest("2", jam(8))))
    }

    @Test fun takingBackRestoresTheSettings() {
        var s = host().join("1").withQueue().act(HostAction.PassAux("1")).act(HostAction.TakeAux)
        assertNull(s.state.auxGuestId)
        assertEquals(s, s.apply(JamEvent.Control("1", JamAction.Next, 5)))
        assertEquals(s, s.apply(JamEvent.AddRequest("1", jam(9))))
        // Taking back twice is a no-op.
        assertEquals(s, s.act(HostAction.TakeAux))
        // With the settings on, the guest keeps those rights.
        s = host(JamSettings(guestsCanAdd = true, guestsCanControl = true)).join("1").act(HostAction.PassAux("1")).act(HostAction.TakeAux)
        assertTrue(s.mayAdd("1"))
        assertTrue(s.mayControl("1"))
    }

    @Test fun passingToASecondGuestMovesTheAux() {
        val s = host().join("1", "2").act(HostAction.PassAux("1")).act(HostAction.PassAux("2"))
        assertEquals("2", s.state.auxGuestId)
        assertFalse(s.mayControl("1"))
        assertTrue(s.mayControl("2"))
    }

    @Test fun passingToTheHolderOrAStrangerChangesNothing() {
        val s = host().join("1").act(HostAction.PassAux("1"))
        assertEquals(s, s.act(HostAction.PassAux("1")))
        assertEquals(s, s.act(HostAction.PassAux("ghost")))
        val none = host().join("1")
        assertEquals(none, none.act(HostAction.PassAux("ghost")))
    }

    @Test fun aDroppedHolderKeepsTheAuxForItsReconnect() {
        var s = host().join("1").withQueue().act(HostAction.PassAux("1")).apply(JamEvent.GuestLeft("1"))
        assertNull(s.auxHolder) // not connected: nobody to show
        assertFalse(s.mayControl("1")) // and no request from it is accepted
        s = s.apply(JamEvent.GuestJoined("1", "back"))
        assertEquals("1", s.auxHolder)
        assertTrue(s.mayControl("1"))
    }

    @Test fun auxSurvivesHostQueueAndSettingsChanges() {
        val s = host().join("1").act(HostAction.PassAux("1"))
            .act(HostAction.SetSettings(JamSettings(guestsCanAdd = false, guestsCanControl = false)))
            .act(HostAction.SetQueue(listOf(jam(1)), 0))
            .act(HostAction.Next(10))
        assertEquals("1", s.state.auxGuestId)
    }

    @Test fun auxGuestIdIsAdditiveOnTheWire() {
        val state = host().join("1").act(HostAction.PassAux("1")).state
        val bytes = JamFrameCodec.encode(JamStateFrame(state))
        val decoded = (JamFrameCodec.decode(2, bytes.copyOfRange(JamFrameCodec.HEADER_SIZE, bytes.size)) as JamStateFrame).state
        assertEquals("1", decoded.auxGuestId)
        // A frame from a build that does not know the field decodes as nobody holding the aux.
        val old = """{"queue":[],"index":0,"playing":false,"positionMs":0,"hostTimeMs":0,"guestsCanAdd":true,"guestsCanControl":false}"""
        assertNull((JamFrameCodec.decode(2, old.encodeToByteArray()) as JamStateFrame).state.auxGuestId)
        // And fields a newer build adds are ignored by the codec (ignoreUnknownKeys).
        val future = """{"queue":[],"index":0,"playing":false,"positionMs":0,"hostTimeMs":0,"guestsCanAdd":true,"guestsCanControl":false,"auxGuestId":"x","somethingNew":1}"""
        assertEquals("x", (JamFrameCodec.decode(2, future.encodeToByteArray()) as JamStateFrame).state.auxGuestId)
    }
}
