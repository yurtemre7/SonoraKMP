package de.yurtemre.sonora.shared.repo

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.model.SongEffects
import de.yurtemre.sonora.shared.repo.impl.SongEffectsRepositoryImpl
import de.yurtemre.sonora.shared.model.MfxPreset
import de.yurtemre.sonora.shared.db.CueTrackEntity
import de.yurtemre.sonora.shared.db.DropMarksEntity
import de.yurtemre.sonora.shared.db.PodcastChoiceEntity
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.devicesync.SyncBundle
import de.yurtemre.sonora.shared.library.RuleField
import de.yurtemre.sonora.shared.library.RuleOp
import de.yurtemre.sonora.shared.library.SmartPlaylist
import de.yurtemre.sonora.shared.library.SmartRule
import de.yurtemre.sonora.shared.library.cue.CueRange
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.playlist.PlaylistCopy
import de.yurtemre.sonora.shared.repo.api.BackupExportResult
import de.yurtemre.sonora.shared.repo.api.BackupRestoreResult
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FileStore
import de.yurtemre.sonora.shared.repo.impl.BackupRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.CueRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.DeviceSyncDataRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.FavoritesRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.LinerNoteRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.PlaylistRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.RatingsRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.SmartPlaylistRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.PlayLedgerStore
import de.yurtemre.sonora.shared.repo.impl.StatsRepositoryImpl
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.shared.stats.PlayEndReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okio.Path.Companion.toOkioPath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Everything the user creates comes back from a backup (BAK-07) and travels with device sync (DSYNC-17). */
class BackupUserDataTest {
    private class MemFiles : FileStore {
        val store = mutableMapOf<String, Any>()
        override fun filesPath(relative: String) = "/files/$relative"
        override fun cachePath(relative: String) = "/cache/$relative"
        override suspend fun exists(path: String) = path in store
        override suspend fun readText(path: String) = store.getValue(path) as String
        override suspend fun writeText(path: String, text: String) { store[path] = text }
        override suspend fun writeBytes(path: String, bytes: ByteArray) { store[path] = bytes }
        override suspend fun delete(path: String) = store.remove(path) != null
        override suspend fun readUriBytes(uri: String) = (store.getValue(uri) as String).encodeToByteArray()
        override suspend fun writeUriText(uri: String, text: String) { store[uri] = text }
    }

    private inner class Device {
        val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(UserDataHostContext)
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE)
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        val settings = SettingsRepository(PreferenceDataStoreFactory.createWithPath {
            java.io.File.createTempFile("prefs", ".preferences_pb").also { it.delete() }.toOkioPath()
        })
        val files = MemFiles()
        val stats = StatsRepositoryImpl(db)
        val playlists = PlaylistRepositoryImpl(db, files, clock)
        val favorites = FavoritesRepositoryImpl(db, clock)
        val ratings = RatingsRepositoryImpl(db)
        val effects = SongEffectsRepositoryImpl(db)
        val smart = SmartPlaylistRepositoryImpl(db, clock)
        val cues = CueRepositoryImpl(db)
        val notes = LinerNoteRepositoryImpl(db)
        val backup = BackupRepositoryImpl(db, settings, stats, files, clock, "1.0+1")
        val sync = DeviceSyncDataRepositoryImpl(db, settings, stats, files, PlayLedgerStore(files), clock, "1.0+1")

        suspend fun export(): String {
            assertEquals(BackupExportResult.Success, backup.export("content://b"))
            return files.store.getValue("content://b") as String
        }

        suspend fun restore(json: String): BackupRestoreResult.Success {
            files.store["content://b"] = json
            return assertIs<BackupRestoreResult.Success>(backup.restore("content://b"))
        }

