package red.elevated.phmobile.privacy

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.data.Problem
import red.elevated.phmobile.data.ProblemException
import red.elevated.phmobile.extractor.SiteApi
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation

/** Privacy mode: which side answers which call. */
class PrivacySiteApiTest {
    private class Called(val side: String) : RuntimeException(side)

    /** A site that only says which one it is. */
    private fun side(name: String) = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SiteApi::class.java)) { _, _, _ -> throw Called(name) } as SiteApi

    private val api = PrivacySiteApi(side("signed out"), side("account")) { "me" }

    /** Something of the right type for every parameter; what is in it doesn't matter. */
    private fun argument(type: Class<*>): Any? = when (type) {
        Int::class.javaPrimitiveType, Integer::class.java -> 1
        Long::class.javaPrimitiveType, java.lang.Long::class.java -> 1L
        Float::class.javaPrimitiveType -> 0f
        Double::class.javaPrimitiveType -> 0.0
        Boolean::class.javaPrimitiveType -> true
        Char::class.javaPrimitiveType -> 'a'
        String::class.java -> "somebody"
        List::class.java -> emptyList<Any>()
        Set::class.java -> emptySet<Any>()
        Continuation::class.java -> object : Continuation<Any?> {
            override val context = kotlin.coroutines.EmptyCoroutineContext
            override fun resumeWith(result: Result<Any?>) = Unit
        }
        else -> if (type.isEnum) type.enumConstants.first() else allocate(type)
    }

    /** An empty object: these calls must not look into what they are given. */
    private fun allocate(type: Class<*>): Any {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        return unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, type)
    }

    private fun answer(m: Method): String {
        val e = try {
            m.invoke(api, *m.parameterTypes.map(::argument).toTypedArray())
            return "nobody"
        } catch (e: InvocationTargetException) { generateSequence(e.targetException) { it.cause }.last() }
        return when {
            e is Called -> e.side
            e is ProblemException && e.problem == Problem.PRIVATE_MODE -> "blocked"
            else -> e.toString()
        }
    }

    private val calls = SiteApi::class.java.methods.filter { m -> m.parameterTypes.lastOrNull() == Continuation::class.java && !m.isSynthetic && "\$default" !in m.name }

    /** Every call of the site is one of these three, and a new one fails here until somebody decided which. */
    @Test fun everyCallIsSortedIn() {
        val account = setOf("currentUser", "subscriptionFeed", "recommended", "likedVideos", "watchLaterVideos", "myClips", "personalizedRecommendations",
            "notInterestedVideos", "accountSettings", "feed", "inbox", "messageRequests", "chat", "olderMessages", "notifications", "login", "logout")
        val signedOut = setOf("home", "publicPlaylists", "channels", "browse", "filterCategories", "categoryVideos", "search", "suggestions", "categories", "performers",
            "performerVideos", "performer", "channel", "video", "captions", "progressiveStreams", "comments", "shortComments", "favorites", "favouritePlaylists", "favouritePhotos", "favouriteGifs",
            "recentlyWatched", "userPlaylists", "userSubscriptions", "playlists", "playlistVideos", "playlistQueue", "profileGifs", "profileUploads", "profileStream",
            "profileAchievements", "profileClips", "profileAlbums", "uploaderShorts", "gifs", "searchGifs", "gif", "albums", "albumTags", "album", "photo", "shorts",
            "shortsByTag", "short", "clips", "community", "memberFeed", "searchMembers", "memberList", "contests", "contestEntries", "hallOfFame", "hottest", "trending", "homeTags", "randomVideo",
            "searchPerformers", "searchChannels", "coStars", "communityClips", "commentsOn", "playlistDetail")
        val wrong = calls.map { it.name to answer(it) }.distinct().filter { (name, who) ->
            who != when (name) { in account -> "account"; in signedOut -> "signed out"; else -> "blocked" }
        }
        assertTrue("sort these in: $wrong", wrong.isEmpty())
        assertTrue(calls.size > 90)
    }

    @Test fun onlyTheAccountsOwnListsUseTheLogin() = runBlocking {
        fun who(block: suspend () -> Unit) = runCatching { runBlocking { block() } }.exceptionOrNull()?.let { generateSequence(it) { e -> e.cause }.last().message }
        assertEquals("account", who { api.favorites("ME", 1) })
        assertEquals("signed out", who { api.favorites("somebody", 1) })
        assertEquals("account", who { api.favouriteGifs("me") })
        assertEquals("signed out", who { api.favouriteGifs("somebody") })
        assertEquals("account", who { api.playlists("me") })
        assertEquals("account", who { api.userSubscriptions("/users/me", red.elevated.phmobile.extractor.model.SubscriptionKind.entries.first()) })
        // Not one of the account's playlists, as far as known: opened without it.
        assertEquals("signed out", who { api.playlistVideos(5, 1) })
    }
}
