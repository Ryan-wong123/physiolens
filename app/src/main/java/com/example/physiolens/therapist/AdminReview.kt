package com.example.physiolens.therapist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.core.database.di.IoDispatcher
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * In-app review of physiotherapist verification requests (spec FR-090, research R1), so an
 * administrator does not need the owner's scripts. Only an account whose token carries the
 * `admin` claim sees it, and the server checks that claim again on every call.
 */
data class PendingRequest(
    val uid: String,
    val username: String?,
    val displayName: String?,
    val body: String,
    val licenceRef: String,
    val submittedAt: Long?,
    val hasDocument: Boolean
) {
    /** What identifies the person to the reviewer: the name they signed up with, then the username. */
    val who: String get() = displayName?.takeIf { it.isNotBlank() } ?: username?.let { "@$it" } ?: "Unknown account"
}

enum class ReviewDecision(val wire: String) { VERIFY("verify"), REJECT("reject") }

/** Server access for the review screen. */
interface AdminReviewBackend {
    /** True when the signed-in account carries `admin: true` in its current token (no network wait). */
    suspend fun isAdmin(): Boolean
    suspend fun pending(): List<PendingRequest>
    suspend fun decide(uid: String, decision: ReviewDecision, note: String?)
    /** A link that works for a few minutes. */
    suspend fun documentUrl(uid: String): String
}

@Singleton
class FirebaseAdminReviewBackend @Inject constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val functions: FirebaseFunctions,
    @IoDispatcher private val io: CoroutineDispatcher
) : AdminReviewBackend {

    override suspend fun isAdmin(): Boolean = withContext(io) {
        val user = auth.currentUser ?: return@withContext false
        withTimeout(TIMEOUT_MS) { user.getIdToken(false).await() }.claims["admin"] == true
    }

    override suspend fun pending(): List<PendingRequest> = withContext(io) {
        val docs = withTimeout(TIMEOUT_MS) {
            firestore.collection("therapistVerification").whereEqualTo("status", "pending").get().await()
        }.documents
        docs.mapNotNull { d ->
            val body = d.getString("body") ?: return@mapNotNull null
            val profile = runCatching {
                withTimeout(TIMEOUT_MS) { firestore.collection("users").document(d.id).get().await() }
            }.getOrNull()
            PendingRequest(
                uid = d.id,
                username = profile?.getString("username"),
                displayName = profile?.getString("displayName"),
                body = body,
                licenceRef = d.getString("licenceRef").orEmpty(),
                submittedAt = d.getLong("submittedAt"),
                hasDocument = !d.getString("documentPath").isNullOrBlank()
            )
        }.sortedBy { it.submittedAt ?: Long.MAX_VALUE }
    }

    override suspend fun decide(uid: String, decision: ReviewDecision, note: String?) {
        val data = buildMap<String, Any> {
            put("uid", uid)
            put("decision", decision.wire)
            if (!note.isNullOrBlank()) put("note", note.trim())
        }
        withTimeout(TIMEOUT_MS) { functions.getHttpsCallable("reviewTherapist").call(data).await() }
    }

    override suspend fun documentUrl(uid: String): String {
        val result = withTimeout(TIMEOUT_MS) {
            functions.getHttpsCallable("verificationDocumentUrl").call(mapOf("uid" to uid)).await()
        }
        val url = (result.getData() as? Map<*, *>)?.get("url") as? String
        return url ?: error("No document link")
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AdminReviewModule {
    @Binds abstract fun bindBackend(impl: FirebaseAdminReviewBackend): AdminReviewBackend
}

data class AdminReviewState(
    /** Null until the claim has been checked. Nothing is shown to anyone who is not an administrator. */
    val isAdmin: Boolean? = null,
    val loading: Boolean = false,
    val requests: List<PendingRequest> = emptyList(),
    /** The request being decided or whose document is being fetched. */
    val busyUid: String? = null,
    val message: String? = null,
    val error: String? = null
)

@HiltViewModel
class AdminReviewViewModel @Inject constructor(
    private val backend: AdminReviewBackend
) : ViewModel() {
    private val _state = MutableStateFlow(AdminReviewState())
    val state: StateFlow<AdminReviewState> = _state.asStateFlow()
    private var boundUid: String? = null

    /**
     * Checks the admin claim for the signed-in account [uid] (again when the account changes) and loads
     * the waiting requests for an administrator. An administrator gets the review page instead of the
     * patient and physiotherapist app.
     */
    fun start(uid: String) {
        if (boundUid == uid) return
        boundUid = uid
        _state.value = AdminReviewState()
        viewModelScope.launch {
            val admin = runCatching { backend.isAdmin() }.getOrDefault(false)
            if (boundUid != uid) return@launch
            _state.update { it.copy(isAdmin = admin) }
            if (admin) refresh()
        }
    }

    fun refresh() {
        if (_state.value.isAdmin != true) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val result = runCatching { backend.pending() }
            _state.update {
                it.copy(
                    loading = false,
                    requests = result.getOrDefault(it.requests),
                    error = if (result.isFailure) "The requests could not be loaded. Check your connection." else null
                )
            }
        }
    }

    /** Verifies or rejects one request; the list is reloaded afterwards. */
    fun decide(uid: String, decision: ReviewDecision, note: String?) {
        val s = _state.value
        if (s.isAdmin != true || s.busyUid != null) return
        _state.update { it.copy(busyUid = uid, message = null, error = null) }
        viewModelScope.launch {
            val result = runCatching { backend.decide(uid, decision, note) }
            val error = result.exceptionOrNull()?.let(::describe)
            _state.update {
                it.copy(
                    busyUid = null,
                    error = error,
                    message = if (error == null) {
                        if (decision == ReviewDecision.VERIFY) "Verified. They can now publish." else "Rejected."
                    } else null,
                    requests = if (error == null) it.requests.filterNot { r -> r.uid == uid } else it.requests
                )
            }
            if (error == null) refresh()
        }
    }

    /** Fetches a short-lived link to the document; [onLink] opens it. */
    fun openDocument(uid: String, onLink: (String) -> Unit) {
        val s = _state.value
        if (s.isAdmin != true || s.busyUid != null) return
        _state.update { it.copy(busyUid = uid, message = null, error = null) }
        viewModelScope.launch {
            val result = runCatching { backend.documentUrl(uid) }
            _state.update {
                it.copy(busyUid = null, error = if (result.isFailure) "The document could not be opened." else null)
            }
            result.getOrNull()?.let(onLink)
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null, error = null) }

    private fun describe(e: Throwable): String = when ((e as? FirebaseFunctionsException)?.code) {
        FirebaseFunctionsException.Code.PERMISSION_DENIED -> "Only administrators can do this."
        FirebaseFunctionsException.Code.FAILED_PRECONDITION -> "This request was already decided. Reload the list."
        FirebaseFunctionsException.Code.NOT_FOUND -> "This request no longer exists. Reload the list."
        else -> "The decision could not be saved. Check your connection and try again."
    }
}
