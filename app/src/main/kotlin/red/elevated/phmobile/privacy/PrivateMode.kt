package red.elevated.phmobile.privacy

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Privacy mode. While it is on the site is asked without the account ([PrivacySiteApi]), nothing on the account is
 * changed, and the phone keeps no history, positions or searches.
 *
 * Kept outside the settings (which are read in the background): the very first request after a start has to know it.
 */
class PrivateMode(context: Context) {
    private val prefs = context.getSharedPreferences("private_mode", Context.MODE_PRIVATE)
    private val _on = MutableStateFlow(prefs.getBoolean(KEY, false))
    val on: StateFlow<Boolean> = _on.asStateFlow()

    fun set(value: Boolean) {
        // Written before anything can be asked in the new mode.
        prefs.edit(commit = true) { putBoolean(KEY, value) }
        _on.value = value
    }

    private companion object {
        const val KEY = "on"
    }
}
