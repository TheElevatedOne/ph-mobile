package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.model.LinkRef
import red.elevated.phmobile.extractor.model.Suggestions
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** `GET /api/v1/video/search_autocomplete` */
object AutocompleteParser {
    fun parse(body: String): Suggestions {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).obj() }.getOrNull()
            ?: throw ExtractorException.ParseFailure("autocomplete", "JSON body")
        val queries = (o["queries"] as? JsonArray)?.mapNotNull { it.str() }.orEmpty()
        val models = (o["models"] as? JsonArray)?.mapNotNull { m ->
            val mo = m as? JsonObject ?: return@mapNotNull null
            val slug = mo["slug"].str() ?: return@mapNotNull null
            LinkRef(mo["name"].str() ?: slug, "/model/$slug")
        }?.distinctBy { it.path }.orEmpty()
        return Suggestions(queries, models)
    }
}

/** Responses of write actions. */
object ActionResponseParser {
    enum class FavouriteResult { ADDED, REMOVED }

    /**
     * `POST /video/favourite` → `{"action":"add"|"remove","success":"true"}`. `action` names what the button does
     * NEXT (the site sets `isFavourite = "remove" == action`): "remove" means the video is now a favourite.
     */
    fun favourite(body: String): FavouriteResult {
        val o = parse(body, "favourite")
        if (o["success"].bool() != true) throw ExtractorException.ActionFailed(o["message"].str()?.ifBlank { null } ?: "Favourite failed")
        return when (o["action"].str()) {
            "remove" -> FavouriteResult.ADDED
            "add" -> FavouriteResult.REMOVED
            else -> throw ExtractorException.ParseFailure("favourite", "action")
        }
    }

    /** `POST /api/v2/playlist/video_add_watchlater` → `{"video_count":N,"toaster":{"type":"success",…}}` */
    fun watchLater(body: String): Int {
        val o = parse(body, "watch later")
        val toaster = o["toaster"].obj()
        if (toaster != null && toaster["type"].str() != "success") {
            throw ExtractorException.ActionFailed(toaster["message"].str() ?: "Could not save to Watch Later")
        }
        return o["video_count"].int() ?: throw ExtractorException.ParseFailure("watch later", "video_count")
    }

    /** `POST /channel/subscribe_(add|remove)_json` → `{"success":"PASS","message":…}` */
    fun subscribe(body: String): String {
        val o = parse(body, "subscribe")
        if (o["success"].str() != "PASS") throw ExtractorException.ActionFailed(o["message"].str() ?: "Subscription failed")
        return o["message"].str().orEmpty()
    }

    private fun parse(body: String, what: String): JsonObject =
        runCatching { InlineJson.json.parseToJsonElement(body).obj() }.getOrNull()
            ?: throw ExtractorException.ParseFailure(what, "JSON body")
}
