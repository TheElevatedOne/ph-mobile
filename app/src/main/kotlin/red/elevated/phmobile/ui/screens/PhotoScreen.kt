package red.elevated.phmobile.ui.screens

import android.app.Activity
import android.app.Application
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.model.CommentOn
import red.elevated.phmobile.extractor.model.PhotoDetail
import red.elevated.phmobile.extractor.model.PhotoSummary
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.ui.components.BackFirst
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.MediaComments
import red.elevated.phmobile.ui.components.ZoomBox
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.components.inOneLine
import red.elevated.phmobile.ui.components.viewsText

/** The photos one can swipe through, and what the site says about each of them. */
class PhotoViewModel(app: Application) : SiteViewModel(app) {
    /** The list the photo was opened from. Null for one that was opened by itself: that goes on through its album, see [chain]. */
    var list: OpenList<PhotoSummary>? = null
        private set
    private val _chain = MutableStateFlow(emptyList<Long>())
    /** The first photo and those before and after it in the album, as far as the site has named them. */
    val chain: StateFlow<List<Long>> = _chain.asStateFlow()
    private val _photos = MutableStateFlow(emptyMap<Long, LoadState<PhotoDetail>>())
    val photos: StateFlow<Map<Long, LoadState<PhotoDetail>>> = _photos.asStateFlow()
    private val _votes = MutableStateFlow(emptyMap<Long, Int>())
    /** 1 liked, 0 disliked, only what was tapped here (the pages don't say how the user voted). */
    val votes: StateFlow<Map<Long, Int>> = _votes.asStateFlow()
    private val jobs = HashMap<Long, Job>()
    private var looking: Long? = null

    fun open(id: Long) {
        if (_chain.value.isNotEmpty()) return
        list = c.openedFrom.photos?.takeIf { it.id == id }
        _chain.value = listOf(id)
    }

    /** [id] is on the screen. Those [beside] it are loaded after it, so that they are there for the next swipe. */
    fun look(id: Long, beside: List<Long>) {
        looking = id
        jobs.filterKeys { it != id && it !in beside }.forEach { (key, job) -> job.cancel(); jobs.remove(key) }
        val first = load(id)
        viewModelScope.launch {
            first?.join()
            if (looking == id && _photos.value[id]?.data != null) beside.forEach(::load)
        }
    }

    fun retry(id: Long) { load(id) }

