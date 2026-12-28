package red.elevated.phmobile.ui.components

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import red.elevated.phmobile.container
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.CommentOn
import red.elevated.phmobile.ui.screens.SiteViewModel
import red.elevated.phmobile.video.CommentsSheet

/** The comments under one GIF, photo or playlist. They are loaded when the sheet opens. */
class MediaCommentsViewModel(app: Application) : SiteViewModel(app) {
    data class State(val id: Long, val list: List<Comment> = emptyList(), val loading: Boolean = true, val popular: Boolean = true)
    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()
    private var on = CommentOn.GIF
    private var job: Job? = null

    fun open(on: CommentOn, id: Long) { this.on = on; load(State(id)) }
    fun close() { job?.cancel(); _state.value = null }
    fun sort(popular: Boolean) { _state.value?.let { load(it.copy(popular = popular, loading = true)) } }

    private fun load(s: State) {
        _state.value = s
        job?.cancel()
        job = viewModelScope.launch {
            val list = attempt { c.api.commentsOn(on, s.id, s.popular) }
            change(s.id) { it.copy(list = list ?: it.list, loading = false) }
        }
    }

    private fun change(id: Long, to: (State) -> State) = _state.update { if (it?.id == id) to(it) else it }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        c.report(e); c.playback.message(context.errorText(e)); null
    }

    fun post(text: String, replyTo: Comment?, done: () -> Unit) {
        val id = _state.value?.id ?: return
        if (!c.mayChange()) return
        c.userAction {
            val posted = attempt { c.api.postCommentOn(on, id, text.trim(), replyTo) } ?: return@userAction
            // A new comment goes on top, a reply right under the comment it answers.
            change(id) { s ->
                val at = if (replyTo == null) -1 else s.list.indexOfFirst { it === replyTo || (it.id != null && it.id == replyTo.id) }
                s.copy(list = s.list.take(at + 1) + posted + s.list.drop(at + 1))
            }
            done()
        }
    }

    fun vote(comment: Comment, like: Boolean) {
        val id = _state.value?.id ?: return
        if (!c.mayChange()) return
        val vote = if (like) 1 else 0
        val undo = comment.myVote == vote
        val voted = comment.copy(myVote = if (undo) null else vote, votes = comment.votes + (if (comment.myVote == 1) -1 else 0) + (if (!undo && like) 1 else 0))
        fun swap(from: Comment, to: Comment) = change(id) { s -> s.copy(list = s.list.map { if (it === from) to else it }) }
        swap(comment, voted)
        c.userAction { attempt { c.api.rateComment(comment, like) } ?: swap(voted, comment) }
    }

    fun delete(comment: Comment) {
        val id = _state.value?.id ?: return
        if (!c.mayChange()) return
        c.userAction { attempt { c.api.deleteComment(comment) }?.let { change(id) { s -> s.copy(list = s.list.filterNot { it === comment }) } } }
    }
}

/** Shows [button] and, once it was tapped, the comments of the GIF, photo or playlist. Nothing where the settings hide comments. */
@Composable
fun MediaComments(on: CommentOn, id: Long, button: @Composable (open: () -> Unit) -> Unit) {
    val c = LocalContext.current.container
    val hidden by remember(c) { c.settings.settings.map { it.hideComments } }.collectAsState(initial = false)
    if (hidden) return
    val vm: MediaCommentsViewModel = viewModel(key = "comments:$on")
    val state by vm.state.collectAsState()
    button { vm.open(on, id) }
    state?.takeIf { it.id == id }?.let { s ->
        CommentsSheet(
            count = s.list.size, comments = s.list, loading = s.loading, popular = s.popular, canPost = true,
            onSort = vm::sort, onPost = vm::post, onVote = vm::vote, onDelete = vm::delete, onDismiss = vm::close,
        )
    }
}
