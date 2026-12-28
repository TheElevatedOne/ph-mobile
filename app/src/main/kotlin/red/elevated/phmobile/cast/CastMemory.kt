package red.elevated.phmobile.cast

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What streaming keeps from one time to the next. It is all forgotten when streaming is turned off in the settings. */
class CastMemory(context: Context) {
    /** The device used last. */
    data class Device(val id: String, val name: String, val kind: DeviceKind)

    data class State(
        val device: Device? = null,
        /** The address that was typed in last. */
        val address: String = "",
        /** Shows the video's real title on the device instead of a neutral word. */
        val sendTitle: Boolean = false,
    )

    private val prefs: SharedPreferences = context.getSharedPreferences("streaming", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state.asStateFlow()

    fun setSendTitle(on: Boolean) = change(state.value.copy(sendTitle = on))
    fun setAddress(text: String) = change(state.value.copy(address = text))
    /** Null forgets the device used last, and with it an address that was typed in. */
    fun setDevice(device: Device?) = change(state.value.copy(device = device, address = if (device == null) "" else state.value.address))
    fun forget() = change(State())

    private fun change(new: State) {
        if (new == state.value) return
        _state.value = new
        prefs.edit {
            clear()
            new.device?.let { putString("id", it.id).putString("name", it.name).putString("kind", it.kind.name) }
            putString("address", new.address)
            putBoolean("title", new.sendTitle)
        }
    }

    private fun read(): State {
        val kind = DeviceKind.entries.firstOrNull { it.name == prefs.getString("kind", null) }
        val id = prefs.getString("id", null)
        val name = prefs.getString("name", null)
        return State(if (kind != null && id != null && name != null) Device(id, name, kind) else null, prefs.getString("address", null).orEmpty(), prefs.getBoolean("title", false))
    }
}
