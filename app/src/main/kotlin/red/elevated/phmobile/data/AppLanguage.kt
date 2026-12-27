package red.elevated.phmobile.data

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import red.elevated.phmobile.R
import java.util.Locale

/** The languages the app has texts in. [tag] is the language tag, [ownName] what the language calls itself. */
enum class AppLanguage(val tag: String, val ownName: String) {
    /** The phone's language, or English if the app doesn't have that one. */
    PHONE("", ""),
    ENGLISH("en", "English"),
    GERMAN("de", "Deutsch"),
    FRENCH("fr", "Français"),
    ITALIAN("it", "Italiano"),
    PORTUGUESE("pt", "Português"),
    SPANISH("es", "Español"),
    RUSSIAN("ru", "Русский"),
    POLISH("pl", "Polski"),
    JAPANESE("ja", "日本語"),
    DUTCH("nl", "Nederlands"),
    FILIPINO("fil", "Filipino"),
    ARABIC("ar", "العربية"),
    ROMANIAN("ro", "Română"),
    CZECH("cs", "Čeština"),
    CHINESE("zh-CN", "简体中文"),
    SLOVAK("sk", "Slovenčina"),
    ;

    companion object {
        /** The app's language for a tag such as "de", "de-AT" or "zh-Hans-CN"; [PHONE] for one the app doesn't have. */
        fun of(tag: String): AppLanguage {
            val language = tag.substringBefore('-').lowercase().let { if (it == "tl") "fil" else it }
            return entries.firstOrNull { it != PHONE && it.tag.substringBefore('-') == language } ?: PHONE
        }
    }
}

/** The languages the site has (its code to the language's own name), for its titles and categories. */
val SITE_LANGUAGES: Map<String, String> =
    AppLanguage.entries.filter { it != AppLanguage.PHONE && it != AppLanguage.SLOVAK }.associate { it.tag.substringBefore('-') to it.ownName }

/**
 * The site's code for the language of its titles and categories: the one chosen in the settings, else the one the app's
 * texts are in. [appLanguage] is a language tag, normally [AppLanguages.shown]. The site has no Slovak, so that means
 * Czech, and it is English for every other language the site doesn't have.
 */
fun siteLanguage(settings: Settings, appLanguage: String): String {
    if (settings.siteLanguage in SITE_LANGUAGES) return settings.siteLanguage
    return when (val language = AppLanguage.of(appLanguage)) {
        AppLanguage.PHONE -> "en"
        AppLanguage.SLOVAK -> "cs"
        else -> language.tag.substringBefore('-')
    }
}

/**
 * The language of the app's texts. Android 13 and newer keep it themselves and also offer it in the phone's settings
 * (App languages). For Android 10–12 the app stores it and puts it into the resources of the application, the activity
 * and the playback service. Workers and receivers use the application's.
 */
object AppLanguages {
    private const val PREFS = "language"
    private const val KEY = "tag"

    private val _shown = MutableStateFlow(AppLanguage.ENGLISH.tag)
    /** The language the texts are really in ("de", "zh-CN"), also while the app follows the phone. */
    val shown: StateFlow<String> = _shown.asStateFlow()

    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Android 10–12: the choice changed, so the activity has to be made again. Newer versions do that by themselves. */
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    /** For numbers and dates inside the app's texts: the phone's own variant of that language (en-GB) if it has one. */
    @Volatile var locale: Locale = Locale.getDefault()
        private set

    /** Android 10–12: the stored choice, and the resources made for it. */
    @Volatile private var stored: String? = null
    @Volatile private var made: Pair<String, Resources>? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun tag(context: Context): String = stored ?: prefs(context).getString(KEY, null).orEmpty().also { stored = it }

    /** Call first when the process starts. */
    fun init(app: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // The phone was updated to Android 13 since: hand the choice over once.
            val old = prefs(app).getString(KEY, null)
            if (old != null) {
                if (old.isNotEmpty()) app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(old)
                prefs(app).edit { remove(KEY) }
            }
        }
        refresh(app)
    }

    /** Call when the texts may be in another language now: the app's or the phone's setting changed. */
    fun refresh(app: Context) {
        val locales = app.resources.configuration.locales
        // Android keeps the default locale in step by itself, but on 10–12 only when the phone's settings change.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) LocaleList.setDefault(locales)
        val tag = app.getString(R.string.language_shown)
        locale = locales[0].takeIf { AppLanguage.of(it.toLanguageTag()).tag == tag } ?: Locale.forLanguageTag(tag)
        _shown.value = tag
    }

    /** What is chosen for the app, here or in the phone's settings. */
    fun chosen(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return AppLanguage.of(tag(context))
        return AppLanguage.of(context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags().substringBefore(','))
    }

    /** Changes the language of the app, at once. */
    fun choose(context: Context, language: AppLanguage) {
        if (language == chosen(context)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android restarts the activity.
            context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language.tag)
            return
        }
        prefs(context).edit(commit = true) { putString(KEY, language.tag) }
        stored = language.tag
        refresh(context.applicationContext)
        _changes.tryEmit(Unit)
    }

    /**
     * For getResources() of the application and of services: [own], on Android 10–12 in the chosen language.
     * (The application can't get a wrapped base context instead: Android casts that one to its own class when it
     * delivers a broadcast.) [base] is the base context.
     */
    fun resources(base: Context, own: Resources): Resources {
        val override = override(base) ?: return own
        val tag = tag(base)
        made?.let { (madeFor, resources) -> if (madeFor == tag) return resources }
        return base.createConfigurationContext(override).resources.also { made = tag to it }
    }

    /** For attachBaseContext() of the activity: what differs from the phone's configuration, null for nothing. */
    fun override(base: Context): Configuration? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return null
        val tag = tag(base).ifEmpty { return null }
        // The chosen language first, then the phone's, as Android 13 does it. None twice: older versions refuse that.
        val phone = base.resources.configuration.locales
        val list = listOf(Locale.forLanguageTag(tag)) + List(phone.size()) { phone[it] }
        return Configuration().apply {
            fontScale = 0f // not part of the difference
            setLocales(LocaleList(*list.distinct().toTypedArray()))
        }
    }
}
