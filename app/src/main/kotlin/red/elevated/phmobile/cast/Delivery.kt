package red.elevated.phmobile.cast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.Closeable
import java.io.IOException

/**
 * Gets videos to a connected device: a Chromecast loads them from the site by itself if it can, everything else goes
 * through a [Relay] on the phone. The relay is made when a video needs it and knows only the video of the last [ways].
 */
internal class Delivery(
    private val kind: DeviceKind,
    private val session: RemoteSession,
    private val scope: CoroutineScope,
    /** Loads from the site. */
    private val siteClient: OkHttpClient,
    private val log: (String) -> Unit = {},
    /** False while Android keeps the devices in the network from reaching the phone. */
    private val isPhoneReachable: () -> Boolean = { true },
    /** The site made its addresses for the VPN's server, and the device is not in the VPN. */
    private val isThroughVpn: () -> Boolean = { false },
    /** The name for the video that the device may show. */
    private val titleOf: (CastVideo) -> String,
) : Closeable {
    private var relay: Relay? = null

    /** The phone got another address in the network, so what the device was given leads nowhere. */
    val hasMoved: Boolean get() = synchronized(this) { relay?.let { it.isOpen && it.host != session.phoneAddress } == true }

    /** The ways to get [video] to the device, the best one first. What was handed out before stops working. */
    fun ways(video: CastVideo): List<RemoteControl.Way> = buildList {
        synchronized(this@Delivery) { relay?.withdraw() }
        val file = video.file
        val hls = video.hls
        val mp4 = video.mp4
        if (file != null) {
            add(RemoteControl.Way("the download, through the phone") { throughThePhone(video, FileSource(file)) })
            return@buildList
        }
        if (kind == DeviceKind.CHROMECAST && hls != null && !isThroughVpn()) add(RemoteControl.Way("HLS, directly from the site", video.hlsExpiresAt) {
            val pieces = HlsInfo.mp4Pieces(siteClient, hls)
            log("HLS pieces: ${when (pieces) { true -> "MP4"; false -> "TS"; null -> "unknown" }}")
            media(video, hls, "application/x-mpegURL").copy(mp4Pieces = pieces)
        })
        if (mp4 != null) add(RemoteControl.Way("MP4, through the phone") {
            address(mp4, false)?.let { throughThePhone(video, WebSource(siteClient, it) { address(mp4, true) }) }
        })
    }

    private fun media(video: CastVideo, url: String, type: String) =
        RemoteMedia(url, type, titleOf(video), durationMs = video.durationMs, width = video.width, height = video.height)

    private suspend fun throughThePhone(video: CastVideo, source: RelaySource): RemoteMedia = withContext(Dispatchers.IO) {
        if (!isPhoneReachable()) throw CastException(CastProblem.NO_ACCESS, "no permission for the home network")
        // Opened once here to learn its size, which TVs want to know, and that there is something to play at all.
        val size = source.open(0).use { it.total }
        media(video, publish(source), source.type).copy(sizeBytes = size)
    }

    private fun publish(source: RelaySource): String = synchronized(this) {
        val address = session.phoneAddress ?: throw IOException("the phone has no address in the network")
        val current = relay?.takeIf { it.host == address } ?: Relay(address, scope, log).also { relay?.close(); relay = it }
        current.publish(source)
    }

    /** Whatever goes wrong while the site is asked counts as a failed connection here. */
    private suspend fun address(ask: suspend (Boolean) -> String?, fresh: Boolean): String? = try {
        ask(fresh)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw IOException("the site gives no address: $e", e)
    }

    override fun close() = synchronized(this) { relay?.close(); relay = null }
}
