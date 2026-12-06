package de.yurtemre.sonora.alarm

import android.content.Context
import de.yurtemre.sonora.shared.alarm.AlarmsCodec
import de.yurtemre.sonora.shared.alarm.AlarmsData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * The wake-up alarms, kept in one small JSON file in the app's private storage ([AlarmsCodec]). Deliberately separate
 * from settings and the database: alarms are not part of backup v1 and never leave the device. Every change reads the
 * file again first, so the receiver, the ring service and the settings screen never overwrite each other.
 */
class AlarmStore(private val file: File) {
    private val lock = Any()
    private val _data = MutableStateFlow(AlarmsData())

    /** The last known contents, for the UI. */
    val data: StateFlow<AlarmsData> = _data.asStateFlow()

    init {
        _data.value = readFile()
    }

    /** Re-reads the file (another component may have changed it). */
    fun snapshot(): AlarmsData = synchronized(lock) { readFile().also { _data.value = it } }

    /** Applies [transform] to the current contents, saves the result and returns it. */
    fun update(transform: (AlarmsData) -> AlarmsData): AlarmsData = synchronized(lock) {
        val next = transform(readFile())
        writeFile(next)
        _data.value = next
        next
    }

    private fun readFile(): AlarmsData =
        AlarmsCodec.decode(runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull())

    private fun writeFile(data: AlarmsData) {
        runCatching {
            file.parentFile?.mkdirs()
            val text = AlarmsCodec.encode(data)
            val tmp = File(file.path + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.writeText(text)
                tmp.delete()
            }
        }
    }

    companion object {
        const val FILE_NAME = "alarms.json"

        fun fileIn(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)
    }
}