        suspend fun noteTexts(songId: Long) = notes.notes(songId).first().map { it.positionMs to it.text }
        suspend fun plays() = stats.playEventsBetween(0, Long.MAX_VALUE).map { it.songId to it.startedAtMs }
        suspend fun hidden() = settings.hiddenSongPaths.first()
        suspend fun retention() = settings.settings.first().playEventRetentionMonths
    }

    private var now = 1_700_000_000_000L
    private val clock = Clock { now }
    private val old = Device()
    private val new = Device()

    @AfterTest fun close() { old.db.close(); new.db.close() }

    private fun song(id: Long, path: String, title: String, durationMs: Long = 200_000) =
        SongEntity(id, title, "Artist", "Album", durationMs, path)

    private val onePath = "/sdcard/Music/A/One.mp3"
    private val twoPath = "/sdcard/Music/A/Two.mp3"
    private val newOne = "/storage/emulated/0/Music/One.flac"
    private val newTwo = "/storage/emulated/0/Music/Two.mp3"
    private val rock = listOf(SmartRule(RuleField.Genre, RuleOp.Is, "rock"))

    /** Songs only: One = 1 / 11, Two = 2 / 12. */
    private suspend fun seedLibraries() {
        old.db.songDao().upsertAll(listOf(song(1, onePath, "One"), song(2, twoPath, "Two")))
        new.db.songDao().upsertAll(listOf(song(11, newOne, "One"), song(12, newTwo, "Two")))
    }

    private suspend fun play(d: Device, songId: Long, atMs: Long) =
        d.stats.recordPlayEvent(songId, atMs, atMs + 180_000, 170_000, 180_000, PlayEndReason.Completed)

    private val slowed = SongEffects(preset = MfxPreset.Slowed, speed = 0.85, pitch = 0.9, warmth = true, customEqGains = listOf(1.5, -2.0))

    private suspend fun seedOldPhone() {
        seedLibraries()
        old.effects.save(1, onePath, slowed)
        old.ratings.setRating(1, onePath, 4)
        old.smart.save(SmartPlaylist("", "Rocky", false, rock))
        old.cues.setUserCue(1, onePath, CueRange(12_000, 150_000))
        old.notes.add(1, onePath, 30_000, "the solo", 200_000, now)
        old.settings.setLyricsOffset(twoPath, 700)
        old.settings.hideSong(twoPath)
        old.db.dropMarksDao().upsert(DropMarksEntity(onePath, "d5000,x9000"))
        old.db.podcastChoiceDao().upsertAll(listOf(PodcastChoiceEntity(onePath, true), PodcastChoiceEntity(twoPath, false)))
        play(old, 1, now - 5_000_000)
        play(old, 2, now - 1_000_000)
    }

    private suspend fun assertArrived(d: Device) {
        assertEquals(mapOf(11L to 4), d.ratings.ratings.first())
        assertEquals(mapOf(11L to slowed), d.effects.effects.first())
        val list = d.smart.playlists.first().single()
        assertEquals(Triple("Rocky", false, rock), Triple(list.name, list.matchAll, list.rules))
        assertEquals(mapOf(11L to CueRange(12_000, 150_000)), d.cues.userCues.first())
        assertEquals(listOf(30_000L to "the solo"), d.noteTexts(11))
        assertEquals(700, d.settings.lyricsOffset(newTwo).first())
        assertEquals(setOf(newTwo), d.hidden())
        assertEquals(listOf(DropMarksEntity(newOne, "d5000,x9000")), d.db.dropMarksDao().getAll())
        assertEquals(mapOf(newOne to true, newTwo to false), d.db.podcastChoiceDao().getAll().associate { it.filePath to it.isPodcast })
        assertEquals(listOf(11L to now - 5_000_000, 12L to now - 1_000_000), d.plays())
    }

    private suspend fun sync() = new.sync.applyBundle(old.sync.exportBundle(), "old-phone")

    @Test fun declinedEffectsAreLeftOutAndCanStillComeLater() = runBlocking {
        seedOldPhone()
        val own = SongEffects(speed = 1.5)
        old.effects.save(2, twoPath, slowed)
        new.effects.save(12, newTwo, own)
        val bundle = old.sync.exportBundle()
        assertEquals(2, bundle.songEffects)
        new.sync.applyBundle(bundle, "old-phone", songEffects = false)
        assertEquals(mapOf(12L to own), new.effects.effects.first())
        assertEquals(mapOf(11L to 4), new.ratings.ratings.first(), "everything else arrives")
        new.sync.applyBundle(bundle, "old-phone")
        assertEquals(mapOf(11L to slowed, 12L to own), new.effects.effects.first(), "the receiver's own stay")
        // Reset here: the same phone does not bring them back.
        new.effects.reset(11)
        new.sync.applyBundle(old.sync.exportBundle(), "old-phone")
        assertEquals(mapOf(12L to own), new.effects.effects.first())
    }

    // ── Backup ──────────────────────────────────────────────────────────────

    @Test fun backupBringsBackEverythingTheUserCreated() = runBlocking {
        seedOldPhone()
        new.restore(old.export())
        assertArrived(new)
        val e = new.stats.playEventsBetween(0, Long.MAX_VALUE).first()
        assertEquals(listOf(180_000L, 170_000L, 180_000L, 0L), listOf(e.endedAtMs - e.startedAtMs, e.playedMs, e.endPositionMs, e.reason.toLong()))
    }

    @Test fun restoringTwiceAddsNothing() = runBlocking {
        seedOldPhone()
        val json = old.export()
        new.restore(json)
        new.restore(json)
        assertArrived(new)
    }

    @Test fun restoreKeepsDataTheBackupDoesNotHave() = runBlocking {
        seedOldPhone()
        val json = old.export()
        now += 60_000
        new.ratings.setRating(12, newTwo, 2)
        new.smart.save(SmartPlaylist("", "Mine", true, rock))
        new.cues.setUserCue(12, newTwo, CueRange(5_000))
        new.notes.add(11, newOne, 1_000, "my own note", 200_000, now + 1)
        new.settings.hideSong(newOne)
        play(new, 11, now - 10)
        new.restore(json)
        assertEquals(mapOf(11L to 4, 12L to 2), new.ratings.ratings.first())
        assertEquals(listOf("Mine", "Rocky"), new.smart.playlists.first().map { it.name })
        assertEquals(setOf(11L, 12L), new.cues.userCues.first().keys)
        assertEquals(listOf(1_000L to "my own note", 30_000L to "the solo"), new.noteTexts(11))
        assertEquals(setOf(newOne, newTwo), new.hidden())
        assertEquals(3, new.plays().size)
    }

    @Test fun olderBackupLeavesTheNewDataAlone() = runBlocking {
        seedOldPhone()
        val before = old.plays()
        val json = """{"format":"sonora-backup","version":1,"createdAt":"2026-11-15T00:00:00.000Z",
            "songs":[{"id":5,"path":"$onePath","title":"One","artist":"Artist","album":"Album","durationMs":200000}],
            "favorites":{"songs":[{"id":5,"favoriteDateMs":1}]}}"""
        old.restore(json)
        assertEquals(setOf(1L), old.favorites.favoriteSongs.first().keys)
        assertEquals(mapOf(1L to 4), old.ratings.ratings.first())
        assertEquals(1, old.smart.playlists.first().size)
        assertEquals(listOf(30_000L to "the solo"), old.noteTexts(1))
        assertEquals(setOf(twoPath), old.hidden())
        assertEquals(before, old.plays())
    }

    @Test fun dismissedCueSuggestionStaysDismissedAfterRestore() = runBlocking {
        seedLibraries()
        old.db.cueDao().upsert(de.yurtemre.sonora.shared.db.SongCueEntity(1, onePath, 9_000, null, "dismissed"))
        old.db.cueDao().upsert(de.yurtemre.sonora.shared.db.SongCueEntity(2, twoPath, 9_000, null, "suggested"))
        old.ratings.setRating(1, onePath, 1)
        new.restore(old.export())
        assertEquals("dismissed", new.db.cueDao().get(11)?.source)
        assertEquals(null, new.db.cueDao().get(12), "a suggestion is computed from the diary, not user data")
    }

    @Test fun restoredDiaryIsNotCutByAShorterRetention() = runBlocking {
        seedOldPhone()
        old.settings.setPlayEventRetentionMonths(0) // forever
        new.restore(old.export())
        assertEquals(0, new.retention())
        // The other way round: a backup that kept 3 months never shortens a phone that keeps everything.
        old.settings.setPlayEventRetentionMonths(3)
        new.restore(old.export())
        assertEquals(0, new.retention())
    }

    @Test fun repeatedSongsInAPlaylistSurviveRestore() = runBlocking {
        seedLibraries()
        old.playlists.createFromQueue("Queue", listOf(1, 2, 1))
        new.restore(old.export())
        val list = new.playlists.playlists.first().single()
        assertEquals(listOf(11L, 12L, 11L), list.songIds)
        // The restored copies can be edited one by one, like the originals.
        new.playlists.removeEntries(list.id, listOf(PlaylistCopy(11, 2)))
        assertEquals(listOf(11L, 12L), new.playlists.playlists.first().single().songIds)
        old.sync.exportBundle().let { new.sync.applyBundle(it, "old-phone") }
        assertEquals(listOf(11L, 12L, 11L), new.playlists.playlists.first().single().songIds, "playlists still follow the sender")
    }

    /** Two is deleted here and its playlists stay as they are; it comes back later under another id, as Android gives it. */
    private suspend fun awayDuring(restore: suspend () -> Unit) {
        old.db.songDao().deleteByIds(listOf(2))
        restore()
        old.db.songDao().upsertAll(listOf(song(7, twoPath, "Two")))
        old.db.relinkDao().relinkAll()
    }

    @Test fun aSongAwayDuringARestoreComesBackToPlaylistsTheBackupDoesNotHave() = runBlocking {
        seedLibraries()
        val backedUp = old.playlists.create("Backed up", listOf(1))
        val json = old.export()
        old.playlists.rename(backedUp.id, "Renamed since")
        now += 1_000
        val mine = old.playlists.create("Mine", listOf(1, 2))
        awayDuring { old.restore(json) }
        assertEquals(listOf(1L, 7L), old.playlists.playlist(mine.id).first()!!.songIds)
    }

    @Test fun aSongAwayDuringARestoreComesBackToRestoredPlaylists() = runBlocking {
        seedLibraries()
        val list = old.playlists.create("Backed up", listOf(2, 1))
        val json = old.export()
        old.playlists.rename(list.id, "Renamed since")
        awayDuring { old.restore(json) }
        assertEquals("Backed up" to listOf(7L, 1L), old.playlists.playlist(list.id).first()!!.let { it.name to it.songIds })
    }

    @Test fun aSongThisPhoneNeverHadLeavesNoGapInARestoredPlaylist() = runBlocking {
        seedLibraries()
        old.playlists.create("P", listOf(2, 1))
        val json = old.export()
        new.db.songDao().deleteByIds(listOf(12))
        new.restore(json)
        assertEquals(listOf(11L), new.playlists.playlists.first().single().songIds)
    }

    /** One file with two CUE tracks on each phone; returns the two virtual ids. */
    private suspend fun seedCueTracks(d: Device, songId: Long, path: String): List<Long> {
        d.db.songDao().upsertAll(listOf(song(songId, path, "Full album", 400_000)))
        val rows = listOf("Intro" to 0L, "Finale" to 200_000L).mapIndexed { i, (title, start) ->
            CueTrackEntity(
                CueVirtualSongs.virtualId(path, i + 1), path, "$path.cue", i + 1, title, null, null, null, null, null,
                start, if (i == 0) 200_000 else null, CueVirtualSongs.SOURCE_CUE,
            )
        }
        d.db.cueTrackDao().replaceAll(rows)
        return rows.map { it.virtualId }
    }

    @Test fun cueTracksKeepTheirPlaylistsFavoritesAndRatings() = runBlocking {
        val (intro, finale) = seedCueTracks(old, 5, "/sdcard/Music/Live/Album.flac")
        val (newIntro, newFinale) = seedCueTracks(new, 50, "/storage/1234/Tunes/Live/Album.flac")
        old.playlists.create("Live", listOf(finale, 5, intro))
        old.favorites.toggleSong(finale, "/sdcard/Music/Live/Album.flac")
        old.ratings.setRating(intro, "/sdcard/Music/Live/Album.flac", 5)
        new.restore(old.export())
        assertEquals(listOf(newFinale, 50L, newIntro), new.playlists.playlists.first().single().songIds)
        assertEquals(setOf(newFinale), new.favorites.favoriteSongs.first().keys)
        assertEquals("/storage/1234/Tunes/Live/Album.flac", new.db.favoritesDao().getSongs().single().filePath)
        assertEquals(mapOf(newIntro to 5), new.ratings.ratings.first())
        // On the same phone a restore must not take the CUE tracks out of the playlist either.
        old.restore(old.export())
        assertEquals(listOf(finale, 5L, intro), old.playlists.playlists.first().single().songIds)
    }

    // ── Device sync ─────────────────────────────────────────────────────────

    @Test fun deviceSyncCarriesTheSameData() = runBlocking {
        seedOldPhone()
        sync()
        assertArrived(new)
        sync()
        assertArrived(new)
    }

    @Test fun deviceSyncNeverReplacesWhatTheReceiverSetItself() = runBlocking {
        seedOldPhone()
        new.ratings.setRating(11, newOne, 2)
        new.cues.setUserCue(11, newOne, CueRange(1_500))
        new.notes.add(11, newOne, 1_000, "mine", 200_000, now + 1)
        sync()
        assertEquals(mapOf(11L to 2), new.ratings.ratings.first())
        assertEquals(mapOf(11L to CueRange(1_500)), new.cues.userCues.first())
        assertEquals(listOf(1_000L to "mine", 30_000L to "the solo"), new.noteTexts(11))
    }

    @Test fun laterChangesOnTheSenderArrive() = runBlocking {
        seedOldPhone()
        sync()
        old.ratings.setRating(1, onePath, 5)
        val list = old.smart.playlists.first().single()
        old.smart.save(list.copy(name = "Harder"))
        val note = old.notes.notes(1).first().single()
        old.notes.update(note.id, 31_000, "the best solo", 200_000)
        play(old, 1, now)
        sync()
        assertEquals(mapOf(11L to 5), new.ratings.ratings.first())
        assertEquals(listOf("Harder"), new.smart.playlists.first().map { it.name })
        assertEquals(listOf(31_000L to "the best solo"), new.noteTexts(11))
        assertEquals(3, new.plays().size)
    }

    @Test fun whatTheReceiverEditedOrDeletedAfterASyncStaysThatWay() = runBlocking {
        seedOldPhone()
        sync()
        new.ratings.setRating(11, newOne, 1)
        new.smart.delete(new.smart.playlists.first().single().id)
        new.notes.delete(new.notes.notes(11).first().single().id)
        new.settings.unhideAllSongs()
        new.stats.deletePlayEventsBetween(0, now - 2_000_000) // forget a day
        sync()
        assertEquals(mapOf(11L to 1), new.ratings.ratings.first())
        assertTrue(new.smart.playlists.first().isEmpty())
        assertTrue(new.noteTexts(11).isEmpty())
        assertTrue(new.hidden().isEmpty())
        assertEquals(listOf(12L to now - 1_000_000), new.plays())
    }

    @Test fun dataOfASongThatArrivesLaterIsAppliedThen() = runBlocking {
        seedOldPhone()
        new.db.songDao().deleteByIds(listOf(11))
        sync()
        assertTrue(new.ratings.ratings.first().isEmpty())
        new.db.songDao().upsertAll(listOf(song(11, newOne, "One")))
        sync()
        assertArrived(new)
    }

    @Test fun aPhoneOnAnOlderVersionChangesNothing() = runBlocking {
        seedOldPhone()
        sync()
        // What an older app sends: the same bundle without the sections it does not know.
        val bundle = old.sync.exportBundle()
        val known = setOf("format", "version", "createdAt", "appVersion", "songs", "settings", "playlists", "favorites", "stats")
        val stripped = JsonObject(Json.parseToJsonElement(bundle.backupJson).jsonObject.filterKeys { it in known })
        new.sync.applyBundle(SyncBundle(stripped.toString(), bundle.stats), "old-phone")
        assertArrived(new)
        // And after that phone was updated, a deletion made here still holds.
        new.notes.delete(new.notes.notes(11).first().single().id)
        sync()
        assertTrue(new.noteTexts(11).isEmpty())
    }

    @Test fun suggestedCueOfTheReceiverGivesWayToAUserCue() = runBlocking {
        seedOldPhone()
        new.db.cueDao().upsert(de.yurtemre.sonora.shared.db.SongCueEntity(11, newOne, 9_000, null, "suggested"))
        sync()
        assertEquals(mapOf(11L to CueRange(12_000, 150_000)), new.cues.userCues.first())
    }
}

private object UserDataHostContext : android.content.ContextWrapper(null) {
    override fun getApplicationContext(): android.content.Context = this
    override fun getSystemService(name: String): Any? = null
}
