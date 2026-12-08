package de.yurtemre.sonora.shared.audio.output

import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutputProfilesTest {
    private val speaker = OutputDevice(2, "Pixel 8", OutputKind.Speaker)
    private val bt = OutputDevice(8, "WH-1000XM5", OutputKind.Bluetooth)
    private val wired = OutputDevice(3, "", OutputKind.Wired)

    @Test fun keyIsTypePlusTrimmedName() {
        assertEquals("8|WH-1000XM5", OutputDevice(8, " WH-1000XM5 ", OutputKind.Bluetooth).key)
        assertEquals("3|", wired.key)
    }

    @Test fun externalOutputBeatsBuiltInSpeaker() {
        assertEquals(bt, OutputProfiles.primary(listOf(speaker, bt)))
        assertEquals(wired, OutputProfiles.primary(listOf(speaker, wired)))
        assertNull(OutputProfiles.primary(emptyList()))
    }

    @Test fun tieKeepsFirstReportedDevice() {
        val other = OutputDevice(8, "Other", OutputKind.Bluetooth)
        assertEquals(bt, OutputProfiles.primary(listOf(bt, other)))
    }

    @Test fun matchesOnlyEnabledProfileOfPrimary() {
        val p = OutputProfile(bt.key, crossfeed = CrossfeedStrength.High)
        val state = OutputProfilesState(profiles = listOf(p, OutputProfile(speaker.key)))
        assertEquals(p, OutputProfiles.match(listOf(speaker, bt), state))
        assertNull(OutputProfiles.match(listOf(speaker, bt), OutputProfilesState(listOf(p.copy(enabled = false)))))
        // The speaker has a profile but the wired headphones win and have none.
        assertNull(OutputProfiles.match(listOf(speaker, wired), state))
        assertNull(OutputProfiles.match(emptyList(), state))
    }

    @Test fun noProfileRestoresGlobals() {
        val g = AppSettings(parametricEqEnabled = true, parametricEqProfile = "Preamp: -3 dB", crossfeedStrength = CrossfeedStrength.Low)
        val r = OutputProfiles.resolve(g, null)
        assertEquals(g, r.settings)
        assertEquals(0.0, r.preampDb)
        assertEquals(1.0, r.volumeCap)
    }

    @Test fun profileOverlaysSettings() {
        val g = AppSettings(parametricEqEnabled = false, parametricEqProfile = "global", crossfeedHeadphonesOnly = true)
        val p = OutputProfile("k", eqEnabled = true, eqProfile = null, crossfeed = CrossfeedStrength.Medium, preampDb = 2.5, volumeCap = 0.6)
        val r = OutputProfiles.resolve(g, p)
        assertTrue(r.settings.parametricEqEnabled)
        assertEquals("global", r.settings.parametricEqProfile) // null keeps the global text
        assertEquals(CrossfeedStrength.Medium, r.settings.crossfeedStrength)
        assertEquals(false, r.settings.crossfeedHeadphonesOnly)
        assertEquals(2.5, r.preampDb)
        assertEquals(0.6, r.volumeCap)
        assertEquals("own", OutputProfiles.resolve(g, p.copy(eqProfile = "own")).settings.parametricEqProfile)
    }

    @Test fun globalPreampFlowsThroughAndProfileOverrides() {
        val g = AppSettings(replayGainPreampDb = 3.5)
        assertEquals(3.5, OutputProfiles.resolve(g, null).preampDb)
        assertEquals(3.5, OutputProfiles.resolve(g, OutputProfile("k")).preampDb) // null inherits
        assertEquals(-2.0, OutputProfiles.resolve(g, OutputProfile("k", preampDb = -2.0)).preampDb)
        assertEquals(0.0, OutputProfiles.resolve(g, OutputProfile("k", preampDb = 0.0)).preampDb) // explicit 0 overrides
    }

    @Test fun valuesAreClamped() {
        val r = OutputProfiles.resolve(AppSettings(), OutputProfile("k", preampDb = 99.0, volumeCap = 0.0))
        assertEquals(12.0, r.preampDb)
        assertEquals(0.1, r.volumeCap)
        assertEquals(0.0, OutputProfiles.clampPreamp(Double.NaN))
        assertEquals(1.0, OutputProfiles.clampCap(Double.POSITIVE_INFINITY))
    }

    @Test fun fromSettingsCapturesCurrentSound() {
        val g = AppSettings(parametricEqEnabled = true, parametricEqProfile = "txt", crossfeedStrength = CrossfeedStrength.High)
        val p = OutputProfiles.fromSettings("k", g)
        assertEquals(OutputProfile("k", eqEnabled = true, eqProfile = "txt", crossfeed = CrossfeedStrength.High), p)
    }

    @Test fun rememberUpdatesAndCaps() {
        val first = OutputProfiles.remember(emptyList(), listOf(speaker, bt), 100)
        assertEquals(2, first.size)
        val again = OutputProfiles.remember(first, listOf(bt), 200)
        assertEquals(200, again.first { it.key == bt.key }.lastSeenMs)
        assertEquals(100, again.first { it.key == speaker.key }.lastSeenMs)
        assertEquals(bt.key, again.first().key)
        val many = (1..50).map { OutputDevice(8, "d$it", OutputKind.Bluetooth) }
        assertEquals(OutputProfiles.MAX_KNOWN, OutputProfiles.remember(emptyList(), many, 1).size)
        assertEquals(first, OutputProfiles.remember(first, emptyList(), 5))
    }

    @Test fun upsertReplacesSameKey() {
        val s = OutputProfiles.upsert(OutputProfilesState(), OutputProfile("a", preampDb = 1.0))
        val s2 = OutputProfiles.upsert(s, OutputProfile("a", preampDb = 2.0))
        assertEquals(1, s2.profiles.size)
        assertEquals(2.0, s2.profileFor("a")?.preampDb)
    }

    @Test fun jsonRoundTripAndCorruption() {
        val s = OutputProfilesState(
            listOf(OutputProfile("8|X", eqEnabled = true, eqProfile = "Preamp: -1 dB", crossfeed = CrossfeedStrength.Low, preampDb = -1.5, volumeCap = 0.7)),
            listOf(KnownOutput("8|X", 8, "X", 5)),
        )
        assertEquals(s, OutputProfiles.decode(OutputProfiles.encode(s)))
        assertEquals(OutputProfilesState(), OutputProfiles.decode("{not json"))
        assertEquals(OutputProfilesState(), OutputProfiles.decode(null))
        assertEquals(OutputProfilesState(), OutputProfiles.decode("{}"))
    }

    @Test fun decodeDeduplicatesBuiltinSpeakerSafeKeepingNewestAndEnabledProfile() {
        val legacy = OutputProfilesState(
            profiles = listOf(
                OutputProfile("2|Pixel 10 Pro", enabled = false, preampDb = 1.0),
                OutputProfile(
                    "24|Pixel 10 Pro",
                    enabled = true,
                    eqEnabled = true,
                    crossfeed = CrossfeedStrength.Medium,
                    preampDb = -4.0,
                    volumeCap = 0.8,
                ),
            ),
            known = listOf(
                KnownOutput("2|Pixel 10 Pro", OutputProfiles.TYPE_BUILTIN_SPEAKER, "Pixel 10 Pro", 100),
                KnownOutput("8|WH-1000XM5", 8, "WH-1000XM5", 150),
                KnownOutput("24|Pixel 10 Pro", OutputProfiles.TYPE_BUILTIN_SPEAKER_SAFE, "Pixel 10 Pro", 250),
            ),
        )
        val decoded = OutputProfiles.decode(OutputProfiles.encode(legacy))
        assertEquals(
            listOf(
                KnownOutput("2|Pixel 10 Pro", OutputProfiles.TYPE_BUILTIN_SPEAKER, "Pixel 10 Pro", 250),
                KnownOutput("8|WH-1000XM5", 8, "WH-1000XM5", 150),
            ),
            decoded.known,
        )
        assertEquals(
            listOf(
                OutputProfile(
                    "2|Pixel 10 Pro",
                    enabled = true,
                    eqEnabled = true,
                    crossfeed = CrossfeedStrength.Medium,
                    preampDb = -4.0,
                    volumeCap = 0.8,
                ),
            ),
            decoded.profiles,
        )
    }

    @Test fun decodeMigratesStandaloneSafeSpeakerAndPrefersCanonicalOnEnabledTie() {
        val standalone = OutputProfilesState(
            profiles = listOf(OutputProfile("24|Pixel 10 Pro", enabled = true, preampDb = -9.0)),
            known = listOf(KnownOutput("24|Pixel 10 Pro", OutputProfiles.TYPE_BUILTIN_SPEAKER_SAFE, "Pixel 10 Pro", 500)),
        )
        val migrated = OutputProfiles.decode(OutputProfiles.encode(standalone))
        assertEquals(
            listOf(KnownOutput("2|Pixel 10 Pro", OutputProfiles.TYPE_BUILTIN_SPEAKER, "Pixel 10 Pro", 500)),
            migrated.known,
        )
        assertEquals(
            listOf(OutputProfile("2|Pixel 10 Pro", enabled = true, preampDb = -9.0)),
            migrated.profiles,
        )

        val bothEnabled = OutputProfilesState(
            profiles = listOf(
                OutputProfile("24|Pixel 10 Pro", enabled = true, preampDb = -3.0),
                OutputProfile("2|Pixel 10 Pro", enabled = true, preampDb = -10.0),
            ),
            known = listOf(
                KnownOutput("2|Pixel 10 Pro", OutputProfiles.TYPE_BUILTIN_SPEAKER, "Pixel 10 Pro", 300),
                KnownOutput("24|Pixel 10 Pro", OutputProfiles.TYPE_BUILTIN_SPEAKER_SAFE, "Pixel 10 Pro", 200),
            ),
        )
        val resolved = OutputProfiles.decode(OutputProfiles.encode(bothEnabled))
        assertEquals(1, resolved.profiles.size)
        assertEquals(-10.0, resolved.profileFor("2|Pixel 10 Pro")?.preampDb)
        assertEquals(300, resolved.known.single().lastSeenMs)
    }

    @Test fun rememberDeduplicatesBuiltinSpeakerSafe() {
        val safeSpeaker = OutputDevice(OutputProfiles.TYPE_BUILTIN_SPEAKER_SAFE, "Pixel 8", OutputKind.Speaker)
        val remembered = OutputProfiles.remember(emptyList(), listOf(speaker, safeSpeaker), 42)
        assertEquals(
            listOf(KnownOutput("2|Pixel 8", OutputProfiles.TYPE_BUILTIN_SPEAKER, "Pixel 8", 42)),
            remembered,
        )
    }

    @Test fun matchMatchesMigratedSpeakerProfileForSafeSpeakerDevice() {
        val safeSpeaker = OutputDevice(OutputProfiles.TYPE_BUILTIN_SPEAKER_SAFE, "Pixel 10 Pro", OutputKind.Speaker)
        assertEquals("2|Pixel 10 Pro", safeSpeaker.key)
        assertEquals("2|Pixel 10 Pro", OutputProfiles.keyOf(OutputProfiles.TYPE_BUILTIN_SPEAKER_SAFE, " Pixel 10 Pro "))

        val profile = OutputProfile("2|Pixel 10 Pro", enabled = true, preampDb = -6.0)
        val state = OutputProfilesState(profiles = listOf(profile))
        assertEquals(profile, OutputProfiles.match(listOf(safeSpeaker), state))
    }
}
