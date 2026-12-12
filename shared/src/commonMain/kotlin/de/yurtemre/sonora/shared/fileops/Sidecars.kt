package de.yurtemre.sonora.shared.fileops

/**
 * Files that belong to an audio file: its CUE sheets and its cover images. A CUE sheet belongs to the audio file when
 * it has the same base name or when one of its `FILE` lines names the audio file.
 */
object Sidecars {
    val COVER_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    val LYRICS_EXTENSIONS = setOf("lrc", "txt")
    val AUDIO_EXTENSIONS = setOf("mp3", "flac", "ogg", "oga", "opus", "m4a", "aac", "wav", "wma", "aiff", "aif", "ape", "wv", "mka")

    /** Names that are a folder's cover rather than one file's: they travel only when no other audio file stays behind. */
    private val FOLDER_COVER_BASES = setOf("folder", "cover", "front", "album", "albumart", "albumartsmall")

    // group 1: the `FILE ` prefix, group 2: a quoted name, group 3: an unquoted name
    private val FILE_LINE = Regex("""(?im)^([ \t]*FILE[ \t]+)(?:"([^"\r\n]*)"|(\S+))""")

    data class Found(
        val cues: List<String>,
        val covers: List<String>,
        val lyrics: List<String> = emptyList(),
    ) {
        val all: List<String> get() = cues + covers + lyrics
    }

    /** Names of the audio files a CUE sheet refers to. */
    fun cueFileNames(cueText: String): List<String> =
        FILE_LINE.findAll(cueText).map { m -> if (m.groups[2] != null) m.groupValues[2] else m.groupValues[3] }.toList()

    private fun ext(name: String) = FileNaming.extension(name).removePrefix(".").lowercase()

    /**
     * Sidecars of [audioPath] next to it. Same-name covers (`song.jpg`) and same-name lyrics (`song.lrc`, `song.txt`)
     * always belong to the file. With [includeFolderCovers] (a move, not a rename) `folder.jpg`, `cover.jpg` and
     * friends belong to it only when no other audio file sits in the folder (except those in [alsoMoving]), since they
     * are shared otherwise.
     */
    fun find(audioPath: String, fs: FileOps, includeFolderCovers: Boolean = false, alsoMoving: Set<String> = emptySet()): Found {
        val dir = FileNaming.parent(audioPath)
        val audioName = FileNaming.fileName(audioPath)
        val base = FileNaming.baseName(audioPath)
        val names = fs.listNames(dir).sorted()
        val cues = names.filter { it.endsWith(".cue", ignoreCase = true) }.filter { name ->
            val path = FileNaming.join(dir, name)
            FileNaming.baseName(name).equals(base, ignoreCase = true) ||
                fs.readText(path)?.let { text -> cueFileNames(text).any { it.equals(audioName, ignoreCase = true) } } == true
        }
        val covers = names.filter { name -> ext(name) in COVER_EXTENSIONS && FileNaming.baseName(name).equals(base, ignoreCase = true) }.toMutableList()
        if (includeFolderCovers) {
            val others = names.filter { name ->
                ext(name) in AUDIO_EXTENSIONS && !name.equals(audioName, ignoreCase = true) && FileNaming.join(dir, name) !in alsoMoving
            }
            if (others.isEmpty()) {
                covers += names.filter { name -> ext(name) in COVER_EXTENSIONS && FileNaming.baseName(name).lowercase() in FOLDER_COVER_BASES && name !in covers }
            }
        }
        val lyrics = names.filter { name -> ext(name) in LYRICS_EXTENSIONS && FileNaming.baseName(name).equals(base, ignoreCase = true) }
        return Found(
            cues.map { FileNaming.join(dir, it) },
            covers.map { FileNaming.join(dir, it) },
            lyrics.map { FileNaming.join(dir, it) },
        )
    }

    /** [cueText] with every `FILE` line that names [oldName] now naming [newName]; other lines are untouched. */
    fun rewriteFileName(cueText: String, oldName: String, newName: String): String =
        FILE_LINE.replace(cueText) { m ->
            val quoted = m.groups[2] != null
            val current = if (quoted) m.groupValues[2] else m.groupValues[3]
            when {
                !current.equals(oldName, ignoreCase = true) -> m.value
                quoted || newName.any { it.isWhitespace() } -> m.groupValues[1] + "\"" + newName + "\""
                else -> m.groupValues[1] + newName
            }
        }
}
