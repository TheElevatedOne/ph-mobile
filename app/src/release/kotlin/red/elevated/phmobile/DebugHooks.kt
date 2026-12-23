package red.elevated.phmobile

import android.content.Context
import okhttp3.Interceptor
import red.elevated.phmobile.data.AccountStore

/** Test helpers of the debug build (see its version of this file): not part of a release. */
@Suppress("UNUSED_PARAMETER")
object DebugHooks {
    fun userAgent(context: Context): String? = null
    fun importSession(context: Context, accounts: AccountStore) = Unit
    fun blankImages(context: Context): Interceptor? = null
}
