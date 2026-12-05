package de.yurtemre.sonora.ui.join

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JoinLinkTest {
    @Test
    fun roundTripsJam() {
        val link = JoinLink.Jam("192.168.1.20", 45123, "012345")
        assertEquals("sonora://jam?h=192.168.1.20&p=45123&c=012345", link.toUri())
        assertEquals(link, JoinLink.parse(link.toUri()))
    }

    @Test
    fun roundTripsDeviceSync() {
        val link = JoinLink.DeviceSync("10.0.0.7", 8080, "999999")
        assertEquals(link, JoinLink.parse(link.toUri()))
        assertEquals(JoinKind.DeviceSync, link.kind())
    }

    @Test
    fun keysMayComeInAnyOrder() {
        assertEquals(JoinLink.Jam("1.2.3.4", 5, "123456"), JoinLink.parse("sonora://jam?c=123456&p=5&h=1.2.3.4"))
    }

    @Test
    fun jamAcceptsHostnamesSyncOnlyIpv4() {
        assertTrue(JoinLink.parse("sonora://jam?h=phone.local&p=5000&c=123456") is JoinLink.Jam)
        assertNull(JoinLink.parse("sonora://sync?h=phone.local&p=5000&c=123456"))
    }

    @Test
    fun rejectsMalformed() {
        val bad = listOf(
            "", "sonora://", "sonora://jam", "sonora://jam?", "sonora://other?h=1.2.3.4&p=5&c=123456",
            "http://jam?h=1.2.3.4&p=5&c=123456", "SONORA://jam?h=1.2.3.4&p=5&c=123456",
            "sonora://jam?h=1.2.3.4&p=5", "sonora://jam?h=1.2.3.4&p=5&c=12345", "sonora://jam?h=1.2.3.4&p=5&c=1234567",
            "sonora://jam?h=1.2.3.4&p=5&c=12345a", "sonora://jam?h=1.2.3.4&p=0&c=123456",
            "sonora://jam?h=1.2.3.4&p=65536&c=123456", "sonora://jam?h=1.2.3.4&p=-1&c=123456",
            "sonora://jam?h=1.2.3.4&p=5&c=123456&x=1", "sonora://jam?h=1.2.3.4&h=1.2.3.5&c=123456",
            "sonora://jam?h=1.2.3.4&p=5&c=123456&", "sonora://jam?h=999.1.1.1&p=5&c=123456",
            "sonora://jam?h=0.0.0.0&p=5&c=123456", "sonora://jam?h=1.2.3.4:9&p=5&c=123456",
            "sonora://jam?h=a%2eb&p=5&c=123456", "sonora://jam?h=&p=5&c=123456",
            " sonora://jam?h=1.2.3.4&p=5&c=123456", "sonora://jam?h=1.2.3.4&p=5&c=123456\n",
            "sonora://jam?h=1.2.3.4&p=5&c=123456#frag", "sonora://jam?h=1.2.3.4&p=5&c=123456?x=1",
            "sonora://jam/?h=1.2.3.4&p=5&c=123456", "sonora://jam?h==1.2.3.4&p=5&c=123456",
        )
        for (text in bad) assertNull(JoinLink.parse(text), "should reject: $text")
    }

    @Test
    fun rejectsOversized() {
        val host = "a".repeat(JoinLink.MAX_LENGTH)
        assertNull(JoinLink.parse("sonora://jam?h=$host&p=5&c=123456"))
        assertNull(JoinLink.parse("x".repeat(100_000)))
    }
}
