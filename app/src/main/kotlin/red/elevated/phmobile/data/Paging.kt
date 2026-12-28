package red.elevated.phmobile.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.preview.PreviewAddresses
import kotlinx.coroutines.flow.Flow

/** Site pages are 1-based and of variable size; keys are page numbers. */
class SitePagingSource<T : Any>(
    private val onError: (Throwable) -> Unit,
    private val fetch: suspend (page: Int) -> Page<T>,
) : PagingSource<Int, T>() {
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> {
        val page = params.key ?: 1
        return try {
            // Paging calls load() on the collector's (main) thread; the network + parsing must not run there.
            val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { fetch(page) }
            LoadResult.Page(data = p.items, prevKey = null, nextKey = p.nextPage)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, T>): Int? = null
}

fun <T : Any> sitePager(onError: (Throwable) -> Unit, fetch: suspend (page: Int) -> Page<T>): Flow<PagingData<T>> =
    Pager(PagingConfig(pageSize = 30, prefetchDistance = 10, enablePlaceholders = false)) {
        SitePagingSource(onError, fetch)
    }.flow

/** [sitePager] for videos, whose pages [previews] can ask for again: the addresses of previews don't last as long as a list does. */
fun videoPager(previews: PreviewAddresses, onError: (Throwable) -> Unit, fetch: suspend (page: Int) -> Page<VideoSummary>): Flow<PagingData<VideoSummary>> =
    sitePager(onError) { page -> fetch(page).also { p -> previews.learn(p.items) { fetch(page).items } } }
