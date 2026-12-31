package de.yurtemre.sonora.shared.db

import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.MfxPreset
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.ReplayGainSource
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongEffects

fun SongEntity.toModel(favorite: FavoriteSongEntity? = null): Song = Song(
    id = id, title = title, artist = artist, album = album, durationMs = durationMs, filePath = filePath,
    artworkPath = artworkPath, format = format, bitrate = bitrate, sampleRate = sampleRate,
    lastModifiedMs = lastModifiedMs, dateAddedMs = dateAddedMs, fileSize = fileSize, hasLyrics = hasLyrics, seedColor = seedColor,
    trackNumber = trackNumber, discNumber = discNumber, albumArtist = albumArtist, genre = genre, year = year, albumId = albumId,
    replayGain = if (rgTrackGain == null && rgAlbumGain == null && rgTrackPeak == null && rgAlbumPeak == null) null
    else ReplayGainInfo(rgTrackGain, rgAlbumGain, rgTrackPeak, rgAlbumPeak),
    replayGainScanned = rgScanned,
    durationVerified = durationVerified,
    tagsRead = tagsRead,
    r128 = R128Info(r128TrackLufs, r128Peak, r128Blocks, r128State, r128FileSig),
    analysis = AnalysisInfo(bpm, bpmConfidence, energy, analysisState),
    isFavorite = favorite != null,
    favoriteDateMs = favorite?.favoritedAtMs,
)

/** Computed loudness is never stored as tag values: only a [ReplayGainSource.Tag] info reaches the `rg_*` columns. */
fun Song.toEntity(): SongEntity = tagGain().let { rg -> SongEntity(
    id = id, title = title, artist = artist, album = album, durationMs = durationMs, filePath = filePath,
    artworkPath = artworkPath, format = format, bitrate = bitrate, sampleRate = sampleRate,
    lastModifiedMs = lastModifiedMs, dateAddedMs = dateAddedMs, fileSize = fileSize, hasLyrics = hasLyrics, seedColor = seedColor,
    trackNumber = trackNumber, discNumber = discNumber, albumArtist = albumArtist, genre = genre, year = year, albumId = albumId,
    rgTrackGain = rg?.trackGain, rgAlbumGain = rg?.albumGain,
    rgTrackPeak = rg?.trackPeak, rgAlbumPeak = rg?.albumPeak, rgScanned = replayGainScanned,
    durationVerified = durationVerified,
    tagsRead = tagsRead,
    r128TrackLufs = r128.trackLufs, r128Peak = r128.peak, r128Blocks = r128.blocks,
    r128State = r128.state, r128FileSig = r128.fileSig,
    bpm = analysis.bpm, bpmConfidence = analysis.bpmConfidence, energy = analysis.energy, analysisState = analysis.state,
) }

private fun Song.tagGain(): ReplayGainInfo? = replayGain?.takeIf { it.source == ReplayGainSource.Tag }

/** Entries must belong to this playlist; order by position. */
fun PlaylistEntity.toModel(entries: List<PlaylistEntryEntity>): Playlist = Playlist(
    id = id, name = name, songIds = entries.sortedBy { it.position }.map { it.songId },
    coverPath = coverPath, description = description,
)

fun Playlist.toEntity(createdAtMs: Long, position: Int): PlaylistEntity =
    PlaylistEntity(id = id, name = name, description = description, coverPath = coverPath,
        createdAtMs = createdAtMs, position = position)

fun Playlist.toEntryEntities(pathOf: (Long) -> String? = { null }): List<PlaylistEntryEntity> =
    songIds.mapIndexed { i, sid -> PlaylistEntryEntity(id, i, sid, pathOf(sid)) }

/** Groups all entries by playlist and builds models in playlist order. */
fun buildPlaylists(playlists: List<PlaylistEntity>, entries: List<PlaylistEntryEntity>): List<Playlist> {
    val byId = entries.groupBy { it.playlistId }
    return playlists.map { it.toModel(byId[it.id].orEmpty()) }
}

fun SongEffectsEntity.toModel() = SongEffects(
    preset = MfxPreset.fromStorage(preset), speed = speed, pitch = pitch, bassBoost = bassBoost, warmth = warmth, loFi = loFi,
    customEq = customEq, customEqGains = customEqGains?.split(' ')?.mapNotNull { it.toDoubleOrNull() },
)

fun SongEffects.toEntity(songId: Long, filePath: String) = SongEffectsEntity(
    songId, filePath, preset?.storageName, speed, pitch, bassBoost, warmth, loFi, customEq, customEqGains?.joinToString(" "),
)
