package red.elevated.phmobile.data

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import red.elevated.phmobile.extractor.model.HomemadeRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import red.elevated.phmobile.R

private val Context.dataStore by preferencesDataStore(name = "settings")

enum class PreviewMode { HOLD, AUTOPLAY_ON_SCROLL, OFF }

/** AMOLED = pure black. SYSTEM = AMOLED at night, light by day. */
enum class ThemeMode { AMOLED, DARK, LIGHT, SYSTEM }

/** DEFAULT = the app's own look (the default); MATERIAL = Material 3 ("Material You": tonal colours, labelled bottom bar). */
enum class UiStyle { DEFAULT, MATERIAL }

/**
 * App settings. The playback/gesture/layout options are the app's "patches", in the spirit of
 * YouTube patchers (Morphe/ReVanced): behaviour the official app never let you change.
 *
 * Quality: 0 = site default (usually 720p), -1 = highest, otherwise the best stream not above it.
 */
/** YouTube's layout: Home, Shorts, Explore, You. */
val DEFAULT_TABS = listOf("home", "shorts", "browse", "library")

/** How many custom accent colours Settings → Appearance keeps. */
const val MAX_CUSTOM_ACCENTS = 4

/** The site part as an enum (unknown values → Straight). */
val Settings.siteSegment: red.elevated.phmobile.extractor.model.Segment
    get() = runCatching { red.elevated.phmobile.extractor.model.Segment.valueOf(segment) }.getOrDefault(red.elevated.phmobile.extractor.model.Segment.STRAIGHT)

data class Settings(
    val ageConfirmed: Boolean = false,
    // appearance
    val theme: ThemeMode = ThemeMode.AMOLED,
    val uiStyle: UiStyle = UiStyle.DEFAULT,
    /** Material style: take the colours from the wallpaper (Android 12+); off = build them from the accent colour. */
    val wallpaperColors: Boolean = true,
    // playback
    val qualityWifi: Int = -1,
    val qualityMobile: Int = 480,
    val rememberSpeed: Boolean = true,
    val speed: Float = 1f,
    val autoplayNext: Boolean = false,
    /** A video you open starts by itself; off = it waits for the play button. */
    val playOnOpen: Boolean = true,
    /** Closed captions on videos that have some. */
    val captions: Boolean = false,
    /** Start every video muted (unmute from the player's speaker button). */
    val muteByDefault: Boolean = false,
    /** Accent colour (ARGB); the site's orange by default. */
    val accent: Long = 0xFFFF9000,
    /** "Custom" accent mode: the accent comes from the colour editor; [customAccents] are the last ones set (newest first). */
    val accentCustom: Boolean = false,
    val customAccents: List<Long> = emptyList(),
    /** Thin outline around accent-filled controls, for very dark accents. */
    val accentOutline: Boolean = false,
    /** FLAG_SECURE: no screenshots / screen recording, blank recent-apps card. */
    val blockScreenshots: Boolean = false,
    /** Straight / Gay / Sapphic / Trans: which part of the site lists come from (`Segment` name). */
    val segment: String = "STRAIGHT",
    /** Download folder chosen with the system picker (SAF tree URI); null = the app's own storage. */
    val downloadDir: String? = null,
    val downloadNameStyle: NameStyle = NameStyle.UNDERSCORES,
    /** Write title, channel, tags, URL and video ID into the MP4. */
    val downloadMetadata: Boolean = true,
    val loop: Boolean = false,
    val resumePlayback: Boolean = true,
    val backgroundPlayback: Boolean = true,
    val autoPip: Boolean = true,
    val autoFullscreenOnRotate: Boolean = true,
    // gestures
    val doubleTapSeconds: Int = 10,
    val swipeBrightness: Boolean = true,
    val swipeVolume: Boolean = true,
    val holdForSpeed: Boolean = true,
    val holdSpeed: Float = 2f,
    // layout
    val seekThumbnails: Boolean = true,
    val hideComments: Boolean = false,
    /** The opening animation on a cold start from the launcher. */
    val introAnimation: Boolean = true,
    val hideRelated: Boolean = false,
    // feed
    val previewMode: PreviewMode = PreviewMode.HOLD,
    val wifiOnlyPreviews: Boolean = false,
    // data
    val saveHistory: Boolean = true,
    /** Bottom bar buttons, in order (ids of `NavDest`), at most 5. "library" (You) is always kept. */
    val bottomTabs: List<String> = DEFAULT_TABS,
    /** Photo grids: photos per row (1 = a list at each photo's own aspect ratio). */
    val photoColumns: Int = 3,
    /** Language of the titles and categories from the site: one of its codes ([SITE_LANGUAGES]), empty = the app's. Read it with [siteLanguage]. */
    val siteLanguage: String = "",
    /** Whose videos count as homemade. */
    val homemade: HomemadeRule = HomemadeRule.NO_PROFESSIONALS,
    /** Marks beside uploaders: a badge for verified amateurs, a TV for channels and pornstars. */
    val uploaderMarks: Boolean = true,
    /** The player offers TVs and other devices to play on. Off until the user confirmed it (Settings → Stream to a device). */
    val streaming: Boolean = false,
    /** A notification when somebody the account follows has a new video. */
    val newVideoNotices: Boolean = false,
    /** Whose "hottest videos" Home shows: a country code of the site, empty = where the site sees the phone. */
    val hottestCountry: String = "",
)

