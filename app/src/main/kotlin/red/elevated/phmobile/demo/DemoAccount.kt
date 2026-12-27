package red.elevated.phmobile.demo

import android.content.Context
import android.content.res.Configuration
import red.elevated.phmobile.extractor.AccountSettingsApi
import red.elevated.phmobile.ui.web.SiteForm

/** Demo data for the account's settings. */
internal class DemoAccount(private val data: DemoData) : AccountSettingsApi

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
