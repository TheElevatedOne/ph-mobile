package red.elevated.phmobile.privacy

import red.elevated.phmobile.data.Problem
import red.elevated.phmobile.data.ProblemException
import red.elevated.phmobile.extractor.RequestAnswer
import red.elevated.phmobile.extractor.SiteApi
import red.elevated.phmobile.extractor.model.*
import red.elevated.phmobile.extractor.model.Short

/**
 * The site in privacy mode. Videos, searches and lists come from [out], which has no login, so the site has nobody to
 * write them down for. The account's own pages (its lists, messages, settings) come from [own] and can only be read.
 * Everything that would change something throws [Problem.PRIVATE_MODE] instead of being sent.
 *
 * `PrivacySiteApiTest` goes through every call of [SiteApi]: a new one has to be sorted in there.
 */
class PrivacySiteApi(private val out: SiteApi, private val own: SiteApi, private val account: () -> String?) : SiteApi by out {
    override var language: SiteLanguage
        get() = own.language
        set(v) { own.language = v; out.language = v }
    override var homemade: HomemadeRule
        get() = own.homemade
        set(v) { own.homemade = v; out.homemade = v }
    override var segment: Segment
        get() = own.segment
        set(v) { own.segment = v; out.segment = v }
    override val personalized: Boolean? get() = own.personalized
    override val detectedCountry: String? get() = out.detectedCountry ?: own.detectedCountry

    override fun resetSession() { own.resetSession(); out.resetSession(); mine = emptySet() }

    private fun blocked(): Nothing = throw ProblemException(Problem.PRIVATE_MODE)

    // ---- The account's own pages: read with the login ----

    override suspend fun currentUser() = own.currentUser()
    override suspend fun subscriptionFeed(page: Int) = own.subscriptionFeed(page)
    override suspend fun recommended(page: Int, newest: Boolean) = own.recommended(page, newest)
    override suspend fun likedVideos(page: Int) = own.likedVideos(page)
    override suspend fun watchLaterVideos() = own.watchLaterVideos()
    override suspend fun myClips(page: Int) = own.myClips(page)
    override suspend fun personalizedRecommendations() = own.personalizedRecommendations()
    override suspend fun notInterestedVideos() = own.notInterestedVideos()
    override suspend fun accountSettings() = own.accountSettings()
    override suspend fun feed(section: FeedSection, page: Int) = own.feed(section, page)
    override suspend fun inbox(offset: Int) = own.inbox(offset)
    override suspend fun messageRequests() = own.messageRequests()
    override suspend fun chat(with: Conversation) = own.chat(with)
    override suspend fun olderMessages(thread: ChatThread) = own.olderMessages(thread)
    override suspend fun notifications(offset: Int) = own.notifications(offset)
    override suspend fun login(email: String, password: String) = own.login(email, password)
    override suspend fun logout() = own.logout()

    /** These exist for every member; only the account's own need the login. */
    private fun of(username: String) = if (username.equals(account(), ignoreCase = true)) own else out

    override suspend fun favorites(username: String, page: Int, sort: FavouriteSort) = of(username).favorites(username, page, sort)
    override suspend fun recentlyWatched(username: String, page: Int, search: String) = of(username).recentlyWatched(username, page, search)
    override suspend fun favouritePlaylists(username: String, page: Int, sort: FavouritePlaylistSort) = of(username).favouritePlaylists(username, page, sort)
    override suspend fun favouritePhotos(username: String, page: Int) = of(username).favouritePhotos(username, page)
    override suspend fun favouriteGifs(username: String, page: Int) = of(username).favouriteGifs(username, page)
    override suspend fun userSubscriptions(profilePath: String, kind: SubscriptionKind, sort: red.elevated.phmobile.extractor.model.SubscriptionSort?) =
        of(profilePath.substringAfterLast('/')).userSubscriptions(profilePath, kind, sort)

    /** The account's own playlists, which may be private. */
    @Volatile private var mine: Set<Long> = emptySet()

    override suspend fun playlists(username: String): List<Playlist> {
        val from = of(username)
        return from.playlists(username).also { l -> if (from === own) mine = l.mapTo(HashSet()) { it.id } }
    }

    private suspend fun of(playlistId: Long): SiteApi {
        if (mine.isEmpty()) runCatching { account()?.let { playlists(it) } }
        return if (playlistId in mine) own else out
    }

    override suspend fun playlistVideos(playlistId: Long, page: Int) = of(playlistId).playlistVideos(playlistId, page)
    override suspend fun playlistQueue(playlistId: Long) = of(playlistId).playlistQueue(playlistId)
    override suspend fun playlistDetail(playlistId: Long) = of(playlistId).playlistDetail(playlistId)

    // ---- Changes: none of them leaves the phone ----

