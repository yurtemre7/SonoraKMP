package de.yurtemre.sonora.ui.screens.settings

import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.SearchTarget
import de.yurtemre.sonora.ui.navigation.Changelog
import de.yurtemre.sonora.ui.navigation.Diagnostics
import de.yurtemre.sonora.ui.navigation.Jam
import de.yurtemre.sonora.ui.navigation.Ledger
import de.yurtemre.sonora.ui.navigation.LedgerDuplicates
import de.yurtemre.sonora.ui.navigation.Licenses
import de.yurtemre.sonora.ui.navigation.SettingsAlarm
import de.yurtemre.sonora.ui.navigation.SettingsAlbumLookup
import de.yurtemre.sonora.ui.navigation.SettingsAnalysis
import de.yurtemre.sonora.ui.navigation.SettingsAppearance
import de.yurtemre.sonora.ui.navigation.SettingsBackup
import de.yurtemre.sonora.ui.navigation.SettingsBattery
import de.yurtemre.sonora.ui.navigation.SettingsCleanup
import de.yurtemre.sonora.ui.navigation.SettingsConnect
import de.yurtemre.sonora.ui.navigation.SettingsCueSuggestions
import de.yurtemre.sonora.ui.navigation.SettingsData
import de.yurtemre.sonora.ui.navigation.SettingsDeviceSync
import de.yurtemre.sonora.ui.navigation.SettingsEqualizer
import de.yurtemre.sonora.ui.navigation.SettingsFileAccess
import de.yurtemre.sonora.ui.navigation.SettingsGeneral
import de.yurtemre.sonora.ui.navigation.SettingsHeadphones
import de.yurtemre.sonora.ui.navigation.SettingsHomeLayout
import de.yurtemre.sonora.ui.navigation.SettingsInfo
import de.yurtemre.sonora.ui.navigation.SettingsLibrary
import de.yurtemre.sonora.ui.navigation.SettingsLyrics
import de.yurtemre.sonora.ui.navigation.SettingsNames
import de.yurtemre.sonora.ui.navigation.SettingsNowPlaying
import de.yurtemre.sonora.ui.navigation.SettingsOnline
import de.yurtemre.sonora.ui.navigation.SettingsOutputProfiles
import de.yurtemre.sonora.ui.navigation.SettingsPlayback
import de.yurtemre.sonora.ui.navigation.SettingsPrivacy
import de.yurtemre.sonora.ui.navigation.SettingsSound
import de.yurtemre.sonora.ui.navigation.SettingsTimers
import de.yurtemre.sonora.ui.navigation.SettingsTrash
import de.yurtemre.sonora.ui.navigation.SettingsUpdates
import de.yurtemre.sonora.ui.navigation.Stats

/** One thing the Settings search finds: a topic ([page] null) or a setting on [page]. A tap goes to [opens]. */
class SettingsEntry(
    @param:StringRes val title: Int,
    @param:StringRes val description: Int?,
    @param:StringRes val page: Int?,
    /** The screen the entry is shown on. */
    val shownOn: NavKey,
    val opens: NavKey,
)

/**
 * Everything the Settings search finds, page by page (SET-13). Add a new setting here too: `SettingsSearchTest` checks
 * that each page shows the settings listed for it.
 */