    /** Null when it is there already. */
    private fun load(id: Long): Job? {
        jobs[id]?.takeIf { it.isActive }?.let { return it }
        if (_photos.value[id]?.data != null) return null
        _photos.update { it + (id to LoadState(loading = true)) }
        return viewModelScope.launch {
            try {
                val photo = withContext(Dispatchers.IO) { c.api.photo(id) }
                _photos.update { it + (id to LoadState(photo)) }
                grow(photo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One that nobody looks at yet is simply loaded again when it comes to that.
                if (looking == id) c.report(e)
                _photos.update { if (looking == id) it + (id to LoadState(error = e)) else it - id }
            }
        }.also { jobs[id] = it }
    }

    private fun grow(photo: PhotoDetail) = _chain.update { longer(it, photo) }

    private fun act(id: Long, @StringRes okMessage: Int?, block: suspend (PhotoDetail) -> PhotoDetail) {
        val photo = _photos.value[id]?.data ?: return
        if (!c.mayChange()) return
        c.userAction {
            runCatching { withContext(Dispatchers.IO) { block(photo) } }
                .onSuccess { new ->
                    _photos.update { it + (id to LoadState(new)) }
                    okMessage?.let { c.playback.message(context.getString(it)) }
                }
                .onFailure { c.report(it); c.playback.message(context.errorText(it)) }
        }
    }

    fun rate(id: Long, like: Boolean) = act(id, if (like) R.string.common_liked_done else R.string.common_disliked_done) { p ->
        val r = c.api.ratePhoto(p, like)
        _votes.update { it + (id to if (like) 1 else 0) }
        p.copy(likes = r.likes ?: p.likes, dislikes = r.dislikes ?: p.dislikes)
    }

    fun toggleFavourite(id: Long) = act(id, null) { p ->
        val now = c.api.setPhotoFavourite(p, !p.isFavourite)
        c.playback.message(context.getString(if (now) R.string.photos_favorite_added else R.string.photos_favorite_removed))
        p.copy(isFavourite = now)
    }

    companion object {
        /** [chain] with the neighbours of its first or last photo. The site goes round in a circle, so one that is there already ends it. */
        internal fun longer(chain: List<Long>, photo: PhotoDetail): List<Long> {
            val before = photo.previousId?.takeIf { chain.firstOrNull() == photo.id && it !in chain }
            val after = photo.nextId?.takeIf { chain.lastOrNull() == photo.id && it !in chain && it != before }
            return if (before == null && after == null) chain else listOfNotNull(before) + chain + listOfNotNull(after)
        }
    }
}

/**
 * One photo after the other, as in a phone's gallery: swipe to the next one, pinch or double-tap to zoom, tap for the photo
 * alone on the screen, pull it down to go back. It goes through the list the photo was opened from, else through its album.
 */
@Composable
fun PhotoScreen(id: Long, onBack: () -> Unit, onAlbum: (Long, String) -> Unit, onUploader: (UploaderRef) -> Unit) {
    val c = LocalContext.current.container
    val vm: PhotoViewModel = viewModel(key = "photo:$id")
    var current by rememberSaveable { mutableLongStateOf(id) }
    val list = remember(vm) { vm.open(current); vm.list }
    val listed = list?.items?.collectAsLazyPagingItems()
    val chain by vm.chain.collectAsState()
    val photos by vm.photos.collectAsState()
    val votes by vm.votes.collectAsState()
    val count = listed?.itemCount ?: chain.size
    // The list comes out of memory, a moment after the page.
    if (count <= (list?.start ?: 0)) { LoadingBox(); return }
    val pager = rememberPagerState(list?.start ?: chain.indexOf(current).coerceAtLeast(0)) { count }
    fun at(page: Int): Long? = if (listed == null) chain.getOrNull(page) else if (page in 0 until listed.itemCount) listed.peek(page)?.id else null

    /** The photo has the screen for itself. */
    var alone by rememberSaveable { mutableStateOf(false) }
    PhotoAlone(alone)
    BackFirst(enabled = alone) { alone = false }
    LaunchedEffect(pager.settledPage, count) {
        val photo = at(pager.settledPage) ?: return@LaunchedEffect
        current = photo
        list?.seen = pager.settledPage
        vm.look(photo, listOfNotNull(at(pager.settledPage + 1), at(pager.settledPage - 1)))
    }

    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }
    var fingers by remember { mutableIntStateOf(0) }
    val pull = remember { Animatable(0f) }
    var height by remember { mutableIntStateOf(0) }
    val fast = with(LocalDensity.current) { 900.dp.toPx() }
    fun step(by: Int): Boolean {
        if (pager.currentPage + by !in 0 until count) return false
        scope.launch { pager.animateScrollToPage(pager.currentPage + by) }
        return true
    }
    val next = stringResource(R.string.photos_next)
    val previous = stringResource(R.string.photos_previous)
    val picture = @Composable { place: Modifier ->
        Box(
            place.background(Color.Black).onSizeChanged { height = it.height }
                .semantics { customActions = listOf(CustomAccessibilityAction(next) { step(1) }, CustomAccessibilityAction(previous) { step(-1) }) }
                // Two fingers are for the photo, never for the next one.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) fingers = awaitPointerEvent(PointerEventPass.Initial).changes.count { it.pressed } } }
                .draggable(
                    rememberDraggableState { d -> scope.launch { pull.snapTo((pull.value + d).coerceAtLeast(if (alone) -height / 6f else 0f)) } },
                    Orientation.Vertical, enabled = !zoomed && fingers < 2,
                    onDragStopped = { speed ->
                        when {
                            pull.value > height / 5f || pull.value > 0 && speed > fast -> { onBack(); return@draggable }
                            // Up: what the site says about it.
                            pull.value < -height / 12f || pull.value < 0 && speed < -fast -> alone = false
                        }
                        scope.launch { pull.animateTo(0f) }
                    },
                ),
        ) {
            HorizontalPager(
                pager, Modifier.fillMaxSize().graphicsLayer {
                    translationY = pull.value
                    val small = 1f - 0.25f * (pull.value / height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    scaleX = small; scaleY = small
                },
                pageSpacing = 16.dp, beyondViewportPageCount = 1, userScrollEnabled = fingers < 2,
                key = if (listed == null) ({ chain.getOrElse(it) { n -> -n.toLong() } }) else null,
            ) { page ->
                // Asking for it also makes the list load on when its end is near.
                val small = listed?.get(page)?.imageUrl
                val photo = at(page)
                val state = photo?.let { photos[it] }
                Photo(state?.data, small, shown = page == pager.settledPage, onZoomed = { if (page == pager.settledPage) zoomed = it }, onTap = { alone = !alone })
                state?.error?.let { e -> ErrorBox(e) { vm.retry(photo) } }
            }
        }
    }
    val window = LocalWindowInfo.current.containerSize
    if (window.width > window.height && with(LocalDensity.current) { window.height.toDp() } < 600.dp) Row(Modifier.fillMaxSize()) {
        // A phone on its side: the text beside the photo, which would have no height left above it.
        picture(Modifier.fillMaxHeight().weight(1f))
        AnimatedVisibility(!alone, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
            val p = photos[at(pager.currentPage)]?.data
            Box(Modifier.width(320.dp).fillMaxHeight()) {
                if (p != null) About(p, votes[p.id], vm, onAlbum, onUploader, Modifier.verticalScroll(rememberScrollState()))
            }
        }
    } else Column(Modifier.fillMaxSize()) {
        picture(Modifier.fillMaxWidth().weight(1f))
        AnimatedVisibility(!alone, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            val photo = at(pager.currentPage)
            val p = photos[photo]?.data
            // As high as for the last photo while this one's text is on its way, so that the photo doesn't jump.
            var lines by remember { mutableIntStateOf(0) }
            Box(Modifier.fillMaxWidth().heightIn(min = if (p == null) with(LocalDensity.current) { lines.toDp() } else 0.dp)) {
                if (p != null) About(p, votes[p.id], vm, onAlbum, onUploader, Modifier.onSizeChanged { lines = it.height })
            }
        }
    }
}

/** [small]: the picture of the list, until the photo itself is there. */
@Composable
private fun Photo(p: PhotoDetail?, small: String?, shown: Boolean, onZoomed: (Boolean) -> Unit, onTap: () -> Unit) {
    var size by remember(p?.imageUrl) { mutableStateOf(Size.Unspecified) }
    var there by remember(p?.imageUrl) { mutableStateOf(false) }
    ZoomBox(Modifier.fillMaxSize(), size, shown, onTap, onZoomed) {
        if (!there && small != null) AsyncImage(small, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        if (p != null) AsyncImage(p.imageUrl, p.albumTitle ?: stringResource(R.string.title_photo), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
            onSuccess = { size = it.painter.intrinsicSize; there = true }, onError = { there = true })
        if (!there) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
    }
}

/** Album, numbers, buttons and owner of a photo. */
@Composable
private fun About(p: PhotoDetail, vote: Int?, vm: PhotoViewModel, onAlbum: (Long, String) -> Unit, onUploader: (UploaderRef) -> Unit, modifier: Modifier) {
    Column(modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        p.albumTitle?.let { t ->
            Text(stringResource(R.string.photos_album, t), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(enabled = p.albumId != null) { p.albumId?.let { a -> onAlbum(a, t) } }.padding(horizontal = 16.dp))
        }
        val stats = listOfNotNull(p.views?.let { v -> viewsText(v) }, p.ratingPercent?.let { r -> stringResource(R.string.common_liked, r) }, p.addedText).inOneLine()
        if (stats.isNotEmpty()) Text(stats, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionPill(if (vote == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, formatCount((p.likes ?: 0).toLong()), vote == 1, stringResource(R.string.common_like)) { vm.rate(p.id, true) }
            ActionPill(if (vote == 0) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, formatCount((p.dislikes ?: 0).toLong()), vote == 0, stringResource(R.string.common_dislike)) { vm.rate(p.id, false) }
            ActionPill(if (p.isFavourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, stringResource(if (p.isFavourite) R.string.photos_favorite else R.string.photos_favorite_add), p.isFavourite) { vm.toggleFavourite(p.id) }
            MediaComments(CommentOn.PHOTO, p.id) { open -> ActionPill(Icons.AutoMirrored.Outlined.Comment, stringResource(R.string.common_comments), onClick = open) }
            PhotoDownload(p)
            SharePill("/photo/${p.id}", p.albumTitle.orEmpty())
        }
        UploaderLine(p.owner, onUploader)
    }
}

/** While [on], the app's bars (see [red.elevated.phmobile.AppContainer.pictureAlone]) and the system's are away. */
@Composable
private fun PhotoAlone(on: Boolean) {
    val c = LocalContext.current.container
    val activity: Activity? = LocalActivity.current
    LaunchedEffect(on) {
        c.pictureAlone.value = on
        val bars = activity?.run { WindowCompat.getInsetsController(window, window.decorView) } ?: return@LaunchedEffect
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(Unit) {
        onDispose {
            c.pictureAlone.value = false
            activity?.run { WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
}
