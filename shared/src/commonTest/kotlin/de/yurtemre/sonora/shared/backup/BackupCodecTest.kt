package de.yurtemre.sonora.shared.backup

import de.yurtemre.sonora.shared.audio.SpeedPresets
import de.yurtemre.sonora.shared.model.DropMarks
import de.yurtemre.sonora.shared.model.MfxPreset
import de.yurtemre.sonora.shared.model.SongEffects
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.SlotPlays
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupCodecTest {
    private fun minimal(extra: String = "") =
        """{"format":"sonora-backup","version":1,"createdAt":"2026-03-07T12:34:56.789Z"$extra}"""

    @Test fun flutterFixtureParsesMapsAndReEncodes() { flutterFixtureParses(); flutterFixtureLegacyMapping(); legacyMappings(); flutterFixtureReEncodesStably() }

    private fun flutterFixtureParses() {
        val doc = BackupCodec.parse(FLUTTER_1_28_1_BACKUP)
        assertEquals(1_794_166_927_123L, doc.createdAtMs)
        assertEquals("1.28.1+128", doc.appVersion)
        assertEquals(listOf(1000012L, 1000013L, 1000420L, 1000777L), doc.songs.keys.toList())
        assertEquals(SettingValue.Int(4294198070), doc.settings["default_theme_color"])
        assertEquals(SettingValue.Decimal(1.0), doc.settings["speed"])
        assertEquals(SettingValue.StrList(listOf("0.0", "1.5", "-2.0", "0.5", "3.0")), doc.settings["mfx_customEqGains"])
        assertEquals(2, doc.playlists!!.size)
        assertNull(doc.playlists!![0].description)
        assertEquals(mapOf(1000420L to 1730999999000L, 1000777L to null), doc.favoriteSongs)
        assertEquals(31L, doc.stats!!.songPlayCounts[1000012])
        assertEquals(mapOf(0L to 5L, 1L to 8L, 5L to 20L), doc.stats!!.weeklyPlayCounts)
    }

    private fun flutterFixtureLegacyMapping() {
        val stored = SettingsWhitelist.fromBackup(BackupCodec.parse(FLUTTER_1_28_1_BACKUP).settings)
        assertEquals(SettingValue.Str("system"), stored["theme_color_source"])
        assertEquals(SettingValue.Str("slowed"), stored["mfx_preset_name"])
        assertEquals(SettingValue.Str("[0.0,1.5,-2.0,0.5,3.0]"), stored["mfx_customEqGains"])
        for (k in SettingsWhitelist.importOnlyKeys) assertFalse(k in stored, k)
        assertEquals(SettingValue.Bool(true), stored["use_material_you"])
    }

    private fun legacyMappings() {
        fun src(vararg p: Pair<String, Boolean>) = SettingsWhitelist.legacyColorSource(p.associate { it.first to SettingValue.Bool(it.second) })
        assertNull(src())
        assertEquals("album_art", src("use_material_you" to false))
        assertEquals("custom", src("use_dynamic_theme" to false, "use_material_you" to false))
        val explicit = SettingsWhitelist.fromBackup(mapOf("theme_color_source" to SettingValue.Str("afterglow"), "use_material_you" to SettingValue.Bool(true)))
        assertEquals(SettingValue.Str("afterglow"), explicit["theme_color_source"])
        fun preset(vararg on: String) = SettingsWhitelist.legacyPreset(on.associateWith { SettingValue.Bool(true) })?.storageName
        assertEquals("superSlowed", preset("mfx_isNightcore", "mfx_isSuperSlowed", "mfx_isSlowed"))
        assertEquals("slowed", preset("mfx_isSlowed", "mfx_isSuperSpedUp"))
        assertEquals("superSpedUp", preset("mfx_isSpedUp", "mfx_isSuperSpedUp"))
        assertEquals("nightcore", preset("mfx_isNightcore"))
        assertEquals("spedUp110", SettingsWhitelist.legacyPreset(mapOf("mfx_preset" to SettingValue.Decimal(1.1)))?.storageName)
        val named = SettingsWhitelist.fromBackup(mapOf("mfx_preset_name" to SettingValue.Str("nightcore"), "mfx_isSlowed" to SettingValue.Bool(true)))
        assertEquals(SettingValue.Str("nightcore"), named["mfx_preset_name"])
    }

    @Test fun validationAndExport() { bomAndUtf8(); errorKinds(); lenientWhereFlutterIsLenient(); exportValidatesUnderFlutterRulesAndRoundTrips(); exportEmptyLibrary() }

    private fun bomAndUtf8() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + minimal().encodeToByteArray()
        assertEquals(minimal(), BackupCodec.decodeFile(bytes))
        BackupCodec.parse("\uFEFF" + minimal())
        assertFailsWith<BackupError.InvalidJson> { BackupCodec.decodeFile(byteArrayOf(0x7B, 0xC3.toByte(), 0x28)) }
    }

    private fun errorKinds() {
        assertFailsWith<BackupError.InvalidJson> { BackupCodec.parse("{not json") }
        assertFailsWith<BackupError.NotABackup> { BackupCodec.parse("[]") }
        assertFailsWith<BackupError.NotABackup> { BackupCodec.parse("""{"format":"other","version":1}""") }
        assertFailsWith<BackupError.UnsupportedVersion> { BackupCodec.parse("""{"format":"sonora-backup","version":2}""") }
        assertFailsWith<BackupError.UnsupportedVersion> { BackupCodec.parse("""{"format":"sonora-backup","version":"1"}""") }
        assertFailsWith<BackupError.UnsupportedVersion> { BackupCodec.parse("""{"format":"sonora-backup","version":1.5}""") }
        assertFailsWith<BackupError.UnsupportedVersion> { BackupCodec.parse("""{"format":"sonora-backup"}""") }
        val malformed = listOf(
            """{"format":"sonora-backup","version":1,"createdAt":"yesterday"}""",
            """{"format":"sonora-backup","version":1}""",
            minimal(""","songs":{}"""),
            minimal(""","songs":[{"id":"1","path":"","title":"","artist":"","album":"","durationMs":0}]"""),
            minimal(""","songs":[{"id":1,"path":"","title":"","artist":"","album":"","durationMs":1.5}]"""),
            minimal(""","songs":[{"id":1,"title":"","artist":"","album":"","durationMs":0}]"""),
            minimal(""","settings":[]"""),
            minimal(""","settings":{"amoled_dark":1}"""),
            minimal(""","settings":{"default_start_page":1.0}"""),
            minimal(""","settings":{"theme_mode":true}"""),
            minimal(""","settings":{"volume":"1"}"""),
            minimal(""","settings":{"mfx_customEqGains":[1.0]}"""),
            minimal(""","playlists":[{"id":1,"name":"a","songIds":[]}]"""),
            minimal(""","playlists":[{"id":"p","name":"a","description":3,"songIds":[]}]"""),
            minimal(""","playlists":[{"id":"p","name":"a"}]"""),
            minimal(""","favorites":{"songs":[{"id":1,"favoriteDateMs":"x"}]}"""),
            minimal(""","favorites":{"albums":{"a":true}}"""),
            minimal(""","stats":{"first_played_date":5}"""),
            minimal(""","stats":{"song_play_counts":{"abc":1}}"""),
            minimal(""","stats":{"complete_song_listens":"2"}"""),
        )
        for (m in malformed) assertFailsWith<BackupError.Malformed>(m) { BackupCodec.parse(m) }
    }

    private fun lenientWhereFlutterIsLenient() {
        val doc = BackupCodec.parse(minimal(""","settings":{"unknown_key":1,"theme_mode":null,"volume":1},"songs":null,"stats":{"first_played_song_id":null}"""))
        assertEquals(mapOf<String, SettingValue>("volume" to SettingValue.Decimal(1.0)), doc.settings)
        assertTrue(doc.songs.isEmpty())
        assertEquals(-1, doc.stats!!.firstPlayedSongId)
        assertNull(doc.playlists); assertNull(doc.favoriteSongs)
        assertFalse(BackupCodec.parse(minimal()).hasSettings)
        assertEquals(1_000L, BackupCodec.parseDate("1970-01-01T00:00:01"))
    }

    @Test fun smartShuffleIsInBackupWhitelist() {
        val on = mapOf("smart_shuffle" to SettingValue.Bool(true))
        assertEquals(on, SettingsWhitelist.toBackup(on))
        assertEquals(on, SettingsWhitelist.fromBackup(on))
        assertTrue("smart_shuffle" in SettingsWhitelist.exportKeys && "smart_shuffle" in SettingsWhitelist.parseKeys)
        val wrong = mapOf("smart_shuffle" to SettingValue.Str("yes"))
        assertTrue(SettingsWhitelist.toBackup(wrong).isEmpty())
        assertTrue(SettingsWhitelist.fromBackup(wrong).isEmpty())
    }

    @Test fun startOnHomeIsInBackupWhitelist() {
        val on = mapOf("start_on_home" to SettingValue.Bool(true))
        assertEquals(on, SettingsWhitelist.toBackup(on))
        assertEquals(on, SettingsWhitelist.fromBackup(on))
        assertTrue("start_on_home" in SettingsWhitelist.exportKeys && "start_on_home" in SettingsWhitelist.parseKeys)
        val wrong = mapOf("start_on_home" to SettingValue.Str("yes"))
        assertTrue(SettingsWhitelist.toBackup(wrong).isEmpty())
        assertTrue(SettingsWhitelist.fromBackup(wrong).isEmpty())
    }

    @Test fun oldBackupWithListenBrainzKeysStillRestores() {
        // ListenBrainz was removed (D-107). Its switches were never exported, but a hand-edited or foreign backup may
        // carry such keys: they are unknown now and must be ignored, not fail the restore.
        val doc = BackupCodec.parse(minimal(""","settings":{"online_feature_listenbrainz":true,"listenbrainz_user":"x","volume":1}"""))
        assertEquals(mapOf<String, SettingValue>("volume" to SettingValue.Decimal(1.0)), doc.settings)
        val keys = mapOf("online_feature_listenbrainz" to SettingValue.Bool(true), "volume" to SettingValue.Decimal(1.0))
        assertEquals(mapOf<String, SettingValue>("volume" to SettingValue.Decimal(1.0)), SettingsWhitelist.fromBackup(keys))
    }

    @Test fun jamWarmDiscoveryIsNotBackedUp() {
        val warm = mapOf("jam_warm_discovery" to SettingValue.Bool(false))
        assertTrue(SettingsWhitelist.toBackup(warm).isEmpty())
        assertTrue(SettingsWhitelist.fromBackup(warm).isEmpty())
    }

    @Test fun jamSpeakerDelayIsNotBackedUp() {
        // Per device (it depends on this phone's speaker or headphones): never exported, never restored.
        val delay = mapOf("jam_speaker_delay_ms" to SettingValue.Int(200L))
        assertTrue(SettingsWhitelist.toBackup(delay).isEmpty())
        assertTrue(SettingsWhitelist.fromBackup(delay).isEmpty())
    }

    private fun song(id: Long, fav: Boolean = false) = Song(
        id = id, title = "T$id", artist = "A", album = "B", durationMs = 1000L * id,
        filePath = "/m/$id.mp3", isFavorite = fav, favoriteDateMs = if (fav) 77L else null,
    )

    private fun exportValidatesUnderFlutterRulesAndRoundTrips() {
        val library = listOf(song(1), song(2, fav = true), song(3), song(4))
        val stored = mapOf(
            "theme_color_source" to SettingValue.Str("afterglow"),
            "use_material_you" to SettingValue.Bool(false),
            "use_dynamic_theme" to SettingValue.Bool(true),
            "default_theme_color" to SettingValue.Int(0xFFE5573B),
            "volume" to SettingValue.Decimal(1.0),
            "mfx_preset_name" to SettingValue.Str("slowed"),
            "mfx_customEqGains" to SettingValue.Str("[0.0,1.5,-2]"),
            "scan_folder_path" to SettingValue.Str("/secret"),
            "amoled_dark" to SettingValue.Int(1),
        )
        val doc = BackupCodec.buildExport(
            library = library,
            playlists = listOf(Playlist("p1", "Mix", listOf(3, 99, 1), coverPath = "/c.jpg")),
            favoriteAlbums = mapOf("b|||a" to 5L), favoriteArtists = emptyMap(),
            stats = StatsSnapshot(
                songs = mapOf(4L to SongStats(plays = 2, lastPlayedAtMs = 9), 99L to SongStats(plays = 1)),
                weekdayCounts = mapOf(3 to 2), firstPlayedSongId = 99,
            ),
            storedSettings = stored, appVersion = "1.29.0+512", nowMs = 1_762_630_927_000,
        )
        assertEquals(listOf(3L, 1L, 2L, 4L), doc.songs.keys.toList())
        assertEquals(listOf(3L, 1L), doc.playlists!!.single().songIds)
        assertEquals(-1, doc.stats!!.firstPlayedSongId)
        val json = BackupCodec.encode(doc)
        assertTrue(json.startsWith("{\n  \"format\": \"sonora-backup\",\n  \"version\": 1,\n  \"createdAt\": \"2025-11-08T19:42:07.000Z\""), json)
        assertTrue("\"volume\": 1.0" in json)

        // Flutter rules: every Flutter whitelist key present has Flutter's type; unknown keys are ignored.
        val settings = Json.parseToJsonElement(json).jsonObject["settings"] as JsonObject
        assertFalse("scan_folder_path" in settings); assertFalse("amoled_dark" in settings)
        val reparsed = BackupCodec.parse(json)
        for ((k, v) in reparsed.settings) {
            SettingsWhitelist.flutterKeys[k]?.let { assertTrue(v.matches(it), k) }
        }
        assertEquals(SettingValue.StrList(listOf("0.0", "1.5", "-2.0")), reparsed.settings["mfx_customEqGains"])
        assertEquals(doc, reparsed)
        assertEquals(json, BackupCodec.encode(reparsed))
        assertEquals("[0.0,1.5,-2.0]", (SettingsWhitelist.fromBackup(reparsed.settings)["mfx_customEqGains"] as SettingValue.Str).value)
    }

    @Test fun slotCountsSurviveBackupRoundTrip() {
        val slots = SlotPlays(morning = 3, afternoon = 1, evening = 4, night = 2)
        val doc = BackupCodec.buildExport(
            library = listOf(song(1), song(2)), playlists = emptyList(),
            favoriteAlbums = emptyMap(), favoriteArtists = emptyMap(),
            stats = StatsSnapshot(
                songs = mapOf(
                    1L to SongStats(plays = 10, lastPlayedAtMs = 5, slotPlays = slots),
                    2L to SongStats(plays = 1),
                    99L to SongStats(plays = 1, slotPlays = SlotPlays(night = 1)),
                ),
            ),
            storedSettings = emptyMap(), appVersion = "1.0+1", nowMs = 1_762_630_927_000,
        )
        val json = BackupCodec.encode(doc)
        assertTrue("\"song_slot_plays\"" in json, json)
        val parsed = BackupCodec.parse(json)
        assertEquals(mapOf(1L to slots), parsed.stats!!.songSlotPlays)
        val restored = parsed.stats!!.remap(mapOf(1L to 7L, 2L to 8L)).toSnapshot()
        assertEquals(slots, restored.songs.getValue(7L).slotPlays)
        assertEquals(SlotPlays(), restored.songs.getValue(8L).slotPlays)
        assertEquals(json, BackupCodec.encode(parsed))
    }

    @Test fun backupsWithoutSlotCountsStayUnchanged() {
        val doc = BackupCodec.buildExport(
            library = listOf(song(1)), playlists = emptyList(),
            favoriteAlbums = emptyMap(), favoriteArtists = emptyMap(),
            stats = StatsSnapshot(songs = mapOf(1L to SongStats(plays = 2))),
            storedSettings = emptyMap(), appVersion = "1.0+1", nowMs = 0,
        )
        assertFalse("song_slot_plays" in BackupCodec.encode(doc))
        assertTrue(BackupCodec.parse(FLUTTER_1_28_1_BACKUP).stats!!.songSlotPlays.isEmpty())
    }

    @Test fun malformedSlotCountsAreRejected() {
        val bad = minimal(""","stats":{"song_slot_plays":{"1":[1,2,3]}}""")
        assertFailsWith<BackupError.Malformed> { BackupCodec.parse(bad) }
    }

    private fun exportWith(userData: BackupUserData) = BackupCodec.buildExport(
        library = listOf(song(1), song(2)), playlists = emptyList(),
        favoriteAlbums = emptyMap(), favoriteArtists = emptyMap(), stats = StatsSnapshot(),
        storedSettings = emptyMap(), appVersion = "1.0+1", nowMs = 0, userData = userData,
    )

    private val userData = BackupUserData(
        ratings = mapOf(1L to 5),
        effects = mapOf(
            1L to SongEffects(MfxPreset.Slowed, 0.85, 0.9, warmth = true),
            2L to SongEffects(speed = 1.25, customEq = true, customEqGains = listOf(-3.0, 0.5)),
        ),
        smartPlaylists = mapOf("9" to BackupSmartPlaylist("New rules", true, """[{"field":"FromTheFuture","op":"Is","value":"x"}]""", 9)),
        cues = mapOf(1L to BackupCue(1_000, null), 2L to BackupCue(4_000, null, dismissed = true)),
        notes = mapOf(NoteKey(2, 77) to BackupNote(1_500, "line one\nline \"two\"")),
        lyricsOffsets = mapOf(2L to -300L),
        hiddenSongs = setOf(2L),
        podcasts = mapOf(1L to true, 2L to false),
        dropMarks = mapOf(2L to DropMarks(listOf(5_000, 90_000), listOf(40_000), introEnd = 12_000, outroStart = DropMarks.NONE)),
        plays = mapOf(PlayKey(1, 100) to BackupPlay(200, 90, 95, 1)),
    )

    @Test fun userDataSurvivesBackupRoundTrip() {
        val doc = exportWith(userData)
        val json = BackupCodec.encode(doc)
        val parsed = BackupCodec.parse(json)
        assertEquals(userData, parsed.userData, "a smart rule this version does not know is kept as it is")
        assertEquals(setOf(1L, 2L), parsed.songs.keys)
        assertEquals(json, BackupCodec.encode(parsed))
    }

    @Test fun userDataOfSongsOutsideTheLibraryIsNotExported() {
        val doc = exportWith(BackupUserData(ratings = mapOf(1L to 3, 99L to 4), plays = mapOf(PlayKey(99, 1) to BackupPlay(2, 1, 1, 0))))
        assertEquals(BackupUserData(ratings = mapOf(1L to 3)), doc.userData)
        assertEquals(setOf(1L), doc.songs.keys)
    }

    @Test fun backupsWithoutUserDataStayUnchanged() {
        val keys = Json.parseToJsonElement(BackupCodec.encode(exportWith(BackupUserData()))).jsonObject.keys
        assertEquals(setOf("format", "version", "createdAt", "appVersion", "songs", "settings", "playlists", "favorites", "stats"), keys)
        assertTrue(BackupCodec.parse(FLUTTER_1_28_1_BACKUP).userData.isEmpty)
    }

    @Test fun malformedUserDataIsRejected() {
        val malformed = listOf(
            """"ratings":{"1":"5"}""", """"ratings":[]""", """"smartPlaylists":[{"id":"a","name":"b","matchAll":1,"rules":[],"createdAtMs":1}]""",
            """"smartPlaylists":[{"id":"a","name":"b","matchAll":true,"createdAtMs":1}]""", """"cuePoints":[{"id":1}]""",
            """"linerNotes":[{"id":1,"positionMs":1,"createdAtMs":1}]""", """"hiddenSongs":["1"]""",
            """"diary":["1 2 3"]""", """"diary":["1 2 3 4 5 x"]""", """"lyricsOffsets":{"a":1}""",
            """"songEffects":[{"speed":0.85}]""", """"songEffects":[{"id":1,"speed":"slow"}]""", """"songEffects":[{"id":1,"warmth":1}]""",
            """"podcastChoices":[{"id":1}]""", """"podcastChoices":{"1":true}""",
            """"dropMarks":[{"drops":[1]}]""", """"dropMarks":[{"id":1,"drops":["x"]}]""",
        )
        for (m in malformed) assertFailsWith<BackupError.Malformed>(m) { BackupCodec.parse(minimal(",$m")) }
    }

    @Test fun valuesTheAppNeverStoresAreDropped() {
        val long = "x".repeat(501)
        val u = BackupCodec.parse(minimal(
            ""","ratings":{"1":9,"2":0,"3":2},"cuePoints":[{"id":1,"startMs":0,"endMs":200},{"id":2,"startMs":5000,"endMs":5100}],
            "linerNotes":[{"id":1,"positionMs":1,"text":"$long","createdAtMs":1},{"id":1,"positionMs":-4,"text":" ok ","createdAtMs":2}],
            "dropMarks":[{"id":1,"drops":[-5]},{"id":2,"drops":[7000,-1,7000]}]""",
        )).userData
        assertEquals(mapOf(3L to 2), u.ratings)
        assertEquals(mapOf(2L to BackupCue(5_000, null)), u.cues)
        assertEquals(mapOf(NoteKey(1, 2) to BackupNote(0, "ok")), u.notes)
        assertEquals(mapOf(2L to DropMarks(listOf(7_000))), u.dropMarks)
    }

    @Test fun impossibleSongEffectsAreBroughtIntoRange() {
        val u = BackupCodec.parse(minimal(""","songEffects":[{"id":1,"speed":99,"pitch":-1,"customEqGains":[900]},{"id":2,"preset":"fromTheFuture"}]""")).userData
        val e = u.effects.getValue(1)
        assertEquals(SpeedPresets.clampSpeed(99.0) to SpeedPresets.clampPitch(-1.0), e.speed to e.pitch)
        assertEquals(listOf(30.0), e.customEqGains)
        assertEquals(SongEffects(), u.effects.getValue(2))
    }

    private fun flutterFixtureReEncodesStably() {
        val doc = BackupCodec.parse(FLUTTER_1_28_1_BACKUP)
        assertEquals(doc, BackupCodec.parse(BackupCodec.encode(doc)))
    }

    private fun exportEmptyLibrary() {
        assertFailsWith<BackupError.LibraryEmpty> {
            BackupCodec.buildExport(emptyList(), emptyList(), emptyMap(), emptyMap(), StatsSnapshot(), emptyMap(), "x", 0)
        }
        assertEquals("sonora-backup-2026-03-07.json", BackupCodec.defaultFileName(2026, 3, 7))
    }
}
