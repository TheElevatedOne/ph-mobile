package red.elevated.phmobile

import android.content.Context
import android.content.Intent
import okhttp3.Interceptor
import red.elevated.phmobile.data.AccountStore

/** Test helpers of the debug build (see its version of this file): not part of a release. */
@Suppress("UNUSED_PARAMETER")
object DebugHooks {
    fun page(intent: Intent): String? = null
    fun userAgent(context: Context): String? = null
    fun withoutLogin(context: Context): Boolean = false
    fun importSession(context: Context, accounts: AccountStore) = Unit
    fun blankImages(context: Context): Interceptor? = null
}