val SettingsIndex: List<SettingsEntry> = buildIndex {
    page(SettingsAppearance, R.string.settings_appearance_title) {
        setting(R.string.settings_theme_mode)
        setting(R.string.settings_amoled_title, R.string.settings_amoled_subtitle)
        setting(R.string.settings_color_source)
    }
    page(SettingsNowPlaying, R.string.settings_section_now_playing) {
        setting(R.string.settings_np_style_title)
        setting(R.string.settings_backdrop_title)
        setting(R.string.np_ctrl_seekbar_title)
        setting(R.string.settings_visualizer, R.string.settings_visualizer_subtitle)
        setting(R.string.np_ctrl_actions_title, R.string.np_ctrl_actions_explainer)
    }
    page(SettingsGeneral, R.string.settings_section_general, R.string.settings_hub_general_subtitle) {
        setting(R.string.settings_language_title)
        setting(R.string.settings_start_page, R.string.settings_start_page_subtitle)
        setting(R.string.home_layout_title, R.string.home_layout_row_subtitle, opens = SettingsHomeLayout)
        setting(R.string.settings_swipe_right)
        setting(R.string.settings_swipe_left)
        setting(R.string.settings_notification_action_title, R.string.settings_notification_action_subtitle)
    }
    page(SettingsPlayback, R.string.playback, R.string.settings_hub_playback_subtitle) {
        setting(R.string.settings_fade_songs, R.string.settings_fade_songs_subtitle)
        setting(R.string.settings_overlap_crossfade, R.string.settings_overlap_crossfade_subtitle)
        setting(R.string.settings_skip_silence, R.string.settings_skip_silence_subtitle)
        setting(R.string.settings_smart_shuffle, R.string.settings_smart_shuffle_subtitle)
        setting(R.string.settings_record_flip_pause, R.string.settings_record_flip_pause_subtitle)
        setting(R.string.settings_restore_last, R.string.settings_restore_last_subtitle)
        setting(R.string.settings_remember_position, R.string.settings_remember_position_subtitle)
        setting(R.string.settings_keep_playing, R.string.settings_keep_playing_subtitle)
        setting(R.string.settings_pause_on_duck, R.string.settings_pause_on_duck_subtitle)
        setting(R.string.settings_battery_title, R.string.settings_battery_subtitle, opens = SettingsBattery)
    }
    page(SettingsSound, R.string.settings_hub_sound_title, R.string.settings_hub_sound_subtitle) {
        setting(R.string.settings_replay_gain, R.string.settings_replay_gain_subtitle)
        setting(R.string.settings_replay_gain_preamp, R.string.settings_replay_gain_preamp_subtitle)
        setting(R.string.settings_measure_loudness_title, R.string.settings_measure_loudness_subtitle)
        setting(R.string.settings_song_effects_title, R.string.settings_song_effects_subtitle)
        setting(R.string.settings_hi_res_title, R.string.settings_hi_res_subtitle)
    }
    page(SettingsEqualizer, R.string.settings_hub_equalizer_title) {
        setting(R.string.eq_switch_title, R.string.eq_switch_subtitle)
        setting(R.string.eq_import_title, R.string.eq_import_subtitle)
        setting(R.string.eq_export_title, R.string.eq_export_subtitle)
        setting(R.string.eq_reset_title, R.string.eq_reset_subtitle)
    }
    page(SettingsHeadphones, R.string.settings_section_headphones, R.string.settings_hub_headphones_subtitle) {
        setting(R.string.settings_pause_on_disconnect, R.string.settings_pause_on_disconnect_subtitle)
        setting(R.string.settings_resume_on_connect, R.string.settings_resume_on_connect_subtitle)
        setting(R.string.settings_headset_double)
        setting(R.string.settings_headset_triple)
        setting(R.string.crossfeed_title, R.string.crossfeed_subtitle)
        setting(R.string.mfx_bluetooth_patch, R.string.mfx_bluetooth_patch_subtitle)
        setting(R.string.output_profiles_title, R.string.output_profiles_subtitle, opens = SettingsOutputProfiles)
    }
    page(SettingsTimers, R.string.settings_hub_timers_title) {
        setting(R.string.settings_sleep_default, R.string.settings_sleep_default_subtitle)
        setting(R.string.settings_sleep_fade, R.string.settings_sleep_fade_subtitle)
        setting(R.string.settings_finish_song, R.string.settings_finish_song_subtitle)
        setting(R.string.alarm_title, opens = SettingsAlarm)
    }
    page(SettingsLibrary, R.string.settings_section_library) {
        setting(R.string.settings_library_sync_now)
        setting(R.string.settings_library_exclude_folder, R.string.settings_library_exclude_folder_sub)
        setting(R.string.settings_library_min_length, R.string.settings_library_min_length_sub)
        setting(R.string.settings_library_nomedia, R.string.settings_library_nomedia_sub)
        setting(R.string.settings_hidden_songs_title)
        setting(R.string.settings_library_cue_scan, R.string.settings_library_cue_scan_sub)
        setting(R.string.settings_library_cue_single_file, R.string.settings_library_cue_single_file_sub)
        setting(R.string.settings_library_m3u_relative, R.string.settings_library_m3u_relative_sub)
    }
    page(SettingsNames, R.string.settings_library_artists_header, R.string.settings_hub_names_subtitle) {
        setting(R.string.settings_filter_features, R.string.settings_filter_features_subtitle)
        setting(R.string.settings_filter_artist, R.string.settings_filter_artist_subtitle)
        setting(R.string.settings_filter_video_tags, R.string.settings_filter_video_tags_subtitle)
        setting(R.string.settings_library_artist_delims, R.string.settings_library_artist_delims_sub)
        setting(R.string.settings_library_artist_exceptions, R.string.settings_library_artist_exceptions_sub)
        setting(R.string.settings_local_artist_images, R.string.settings_local_artist_images_subtitle)
        setting(R.string.settings_library_genre_split, R.string.settings_library_genre_split_sub)
    }
    page(SettingsLyrics, R.string.settings_library_lyrics_header, R.string.settings_hub_lyrics_subtitle) {
        setting(R.string.batch_lyrics_title)
        setting(R.string.settings_lyrics_restore_title)
    }
    page(SettingsAnalysis, R.string.settings_section_analysis, R.string.settings_hub_analysis_subtitle) {
        setting(R.string.settings_loudness_now_title, R.string.settings_loudness_now_subtitle)
        setting(R.string.analysis_retry_title)
        setting(R.string.analysis_start_over_title, R.string.analysis_start_over_subtitle)
        setting(R.string.settings_loudness_scan_title, R.string.settings_loudness_scan_subtitle)
        setting(R.string.analysis_moments_title)
    }
    page(SettingsCleanup, R.string.settings_hub_cleanup_title, R.string.settings_hub_cleanup_subtitle) {
        setting(R.string.ledger_title, R.string.ledger_settings_subtitle, opens = Ledger)
        setting(R.string.settings_duplicates_title, opens = LedgerDuplicates)
        setting(R.string.album_batch_title, R.string.album_batch_settings_sub, opens = SettingsAlbumLookup)
        setting(R.string.cue_review_title, opens = SettingsCueSuggestions)
        setting(R.string.settings_all_files_title)
        setting(R.string.settings_file_diag_title, R.string.settings_file_diag_sub, opens = SettingsFileAccess)
        setting(R.string.fileops_trash_title, R.string.fileops_trash_subtitle, opens = SettingsTrash)
    }
    page(Stats, R.string.settings_stats_title, R.string.view_statistics_subtitle) {}
    page(SettingsConnect, R.string.settings_hub_connect_title, R.string.settings_hub_connect_subtitle) {
        setting(R.string.settings_devicesync_title, R.string.settings_devicesync_subtitle, opens = SettingsDeviceSync)
        setting(R.string.jam_title, R.string.settings_jam_subtitle, opens = Jam())
        setting(R.string.settings_jam_warm_discovery)
        setting(R.string.settings_speaker_delay, R.string.settings_speaker_delay_subtitle)
    }
    page(SettingsOnline, R.string.online_title) {
        setting(R.string.online_global_title, R.string.online_global_subtitle)
        setting(R.string.online_lyrics_title)
        setting(R.string.online_metadata_title)
        setting(R.string.online_cover_art_title)
    }
    page(SettingsBackup, R.string.settings_backup_title, R.string.settings_hub_backup_subtitle) {
        setting(R.string.settings_backup_export_title, R.string.settings_backup_export_body)
        setting(R.string.settings_backup_import_title, R.string.settings_backup_import_body)
        setting(R.string.backup_reminder_title)
    }
    page(SettingsData, R.string.settings_hub_data_title, R.string.settings_hub_data_subtitle) {
        setting(R.string.settings_privacy_title, R.string.privacy_subtitle, opens = SettingsPrivacy)
        setting(R.string.settings_reset_title)
    }
    page(SettingsUpdates, R.string.settings_updates_title, R.string.settings_updates_subtitle) {
        setting(R.string.check_for_updates, R.string.check_for_updates_subtitle)
        setting(R.string.update_channel_title)
        setting(R.string.settings_auto_updates, R.string.settings_auto_updates_subtitle)
        setting(R.string.settings_changelog, R.string.settings_changelog_subtitle, opens = Changelog)
    }
    page(SettingsInfo, R.string.settings_info_title, R.string.settings_hub_about_subtitle) {
        setting(R.string.settings_about_title)
        setting(R.string.settings_licenses, R.string.settings_licenses_subtitle, opens = Licenses)
        setting(R.string.settings_source, R.string.settings_source_subtitle)
        setting(R.string.settings_developer, R.string.settings_developer_subtitle)
        setting(R.string.settings_telegram, R.string.settings_telegram_subtitle)
    }
    page(Diagnostics, R.string.diagnostics_title, R.string.diagnostics_settings_subtitle) {}
}

/** The entries matching [query], best first, with [text] in the app's language; empty for a blank query. */
fun searchSettings(query: String, entries: List<SettingsEntry> = SettingsIndex, text: (Int) -> String): List<SettingsEntry> =
    entries
        .map { it to SearchTarget.setting(text(it.title), it.page?.let(text).orEmpty(), it.description?.let(text).orEmpty()).score(query) }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .map { it.first }

private class PageScope(private val key: NavKey, private val title: Int, private val out: MutableList<SettingsEntry>) {
    fun setting(title: Int, description: Int? = null, opens: NavKey = key) {
        out += SettingsEntry(title, description, this.title, key, opens)
    }
}

private class IndexScope {
    val out = mutableListOf<SettingsEntry>()
    fun page(key: NavKey, title: Int, description: Int? = null, settings: PageScope.() -> Unit) {
        out += SettingsEntry(title, description, null, key, key)
        PageScope(key, title, out).settings()
    }
}

private fun buildIndex(build: IndexScope.() -> Unit): List<SettingsEntry> = IndexScope().apply(build).out
