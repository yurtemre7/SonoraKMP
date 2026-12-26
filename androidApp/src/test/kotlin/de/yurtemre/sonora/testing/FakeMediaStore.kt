package de.yurtemre.sonora.testing

import android.app.Application
import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import org.robolectric.shadows.ShadowContentResolver

/** The system's index of audio files, as far as SonoraKMP asks it: rows by path, and the delete request. */
class FakeMediaStore(private val app: Application) : ContentProvider() {
    class Row(
        val id: Long, val path: String, var modified: Long = 1, var size: Long = 1,
        /** Null = what the test does not care about is the path, as text. */
        val tags: Map<String, Any>? = null,
    )
    val rows = mutableListOf<Row>()
    /** The thumbnail Android has for every album, as an image file; null = none. */
    var albumArt: java.io.File? = null
    /** Uris of every delete request made. */
    val deleteRequests = mutableListOf<List<Uri>>()

    fun install() = apply {
        attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, this)
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor {
        val columns = checkNotNull(projection)
        val byPath = selection == "${MediaStore.Audio.Media.DATA} = ?"
        return MatrixCursor(columns).apply {
            rows.filter { !byPath || it.path == args!!.single() }.sortedBy { it.id }.forEach { row ->
                addRow(columns.map {
                    when (it) {
                        MediaStore.Audio.Media._ID -> row.id
                        MediaStore.Audio.Media.DATE_MODIFIED -> row.modified
                        MediaStore.Audio.Media.SIZE -> row.size
                        MediaStore.Audio.Media.DATA -> row.path
                        else -> if (row.tags == null) row.path else row.tags[it]
                    }
                })
            }
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        @Suppress("DEPRECATION")
        val uris = extras?.getParcelable<android.content.ClipData>("clip_data")
        deleteRequests += List(uris?.itemCount ?: 0) { uris!!.getItemAt(it).uri }
        return Bundle().apply {
            putParcelable("result", PendingIntent.getActivity(app, 0, Intent("delete"), PendingIntent.FLAG_IMMUTABLE))
        }
    }

    override fun openTypedAssetFile(uri: Uri, mimeTypeFilter: String, opts: Bundle?): android.content.res.AssetFileDescriptor {
        val file = albumArt ?: throw java.io.FileNotFoundException("No album art")
        return android.content.res.AssetFileDescriptor(android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY), 0, -1)
    }

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
