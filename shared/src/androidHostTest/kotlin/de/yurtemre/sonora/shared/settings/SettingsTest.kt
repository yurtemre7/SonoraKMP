package de.yurtemre.sonora.shared.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import de.yurtemre.sonora.shared.home.WordMix
import de.yurtemre.sonora.shared.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsTest {
    private fun newRepo() = SettingsRepository(PreferenceDataStoreFactory.createWithPath {
        java.io.File.createTempFile("settings", ".preferences_pb").also { it.delete() }.toOkioPath()
    })

    @Test fun effectsChangeTogetherAndLeaveTheRest() = runBlocking {
        val repo = newRepo()
        repo.setUserName("Emi")
        repo.updateEffects { it.copy(preset = MfxPreset.Slowed, speed = 0.85, customEqGains = listOf(1.0, 2.0)).withEq(bass = true) }
        val after = repo.updateEffects { it.withEq(warmth = true) }
        assertEquals(SongEffects(MfxPreset.Slowed, 0.85, warmth = true, customEqGains = listOf(1.0, 2.0)), after)
        assertEquals(after, SongEffects.of(repo.settings.first()))
        assertEquals("Emi", repo.settings.first().userName)
        assertEquals(SongEffects(customEq = true), SongEffects(loFi = true).withEq(custom = true), "custom EQ turns the others off")
        repo.updateEffects { SongEffects() }
        assertEquals(AppSettings(userName = "Emi"), repo.settings.first())
    }

    /** One switch was for the analysis and the loudness until D-175. */
    @Test fun whoHadTheAnalysisOffGetsNoLoudnessEitherUntilTheyChoose() = runBlocking {
        val old = newRepo()
        old.edit { it[SettingsKeys.SCAN_LOUDNESS] = false }
        assertEquals(false, old.settings.first().measureLoudness)
        old.setScanLoudness(true)
        assertEquals(listOf(true, false), old.settings.first().let { listOf(it.scanLoudness, it.measureLoudness) })

        val fresh = newRepo()
        fresh.setScanLoudness(false)
        assertEquals(true, fresh.settings.first().measureLoudness)
        fresh.setMeasureLoudness(false)
        assertEquals(false, fresh.settings.first().measureLoudness)
    }

    @Test fun defaultsAndEverySetterRoundTrip() = runBlocking {
        val repo = newRepo()
        val fresh = repo.settings.first()
        // SPEC §5.3 defaults (spot-checked literally, then the full data-class default).
        assertEquals(ThemeColorSource.Afterglow, fresh.themeColorSource)
        assertEquals(0xFFE5573BL, fresh.defaultThemeColor)
        assertEquals("", fresh.userName)
        assertEquals(5, fresh.sleepTimerDefaultMinutes)
        assertEquals(10, fresh.sleepTimerFadeOutSeconds)
        assertEquals(UpdateChannel.Stable, fresh.updateChannel)
        assertEquals(FavoritesSort.Date, fresh.favoritesSortBy)
        assertEquals(false, fresh.favoritesSortAscending)
        assertEquals(AppSettings(), fresh)

        suspend fun <T> check(name: String, value: T, set: suspend (T) -> Unit, get: (AppSettings) -> T) {
            set(value)
            assertEquals(value, get(repo.settings.first()), name)
        }
        with(repo) {
            check("themeMode", ThemeModeSetting.Dark, ::setThemeMode) { it.themeMode }
            check("defaultThemeColor", 0xFF112233L, ::setDefaultThemeColor) { it.defaultThemeColor }
            check("amoledDark", true, ::setAmoledDark) { it.amoledDark }
            check("blurredBackgrounds", true, ::setBlurredBackgrounds) { it.blurredBackgrounds }
            check("playerBackdrop", PlayerBackdrop.Aurora, ::setPlayerBackdrop) { it.playerBackdrop }
            check("nowPlayingStyle", NowPlayingStyle.entries.last(), ::setNowPlayingStyle) { it.nowPlayingStyle }
            check("m3uRelativePaths", false, ::setM3uRelativePaths) { it.m3uRelativePaths }
            check("cueScan", true, ::setCueScan) { it.cueScan }
            check("cueSingleFile", true, ::setCueSingleFile) { it.cueSingleFile }
            check("seekbarStyle", SeekbarStyle.Flat, ::setSeekbarStyle) { it.seekbarStyle }
            check("nowPlayingActions", listOf(NowPlayingAction.Sleep, NowPlayingAction.Favorite), ::setNowPlayingActions) { it.nowPlayingActions }
            check("nowPlayingActionsNone", emptyList(), ::setNowPlayingActions) { it.nowPlayingActions }
            check("preferLocalArtistImages", false, ::setPreferLocalArtistImages) { it.preferLocalArtistImages }
            check("showVisualizer", true, ::setShowVisualizer) { it.showVisualizer }
            check("immersiveMode", true, ::setImmersiveMode) { it.immersiveMode }
            check("useGreetingTitle", true, ::setUseGreetingTitle) { it.useGreetingTitle }
            check("userName", "Emi", ::setUserName) { it.userName }
            check("appLocale", AppLocale.entries.last(), ::setAppLocale) { it.appLocale }
            check("defaultStartPage", 3, ::setDefaultStartPage) { it.defaultStartPage }
            setDefaultStartPage(9); assertEquals(3, settings.first().defaultStartPage, "startPage clamp")
            setStartView(home = true, page = 2)
            settings.first().let { assertEquals(true to 3, it.startOnHome to it.defaultStartPage, "home keeps page") }
            setStartView(home = false, page = 1)
            settings.first().let { assertEquals(false to 1, it.startOnHome to it.defaultStartPage, "tab view") }
            setStartView(home = false, page = 9)
            assertEquals(3, settings.first().defaultStartPage, "setStartView clamp")
            check("homeStyle", HomeStyle.Page, ::setHomeStyle) { it.home.style!! }
            check("homeCards", HomeParts.default(HomeCard.entries).reversed().mapIndexed { i, st -> st.copy(visible = i % 2 == 0) }, ::setHomeCards) { it.home.cards }
            check("homeCardsLook", CardsLook.Classic, ::setHomeCardsLook) { it.home.cardsLook }
            check("homeCardsDaily", true, ::setHomeCardsDaily) { it.home.cardsDaily }
            check("homeShelves", HomeParts.default(HomeShelf.entries).reversed().mapIndexed { i, st -> st.copy(visible = i % 2 == 0) }, ::setHomeShelves) { it.home.shelves }
            check("homeSentences", HomeParts.default(HomeSentence.entries).reversed().mapIndexed { i, st -> st.copy(visible = i % 2 == 0) }, ::setHomeSentences) { it.home.sentences }
            check("homeShelfName", "Mum's records", ::setHomeShelfName) { it.home.shelfName }
            check("homeShelfLying", true, ::setHomeShelfLying) { it.home.shelfLying }
            check("homeSpineWidth", SpineWidth.Plays, ::setHomeSpineWidth) { it.home.spineWidth }
            check("homeSpineCoverColours", false, ::setHomeSpineCoverColours) { it.home.spineCoverColours }
            check("homePageLarge", true, ::setHomePageLarge) { it.home.pageLarge }
            check("homeDayLater", false, ::setHomeDayLater) { it.home.dayLater }
            check("homeJukebox", List(20) { i -> "album $i".takeIf { i % 3 > 0 } }, ::setHomeJukebox) { it.home.jukebox }
            check("homeJukeboxTwenty", true, ::setHomeJukeboxTwenty) { it.home.jukeboxTwenty }
            check("homeJukeboxKeys", false, ::setHomeJukeboxKeys) { it.home.jukeboxKeys }
            check("homeJukeboxName", "Bar", ::setHomeJukeboxName) { it.home.jukeboxName }
            check("homeWords", WordMix.Choice(WordMix.Mood.Calm, 1990, WordMix.Memory.Forgotten), ::setHomeWords) { it.home.words!! }
            check("gridColumns", 4, ::setGridColumns) { it.gridColumns }
            setGridColumns(9); assertEquals(5, settings.first().gridColumns, "grid clamp")
            assertEquals(0, settings.first().artistGridColumns, "artist grid defaults to the list")
            check("artistGridColumns", 3, ::setArtistGridColumns) { it.artistGridColumns }
            setArtistGridColumns(9); assertEquals(5, settings.first().artistGridColumns, "artist grid clamp")
            setArtistGridColumns(0); assertEquals(0, settings.first().artistGridColumns, "artist grid list")
            check("keepPlayingOnClose", true, ::setKeepPlayingOnClose) { it.keepPlayingOnClose }
            check("restoreLastPlayedSong", false, ::setRestoreLastPlayedSong) { it.restoreLastPlayedSong }
            check("replayGainMode", ReplayGainMode.entries.last(), ::setReplayGainMode) { it.replayGainMode }
            check("replayGainPreampDb", -4.5, ::setReplayGainPreampDb) { it.replayGainPreampDb }
            setReplayGainPreampDb(99.0); assertEquals(12.0, settings.first().replayGainPreampDb, "preamp clamps high")
            setReplayGainPreampDb(-99.0); assertEquals(-12.0, settings.first().replayGainPreampDb, "preamp clamps low")
            setReplayGainPreampDb(1.3); assertEquals(1.5, settings.first().replayGainPreampDb, "preamp snaps to 0.5 dB")
            setReplayGainPreampDb(Double.NaN); assertEquals(0.0, settings.first().replayGainPreampDb, "preamp NaN is 0")
            check("pauseOnDuck", true, ::setPauseOnDuck) { it.pauseOnDuck }
            check("pauseOnDisconnect", false, ::setPauseOnDisconnect) { it.pauseOnDisconnect }
            check("resumeOnConnect", true, ::setResumeOnConnect) { it.resumeOnConnect }
            check("bluetoothMfxPatch", true, ::setBluetoothMfxPatch) { it.bluetoothMfxPatch }
            check("sleepTimerDefaultMinutes", 20, ::setSleepTimerDefaultMinutes) { it.sleepTimerDefaultMinutes }
            setSleepTimerDefaultMinutes(45); assertEquals(30, settings.first().sleepTimerDefaultMinutes, "old 45 min snaps")
            setSleepTimerDefaultMinutes(50); assertEquals(60, settings.first().sleepTimerDefaultMinutes, "snaps to nearest")
            check("sleepTimerFadeOutSeconds", 60, ::setSleepTimerFadeOutSeconds) { it.sleepTimerFadeOutSeconds }
            setSleepTimerFadeOutSeconds(5); assertEquals(0, settings.first().sleepTimerFadeOutSeconds, "fade snaps")
            check("sleepTimerFinishSong", true, ::setSleepTimerFinishSong) { it.sleepTimerFinishSong }
            assertEquals(false, settings.first().hiResOutput, "hi-res output is off until switched on")
            check("hiResOutput", true, ::setHiResOutput) { it.hiResOutput }
            assertEquals(false, settings.first().songEffectsOverride, "the queue's effects win until switched on")
            check("songEffectsOverride", true, ::setSongEffectsOverride) { it.songEffectsOverride }
            check("skipSilence", true, ::setSkipSilence) { it.skipSilence }
            check("recordFlipPause", true, ::setRecordFlipPause) { it.recordFlipPause }
            check("smartShuffle", true, ::setSmartShuffle) { it.smartShuffle }
            check("fadeBetweenSongsSeconds", 8, ::setFadeBetweenSongsSeconds) { it.fadeBetweenSongsSeconds }
            setFadeBetweenSongsSeconds(5); assertEquals(4, settings.first().fadeBetweenSongsSeconds, "fade snaps")
            check("overlapCrossfade", true, ::setOverlapCrossfade) { it.overlapCrossfade }
            check("jamWarmDiscovery", false, ::setJamWarmDiscovery) { it.jamWarmDiscovery }
            check("jamSpeakerDelayMs", -120, ::setJamSpeakerDelayMs) { it.jamSpeakerDelayMs }
            setJamSpeakerDelayMs(900); assertEquals(500, settings.first().jamSpeakerDelayMs, "speaker delay clamps up")
            setJamSpeakerDelayMs(-900); assertEquals(-500, settings.first().jamSpeakerDelayMs, "speaker delay clamps down")
            check("playEventRetentionMonths", 36, ::setPlayEventRetentionMonths) { it.playEventRetentionMonths }
            setPlayEventRetentionMonths(5); assertEquals(12, settings.first().playEventRetentionMonths, "unknown retention resets to default")
            check("rememberPositionMinutes", 45, ::setRememberPositionMinutes) { it.rememberPositionMinutes }
            check("rememberPositionMinutes never", 0, ::setRememberPositionMinutes) { it.rememberPositionMinutes }
            setRememberPositionMinutes(7); assertEquals(20, settings.first().rememberPositionMinutes, "unknown threshold resets to default")
            check("repeatMode", RepeatMode.entries.last(), ::setRepeatMode) { it.repeatMode }
            check("volume", 0.4, ::setVolume) { it.volume }
            check("speed", 1.25, ::setSpeed) { it.speed }
            check("pitch", 0.85, ::setPitch) { it.pitch }
            check("mfxPreset", MfxPreset.entries.last(), ::setMfxPreset) { it.mfxPreset }
            check("mfxPreset=null", null, ::setMfxPreset) { it.mfxPreset }
            check("mfxReverb", true, ::setMfxReverbEnabled) { it.mfxReverbEnabled }
            check("mfxLofi", true, ::setMfxLofiEnabled) { it.mfxLofiEnabled }
            check("mfxBass", true, ::setMfxBassBoostEnabled) { it.mfxBassBoostEnabled }
            check("mfxCustomEq", true, ::setMfxCustomEqEnabled) { it.mfxCustomEqEnabled }
            check("mfxGains", listOf(1.5, -2.0, 0.0), ::setMfxCustomEqGains) { it.mfxCustomEqGains }
            check("mfxGains=null", null, ::setMfxCustomEqGains) { it.mfxCustomEqGains }
            check("parametricEq", true, ::setParametricEqEnabled) { it.parametricEqEnabled }
            check("parametricEqProfile", "Preamp: -3.0 dB\nFilter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.00\n", ::setParametricEqProfile) { it.parametricEqProfile }
            check("parametricEqProfile=null", null, ::setParametricEqProfile) { it.parametricEqProfile }
            check("crossfeedStrength", CrossfeedStrength.High, ::setCrossfeedStrength) { it.crossfeedStrength }
            check("crossfeedHeadphonesOnly", false, ::setCrossfeedHeadphonesOnly) { it.crossfeedHeadphonesOnly }
            check("headsetDoublePress", HeadsetAction.SeekForward, ::setHeadsetDoublePress) { it.headsetDoublePress }
            check("headsetTriplePress", HeadsetAction.Nothing, ::setHeadsetTriplePress) { it.headsetTriplePress }
            check("filterTitleFeatures", true, ::setFilterTitleFeatures) { it.filterTitleFeatures }
            check("filterTitleArtist", true, ::setFilterTitleArtist) { it.filterTitleArtist }
            check("filterTitleVideoTags", true, ::setFilterTitleVideoTags) { it.filterTitleVideoTags }
            check("songSort", SongSort.entries.last() to false, { setSongSort(it.first, it.second) }) { it.songSortBy to it.songSortAscending }
            check("albumSort", AlbumSort.entries.last() to false, { setAlbumSort(it.first, it.second) }) { it.albumSortBy to it.albumSortAscending }
            check("artistSort", ArtistSort.entries.last() to false, { setArtistSort(it.first, it.second) }) { it.artistSortBy to it.artistSortAscending }
            check("playlistSort", PlaylistSort.entries.last() to false, { setPlaylistSort(it.first, it.second) }) { it.playlistSortBy to it.playlistSortAscending }
            check("favoritesSort", FavoritesSort.entries.first() to true, { setFavoritesSort(it.first, it.second) }) { it.favoritesSortBy to it.favoritesSortAscending }
            check("songActivityView", SongActivityView.entries.last(), ::setSongActivityView) { it.songActivityView }
            addColorlessArtworkPath("/a"); addColorlessArtworkPath("/b")
            assertEquals(setOf("/a", "/b"), settings.first().colorlessArtworkPaths)
            addLedgerIgnored("dup:a"); addLedgerIgnored("art:/b")
            assertEquals(setOf("dup:a", "art:/b"), settings.first().ledgerIgnored)
            clearLedgerIgnored()
            assertEquals(emptySet(), settings.first().ledgerIgnored)
            check("scanFolder", "/music" to "content://x", { setScanFolder(it.first, it.second) }) { it.scanFolderPath to it.scanFolderUri }
            check("postponeSync", 777L, ::setPostponeSyncUntil) { it.postponeSyncUntilMs }
            recordSync(1_000L, 50L)
            settings.first().let { assertEquals(Triple(1_000L, 50L, 0L), Triple(it.lastSyncTimestampMs, it.lastSyncDurationMs, it.postponeSyncUntilMs)) }
            check("onboarding", true, ::setOnboardingCompleted) { it.onboardingCompleted }
            check("autoCheckUpdates", false, ::setAutoCheckUpdates) { it.autoCheckUpdates }
            check("updateChannel", UpdateChannel.Main, ::setUpdateChannel) { it.updateChannel }
            assertEquals(UpdateChannel.Main, UpdateChannel.fromStorage("nightly"))
            check("lastUpdateCheck", 123L, ::setLastUpdateCheckMs) { it.lastUpdateCheckMs }
            check("rateLimitReset", 456L, ::setUpdateRateLimitResetMs) { it.updateRateLimitResetMs }

            // Colour source writes the Flutter legacy mirrors (use_material_you, use_dynamic_theme).
            for (src in ThemeColorSource.entries) {
                setThemeColorSource(src)
                val s = settings.first()
                assertEquals(src, s.themeColorSource, "colorSource $src")
                assertEquals(SettingsRepository.legacyMirror(src), s.useMaterialYou to s.useDynamicTheme, "mirror $src")
            }
        }
        // Backdrop: nothing stored + legacy flag reads as Blur; the setter mirrors the legacy flag.
        val legacyBlur = newRepo()
        assertEquals(PlayerBackdrop.Tint, legacyBlur.settings.first().playerBackdrop)
        legacyBlur.setBlurredBackgrounds(true)
        assertEquals(PlayerBackdrop.Blur, legacyBlur.settings.first().playerBackdrop)
        legacyBlur.setPlayerBackdrop(PlayerBackdrop.Mesh)
        legacyBlur.settings.first().let {
            assertEquals(PlayerBackdrop.Mesh, it.playerBackdrop)
            assertEquals(true, it.blurredBackgrounds)
        }
        legacyBlur.setPlayerBackdrop(PlayerBackdrop.Tint)
        legacyBlur.settings.first().let {
            assertEquals(PlayerBackdrop.Tint, it.playerBackdrop)
            assertEquals(false, it.blurredBackgrounds)
        }
        // Legacy-only store (Flutter restore): source derived from the mirrors.
        val legacy = newRepo()
        legacy.edit { it[SettingsKeys.USE_MATERIAL_YOU] = false; it[SettingsKeys.USE_DYNAMIC_THEME] = true }
        assertEquals(ThemeColorSource.AlbumArt, legacy.settings.first().themeColorSource)
        legacy.edit { it[SettingsKeys.USE_MATERIAL_YOU] = true }
        assertEquals(ThemeColorSource.System, legacy.settings.first().themeColorSource)
    }

    @Test fun onlineSwitchesDefaultOffAndRoundTrip() = runBlocking {
        val repo = newRepo()
        val fresh = repo.settings.first()
        assertEquals(false, fresh.onlineFeaturesEnabled)
        assertEquals(true, fresh.onlineFeatureEnabled(de.yurtemre.sonora.shared.net.OnlineFeature.UpdateCheck))
        assertEquals(false, fresh.onlineFeatureEnabled(de.yurtemre.sonora.shared.net.OnlineFeature.Lyrics))
        repo.setOnlineFeaturesEnabled(true)
        repo.setOnlineFeatureEnabled(de.yurtemre.sonora.shared.net.OnlineFeature.Lyrics, true)
        repo.setOnlineFeatureEnabled(de.yurtemre.sonora.shared.net.OnlineFeature.UpdateCheck, false)
        repo.settings.first().let {
            assertEquals(true, it.onlineFeaturesEnabled)
            assertEquals(true, it.onlineFeatureEnabled(de.yurtemre.sonora.shared.net.OnlineFeature.Lyrics))
            assertEquals(false, it.onlineFeatureEnabled(de.yurtemre.sonora.shared.net.OnlineFeature.CoverArt))
            assertEquals(false, it.autoCheckUpdates) // the update check keeps its existing key
        }
    }

    @Test fun albumLookupMobileDataDefaultsOffAndIsNotBackedUp() = runBlocking {
        val repo = newRepo()
        assertEquals(false, repo.settings.first().albumLookupMobileData)
        repo.setAlbumLookupMobileData(true)
        assertEquals(true, repo.settings.first().albumLookupMobileData)
        assertEquals(false, "album_lookup_mobile_data" in de.yurtemre.sonora.shared.backup.SettingsWhitelist.exportKeys)
        assertEquals(false, "album_lookup_mobile_data" in de.yurtemre.sonora.shared.backup.SettingsWhitelist.parseKeys)
    }

    /** What a phone that comes from 1.31 (the first Home) or 1.32.0 (four styles) has stored. */
    @Test fun homeGoesOnFromEarlierVersions() {
        fun home(vararg stored: Pair<String, String>) =
            SettingsRepository.read(mutablePreferencesOf(*stored.map { stringPreferencesKey(it.first) to it.second }.toTypedArray())).home
        val first = home("home_layout" to "weekly:1,tiles:0")
        assertEquals(listOf(HomeCard.Weekly to true, HomeCard.Tiles to false), first.cards.take(2).map { it.part to it.visible })
        assertEquals(null, first.style)
        assertTrue(first.asks)
        val four = home("home_layout" to "weekly:1", "home_style" to "page", "home_cards" to "today:1")
        assertEquals(HomeCard.Today, four.cards.first().part, "the new arrangement wins")
        assertEquals(HomeStyle.Page, four.style)
        assertTrue(four.asks, "asked again, there is a new style")
    }
}
