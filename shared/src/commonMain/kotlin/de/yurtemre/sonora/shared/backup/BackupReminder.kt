package de.yurtemre.sonora.shared.backup

/** Optional local reminder cadence for exporting a JSON backup (no background wakeups, checked when app is open). */
enum class BackupReminderInterval(val days: Int, val storageName: String) {
    Off(0, "off"),
    Days30(30, "30d"),
    Days60(60, "60d"),
    Days90(90, "90d"),
    ;

    companion object {
        fun fromStorage(raw: String?): BackupReminderInterval =
            entries.firstOrNull { it.storageName == raw } ?: Off
    }
}

object BackupReminder {
    private const val DAY_MS = 86_400_000L

    fun isDue(interval: BackupReminderInterval, lastBackupMs: Long, nowMs: Long): Boolean {
        if (interval == BackupReminderInterval.Off) return false
        if (lastBackupMs <= 0L) return true
        return (nowMs - lastBackupMs) >= interval.days * DAY_MS
    }

    fun daysSince(lastBackupMs: Long, nowMs: Long): Int? {
        if (lastBackupMs <= 0L) return null
        return ((nowMs - lastBackupMs).coerceAtLeast(0L) / DAY_MS).toInt()
    }
}
