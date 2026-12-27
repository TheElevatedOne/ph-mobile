package red.elevated.phmobile.login

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import red.elevated.phmobile.extractor.SiteLinks

/** What the site's sign-in page shows at the moment. */
data class PageState(
    /** A message in red: the site refused something. */
    val error: String? = null,
    /** A captcha puzzle is open. */
    val captcha: Boolean = false,
    /** A field for a two-step code. */
    val code: Boolean = false,
    /** Some other field that is not part of the sign-in form, such as the e-mail address X doesn't pass on. */
    val question: Boolean = false,
)

/**
 * Where signing in with Google, X or Discord stands. Fed with what the WebView does and with the time; the session itself
 * is watched outside. Nothing of Android in here, so it can be tested.
 */
class SignInFlow(val provider: SignInProvider, start: Long) {
    sealed interface Step {
        /** The site's sign-in page loads, then its button is pressed. */
        data object Opening : Step
        /** The button opened nothing: the site's page comes forward and the user presses it. */
        data object PressYourself : Step
        /** A page of the provider is in front. [host]: which one, to show the user whom they are typing for. */
        data class AtProvider(val host: String) : Step
        /** Back on the site, which now signs in, asks something or says no. */
        data object Waiting : Step
        /** The site wants something else from the user on its own page. */
        data class Asks(val state: PageState) : Step
        /** No session came of it. [notInApps]: the provider said so itself; [words]: what the site said. */
        data class Refused(val notInApps: Boolean = false, val words: String? = null) : Step
        /** The site's page did not load. */
        data object NotLoaded : Step
    }

    var step: Step = Step.Opening
        private set
    private var since = start
    private var pressedAt: Long? = null
    /** Google and Discord run in a window over the site's page. While it is open, only what happens in there counts. */
    private var window = false
    private var loaded = false

    val finished: Boolean get() = step is Step.Refused || step == Step.NotLoaded

    /** The site's button was found and pressed. */
    fun pressed(now: Long) {
        if (pressedAt == null) pressedAt = now
    }

    val wantsPress: Boolean get() = step == Step.Opening && pressedAt == null

    /** Whether it matters what the site's page shows: not while the user is on the provider's page. */
    val siteTurn: Boolean get() = step == Step.Waiting || step is Step.Asks || (step == Step.Opening && pressedAt != null)

    /** The site's page is there. If its button isn't, the user sees why when the page comes forward. */
    fun siteLoaded() { loaded = true }

    fun windowOpened() { window = true }

    /** A page starts to load, on the site's side or in the [inWindow]. */
    fun page(url: String, inWindow: Boolean, now: Long) {
        if (finished || (window && !inWindow)) return
        val host = url.toHttpUrlOrNull()?.host ?: return // about:blank: the window is there, its page isn't yet
        val refusal = provider.refusal(url)
        when {
            refusal != null -> go(Step.Refused(notInApps = refusal == SignInProvider.Refusal.NOT_IN_APPS), now)
            provider.showsPagesOf(host) -> go(Step.AtProvider(host), now)
            // Before the button was used the site's own page is where everything starts.
            SiteLinks.isSiteHost(host) && step is Step.AtProvider -> go(Step.Waiting, now)
        }
    }

    /** The provider's window closed: by itself when it is done, or by the user. */
    fun windowClosed(now: Long) {
        window = false
        if (step is Step.AtProvider) go(Step.Waiting, now)
    }

    /** The provider's page has the words of [SignInProvider.NOT_IN_APPS] on it. */
    fun providerRefused(now: Long) {
        if (!finished) go(Step.Refused(notInApps = true), now)
    }

    /** A page did not arrive. */
    fun failed(now: Long) {
        if (!finished) go(Step.NotLoaded, now)
    }

    /** What the site's page shows; only matters while it is the site's turn. */
    fun site(state: PageState, now: Long) {
        if (!siteTurn) return
        when {
            state.captcha || state.code || state.question -> if (step != Step.Asks(state)) go(Step.Asks(state), now)
            step is Step.Asks -> Unit // an error about what the user typed there stands on the page they are looking at
            state.error != null -> go(Step.Refused(words = state.error), now)
        }
    }

    fun tick(now: Long) {
        val pressed = pressedAt
        when (step) {
            Step.Opening -> when {
                pressed != null && now - pressed > PRESS_MS -> go(Step.PressYourself, now)
                pressed == null && now - since > LOAD_MS -> go(if (loaded) Step.PressYourself else Step.NotLoaded, now)
            }
            Step.Waiting -> if (now - since > ANSWER_MS) go(Step.Refused(), now)
            else -> Unit
        }
    }

    private fun go(next: Step, now: Long) {
        step = next
        since = now
    }

    companion object {
        /** The site's page has this long to load and to show its buttons. */
        const val LOAD_MS = 30_000L
        /** After the button is pressed, the provider's page has this long to appear. */
        const val PRESS_MS = 10_000L
        /** After the provider, the site has this long to answer. */
        const val ANSWER_MS = 15_000L
    }
}
