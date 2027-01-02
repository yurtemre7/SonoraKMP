package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanResult
import de.yurtemre.sonora.shared.repo.impl.FileDetails
import de.yurtemre.sonora.shared.repo.impl.LibraryPlatform
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.LibrarySettings
import de.yurtemre.sonora.shared.repo.impl.MediaIndex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** LIB-31: Android's index gives the scan no genre, bitrate or sample rate; a background pass reads them from the files. */
class FileDetailsPassTest {
    private val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var found = listOf(song(1), song(2))
    private var token = "a"
    /** What the files hold; a path that is missing cannot be read right now. */
    private val files = mutableMapOf(
        "/m/1.opus" to FileDetails("Jazz", 96, 48_000),
        "/m/2.opus" to FileDetails(null, 320, 44_100),
    )
    private val read = CopyOnWriteArrayList<String>()
    private var gate: CompletableDeferred<Unit>? = null

    private val scanner = object : LibraryScanner {
        override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>) = ScanResult(found, null)
    }
    private val index = object : MediaIndex {
        override suspend fun token(folderPath: String?) = token
        override fun isGone(filePath: String) = false
    }
    private val settings = object : LibrarySettings {
        var synced: Long? = null
        var stored: String? = null
        override suspend fun scanFolder() = null to null
        override suspend fun lastSyncMs() = synced
        override suspend fun postponeUntilMs() = 0L
        override suspend fun colorlessPaths() = emptySet<String>()
        override suspend fun recordSync(timestampMs: Long, durationMs: Long) { synced = timestampMs }
        override suspend fun setPostponeUntil(ms: Long) {}
        override suspend fun addColorless(paths: Set<String>) {}
        override suspend fun syncedIndexToken() = stored
        override suspend fun recordIndexToken(token: String) { stored = token }
    }
    private val repo = LibraryRepositoryImpl(
        db, scanner, settings,
        LibraryPlatform({ ByteArraySource(ByteArray(0)) }, { null }, readDetails = { path ->
            read += path
            withContext(NonCancellable) { gate?.await() } // reading a file can't be interrupted
            files[path]
        }),
        Clock { 5_000 }, scope, mediaIndex = index,
    )
    private val dao = db.songDao()

    @AfterTest fun tearDown() = runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin(); db.close() }

    private fun song(id: Long, mtime: Long = 100) =
        Song(id, "s$id", "x", "y", 1, "/m/$id.opus", lastModifiedMs = mtime, fileSize = 5)

    private suspend fun await(what: suspend () -> Boolean) = withTimeout(10_000) { while (!what()) delay(10) }
    private suspend fun row(id: Long): SongEntity = dao.getById(id)!!

    @Test fun aScanIsFollowedByGenreBitrateAndSampleRate() = runBlocking {
        repo.sync()
        await { dao.getUnreadTags().isEmpty() }
        assertEquals(listOf<Any?>("Jazz", 96, 48_000), row(1).run { listOf(genre, bitrate, sampleRate) })
        assertEquals(listOf<Any?>(null, 320, 44_100), row(2).run { listOf(genre, bitrate, sampleRate) })
    }

    @Test fun theScanDoesNotWaitForTheFiles() = runBlocking {
        gate = CompletableDeferred()
        assertIs<de.yurtemre.sonora.shared.repo.api.SyncOutcome.Success>(withTimeout(5_000) { repo.sync() })
        assertNull(row(1).genre)
        gate!!.complete(Unit)
        await { row(1).genre == "Jazz" }
    }

    @Test fun aLibraryScannedByAnOlderVersionIsFilledWhenTheAppOpens() = runBlocking {
        dao.upsertAll(listOf(1L, 2L).map { SongEntity(it, "s$it", "x", "y", 1, "/m/$it.opus", lastModifiedMs = 100, fileSize = 5) })
        settings.synced = 1
        settings.stored = token
        assertNull(repo.syncIfChanged()) // nothing changed on the phone, so nothing is scanned
        await { dao.getUnreadTags().isEmpty() }
        assertEquals("Jazz", row(1).genre)
    }

    @Test fun eachFileIsReadOnceEvenWithoutAGenre() = runBlocking {
        repo.sync()
        await { dao.getUnreadTags().isEmpty() }
        repo.sync()
        repo.syncIfChanged()
        found = listOf(song(1), song(2), song(3))
        files["/m/3.opus"] = FileDetails("Rock", 128, 48_000)
        repo.sync()
        await { row(3).genre == "Rock" }
        assertEquals(listOf("/m/1.opus", "/m/2.opus", "/m/3.opus"), read.sorted())
    }

    @Test fun aSyncThatCutsThePassShortKeepsWhatWasRead() = runBlocking {
        gate = CompletableDeferred()
        repo.sync()
        await { read.size == 2 }
        repo.sync() // replaces the pass that is reading both files
        gate!!.complete(Unit)
        await { dao.getUnreadTags().isEmpty() }
        assertEquals(listOf("/m/1.opus", "/m/2.opus"), read.sorted())
        assertEquals("Jazz", row(1).genre)
    }

    @Test fun aChangedFileIsReadAgainAndTheFileWins() = runBlocking {
        repo.sync()
        await { dao.getUnreadTags().isEmpty() }
        files["/m/1.opus"] = FileDetails(null, 64, 48_000)
        found = listOf(song(1, mtime = 200), song(2))
        repo.sync()
        await { row(1).bitrate == 64 }
        assertNull(row(1).genre)
    }

    @Test fun aFileThatCannotBeReadNowIsTriedAgainLater() = runBlocking {
        val details = files.remove("/m/1.opus")!!
        repo.sync()
        await { row(2).tagsRead }
        await { "/m/1.opus" in read }
        assertEquals(listOf(1L), dao.getUnreadTags().map { it.id })
        files["/m/1.opus"] = details
        await { repo.syncIfChanged(); row(1).genre == "Jazz" }
    }

    @Test fun aFileWithoutReadableTagsKeepsWhatIsKnown() = runBlocking {
        files["/m/1.opus"] = FileDetails(null, null, null, known = false)
        found = listOf(song(1).copy(genre = "Pop"), song(2))
        repo.sync()
        await { dao.getUnreadTags().isEmpty() }
        assertEquals("Pop", row(1).genre)
    }

    @Test fun anEditMadeWhileTheFileWasReadStays() = runBlocking {
        gate = CompletableDeferred()
        repo.sync()
        await { "/m/1.opus" in read }
        repo.updateTags(1, TagEdit(title = "s1", artist = "x", album = "y", genre = "Soul"))
        gate!!.complete(Unit)
        await { dao.getUnreadTags().isEmpty() }
        assertEquals("Soul", row(1).genre)
    }
}
