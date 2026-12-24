package de.yurtemre.sonora.shared.text

/**
 * Text of a file somebody else wrote (lyrics, `.m3u`, `.cue`), whose encoding is not stated: UTF-8 or UTF-16 by its byte
 * order mark, else UTF-8, Shift-JIS, windows-1254 (Turkish) or windows-1252, whichever fits the bytes. Never throws.
 */
expect fun decodeText(bytes: ByteArray): String

/** [s] with letters and their marks in one character (NFC): macOS writes file names as `s` + cedilla, others as `ş`. */
internal expect fun composed(s: String): String
