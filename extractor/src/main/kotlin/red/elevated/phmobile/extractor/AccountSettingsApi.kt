package red.elevated.phmobile.extractor

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import red.elevated.phmobile.extractor.model.AccountSettings
import red.elevated.phmobile.extractor.model.BlockedMember
import red.elevated.phmobile.extractor.model.SiteSession
import red.elevated.phmobile.extractor.model.SiteSetting
import red.elevated.phmobile.extractor.parser.AccountSettingsParser
import red.elevated.phmobile.extractor.parser.PlaylistEditResponseParser

/** The account's settings on the site (`/settings`), as far as they need no captcha. */
interface AccountSettingsApi {
    suspend fun accountSettings(): AccountSettings = unsupported("Account settings")

    /** Saves one setting; [value] as in [SiteSetting.value]. */
    suspend fun saveAccountSetting(settings: AccountSettings, setting: SiteSetting, value: String): Unit = unsupported("Account settings")

    /** Signs the given devices out. */
    suspend fun endSessions(settings: AccountSettings, sessions: List<SiteSession>): Unit = unsupported("Account settings")
    suspend fun unblock(settings: AccountSettings, member: BlockedMember): Unit = unsupported("Account settings")
}

internal class SiteAccountSettings(private val core: SiteCore) : AccountSettingsApi {
    override suspend fun accountSettings(): AccountSettings {
        val (doc, html) = core.fetchDoc("/settings", "account settings")
        return AccountSettingsParser.parse(doc, html)
    }

    override suspend fun saveAccountSetting(settings: AccountSettings, setting: SiteSetting, value: String) = post(settings, "save") {
        val v = when {
            setting.isSwitch -> JsonPrimitive(value == "true")
            setting.isNumber -> value.toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(value)
            else -> JsonPrimitive(value)
        }
        it["settings"] = JsonObject(mapOf(setting.key to v))
    }

    override suspend fun endSessions(settings: AccountSettings, sessions: List<SiteSession>) =
        post(settings, "delete_sessions") { it["sessions"] = JsonArray(sessions.filterNot { s -> s.isCurrent }.map { s -> JsonPrimitive(s.id) }) }

    override suspend fun unblock(settings: AccountSettings, member: BlockedMember) =
        post(settings, "unblock_users") { it["userIds"] = JsonArray(listOf(JsonPrimitive(member.id))) }

    private suspend fun post(settings: AccountSettings, call: String, fill: (MutableMap<String, JsonElement>) -> Unit) {
        val fields = mutableMapOf<String, JsonElement>("token" to JsonPrimitive(settings.token)).also(fill)
        val r = core.http.postJson("${core.base}/api/v1/settings/$call", JsonObject(fields).toString(), "${core.base}/settings", mapOf("token" to settings.token))
        core.checked(r)
        PlaylistEditResponseParser.check(r.body, "Settings")
    }
}
