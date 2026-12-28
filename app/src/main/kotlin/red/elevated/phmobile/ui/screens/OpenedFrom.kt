package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.PhotoSummary

/** The list a photo or GIF ([id], at [start]) was opened from: its page goes on through the same list. */
class OpenList<T : Any>(val items: Flow<PagingData<T>>, val start: Int, val id: Long) {
    /** The one looked at last. */
    var seen = start
}

/**
 * What was tapped last in a list of photos or GIFs. The page that opens takes the list from here, and the list finds here
 * where one was when the page is closed. Only in memory: a page that comes back after the app was ended is on its own.
 */
class OpenedFrom {
    var photos: OpenList<PhotoSummary>? = null
    var gifs: OpenList<GifSummary>? = null

    /** For a list that is all there already. */
    fun gifs(all: List<GifSummary>, at: Int) { gifs = OpenList(flowOf(PagingData.from(all)), at, all[at].id) }
}

/** Back from a photo or GIF that was swiped to: moves the list there. [before]: what the grid has above its first picture. */
@Composable
internal fun ReturnToSeen(grid: LazyGridState, flow: Flow<*>, items: LazyPagingItems<*>, before: Int = 0) {
    val opened = LocalContext.current.container.openedFrom
    LaunchedEffect(flow) {
        val list = listOfNotNull(opened.photos, opened.gifs).firstOrNull { it.items === flow } ?: return@LaunchedEffect
        if (list.seen == list.start) return@LaunchedEffect
        val at = list.seen + before
        snapshotFlow { items.itemCount to grid.layoutInfo.visibleItemsInfo.size }.first { (count, visible) -> count > list.seen && visible > 0 }
        if (grid.layoutInfo.visibleItemsInfo.none { it.index == at }) grid.scrollToItem(at)
    }
}