    override suspend fun setPlaylistFavourite(playlistId: Long, favourite: Boolean): Boolean = blocked()
    override suspend fun ratePlaylist(playlistId: Long, like: Boolean): Boolean = blocked()
    override suspend fun postComment(video: VideoDetail, text: String, replyTo: Comment?): Comment = blocked()
    override suspend fun commentsOn(on: CommentOn, id: Long, popular: Boolean) = out.commentsOn(on, id, popular)
    override suspend fun postCommentOn(on: CommentOn, id: Long, text: String, replyTo: Comment?): Comment = blocked()
    override suspend fun rateComment(comment: Comment, like: Boolean): Unit = blocked()
    override suspend fun deleteComment(comment: Comment): Unit = blocked()
    override suspend fun reportComment(comment: Comment, reason: CommentReport): Unit = blocked()
    override suspend fun rate(video: VideoDetail, like: Boolean): RateResult = blocked()
    override suspend fun removeLike(videoId: Long): Unit = blocked()
    override suspend fun forgetWatched(viewKey: String): Unit = blocked()
    override suspend fun setFavourite(video: VideoDetail, favourite: Boolean): Boolean = blocked()
    override suspend fun addToWatchLater(video: VideoDetail): Int = blocked()
    override suspend fun addToWatchLater(videoId: Long, viewKey: String): Int = blocked()
    override suspend fun removeFromWatchLater(videoId: Long): Unit = blocked()
    override suspend fun setSubscribed(channel: Channel, subscribed: Boolean): String = blocked()
    override suspend fun setSubscribed(subscription: Subscription, subscribed: Boolean, referer: String): String = blocked()
    override suspend fun createPlaylist(title: String, tags: List<String>, description: String, isPrivate: Boolean, firstVideo: VideoDetail): Playlist = blocked()
    override suspend fun addToPlaylist(playlistId: Long, video: VideoDetail): Int = blocked()
    override suspend fun renamePlaylist(playlistId: Long, title: String): Unit = blocked()
    override suspend fun editPlaylist(playlistId: Long, title: String, tags: List<String>, description: String, isPrivate: Boolean): Unit = blocked()
    override suspend fun emptyPlaylist(playlistId: Long, watchedOnly: Boolean): Unit = blocked()
    override suspend fun removeWatchedFromWatchLater(): Unit = blocked()
    override suspend fun deletePlaylist(playlistId: Long): Unit = blocked()
    override suspend fun removeFromPlaylist(playlistId: Long, videoId: Long): Unit = blocked()
    override suspend fun rateGif(gif: GifDetail, like: Boolean): RateResult = blocked()
    override suspend fun setGifFavourite(gif: GifDetail, favourite: Boolean): Boolean = blocked()
    override suspend fun ratePhoto(photo: PhotoDetail, like: Boolean): RateResult = blocked()
    override suspend fun setPhotoFavourite(photo: PhotoDetail, favourite: Boolean): Boolean = blocked()
    override suspend fun rateShort(short: Short, like: Boolean): Unit = blocked()
    override suspend fun setShortFavourite(short: Short, favourite: Boolean): Unit = blocked()
    override suspend fun setShortUploaderSubscribed(short: Short, subscribe: Boolean): Unit = blocked()

    override suspend fun deleteClip(clip: MyClip): Unit = blocked()
    override suspend fun clipFrames(source: ClipSource, startSeconds: Double, count: Int): List<String> = blocked()
    override suspend fun cutClip(source: ClipSource, shape: ClipShape, left: Float, startSeconds: Double, endSeconds: Double, draft: ClipDraft?): ClipDraft = blocked()
    override suspend fun setClipCover(source: ClipSource, draft: ClipDraft, seconds: Double): String? = blocked()
    override suspend fun publishClip(source: ClipSource, draft: ClipDraft, title: String): Unit = blocked()
    override suspend fun gifSource(viewKey: String): GifSource = blocked()
    override suspend fun makeGif(source: GifSource, startSeconds: Int, seconds: Int, title: String, tags: List<String>): MadeGif = blocked()
    override suspend fun deleteGif(gif: MadeGif): Unit = blocked()

    override suspend fun rateFeedItem(item: FeedItem, up: Boolean): Unit = blocked()
    override suspend fun commentOnFeedItem(item: FeedItem, text: String): Comment = blocked()
    override suspend fun writePost(username: String, title: String, text: String): Unit = blocked()
    override suspend fun shareToStream(username: String, videoId: Long, caption: String): Unit = blocked()
    override suspend fun deleteFeedItem(item: FeedItem): Unit = blocked()
    override suspend fun sendMessage(thread: ChatThread, text: String): List<ChatMessage> = blocked()
    override suspend fun deleteConversation(conversation: Conversation): Unit = blocked()
    override suspend fun muteNotices(conversation: Conversation, muted: Boolean): Unit = blocked()
    override suspend fun answerRequest(request: Conversation, answer: RequestAnswer): Unit = blocked()
    override suspend fun blockMember(userId: Long, blocked: Boolean): Unit = blocked()
    override suspend fun markNotificationsRead(): Unit = blocked()

    override suspend fun saveAccountSetting(settings: AccountSettings, setting: SiteSetting, value: String): Unit = blocked()
    override suspend fun endSessions(settings: AccountSettings, sessions: List<SiteSession>): Unit = blocked()
    override suspend fun unblock(settings: AccountSettings, member: BlockedMember): Unit = blocked()

    override suspend fun setPersonalizedRecommendations(on: Boolean): Unit = blocked()
    override suspend fun setNotInterested(videoId: Long, notInterested: Boolean): Unit = blocked()
}
