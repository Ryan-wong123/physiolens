package com.example.physiolens.therapist

import com.example.physiolens.core.database.di.IoDispatcher
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The kinds of failure the link functions and rules report (generic: no names, no health detail). */
enum class LinkFailure { NOT_FOUND, FAILED_PRECONDITION, ALREADY_EXISTS, PERMISSION_DENIED, INVALID_ARGUMENT, RESOURCE_EXHAUSTED, UNAVAILABLE, OTHER }

class LinkBackendException(val failure: LinkFailure, cause: Throwable? = null) : Exception(failure.name, cause)

/** Server access for therapist links. Repositories are the only callers. */
interface LinkStore {
    /** Links where [field] (`patientUid` or `therapistUid`) equals [uid]. */
    suspend fun linksWhere(field: String, uid: String): List<Pair<String, Map<String, Any?>>>
    suspend fun invite(code: String): Map<String, Any?>?
    suspend fun summary(linkId: String): Map<String, Any?>?

    /** Writes fields of a link directly (the rules allow the patient's sharing choices and ending a link). */
    suspend fun updateLink(linkId: String, fields: Map<String, Any?>)

    /** `createTherapistInvite`: returns the code and its expiry. */
    suspend fun createInvite(): Pair<String, Long>

    /** `acceptTherapistLink`: returns the link id. [aiNotesAllowed] is spec 002 FR-026. */
    suspend fun acceptLink(code: String, shared: Map<String, Boolean>, alertsOptIn: Boolean, aiNotesAllowed: Boolean): String

    /** `assignProgram`: returns the enrollment id. */
    suspend fun assign(data: Map<String, Any?>): String

    /** `updateAssignment`. */
    suspend fun updateAssignment(data: Map<String, Any?>)
}

sealed interface LinkResult<out T> {
    data class Ok<T>(val value: T) : LinkResult<T>
    data object NotFound : LinkResult<Nothing>
    /** The code is expired or already used. */
    data object Expired : LinkResult<Nothing>
    data object AlreadyLinked : LinkResult<Nothing>
    data object Denied : LinkResult<Nothing>
    data object Invalid : LinkResult<Nothing>
    /** Too many open invitation codes. */
    data object Limit : LinkResult<Nothing>
    data object Unavailable : LinkResult<Nothing>
    data object Failed : LinkResult<Nothing>
}

