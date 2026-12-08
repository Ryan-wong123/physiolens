package com.example.physiolens.therapist

import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.program.Program
import javax.inject.Inject
import javax.inject.Singleton

/** The same content fields the rules and `programDerivedFields` treat as a new version. */
internal fun Program.contentDiffers(other: Program): Boolean =
    title != other.title || targetAudience != other.targetAudience || bodyArea != other.bodyArea ||
        durationWeeks != other.durationWeeks || weeks != other.weeks || progressionNote != other.progressionNote

/**
 * A therapist's programs (FR-030, FR-033, FR-092, FR-094, FR-095; T064). Every program write
 * needs the verified claim (the rules allow no unverified program drafts). Items must point at
 * exercises the therapist can use: their own, or public published ones; the version recorded
 * in each item is the exercise's current version, so enrollments snapshot it (research R5).
 */
@Singleton
class ProgramRepository internal constructor(
    private val store: ContentStore,
    private val claims: TherapistClaims,
    private val clock: () -> Long
) {
    @Inject constructor(store: ContentStore, claims: TherapistClaims) : this(store, claims, System::currentTimeMillis)

    fun newId(): String = store.newId(COLLECTION)

    suspend fun myPrograms(uid: String): ContentResult<List<Program>> = guardContent {
        ContentResult.Ok(
            store.byAuthor(COLLECTION, uid).mapNotNull { (id, m) -> ProgramMapper.fromMap(id, m) }
                .sortedByDescending { it.updatedAt }
        )
    }

    suspend fun get(id: String): ContentResult<Program> = guardContent {
        store.get(COLLECTION, id)?.let { ProgramMapper.fromMap(id, it) }?.let { ContentResult.Ok(it) }
            ?: ContentResult.NotFound
    }

    /**
     * Exercises a program by [uid] may use: their own (any status) and public published ones,
     * not hidden. Sorted by title.
     */
    suspend fun usableExercises(uid: String): ContentResult<List<Exercise>> = guardContent {
        val own = store.byAuthor(ExerciseRepository.COLLECTION, uid).mapNotNull { (id, m) -> ExerciseMapper.fromMap(id, m) }
        val public = store.publicPublished(ExerciseRepository.COLLECTION, LIBRARY_LIMIT)
            .mapNotNull { (id, m) -> ExerciseMapper.fromMap(id, m) }
        ContentResult.Ok((own + public).distinctBy { it.id }.sortedBy { it.title.lowercase() })
    }

    /** Creates or updates a program. Editing a published program raises its version and needs [changeNote]. */
    suspend fun save(program: Program, changeNote: String? = null): ContentResult<Program> = guardContent {
        val problems = program.problems()
        if (problems.isNotEmpty()) return@guardContent ContentResult.Invalid(problems)
        if (!claims.isVerifiedTherapist(refresh = true)) return@guardContent ContentResult.NeedsVerification
        val now = clock()
        val existing = store.get(COLLECTION, program.id)?.let { ProgramMapper.fromMap(program.id, it) }

        if (existing == null) {
            val created = program.copy(
                version = 1, status = PublishStatus.DRAFT, changeNote = null, hidden = false, hiddenReason = null,
                likeCount = 0, commentCount = 0, createdAt = now, updatedAt = now
            )
            store.create(COLLECTION, created.id, ProgramMapper.toMap(created, forCreate = true))
            return@guardContent ContentResult.Ok(created)
        }
        if (existing.authorUid != program.authorUid) return@guardContent ContentResult.NotAuthor
        var updated = program.copy(
            authorUid = existing.authorUid, createdAt = existing.createdAt, status = existing.status,
            version = existing.version, changeNote = existing.changeNote, hidden = existing.hidden,
            hiddenReason = existing.hiddenReason, likeCount = existing.likeCount,
            commentCount = existing.commentCount, updatedAt = now
        )
        if (existing.status == PublishStatus.PUBLISHED && updated.contentDiffers(existing)) {
            val note = changeNote?.trim().orEmpty()
            if (note.isEmpty()) return@guardContent ContentResult.NeedsChangeNote
            if (note.length > Program.MAX_CHANGE_NOTE) {
                return@guardContent ContentResult.Invalid(listOf("change note must be <= ${Program.MAX_CHANGE_NOTE} characters"))
            }
            updated = updated.copy(version = existing.version + 1, changeNote = note)
            val publishProblems = updated.publishProblems()
            if (publishProblems.isNotEmpty()) return@guardContent ContentResult.Invalid(publishProblems)
        }
        store.merge(COLLECTION, updated.id, ProgramMapper.toMap(updated, forCreate = false))
        ContentResult.Ok(updated)
    }

    suspend fun publish(id: String, authorUid: String): ContentResult<Program> = setStatus(id, authorUid, PublishStatus.PUBLISHED)

    suspend fun unpublish(id: String, authorUid: String): ContentResult<Program> = setStatus(id, authorUid, PublishStatus.DRAFT)

    suspend fun setVisibility(id: String, authorUid: String, visibility: Visibility): ContentResult<Program> = guardContent {
        val existing = load(id, authorUid) ?: return@guardContent missing(id)
        if (!claims.isVerifiedTherapist(refresh = true)) return@guardContent ContentResult.NeedsVerification
        val next = existing.copy(visibility = visibility, updatedAt = clock())
        store.merge(COLLECTION, id, mapOf("visibility" to visibility.wire, "updatedAt" to next.updatedAt))
        ContentResult.Ok(next)
    }

    /** The author may delete even without the claim (rules allow it; nothing becomes visible). */
    suspend fun delete(id: String, authorUid: String): ContentResult<Unit> = guardContent {
        load(id, authorUid) ?: return@guardContent missing(id)
        store.delete(COLLECTION, id)
        ContentResult.Ok(Unit)
    }

    private suspend fun setStatus(id: String, authorUid: String, status: PublishStatus): ContentResult<Program> = guardContent {
        val existing = load(id, authorUid) ?: return@guardContent missing(id)
        val next = existing.copy(status = status, updatedAt = clock())
        if (status == PublishStatus.PUBLISHED) {
            val problems = next.publishProblems()
            if (problems.isNotEmpty()) return@guardContent ContentResult.Invalid(problems)
        }
        if (!claims.isVerifiedTherapist(refresh = true)) return@guardContent ContentResult.NeedsVerification
        store.merge(COLLECTION, id, mapOf("status" to status.wire, "updatedAt" to next.updatedAt))
        ContentResult.Ok(next)
    }

    private suspend fun load(id: String, authorUid: String): Program? =
        store.get(COLLECTION, id)?.let { ProgramMapper.fromMap(id, it) }?.takeIf { it.authorUid == authorUid }

    private suspend fun missing(id: String): ContentResult<Nothing> =
        if (store.get(COLLECTION, id) == null) ContentResult.NotFound else ContentResult.NotAuthor

    companion object {
        const val COLLECTION = "programs"
        private const val LIBRARY_LIMIT = 200L
    }
}
