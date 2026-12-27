package red.elevated.phmobile.extractor.model

/** One setting of the account on the site, labelled in the site's language. */
data class SiteSetting(
    /** The site's own name: `direct_messages`, `stream_visibility`. */
    val key: String,
    val label: String,
    /** "true"/"false" for a switch, else one of [options]' keys. */
    val value: String,
    /** Value to label. Empty for a switch. */
    val options: List<Pair<String, String>>,
    private val kind: Kind,
) {
    enum class Kind { SWITCH, NUMBER, TEXT }

    val isSwitch: Boolean get() = kind == Kind.SWITCH
    val on: Boolean get() = value == "true"
    internal val isNumber get() = kind == Kind.NUMBER
}

/** A device that is signed in to the account. */
data class SiteSession(
    val id: Long,
    /** ISO 3166 code, from where it signed in. */
    val country: String?,
    /** `2026-12-27 21:20:19`, UTC. */
    val since: String?,
    val isCurrent: Boolean,
)

data class BlockedMember(val id: Long, val name: String, val imageUrl: String?, val path: String?)

/** The site's settings page. What needs a captcha (email, password, username, content preference) is changed on the page itself. */
data class AccountSettings(
    val emails: List<SiteSetting>,
    val privacy: List<SiteSetting>,
    val sessions: List<SiteSession>,
    val blocked: List<BlockedMember>,
    val email: String?,
    val username: String?,
    /** "Straight", "Gay", "Lesbian": which part of the site the account opens with. */
    val contentPreference: String?,
    internal val token: String,
)
