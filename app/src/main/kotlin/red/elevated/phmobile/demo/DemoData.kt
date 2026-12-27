package red.elevated.phmobile.demo

import kotlinx.coroutines.delay
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.VideoSummary

/** The made-up people, videos and pictures every part of the demo uses. */
internal class DemoData(private val context: android.content.Context) {
    val words = listOf("Sunset", "Ocean", "City lights", "Mountain", "Studio", "Neon", "Morning", "Forest", "Desert", "Rain", "Aurora", "Harbor")
    val channels = listOf("Demo Studio", "Sample Channel", "Test Pictures", "Placeholder Media", "Example Films")
    val models = listOf("Model One", "Model Two", "Model Three", "Model Four")

    /** Coil resolves android.resource URIs by numeric id. The images exist only in the debug source set. */
    @android.annotation.SuppressLint("DiscouragedApi")
    fun thumb(i: Int): String {
        val id = context.resources.getIdentifier("demo_thumb_${(i % 12) + 1}", "drawable", context.packageName)
        return "android.resource://${context.packageName}/$id"
    }

    fun video(i: Int, seed: Int = 0): VideoSummary {
        val n = i + seed * 37
        val channel = n % 3 != 0
        val name = if (channel) channels[n % channels.size] else models[n % models.size]
        return VideoSummary(
            id = 1000L + n,
            viewKey = "demo$n",
            title = "${words[n % words.size]} — sample video #${n + 1}",
            thumbnailUrl = thumb(n),
            previewUrl = null,
            durationSeconds = 60 + (n * 97) % 1800,
            views = (n * 7919L % 2_000_000) + 1200,
            uploader = UploaderRef(name, if (channel) "/channels/demo$n" else "/model/demo$n", if (channel) UploaderType.CHANNEL else UploaderType.MODEL, verified = n % 2 == 0),
        )
    }

    fun member(i: Int) = ProfileCard("Member ${i + 1}", "/users/member$i", thumb(i * 5 + 3), verified = i % 3 == 0)

    fun page(seed: Int, page: Int): Page<VideoSummary> =
        Page((0 until 20).map { video((page - 1) * 20 + it, seed) }, page, if (page < 5) page + 1 else null)

    /** The time an answer of the site takes. */
    suspend fun slow() = delay(250)
}