@Singleton
class FirebaseLinkStore @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val functions: FirebaseFunctions,
    @IoDispatcher private val io: CoroutineDispatcher
) : LinkStore {

    override suspend fun linksWhere(field: String, uid: String) = withContext(io) {
        withTimeout(TIMEOUT_MS) { firestore.collection("therapistLinks").whereEqualTo(field, uid).get().await() }
            .documents.map { it.id to (it.data ?: emptyMap()) }
    }

    override suspend fun invite(code: String): Map<String, Any?>? = withContext(io) {
        withTimeout(TIMEOUT_MS) { firestore.collection("therapistInvites").document(code).get().await() }
            .takeIf { it.exists() }?.data
    }

    override suspend fun summary(linkId: String): Map<String, Any?>? = withContext(io) {
        withTimeout(TIMEOUT_MS) { firestore.collection("patientSummaries").document(linkId).get().await() }
            .takeIf { it.exists() }?.data
    }

    override suspend fun updateLink(linkId: String, fields: Map<String, Any?>) = withContext(io) {
        withTimeout(TIMEOUT_MS) { firestore.collection("therapistLinks").document(linkId).update(fields).await() }
        Unit
    }

    override suspend fun createInvite(): Pair<String, Long> {
        val data = call("createTherapistInvite", emptyMap())
        val code = data["code"] as? String ?: throw LinkBackendException(LinkFailure.OTHER)
        return code to ((data["expiresAt"] as? Number)?.toLong() ?: 0L)
    }

    override suspend fun acceptLink(code: String, shared: Map<String, Boolean>, alertsOptIn: Boolean, aiNotesAllowed: Boolean): String {
        val data = call(
            "acceptTherapistLink",
            mapOf("code" to code, "sharedCategories" to shared, "alertsOptIn" to alertsOptIn, "aiNotesAllowed" to aiNotesAllowed)
        )
        return data["linkId"] as? String ?: throw LinkBackendException(LinkFailure.OTHER)
    }

    override suspend fun assign(data: Map<String, Any?>): String =
        call("assignProgram", data)["enrollmentId"] as? String ?: throw LinkBackendException(LinkFailure.OTHER)

    override suspend fun updateAssignment(data: Map<String, Any?>) {
        call("updateAssignment", data)
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun call(name: String, data: Map<String, Any?>): Map<String, Any?> = withContext(io) {
        try {
            withTimeout(TIMEOUT_MS) { functions.getHttpsCallable(name).call(data).await() }.getData() as? Map<String, Any?> ?: emptyMap()
        } catch (e: FirebaseFunctionsException) {
            throw LinkBackendException(
                when (e.code) {
                    FirebaseFunctionsException.Code.NOT_FOUND -> LinkFailure.NOT_FOUND
                    FirebaseFunctionsException.Code.FAILED_PRECONDITION -> LinkFailure.FAILED_PRECONDITION
                    FirebaseFunctionsException.Code.ALREADY_EXISTS -> LinkFailure.ALREADY_EXISTS
                    FirebaseFunctionsException.Code.PERMISSION_DENIED, FirebaseFunctionsException.Code.UNAUTHENTICATED -> LinkFailure.PERMISSION_DENIED
                    FirebaseFunctionsException.Code.INVALID_ARGUMENT -> LinkFailure.INVALID_ARGUMENT
                    FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> LinkFailure.RESOURCE_EXHAUSTED
                    FirebaseFunctionsException.Code.UNAVAILABLE, FirebaseFunctionsException.Code.DEADLINE_EXCEEDED -> LinkFailure.UNAVAILABLE
                    else -> LinkFailure.OTHER
                },
                e
            )
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class LinkModule {
    @Binds abstract fun bindLinkStore(impl: FirebaseLinkStore): LinkStore
}

/**
 * Links between patients and therapists (spec FR-100 to FR-105): both sides' lists, the accept flow
 * with the patient's sharing choices, ending a link, invitation codes, the consent-scoped summary,
 * and program assignment. Needs the network: nothing here is queued offline.
 */
@Singleton
class LinkRepository internal constructor(
    private val store: LinkStore,
    private val clock: () -> Long
) {
    @Inject constructor(store: LinkStore) : this(store, System::currentTimeMillis)

    suspend fun patientLinks(uid: String): LinkResult<List<TherapistLink>> = guard { LinkResult.Ok(links("patientUid", uid)) }

    suspend fun therapistLinks(uid: String): LinkResult<List<TherapistLink>> = guard { LinkResult.Ok(links("therapistUid", uid)) }

    private suspend fun links(field: String, uid: String): List<TherapistLink> =
        store.linksWhere(field, uid).mapNotNull { (id, m) -> LinkMapper.link(id, m) }
            .sortedWith(compareByDescending<TherapistLink> { it.isActive }.thenByDescending { it.createdAt })

    /** Looks a code up before the patient commits: who it is from, or why it cannot be used. */
    suspend fun preview(rawCode: String): LinkResult<InvitePreview> = guard {
        val code = LinkCodes.normalise(rawCode) ?: return@guard LinkResult.Invalid
        val invite = store.invite(code) ?: return@guard LinkResult.NotFound
        val expiresAt = (invite["expiresAt"] as? Number)?.toLong() ?: 0L
        if (invite["usedBy"] != null || expiresAt <= clock()) return@guard LinkResult.Expired
        LinkResult.Ok(InvitePreview(code, invite["therapistUsername"] as? String))
    }

    /**
     * Accepts a code. [shared], [alertsOptIn] and [aiNotesAllowed] are the patient's choices; the
     * default is nothing. AI-assisted notes are sent as allowed only while something is shared.
     */
    suspend fun accept(rawCode: String, shared: SharedCategories, alertsOptIn: Boolean, aiNotesAllowed: Boolean = false): LinkResult<String> = guard {
        val code = LinkCodes.normalise(rawCode) ?: return@guard LinkResult.Invalid
        LinkResult.Ok(store.acceptLink(code, shared.toMap(), alertsOptIn, shared.allowsAiNotes(aiNotesAllowed)))
    }

    /** Saves the sharing switches; with nothing shared, AI-assisted notes go off in the same write (spec 002). */
    suspend fun setShared(linkId: String, shared: SharedCategories): LinkResult<Unit> = guard {
        val fields = if (shared.any) mapOf("sharedCategories" to shared.toMap())
        else mapOf("sharedCategories" to shared.toMap(), "aiNotesAllowed" to false)
        store.updateLink(linkId, fields); LinkResult.Ok(Unit)
    }

    /** The patient allows or stops AI-assisted notes (spec 002 FR-026); the next request sees it. */
    suspend fun setAiNotes(linkId: String, allowed: Boolean): LinkResult<Unit> = guard {
        store.updateLink(linkId, mapOf("aiNotesAllowed" to allowed)); LinkResult.Ok(Unit)
    }

    suspend fun setAlerts(linkId: String, alertsOptIn: Boolean): LinkResult<Unit> = guard {
        store.updateLink(linkId, mapOf("alertsOptIn" to alertsOptIn)); LinkResult.Ok(Unit)
    }

    /** Either side ends a link; the rules require the caller's own id and a current time. */
    suspend fun end(linkId: String, byUid: String): LinkResult<Unit> = guard {
        store.updateLink(linkId, mapOf("status" to "ended", "endedBy" to byUid, "endedAt" to clock())); LinkResult.Ok(Unit)
    }

    suspend fun createInvite(): LinkResult<Pair<String, Long>> = guard { LinkResult.Ok(store.createInvite()) }

    /** The therapist's view of one patient; null when the patient shares nothing (no document exists). */
    suspend fun summary(linkId: String): LinkResult<PatientSummary?> = guard {
        LinkResult.Ok(store.summary(linkId)?.let(LinkMapper::summary))
    }

    suspend fun assign(
        patientUid: String, programId: String, startDate: String?, note: String, adjustments: List<Adjustment>
    ): LinkResult<String> = guard {
        LinkResult.Ok(store.assign(buildMap {
            put("patientUid", patientUid); put("programId", programId)
            if (startDate != null) put("startDate", startDate)
            if (note.isNotBlank()) put("note", note.trim())
            if (adjustments.isNotEmpty()) put("adjustments", adjustments.map { it.toMap() })
        }))
    }

    suspend fun updateAssignment(patientUid: String, enrollmentId: String, note: String? = null, status: String? = null): LinkResult<Unit> = guard {
        store.updateAssignment(buildMap {
            put("patientUid", patientUid); put("enrollmentId", enrollmentId)
            if (note != null) put("note", note.trim())
            if (status != null) put("status", status)
        })
        LinkResult.Ok(Unit)
    }

    private suspend fun <T> guard(block: suspend () -> LinkResult<T>): LinkResult<T> = try {
        block()
    } catch (e: CancellationException) {
        if (e is TimeoutCancellationException) LinkResult.Unavailable else throw e
    } catch (e: LinkBackendException) {
        when (e.failure) {
            LinkFailure.NOT_FOUND -> LinkResult.NotFound
            LinkFailure.FAILED_PRECONDITION -> LinkResult.Expired
            LinkFailure.ALREADY_EXISTS -> LinkResult.AlreadyLinked
            LinkFailure.PERMISSION_DENIED -> LinkResult.Denied
            LinkFailure.INVALID_ARGUMENT -> LinkResult.Invalid
            LinkFailure.RESOURCE_EXHAUSTED -> LinkResult.Limit
            LinkFailure.UNAVAILABLE -> LinkResult.Unavailable
            LinkFailure.OTHER -> LinkResult.Failed
        }
    } catch (e: IOException) {
        LinkResult.Unavailable
    } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
        if (e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) LinkResult.Denied
        else if (e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE) LinkResult.Unavailable
        else LinkResult.Failed
    } catch (e: Exception) {
        LinkResult.Failed
    }
}
