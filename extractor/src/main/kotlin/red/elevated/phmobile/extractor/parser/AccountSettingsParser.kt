package red.elevated.phmobile.extractor.parser

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.jsoup.nodes.Document
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.model.AccountSettings
import red.elevated.phmobile.extractor.model.BlockedMember
import red.elevated.phmobile.extractor.model.SiteSession
import red.elevated.phmobile.extractor.model.SiteSetting

/** `/settings`: a tree of tabs in `js_settingsData`, each with `settings: [{setting, label, type, value, options}]`. */
object AccountSettingsParser {
    private val DATA = Regex("""js_settingsData\s*=""")

    fun parse(doc: Document, html: String): AccountSettings {
        val tree = InlineJson.extract(html, DATA) as? JsonArray ?: throw ExtractorException.ParseFailure("account settings", "js_settingsData")
        val byTab = HashMap<String, List<JsonObject>>()
        fun walk(tabs: JsonArray) {
            for (t in tabs) {
                val o = t.obj() ?: continue
                byTab[o["tab"].str() ?: continue] = (o["settings"] as? JsonArray).orEmpty().mapNotNull { it.obj() }
                (o["children"] as? JsonArray)?.let(::walk)
            }
        }
        walk(tree)
        fun one(tab: String) = byTab[tab]?.firstOrNull()
        return AccountSettings(
            emails = byTab["email_notifications"].orEmpty().mapNotNull(::setting),
            privacy = byTab["privacy"].orEmpty().mapNotNull(::setting),
            sessions = (one("sessions")?.get("value") as? JsonArray).orEmpty().mapNotNull(::session).sortedByDescending { it.isCurrent },
            blocked = (one("blocked")?.get("value") as? JsonArray).orEmpty().mapNotNull(::blocked),
            email = one("email_address")?.get("value").str(),
            username = one("username")?.get("value").str(),
            contentPreference = one("content_preference")?.let { it["labeledValue"].str() ?: it["value"].str() },
            token = doc.selectFirst("v-settings-page[token]")?.attr("token")?.ifEmpty { null } ?: throw ExtractorException.ParseFailure("account settings", "v-settings-page"),
        )
    }

    private fun setting(o: JsonObject): SiteSetting? {
        val key = o["setting"].str() ?: return null
        val options = when (val v = o["options"]) {
            is JsonObject -> v.entries.mapNotNull { (k, l) -> l.str()?.let { k to it } }
            // ["Everyone", "Subscribers"]: the position is the value.
            is JsonArray -> v.mapIndexedNotNull { i, l -> l.str()?.let { "$i" to it } }
            else -> emptyList()
        }
        val kind = when (o["type"].str()) { "bool" -> SiteSetting.Kind.SWITCH; "int" -> SiteSetting.Kind.NUMBER; else -> SiteSetting.Kind.TEXT }
        if (kind != SiteSetting.Kind.SWITCH && options.isEmpty()) return null
        val value = if (kind == SiteSetting.Kind.SWITCH) "${o["value"].bool() == true}" else o["value"].str() ?: return null
        return SiteSetting(key, o["label"].str() ?: key, value, options, kind)
    }

    private fun session(e: JsonElement): SiteSession? {
        val o = e.obj() ?: return null
        return SiteSession(o["token"].long() ?: return null, o["country_iso2"].str(), o["posted_on"].str()?.substringBefore('.'), o["isCurrent"].bool() == true)
    }

    private fun blocked(e: JsonElement): BlockedMember? {
        val o = e.obj() ?: return null
        return BlockedMember(o["id"].long() ?: return null, o["stage_name"].str()?.ifEmpty { null } ?: o["username"].str().orEmpty(), o["avatar"].str(), o["profile_link"].str())
    }
}
