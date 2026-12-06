package de.yurtemre.sonora.shared.alarm

import kotlinx.serialization.json.Json

/** JSON text of [AlarmsData] (the alarms file). Decoding never throws: anything unreadable is "no alarms". */
object AlarmsCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(data: AlarmsData): String = json.encodeToString(AlarmsData.serializer(), data)

    fun decode(text: String?): AlarmsData {
        if (text.isNullOrBlank()) return AlarmsData()
        return runCatching { json.decodeFromString(AlarmsData.serializer(), text) }
            .getOrNull()
            ?.let { d -> d.copy(alarms = d.alarms.distinctBy { it.id }.map { it.normalized() }) }
            ?: AlarmsData()
    }
}