class SettingsRepository(private val context: Context) {
    private object K {
        val AGE = booleanPreferencesKey("age_confirmed")
        val THEME = stringPreferencesKey("theme")
        val Q_WIFI = intPreferencesKey("quality_wifi")
        val Q_MOBILE = intPreferencesKey("quality_mobile")
        val REMEMBER_SPEED = booleanPreferencesKey("remember_speed")
        val SPEED = floatPreferencesKey("speed")
        val AUTOPLAY = booleanPreferencesKey("autoplay_next")
        val PLAY_ON_OPEN = booleanPreferencesKey("play_on_open")
        val CAPTIONS = booleanPreferencesKey("captions")
        val MUTE = booleanPreferencesKey("mute_by_default")
        val DL_DIR = androidx.datastore.preferences.core.stringPreferencesKey("download_dir")
        val DL_NAME = androidx.datastore.preferences.core.stringPreferencesKey("download_name_style")
        val DL_META = booleanPreferencesKey("download_metadata")
        val ACCENT = androidx.datastore.preferences.core.longPreferencesKey("accent")
        val LOOP = booleanPreferencesKey("loop")
        val RESUME = booleanPreferencesKey("resume")
        val BACKGROUND = booleanPreferencesKey("background_playback")
        val AUTO_PIP = booleanPreferencesKey("auto_pip")
        val AUTO_FS = booleanPreferencesKey("auto_fullscreen_rotate")
        val DOUBLE_TAP = intPreferencesKey("double_tap_seconds")
        val SWIPE_BRIGHT = booleanPreferencesKey("swipe_brightness")
        val SWIPE_VOL = booleanPreferencesKey("swipe_volume")
        val HOLD_SPEED_ON = booleanPreferencesKey("hold_for_speed")
        val HOLD_SPEED = floatPreferencesKey("hold_speed")
        val SEEK_THUMBS = booleanPreferencesKey("seek_thumbnails")
        val HIDE_COMMENTS = booleanPreferencesKey("hide_comments")
        val INTRO_ANIMATION = booleanPreferencesKey("intro_animation")
        val HIDE_RELATED = booleanPreferencesKey("hide_related")
        val PREVIEW = stringPreferencesKey("preview_mode")
        val WIFI_PREVIEWS = booleanPreferencesKey("wifi_only_previews")
        val HISTORY_ON = booleanPreferencesKey("save_history")
        val SEARCHES = stringPreferencesKey("search_history")
        val TABS = stringPreferencesKey("bottom_tabs")
        val PHOTO_COLS = intPreferencesKey("photo_columns")
        val ACCENT_CUSTOM = booleanPreferencesKey("accent_custom")
        val CUSTOM_ACCENTS = stringPreferencesKey("custom_accents")
        val ACCENT_OUTLINE = booleanPreferencesKey("accent_outline")
        val UI_STYLE = stringPreferencesKey("ui_style")
        val WALLPAPER_COLORS = booleanPreferencesKey("wallpaper_colors")
        val BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
        val SEGMENT = stringPreferencesKey("segment")
        val SITE_LANGUAGE = stringPreferencesKey("site_language")
        val HOMEMADE = stringPreferencesKey("homemade")
        val UPLOADER_MARKS = booleanPreferencesKey("uploader_marks")
        val STREAMING = booleanPreferencesKey("streaming")
        val NEW_VIDEOS = booleanPreferencesKey("new_video_notices")
        val HOTTEST = stringPreferencesKey("hottest_country")
    }

