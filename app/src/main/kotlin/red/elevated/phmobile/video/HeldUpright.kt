package red.elevated.phmobile.video

import android.view.OrientationEventListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/** Calls [onUpright] once the phone is held upright, whichever way its screen is turned. */
@Composable
internal fun WhenHeldUpright(onUpright: () -> Unit) {
    val context = LocalContext.current
    val call by rememberUpdatedState(onUpright)
    DisposableEffect(context) {
        val listener = object : OrientationEventListener(context) {
            // Degrees from the phone's usual position; negative while it lies flat.
            override fun onOrientationChanged(degrees: Int) {
                if (degrees in 0..30 || degrees in 330..359) call()
            }
        }
        // Without the sensor nobody would ever call.
        if (listener.canDetectOrientation()) listener.enable() else call()
        onDispose { listener.disable() }
    }
}
