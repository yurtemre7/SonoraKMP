package de.yurtemre.sonora.platform

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.platform.LyricsFileAccess.Result
import de.yurtemre.sonora.shared.fileops.AccessGrant
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** LIB-28 (D-124): saving lyrics next to a song, through the real folder and through a picked folder (SAF tree). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LyricsFileAccessTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val synced = "[00:01.00]こんにちは"

    /** App-private folder: reached directly, no grant involved. */
    private val dir = File(app.filesDir, "music").apply { mkdirs() }
    private val song = File(dir, "a.mp3").apply { writeText("audio") }

    /** Shared storage, where All files access is not granted in these tests. */
    private val sharedDir = File(Environment.getExternalStorageDirectory(), "Music").apply { mkdirs() }
    private val sharedSong = File(sharedDir, "b.mp3").apply { writeText("audio") }

    private fun save(song: File, text: String = synced, replace: String? = null) =
        runBlocking { LyricsFileAccess.save(app, song.path, text, replace) }

    private fun names(dir: File) = dir.list()!!.toSet()

    @Test fun savesNextToTheSongAndLeavesNothingElse() {
        assertEquals(Result.Saved("a.lrc"), save(song))
        assertEquals(synced, File(dir, "a.lrc").readText())
        assertEquals(setOf("a.mp3", "a.lrc"), names(dir))
        assertEquals("audio", song.readText())
    }

    @Test fun anExistingFileStaysUntilReplacingItIsConfirmed() {
        File(dir, "a.lrc").writeText("mine")
        assertEquals(Result.Exists("a.lrc"), save(song))
        assertEquals("mine", File(dir, "a.lrc").readText())
        assertEquals(Result.Saved("a.lrc"), save(song, replace = "a.lrc"))
        assertEquals(synced, File(dir, "a.lrc").readText())
        assertEquals(setOf("a.mp3", "a.lrc"), names(dir))
    }

    @Test fun aMissingFolderFails() {
        assertEquals(Result.Failed, save(File(app.filesDir, "gone/a.mp3")))
    }

    @Test fun sharedStorageAsksForAllFilesAccessFirst() {
        assertEquals(Result.NeedsGrant(AccessGrant.AllFiles, null, sharedSong.path), save(sharedSong))
        assertEquals(setOf("b.mp3"), names(sharedDir))
    }

    @Test fun aPickedFolderIsUsedWithoutAllFilesAccess() {
        pickMusicFolder()
        assertEquals(Result.Saved("b.lrc"), save(sharedSong))
        assertEquals(synced, File(sharedDir, "b.lrc").readText())
        assertEquals(setOf("b.mp3", "b.lrc"), names(sharedDir))
    }

    @Test fun aPickedFolderNeverOverwritesWithoutConfirmation() {
        pickMusicFolder()
        File(sharedDir, "b.lrc").writeText("mine, and longer than the new text by quite a bit")
        assertEquals(Result.Exists("b.lrc"), save(sharedSong))
        assertEquals("mine, and longer than the new text by quite a bit", File(sharedDir, "b.lrc").readText())
        assertEquals(Result.Saved("b.lrc"), save(sharedSong, replace = "b.lrc"))
        assertEquals(synced, File(sharedDir, "b.lrc").readText())
    }

    @Test fun aNameTheProviderHadToChangeIsTakenBack() {
        pickMusicFolder()
        File(sharedDir, "b.lrc").writeText("mine")
        FakeStorageProvider.hidden = "b.lrc" // it appeared after the folder was listed
        assertEquals(Result.Exists("b.lrc"), save(sharedSong))
        assertEquals("mine", File(sharedDir, "b.lrc").readText())
        assertFalse(names(sharedDir).any { it.contains("(1)") })
    }

    private fun pickMusicFolder() {
        FakeStorageProvider.hidden = null
        Robolectric.buildContentProvider(FakeStorageProvider::class.java).create(
            ProviderInfo().apply {
                authority = TreeUriPaths.AUTHORITY
                exported = true
                grantUriPermissions = true
            },
        )
        app.contentResolver.takePersistableUriPermission(
            DocumentsContract.buildTreeDocumentUri(TreeUriPaths.AUTHORITY, "primary:Music"),
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }

    /**
     * The parts of Android's ExternalStorageProvider a save uses, on the real test folder. A plain provider speaking
     * the DocumentsContract protocol: Robolectric's resolver uses a query form that DocumentsProvider itself refuses.
     */
    class FakeStorageProvider : ContentProvider() {
        private fun file(uri: Uri) = File(TreeUriPaths.docIdToPath(DocumentsContract.getDocumentId(uri))!!)

        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            val f = file(uri)
            val found = if (uri.lastPathSegment == "children") f.listFiles()!!.filter { it.name != hidden } else listOf(f).filter { it.exists() }
            return MatrixCursor(projection!!).apply {
                for (x in found) addRow(projection.map { column ->
                    when (column) {
                        Document.COLUMN_DOCUMENT_ID -> TreeUriPaths.pathToDocId(x.path)
                        Document.COLUMN_DISPLAY_NAME -> x.name
                        Document.COLUMN_FLAGS -> if (x.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
                        else -> null
                    }
                })
            }
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            @Suppress("DEPRECATION") val uri = extras!!.getParcelable<Uri>("uri")!!
            when (method) {
                "android:createDocument" -> {
                    val name = extras.getString(Document.COLUMN_DISPLAY_NAME)!!
                    val wanted = File(file(uri), name)
                    val free = if (wanted.exists()) File(wanted.parentFile, "$name (1)") else wanted
                    check(free.createNewFile())
                    val created = DocumentsContract.buildDocumentUriUsingTree(uri, TreeUriPaths.pathToDocId(free.path))
                    return Bundle().apply { putParcelable("uri", created) }
                }
                "android:deleteDocument" -> check(file(uri).delete())
                else -> error("unexpected $method")
            }
            return Bundle()
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

        companion object {
            var hidden: String? = null
        }
    }
}
