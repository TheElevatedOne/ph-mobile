package red.elevated.phmobile.vpn

import android.content.res.Resources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume

/**
 * What the law says about adult sites, by country (ISO codes). As of 2026-12-28; it changes every few months. Overviews:
 * windscribe.com/censormap/topics/porn-age-verification-laws and en.wikipedia.org/wiki/Pornography_laws_by_region
 */
internal object Countries {
    /**
     * Sites have to check the age or identity of their visitors, in the whole country or in parts of it: 27 states of the
     * USA do that, and nobody can tell the state from the country. South Africa's rules are unclear.
     */
    val CHECKED: Set<String> = codes("AU,BR,DE,FR,GB,IT,US,ZA")

    /** Forbidden or blocked. In some only making and spreading is a crime, and the sites can be reached. */
    val FORBIDDEN: Set<String> = codes(
        "AE,AF,AM,AZ,BD,BG,BH,BI,BN,BT,BY,CD,CN,CU,DZ,EG,ER,ET,FJ,GH,GM,ID,IN,IQ,IR,IS,JO,KG,KH,KM,KP,KR,KW," +
        "KZ,LA,LK,LT,LY,MD,ML,MM,MN,MR,MV,MY,NP,NR,OM,PG,PH,PK,PS,QA,RU,RW,SA,SD,SG,SN,SY,TH,TJ,TM,TR,TZ,UA," +
        "UG,UZ,VN,YE,ZW",
    )

    /** Where Tor may leave its network: no such law found. Poland's starts in 2028. */
    val FOR_TOR: Set<String> = codes("NL,SE,CH,AT,LU,NO,FI,CZ,SK,BE,EE,PL,CA")

    private fun codes(list: String) = list.split(',').toSet()

    fun problem(country: String?): VpnProblem? = when (country) {
        in FORBIDDEN -> VpnProblem.COUNTRY_FORBIDDEN
        in CHECKED -> VpnProblem.COUNTRY_CHECK
        else -> null
    }

    /**
     * The country a visitor through [exit] seems to be in. The site's own server says how it sees that. If it doesn't
     * answer, the list that Tor brings along says where [server] stands.
     */
    suspend fun of(exit: Exit.WireGuard, server: String, resources: Resources): String? =
        withTimeoutOrNull(ANSWER_MS) { seenBySite(exit) } ?: withContext(Dispatchers.IO) {
            resources.openRawResource(org.torproject.jni.R.raw.geoip).bufferedReader().useLines { of(server, it) }
        }

    private suspend fun seenBySite(exit: Exit.WireGuard): String? {
        val client = OkHttpClient.Builder().socketFactory(exit.network.socketFactory)
            .dns(object : Dns { override fun lookup(hostname: String) = exit.network.getAllByName(hostname).asList() }).build()
        val call = client.newCall(Request.Builder().url(TRACE).build())
        // Looking up a name cannot be interrupted, so nobody waits for the thread that does it.
        return suspendCancellableCoroutine { waiting ->
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (waiting.isActive) waiting.resume(null) }
                override fun onResponse(call: Call, response: Response) {
                    val text = try { response.use { it.body.string() } } catch (_: IOException) { "" }
                    client.connectionPool.evictAll()
                    if (waiting.isActive) waiting.resume(LINE.find(text)?.groupValues?.get(1))
                }
            })
        }
    }

    /** [list]: lines like "16777216,16777471,AU", an address being one number. */
    internal fun of(address: String, list: Sequence<String>): String? {
        val parts = address.split('.').map { it.toLongOrNull() ?: return null }
        if (parts.size != 4) return null
        val number = parts.fold(0L) { n, part -> n * 256 + part }
        return list.map { it.split(',') }.firstOrNull { it.size == 3 && number <= (it[1].toLongOrNull() ?: -1) }
            ?.takeIf { (it[0].toLongOrNull() ?: return null) <= number }?.get(2)?.takeIf { it.matches(CODE) }
    }

    private const val TRACE = "https://hv-h.phncdn.com/cdn-cgi/trace"
    private const val ANSWER_MS = 5_000L
    private val LINE = Regex("""^loc=([A-Z]{2})$""", RegexOption.MULTILINE)
    private val CODE = Regex("[A-Z]{2}")
}