    private val listSer = ListSerializer(String.serializer())
    private val d = Settings()

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            ageConfirmed = p[K.AGE] ?: false,
            theme = p[K.THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            qualityWifi = p[K.Q_WIFI] ?: d.qualityWifi,
            qualityMobile = p[K.Q_MOBILE] ?: d.qualityMobile,
            rememberSpeed = p[K.REMEMBER_SPEED] ?: d.rememberSpeed,
            speed = p[K.SPEED] ?: d.speed,
            autoplayNext = p[K.AUTOPLAY] ?: d.autoplayNext,
            playOnOpen = p[K.PLAY_ON_OPEN] ?: d.playOnOpen,
            captions = p[K.CAPTIONS] ?: d.captions,
            muteByDefault = p[K.MUTE] ?: d.muteByDefault,
            downloadDir = p[K.DL_DIR],
            downloadNameStyle = p[K.DL_NAME]?.let { runCatching { NameStyle.valueOf(it) }.getOrNull() } ?: d.downloadNameStyle,
            downloadMetadata = p[K.DL_META] ?: d.downloadMetadata,
            accent = p[K.ACCENT] ?: d.accent,
            accentCustom = p[K.ACCENT_CUSTOM] ?: d.accentCustom,
            customAccents = p[K.CUSTOM_ACCENTS]?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty(),
            accentOutline = p[K.ACCENT_OUTLINE] ?: d.accentOutline,
            uiStyle = p[K.UI_STYLE]?.let { runCatching { UiStyle.valueOf(it) }.getOrNull() } ?: d.uiStyle,
            wallpaperColors = p[K.WALLPAPER_COLORS] ?: d.wallpaperColors,
            blockScreenshots = p[K.BLOCK_SCREENSHOTS] ?: d.blockScreenshots,
            segment = p[K.SEGMENT] ?: d.segment,
            loop = p[K.LOOP] ?: d.loop,
            resumePlayback = p[K.RESUME] ?: d.resumePlayback,
            backgroundPlayback = p[K.BACKGROUND] ?: d.backgroundPlayback,
            autoPip = p[K.AUTO_PIP] ?: d.autoPip,
            autoFullscreenOnRotate = p[K.AUTO_FS] ?: d.autoFullscreenOnRotate,
            doubleTapSeconds = p[K.DOUBLE_TAP] ?: d.doubleTapSeconds,
            swipeBrightness = p[K.SWIPE_BRIGHT] ?: d.swipeBrightness,
            swipeVolume = p[K.SWIPE_VOL] ?: d.swipeVolume,
            holdForSpeed = p[K.HOLD_SPEED_ON] ?: d.holdForSpeed,
            holdSpeed = p[K.HOLD_SPEED] ?: d.holdSpeed,
            seekThumbnails = p[K.SEEK_THUMBS] ?: d.seekThumbnails,
            hideComments = p[K.HIDE_COMMENTS] ?: d.hideComments,
            introAnimation = p[K.INTRO_ANIMATION] ?: d.introAnimation,
            hideRelated = p[K.HIDE_RELATED] ?: d.hideRelated,
            previewMode = p[K.PREVIEW]?.let { runCatching { PreviewMode.valueOf(it) }.getOrNull() } ?: d.previewMode,
            wifiOnlyPreviews = p[K.WIFI_PREVIEWS] ?: d.wifiOnlyPreviews,
            saveHistory = p[K.HISTORY_ON] ?: d.saveHistory,
            photoColumns = p[K.PHOTO_COLS] ?: d.photoColumns,
            siteLanguage = p[K.SITE_LANGUAGE] ?: d.siteLanguage,
            homemade = HomemadeRule.entries.firstOrNull { it.name == p[K.HOMEMADE] } ?: d.homemade,
            uploaderMarks = p[K.UPLOADER_MARKS] ?: d.uploaderMarks,
            streaming = p[K.STREAMING] ?: d.streaming,
            newVideoNotices = p[K.NEW_VIDEOS] ?: d.newVideoNotices,
            hottestCountry = p[K.HOTTEST] ?: d.hottestCountry,
            bottomTabs = p[K.TABS]?.split(',')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: d.bottomTabs,
        )
    }

    /** Search history of one account ([owner] = AccountKey.of(account)). */
    fun searchHistory(owner: String): Flow<List<String>> = context.dataStore.data.map { p -> decode(p, owner) }

    /** Older versions kept one search history for everyone: it goes to [owner] (the account signed in now), once. */
    suspend fun migrateSearches(owner: String) = edit { p ->
        val legacy = p[K.SEARCHES] ?: return@edit
        if (p[searchKey(owner)] == null) p[searchKey(owner)] = legacy
        p.remove(K.SEARCHES)
    }

    private fun searchKey(owner: String) = stringPreferencesKey("search_history_$owner")

    suspend fun current(): Settings = settings.first()

    /** One-time 18+ confirmation. Survives logout, session expiry and account switches. */
    suspend fun confirmAge() = edit { it[K.AGE] = true }
    suspend fun setTheme(t: ThemeMode) = edit { it[K.THEME] = t.name }
    suspend fun setQualityWifi(q: Int) = edit { it[K.Q_WIFI] = q }
    suspend fun setQualityMobile(q: Int) = edit { it[K.Q_MOBILE] = q }
    suspend fun setRememberSpeed(v: Boolean) = edit { it[K.REMEMBER_SPEED] = v }
    suspend fun setSpeed(v: Float) = edit { it[K.SPEED] = v }
    suspend fun setAutoplayNext(v: Boolean) = edit { it[K.AUTOPLAY] = v }
    suspend fun setPlayOnOpen(v: Boolean) = edit { it[K.PLAY_ON_OPEN] = v }
    suspend fun setCaptions(v: Boolean) = edit { it[K.CAPTIONS] = v }
    suspend fun setMuteByDefault(v: Boolean) = edit { it[K.MUTE] = v }

    /** Backup: every stored preference as typed JSON values (except the 18+ confirmation, which stays per device). */
    suspend fun exportJson(): kotlinx.serialization.json.JsonObject {
        val prefs = context.dataStore.data.first().asMap()
        return kotlinx.serialization.json.buildJsonObject {
            prefs.forEach { (k, v) ->
                if (k.name == K.AGE.name) return@forEach
                val typed = when (v) {
                    is Boolean -> "b" to kotlinx.serialization.json.JsonPrimitive(v)
                    is Int -> "i" to kotlinx.serialization.json.JsonPrimitive(v)
                    is Long -> "l" to kotlinx.serialization.json.JsonPrimitive(v)
                    is Float -> "f" to kotlinx.serialization.json.JsonPrimitive(v)
                    is Double -> "d" to kotlinx.serialization.json.JsonPrimitive(v)
                    is String -> "s" to kotlinx.serialization.json.JsonPrimitive(v)
                    is Set<*> -> "ss" to kotlinx.serialization.json.JsonArray(v.map { kotlinx.serialization.json.JsonPrimitive(it.toString()) })
                    else -> return@forEach
                }
                put(k.name, kotlinx.serialization.json.buildJsonObject { put("t", kotlinx.serialization.json.JsonPrimitive(typed.first)); put("v", typed.second) })
            }
        }
    }

    /** Restore: writes the backup's preferences over the current ones. */
    suspend fun importJson(o: kotlinx.serialization.json.JsonObject) = edit { p ->
        o.forEach { (name, e) ->
            val obj = e as? kotlinx.serialization.json.JsonObject ?: return@forEach
            val t = (obj["t"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@forEach
            val v = obj["v"] ?: return@forEach
            val prim = v as? kotlinx.serialization.json.JsonPrimitive
            when (t) {
                "b" -> prim?.content?.toBooleanStrictOrNull()?.let { p[booleanPreferencesKey(name)] = it }
                "i" -> prim?.content?.toIntOrNull()?.let { p[androidx.datastore.preferences.core.intPreferencesKey(name)] = it }
                "l" -> prim?.content?.toLongOrNull()?.let { p[androidx.datastore.preferences.core.longPreferencesKey(name)] = it }
                "f" -> prim?.content?.toFloatOrNull()?.let { p[androidx.datastore.preferences.core.floatPreferencesKey(name)] = it }
                "d" -> prim?.content?.toDoubleOrNull()?.let { p[androidx.datastore.preferences.core.doublePreferencesKey(name)] = it }
                "s" -> prim?.content?.let { p[androidx.datastore.preferences.core.stringPreferencesKey(name)] = it }
                "ss" -> (v as? kotlinx.serialization.json.JsonArray)?.let { arr ->
                    p[androidx.datastore.preferences.core.stringSetPreferencesKey(name)] = arr.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.toSet()
                }
            }
        }
    }
    suspend fun setDownloadDir(v: String?) = edit { if (v == null) it.remove(K.DL_DIR) else it[K.DL_DIR] = v }
    suspend fun setDownloadNameStyle(v: NameStyle) = edit { it[K.DL_NAME] = v.name }
    suspend fun setDownloadMetadata(v: Boolean) = edit { it[K.DL_META] = v }
    /** A preset accent (leaves "Custom" mode). */
    suspend fun setAccent(v: Long) = edit { it[K.ACCENT] = v; it[K.ACCENT_CUSTOM] = false }
    /** Custom mode with one of the saved colours (or the newest when [v] is null). */
    suspend fun useCustomAccent(v: Long?) = edit { p ->
        p[K.ACCENT_CUSTOM] = true
        val pick = v ?: p[K.CUSTOM_ACCENTS]?.split(',')?.firstNotNullOfOrNull { it.toLongOrNull() }
        if (pick != null) p[K.ACCENT] = pick
    }
    /** A colour from the editor: becomes the accent and the newest of the last [MAX_CUSTOM_ACCENTS] (no duplicates). */
    suspend fun addCustomAccent(v: Long) = edit { p ->
        val old = p[K.CUSTOM_ACCENTS]?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()
        p[K.CUSTOM_ACCENTS] = (listOf(v) + old.filter { it != v }).take(MAX_CUSTOM_ACCENTS).joinToString(",")
        p[K.ACCENT] = v
        p[K.ACCENT_CUSTOM] = true
    }
    suspend fun setAccentOutline(v: Boolean) = edit { it[K.ACCENT_OUTLINE] = v }
    suspend fun setUiStyle(v: UiStyle) = edit { it[K.UI_STYLE] = v.name }
    suspend fun setWallpaperColors(v: Boolean) = edit { it[K.WALLPAPER_COLORS] = v }
    suspend fun setBlockScreenshots(v: Boolean) = edit { it[K.BLOCK_SCREENSHOTS] = v }
    suspend fun setSegment(v: String) = edit { it[K.SEGMENT] = v }
    suspend fun setSiteLanguage(v: String) = edit { it[K.SITE_LANGUAGE] = v }
    suspend fun setHomemade(v: HomemadeRule) = edit { it[K.HOMEMADE] = v.name }
    suspend fun setUploaderMarks(v: Boolean) = edit { it[K.UPLOADER_MARKS] = v }
    suspend fun setStreaming(v: Boolean) = edit { it[K.STREAMING] = v }
    suspend fun setNewVideoNotices(v: Boolean) = edit { it[K.NEW_VIDEOS] = v }
    suspend fun setHottestCountry(v: String) = edit { it[K.HOTTEST] = v }
    suspend fun setLoop(v: Boolean) = edit { it[K.LOOP] = v }
    suspend fun setResumePlayback(v: Boolean) = edit { it[K.RESUME] = v }
    suspend fun setBackgroundPlayback(v: Boolean) = edit { it[K.BACKGROUND] = v }
    suspend fun setAutoPip(v: Boolean) = edit { it[K.AUTO_PIP] = v }
    suspend fun setAutoFullscreenOnRotate(v: Boolean) = edit { it[K.AUTO_FS] = v }
    suspend fun setDoubleTapSeconds(v: Int) = edit { it[K.DOUBLE_TAP] = v }
    suspend fun setSwipeBrightness(v: Boolean) = edit { it[K.SWIPE_BRIGHT] = v }
    suspend fun setSwipeVolume(v: Boolean) = edit { it[K.SWIPE_VOL] = v }
    suspend fun setHoldForSpeed(v: Boolean) = edit { it[K.HOLD_SPEED_ON] = v }
    suspend fun setHoldSpeed(v: Float) = edit { it[K.HOLD_SPEED] = v }
    suspend fun setSeekThumbnails(v: Boolean) = edit { it[K.SEEK_THUMBS] = v }
    suspend fun setHideComments(v: Boolean) = edit { it[K.HIDE_COMMENTS] = v }
    suspend fun setIntroAnimation(v: Boolean) = edit { it[K.INTRO_ANIMATION] = v }
    suspend fun setHideRelated(v: Boolean) = edit { it[K.HIDE_RELATED] = v }
    suspend fun setPreviewMode(m: PreviewMode) = edit { it[K.PREVIEW] = m.name }
    suspend fun setWifiOnlyPreviews(v: Boolean) = edit { it[K.WIFI_PREVIEWS] = v }
    suspend fun setSaveHistory(v: Boolean) = edit { it[K.HISTORY_ON] = v }
    suspend fun setPhotoColumns(v: Int) = edit { it[K.PHOTO_COLS] = v.coerceIn(1, 4) }
    suspend fun setBottomTabs(v: List<String>) = edit { it[K.TABS] = v.distinct().take(5).joinToString(",") }

    suspend fun addSearch(owner: String, query: String) = edit { p ->
        val q = query.trim().takeIf { it.isNotEmpty() } ?: return@edit
        p[searchKey(owner)] = Json.encodeToString(listSer, (listOf(q) + decode(p, owner).filterNot { it.equals(q, true) }).take(30))
    }

    suspend fun removeSearch(owner: String, query: String) = edit { p -> p[searchKey(owner)] = Json.encodeToString(listSer, decode(p, owner).filterNot { it == query }) }
    suspend fun clearSearches(owner: String) = edit { it.remove(searchKey(owner)) }

    /** "Reset app": everything, including the 18+ confirmation. */
    suspend fun wipe() = edit { it.clear() }

    private fun decode(p: Preferences, owner: String): List<String> =
        p[searchKey(owner)]?.let { runCatching { Json.decodeFromString(listSer, it) }.getOrNull() }.orEmpty()

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }
}

/** How downloaded file names treat spaces. */
enum class NameStyle(@StringRes val label: Int) { KEEP(R.string.settings_names_keep), UNDERSCORES(R.string.settings_names_underscores), DASHES(R.string.settings_names_dashes) }
