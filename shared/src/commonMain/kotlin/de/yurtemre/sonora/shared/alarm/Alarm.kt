package de.yurtemre.sonora.shared.alarm

import kotlinx.datetime.DayOfWeek
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What an alarm plays. A missing source or an empty library falls back to the system alarm sound at ring time. */
@Serializable
sealed interface AlarmSource {
    /** The phone's default alarm sound (also the fallback when the chosen music cannot be played). */
    @Serializable @SerialName("default") data object DefaultSound : AlarmSource

    @Serializable @SerialName("song") data class Song(val id: Long) : AlarmSource

    @Serializable @SerialName("playlist") data class Playlist(val id: String) : AlarmSource

    /** An album, identified like the album screen does: [name] (placeholder-normalised) and album artist. */
    @Serializable @SerialName("album") data class Album(val name: String, val artist: String) : AlarmSource
}

/**
 * One wake-up alarm. [repeatDays] is a bit mask (see [AlarmDays]); 0 means "once": it rings at the next [hour]:[minute]
 * and then switches itself off. [fadeInSec] 0 starts at the user's volume at once.
 */
@Serializable
data class Alarm(
    val id: String,
    val hour: Int,
    val minute: Int,
    val repeatDays: Int = 0,
    val source: AlarmSource = AlarmSource.DefaultSound,
    val fadeInSec: Int = DEFAULT_FADE_IN_SEC,
    val snoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES,
    val enabled: Boolean = true,
    val label: String = "",
) {
    /** Clamps every field into its valid range (a hand-edited or older file never crashes the scheduler). */
    fun normalized(): Alarm = copy(
        hour = hour.coerceIn(0, 23),
        minute = minute.coerceIn(0, 59),
        repeatDays = repeatDays and AlarmDays.ALL,
        fadeInSec = fadeInSec.coerceIn(0, MAX_FADE_IN_SEC),
        snoozeMinutes = snoozeMinutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES),
        label = label.trim().take(MAX_LABEL),
    )

    companion object {
        const val DEFAULT_FADE_IN_SEC = 30
        const val MAX_FADE_IN_SEC = 600
        const val DEFAULT_SNOOZE_MINUTES = 9
        const val MIN_SNOOZE_MINUTES = 1
        const val MAX_SNOOZE_MINUTES = 60
        const val MAX_LABEL = 40
        val FADE_CHOICES_SEC = listOf(0, 15, 30, 60, 120, 300)
        val SNOOZE_CHOICES_MINUTES = listOf(1, 5, 9, 10, 15, 30)
    }
}

/** Repeat days as a bit mask: bit 0 = Monday ... bit 6 = Sunday. */
object AlarmDays {
    const val ALL = 0b1111111
    const val WEEKDAYS = 0b0011111
    const val WEEKEND = 0b1100000

    fun bit(day: DayOfWeek): Int = 1 shl day.ordinal // MONDAY = 0 ... SUNDAY = 6

    fun contains(mask: Int, day: DayOfWeek): Boolean = mask and bit(day) != 0

    fun toggle(mask: Int, day: DayOfWeek): Int = (mask xor bit(day)) and ALL

    /** Days in week order, Monday first. */
    fun days(mask: Int): List<DayOfWeek> = DayOfWeek.entries.filter { contains(mask, it) }
}

/** Everything the alarm feature keeps on the device: the alarms and the pending snoozes (alarm id to absolute fire time). */
@Serializable
data class AlarmsData(
    val alarms: List<Alarm> = emptyList(),
    val snoozes: Map<String, Long> = emptyMap(),
) {
    fun alarm(id: String): Alarm? = alarms.firstOrNull { it.id == id }

    fun upsert(alarm: Alarm): AlarmsData {
        val a = alarm.normalized()
        // Saving an alarm (re)arms it from scratch: a snooze of its old time no longer applies.
        val base = copy(snoozes = snoozes - a.id)
        return if (alarms.any { it.id == a.id }) base.copy(alarms = alarms.map { if (it.id == a.id) a else it }) else base.copy(alarms = alarms + a)
    }

    /** Removes the alarm and its snooze. */
    fun delete(id: String): AlarmsData = copy(alarms = alarms.filterNot { it.id == id }, snoozes = snoozes - id)

    /** Switching an alarm off (or on again) also drops its pending snooze. */
    fun setEnabled(id: String, enabled: Boolean): AlarmsData =
        copy(alarms = alarms.map { if (it.id == id) it.copy(enabled = enabled) else it }, snoozes = snoozes - id)
}
