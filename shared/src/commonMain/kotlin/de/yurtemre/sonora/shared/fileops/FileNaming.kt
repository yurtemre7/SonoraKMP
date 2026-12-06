package de.yurtemre.sonora.shared.fileops

/** File name rules shared by rename, restore and (later) move. Pure. */
object FileNaming {
    enum class NameCheck { Ok, Empty, InvalidChars, TooLong, Dots }

    /** Characters FAT and exFAT (SD cards) refuse, plus the path separators and NUL. */
    private const val FORBIDDEN = "/\\:*?\"<>|\u0000"
    const val MAX_BASE_LENGTH = 200

    /** `song.flac` to `song` and `.flac`; a name without an extension (or a leading dot only) has an empty extension. */
    fun split(fileName: String): Pair<String, String> {
        val dot = fileName.lastIndexOf('.')
        return if (dot <= 0) fileName to "" else fileName.substring(0, dot) to fileName.substring(dot)
    }

    fun fileName(path: String): String = path.trimEnd('/').substringAfterLast('/')
    fun baseName(path: String): String = split(fileName(path)).first

    /** Extension including the dot (`.flac`), empty when there is none. */
    fun extension(path: String): String = split(fileName(path)).second
    fun parent(path: String): String = path.trimEnd('/').substringBeforeLast('/', "")

    fun join(dir: String, name: String): String = "${dir.trimEnd('/')}/$name"

    /** Checks the name the user typed (without extension). Surrounding whitespace is ignored. */
    fun check(input: String): NameCheck {
        val name = input.trim()
        return when {
            name.isEmpty() -> NameCheck.Empty
            name.any { it in FORBIDDEN || it.code < 32 } -> NameCheck.InvalidChars
            name.length > MAX_BASE_LENGTH -> NameCheck.TooLong
            name.all { it == '.' } || name.endsWith(".") -> NameCheck.Dots
            else -> NameCheck.Ok
        }
    }

    /**
     * [path] itself when free, else `name (2).ext`, `name (3).ext`, ... in the same folder. Never returns a path for
     * which [exists] is true, so nothing is ever overwritten.
     */
    fun uniquePath(path: String, exists: (String) -> Boolean): String {
        if (!exists(path)) return path
        val dir = parent(path)
        val (base, ext) = split(fileName(path))
        var n = 2
        while (true) {
            val candidate = join(dir, "$base ($n)$ext")
            if (!exists(candidate)) return candidate
            n++
        }
    }
}
