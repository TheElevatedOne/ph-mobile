package red.elevated.phmobile.extractor.model

import kotlinx.serialization.Serializable

/** The hottest videos of a [country] (two-letter code, or [Countries.WORLD]). */
data class HottestList(val country: String?, val videos: Page<VideoSummary>)

/** Countries the site keeps a "hottest" list for: its own menu. */
object Countries {
    const val WORLD = "world"
    val CODES = listOf(
        "ar", "au", "at", "be", "br", "bg", "ca", "cl", "hr", "cz", "dk", "eg", "fi", "fr", "de", "gr", "hu", "in", "ie", "il", "it", "jp",
        "kr", "mx", "ma", "nl", "nz", "no", "pk", "ph", "pl", "pt", "ro", "ru", "rs", "sk", "es", "se", "ch", "ua", "gb", "us",
    )
}

/** Languages spoken in videos that the site keeps lists for (`/language/<slug>`). */
enum class SpokenLanguage(val slug: String, /** ISO 639 code, for its name. */ val code: String) {
    ENGLISH("english", "en"), ARABIC("arabic", "ar"), CHINESE("chinese", "zh"), CZECH("czech", "cs"), DUTCH("dutch", "nl"), FILIPINO("filipino", "fil"),
    FRENCH("french", "fr"), GERMAN("german", "de"), HINDI("hindi", "hi"), ITALIAN("italian", "it"), JAPANESE("japanese", "ja"), PERSIAN("persian", "fa"),
    POLISH("polish", "pl"), PORTUGUESE("portuguese", "pt"), RUSSIAN("russian", "ru"), SPANISH("spanish", "es"), THAI("thai", "th"), UKRAINIAN("ukrainian", "uk");

    val path: String get() = "/language/$slug"
}

/** Other lists of the site that are neither a category nor a search. */
enum class SpecialList(val path: String) {
    POPULAR_WITH_WOMEN("/popularwithwomen"), HD("/hd"), VR("/vr"), INTERACTIVE("/interactive"), DESCRIBED("/described-video"), SFW("/sfw"),
}

/** What people search for right now. */
data class Trending(val searches: List<String>, val performers: List<ProfileCard>)

/** A video the account marked "Not interested" on the site. */
@Serializable
data class NotInterestedVideo(val id: Long, val viewKey: String?, val title: String, val imageUrl: String?)
