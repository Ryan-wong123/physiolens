package com.example.physiolens.exercise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.community.ReportReason
import com.example.physiolens.community.ReportRules
import com.example.physiolens.community.ReportSink
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SocialState(
    val liked: Boolean = false,
    /** The shared like count plus this person's own change, so the number moves when they tap. */
    val likeCount: Int = 0,
    val comments: List<ItemComment> = emptyList(),
    val draft: String = "",
    val sending: Boolean = false,
    val message: String? = null,
    val reported: Set<String> = emptySet()
) {
    val canSend: Boolean get() = draft.isNotBlank() && !sending
}

/** Likes, comments and reports on one exercise or programme (FR-111, FR-113). */
@HiltViewModel
class ExerciseSocialViewModel @Inject constructor(
    private val store: SocialStore,
    private val reports: ReportSink
) : ViewModel() {
    private val _state = MutableStateFlow(SocialState())
    val state: StateFlow<SocialState> = _state.asStateFlow()

    private var collection = "exercises"
    private var itemId = ""
    private var uid = ""
    private var baseLikes = 0
    private var likedAtStart = false
    private var startKnown = false
    private var jobs: List<Job> = emptyList()

    /** Starts watching [itemId]; [likeCount] is the shared count the list already knows. */
    fun bind(uid: String, collection: String, itemId: String, likeCount: Int) {
        if (this.uid == uid && this.itemId == itemId && this.collection == collection) return
        jobs.forEach { it.cancel() }
        this.uid = uid; this.collection = collection; this.itemId = itemId
        baseLikes = likeCount
        likedAtStart = false
        startKnown = false
        _state.value = SocialState(likeCount = likeCount)
        jobs = listOf(
            viewModelScope.launch {
                store.likedByMe(collection, itemId, uid).collect { liked ->
                    // Only the first answer says what the shared count already includes; later ones are this person's own taps.
                    if (!startKnown) { likedAtStart = liked; startKnown = true }
                    _state.update { it.copy(liked = liked, likeCount = countFor(liked)) }
                }
            },
            viewModelScope.launch {
                store.comments(collection, itemId).collect { list -> _state.update { it.copy(comments = list) } }
            }
        )
    }

    private fun countFor(liked: Boolean) = (baseLikes + (if (liked) 1 else 0) - (if (likedAtStart) 1 else 0)).coerceAtLeast(0)

    fun toggleLike() {
        val now = !_state.value.liked
        _state.update { it.copy(liked = now, likeCount = countFor(now)) }
        viewModelScope.launch {
            store.setLiked(collection, itemId, uid, now).onFailure {
                _state.update { s -> s.copy(liked = !now, likeCount = countFor(!now), message = "Could not save your like. Try again.") }
            }
        }
    }

    fun onDraft(text: String) = _state.update { it.copy(draft = text.take(CommentRules.TEXT_MAX), message = null) }

    fun send() {
        val text = _state.value.draft
        if (!_state.value.canSend) return
        _state.update { it.copy(sending = true, message = null) }
        viewModelScope.launch {
            store.addComment(collection, itemId, uid, text)
                .onSuccess { _state.update { it.copy(draft = "", sending = false) } }
                .onFailure { e -> _state.update { it.copy(sending = false, message = e.message?.takeIf { m -> m.isNotBlank() } ?: "Could not post your comment.") } }
        }
    }

    fun deleteComment(id: String) {
        viewModelScope.launch {
            store.deleteComment(collection, itemId, id).onFailure { _state.update { it.copy(message = "Could not remove the comment.") } }
        }
    }

    /** Reports the item itself ([commentId] null) or one of its comments. */
    fun report(commentId: String?, reason: ReportReason, note: String) {
        val path = if (commentId == null) "$collection/$itemId" else ReportRules.commentPath(collection, itemId, commentId)
        viewModelScope.launch {
            reports.report(uid, path, reason, note)
                .onSuccess { _state.update { it.copy(reported = it.reported + path, message = "Thank you. We will review it.") } }
                .onFailure { _state.update { it.copy(message = "Could not send the report. Try again.") } }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
}
