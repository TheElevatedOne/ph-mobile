package red.elevated.phmobile.extractor.model

/** The site's own languages, in its menu's order. Each has its own address; titles, categories and dates come translated. */
enum class SiteLanguage(
    /** ISO 639 code. */
    val code: String,
    private val host: String,
    /** The language's own name, as in the site's menu. */
    val nativeName: String,
) {
    ENGLISH("en", "www", "English"), GERMAN("de", "de", "Deutsch"), FRENCH("fr", "fr", "Français"), ITALIAN("it", "it", "Italiano"),
    PORTUGUESE("pt", "pt", "Português"), SPANISH("es", "es", "Español"), RUSSIAN("ru", "rt", "Русский"), POLISH("pl", "pl", "Polski"),
    JAPANESE("ja", "jp", "日本語"), DUTCH("nl", "nl", "Nederlands"), FILIPINO("fil", "fil", "Filipino"), ARABIC("ar", "ar", "العربية"),
    ROMANIAN("ro", "ro", "Română"), CZECH("cs", "cz", "Čeština"), CHINESE("zh", "cn", "简体中文");

    val origin: String get() = "https://$host.pornhub.com"

    companion object {
        /** The site's language for a phone or app language. Slovak readers get Czech; what the site lacks gets English. */
        fun forTag(tag: String): SiteLanguage = when (val lang = tag.lowercase().substringBefore('-').substringBefore('_')) {
            "sk" -> CZECH
            "tl" -> FILIPINO
            else -> entries.firstOrNull { it.code == lang } ?: ENGLISH
        }
    }
}
