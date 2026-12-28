package red.elevated.phmobile.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

/**
 * A [BackHandler] that is asked before the navigation. Whoever registered last is asked first, and coming back to the app
 * registers everybody anew, the navigation after its pages: Back would then leave the page behind an open video. So this
 * one registers once more when the app is in front again.
 */
@Composable
fun BackFirst(enabled: Boolean = true, onBack: () -> Unit) {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    key(state.isAtLeast(Lifecycle.State.RESUMED)) { BackHandler(enabled, onBack) }
}
