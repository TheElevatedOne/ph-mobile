package red.elevated.phmobile.demo

import android.content.Context
import android.content.res.Configuration
import red.elevated.phmobile.extractor.AccountSettingsApi
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.model.AccountSettings
import red.elevated.phmobile.extractor.model.BlockedMember
import red.elevated.phmobile.extractor.model.SiteSession
import red.elevated.phmobile.extractor.model.SiteSetting
import red.elevated.phmobile.ui.web.SiteForm

/** Demo data for the account's settings, as many of each kind as a real account has. Changes last until the app closes. */
internal class DemoAccount(private val data: DemoData) : AccountSettingsApi {
    private fun switch(key: String, label: String, on: Boolean) = SiteSetting(key, label, "$on", emptyList(), SiteSetting.Kind.SWITCH)
    private fun choice(key: String, label: String, vararg options: String) = SiteSetting(key, label, "0", options.mapIndexed { i, o -> "$i" to o }, SiteSetting.Kind.NUMBER)

    @Volatile private var settings = AccountSettings(
        emails = listOf(
            SiteSetting("email_language", "Email language", "en", listOf("en" to "English", "de" to "Deutsch", "fr" to "Français", "cs" to "Čeština", "ja" to "日本語"), SiteSetting.Kind.TEXT),
            switch("direct_messages", "Direct messages", true), switch("posts_on_my_stream", "Posts on my stream", true), switch("comment_reply", "Comment reply", false),
            switch("monthly_newsletter", "Monthly newsletter", false),
        ),
        privacy = listOf(
            switch("watched_videos", "Watched videos", false), switch("favorites", "Favorites", true), switch("subscriptions", "Subscriptions", true), switch("online_status", "Online status", false),
            choice("default_stream_filter", "Default stream filter", "Your Posts", "All Posts"), choice("stream_visibility", "Stream visibility", "Everyone", "Subscribers"),
            switch("everyone_can_write_posts", "Everyone can write posts", true), switch("approve_all_posts", "Approve all posts", false),
            // One the app does not know: it stands in a group of its own.
            switch("sample_setting", "Something the site has added", true),
        ),
        sessions = listOf(
            SiteSession(1, "SK", "2026-12-27 18:04:00", isCurrent = true), SiteSession(2, "CZ", "2026-12-18 09:31:00", isCurrent = false),
            SiteSession(3, "AT", "2026-11-30 21:12:00", isCurrent = false), SiteSession(4, null, null, isCurrent = false),
        ),
        blocked = (0 until 23).map { i -> data.member(i).let { BlockedMember(100L + i, it.name, it.imageUrl.takeIf { i % 2 == 0 }, it.path) } },
        email = "demo@example.org", username = "demo_user", contentPreference = "Straight", token = "demo",
    )

    override suspend fun accountSettings(): AccountSettings { data.slow(); return settings }

    override suspend fun saveAccountSetting(settings: AccountSettings, setting: SiteSetting, value: String) {
        data.slow()
        // One that always fails, to see how the app puts it back.
        if (setting.key == "sample_setting") throw ExtractorException.ActionFailed("Settings failed")
        fun List<SiteSetting>.with() = map { if (it.key == setting.key) it.copy(value = value) else it }
        this.settings = this.settings.let { it.copy(emails = it.emails.with(), privacy = it.privacy.with()) }
    }

    override suspend fun endSessions(settings: AccountSettings, sessions: List<SiteSession>) {
        data.slow()
        this.settings = this.settings.let { s -> s.copy(sessions = s.sessions.filter { it.isCurrent || it !in sessions }) }
    }

    override suspend fun unblock(settings: AccountSettings, member: BlockedMember) {
        data.slow()
        this.settings = this.settings.let { it.copy(blocked = it.blocked - member) }
    }
}

/** Stands in for the site's own pages inside the app (ui/web/SitePage.kt): demo mode never asks the site. */
internal object DemoSitePage {
    fun html(context: Context, form: SiteForm?): String {
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_NO
        val (title, body) = when (form) {
            SiteForm.PASSWORD -> "Change password" to fields("Current password", "New password", "New password again")
            SiteForm.EMAIL -> "Change e-mail address" to fields("Password", "New e-mail address")
            SiteForm.USERNAME -> "Change username" to fields("Password", "New username")
            SiteForm.DEACTIVATE -> "Deactivate account" to "<p>Your profile is hidden until you sign in again.</p>"
            null -> "Sample contest" to "<p>Vote for sample video #1.</p>"
        }
        return """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>
            body { font: 16px sans-serif; margin: 20px; background: ${if (dark) "#000" else "#fff"}; color: ${if (dark) "#eee" else "#222"}; }
            input { display: block; width: 100%; box-sizing: border-box; margin: 6px 0 16px; padding: 12px; font-size: 16px; }
            button { padding: 12px 24px; font-size: 16px; }
            </style></head><body><h2>$title</h2><p>Sample page: nothing is sent anywhere.</p>$body
            <button onclick="this.textContent = 'Nothing was sent'">Send</button></body></html>"""
    }

    private fun fields(vararg names: String) = names.joinToString("") { "<label>$it<input type=\"text\"></label>" }
}
