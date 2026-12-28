package de.yurtemre.sonora.shared.repo

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanResult
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.repo.impl.LibraryPlatform
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.PodcastRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.asLibrarySettings
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** LIB-34: long files leave the library, the user's word counts more, and new ones are pointed out. */
class PodcastRepositoryTest {
    private class Fixture(val db: SonoraDatabase, scope: CoroutineScope) {
        var files = listOf(song(1, 3), song(2, 25), song(3, 60))
        val settings = SettingsRepository(PreferenceDataStoreFactory.createWithPath {
            java.io.File.createTempFile("prefs", ".preferences_pb").also { it.delete() }.toOkioPath()
        })
        private val scanner = object : LibraryScanner {
            override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>) = ScanResult(files, emptyMap())
        }
        val library = LibraryRepositoryImpl(
            db, scanner, settings.asLibrarySettings(), LibraryPlatform({ ByteArraySource(ByteArray(0)) }, { null }), Clock { 5_000 }, scope,
        )
        val podcasts = PodcastRepositoryImpl(db, settings, library)

        suspend fun scan() { assertIs<SyncOutcome.Success>(library.sync()) }

        /** Waits until the library is split like this. */
        suspend fun expect(songs: Set<Long>, podcasts: Set<Long>, remind: Set<Long>) {
            library.songs.await(songs) { l -> l.mapTo(HashSet()) { it.id } }
            library.podcasts.await(podcasts) { l -> l.mapTo(HashSet()) { it.id } }
            this.podcasts.toRemind.await(remind) { l -> l.mapTo(HashSet()) { it.removePrefix("/m/").removeSuffix(".mp3").toLong() } }
            library.allSongs.await(songs + podcasts) { l -> l.mapTo(HashSet()) { it.id } }
        }

        private suspend fun <T> Flow<T>.await(ids: Set<Long>, idsOf: (T) -> Set<Long>) {
            var last: Set<Long>? = null
            try { withTimeout(10_000) { first { v -> idsOf(v).also { last = it } == ids } } } catch (e: kotlinx.coroutines.TimeoutCancellationException) { assertEquals(ids, last) }
        }
    }

    private fun run(body: suspend Fixture.() -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try { Fixture(db, scope).body() } finally { scope.coroutineContext[Job]!!.cancelAndJoin(); db.close() }
    }

    @Test fun longFilesLeaveTheLibraryAndAreToBeChecked() = run {
        scan()
        expect(songs = setOf(1), podcasts = setOf(2, 3), remind = setOf(2, 3))
    }

    @Test fun aChoiceSurvivesAScanAndAnotherSetting() = run {
        scan()
        podcasts.choose(listOf(path(1)), podcast = true)
        podcasts.choose(listOf(path(3)), podcast = false)
        expect(songs = setOf(3), podcasts = setOf(1, 2), remind = setOf(2))
        settings.setRememberPositionMinutes(0)
        expect(songs = setOf(2, 3), podcasts = setOf(1), remind = emptySet())
        settings.setRememberPositionMinutes(10)
        files = files + song(4, 12)
        scan()
        expect(songs = setOf(3), podcasts = setOf(1, 2, 4), remind = setOf(2, 4))
    }

    @Test fun laterIsForTheFilesWaitingNowAndANewOneRemindsAgain() = run {
        scan()
        expect(songs = setOf(1), podcasts = setOf(2, 3), remind = setOf(2, 3))
        podcasts.putOff()
        expect(songs = setOf(1), podcasts = setOf(2, 3), remind = emptySet())
        assertEquals(2, library.podcasts.first().count(podcasts.rule.first()::isUnchecked))
        files = files + song(4, 40)
        scan()
        expect(songs = setOf(1), podcasts = setOf(2, 3, 4), remind = setOf(4))
    }

    @Test fun undoPutsEachFileBackWhereItWas() = run {
        scan()
        podcasts.choose(listOf(path(3)), podcast = true)
        val before = podcasts.choose(listOf(path(1), path(2), path(3)), podcast = false)
        expect(songs = setOf(1, 2, 3), podcasts = emptySet(), remind = emptySet())
        podcasts.undo(before)
        expect(songs = setOf(1), podcasts = setOf(2, 3), remind = setOf(2)) // 3 stays confirmed
    }

    @Test fun deletingAllDataForgetsTheChoices() = run {
        scan()
        podcasts.choose(listOf(path(1)), podcast = true)
        podcasts.clearAll()
        expect(songs = setOf(1), podcasts = setOf(2, 3), remind = setOf(2, 3))
    }

    private companion object {
        fun path(id: Long) = "/m/$id.mp3"
        fun song(id: Long, minutes: Int) = Song(id, "t$id", "a", "al", minutes * 60_000L, path(id))
    }
}
