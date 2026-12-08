package com.example.physiolens.therapist

import android.net.Uri
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.FeedbackMode
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of a content write. Messages are plain language for the therapist. */
sealed interface ContentResult<out T> {
    data class Ok<T>(val value: T) : ContentResult<T>

    /** The content breaks a data-model limit; [problems] lists what to fix. */
    data class Invalid(val problems: List<String>) : ContentResult<Nothing>

    /** Public or published content needs a verified physiotherapist account (FR-090). */
    data object NeedsVerification : ContentResult<Nothing>

    /** A published item was edited: patients must be told what changed (FR-095). */
    data object NeedsChangeNote : ContentResult<Nothing>
    data object NotFound : ContentResult<Nothing>
    data object NotAuthor : ContentResult<Nothing>

    /** The network or server refused; nothing was changed locally. */
    data class Failed(val message: String) : ContentResult<Nothing>
}

/** The same content fields the rules and `exerciseDerivedFields` treat as a new version. */
internal fun Exercise.contentDiffers(other: Exercise): Boolean =
    title != other.title || bodyArea != other.bodyArea || goal != other.goal ||
        difficulty != other.difficulty || purpose != other.purpose || instructions != other.instructions ||
        commonMistakes != other.commonMistakes || precautions != other.precautions ||
        demoVideoPath != other.demoVideoPath || thumbPath != other.thumbPath ||
        feedbackMode != other.feedbackMode || referencePath != other.referencePath

/** Trims texts and drops empty list entries, so blank steps or precautions are never stored. */
internal fun Exercise.normalized(): Exercise = copy(
    title = title.trim(), goal = goal.trim(), purpose = purpose.trim(),
    instructions = instructions.map { it.trim() }.filter { it.isNotEmpty() },
    commonMistakes = commonMistakes.map { it.trim() }.filter { it.isNotEmpty() },
    precautions = precautions.map { it.trim() }.filter { it.isNotEmpty() }
)

internal fun needsClaim(visibility: Visibility, status: PublishStatus) =
    visibility == Visibility.PUBLIC || status == PublishStatus.PUBLISHED

/**
 * A therapist's exercises (FR-091, FR-092, FR-095; T063, T066). Enforces on the device what the
 * rules enforce on the server, so the therapist gets a clear message instead of a refused write:
 * public or published content needs the verified claim (checked on a fresh token), a published
 * exercise needs a precaution, a demo and (for live feedback) its reference, and editing a
 * published exercise raises its version and needs a change note shown to patients.
 */
@Singleton
class ExerciseRepository internal constructor(
    private val store: ContentStore,
    private val media: MediaUploader,
    private val claims: TherapistClaims,
    private val clock: () -> Long
) {
    @Inject constructor(store: ContentStore, media: MediaUploader, claims: TherapistClaims) :
        this(store, media, claims, System::currentTimeMillis)

    fun newId(): String = store.newId(COLLECTION)

    suspend fun myExercises(uid: String): ContentResult<List<Exercise>> = guard {
        ContentResult.Ok(
            store.byAuthor(COLLECTION, uid).mapNotNull { (id, m) -> ExerciseMapper.fromMap(id, m) }
                .sortedByDescending { it.updatedAt }
        )
    }

    suspend fun get(id: String): ContentResult<Exercise> = guard {
        store.get(COLLECTION, id)?.let { ExerciseMapper.fromMap(id, it) }?.let { ContentResult.Ok(it) }
            ?: ContentResult.NotFound
    }

    /**
     * Creates or updates an exercise. A new exercise is saved as a draft at version 1. Editing a
     * published exercise keeps it published, raises the version and stores [changeNote].
     */
    suspend fun save(input: Exercise, changeNote: String? = null): ContentResult<Exercise> = guard {
        val exercise = input.normalized()
        val problems = exercise.draftProblems()
        if (problems.isNotEmpty()) return@guard ContentResult.Invalid(problems)
        val now = clock()
        val existing = store.get(COLLECTION, exercise.id)?.let { ExerciseMapper.fromMap(exercise.id, it) }

        if (existing == null) {
            val created = exercise.copy(
                version = 1, status = PublishStatus.DRAFT, changeNote = null, hidden = false, hiddenReason = null,
                likeCount = 0, commentCount = 0, createdAt = now, updatedAt = now
            )
            if (needsClaim(created.visibility, created.status) && !claims.isVerifiedTherapist(refresh = true)) {
                return@guard ContentResult.NeedsVerification
            }
            store.create(COLLECTION, created.id, ExerciseMapper.toMap(created, forCreate = true))
            return@guard ContentResult.Ok(created)
        }

        if (existing.authorUid != exercise.authorUid) return@guard ContentResult.NotAuthor
        var updated = exercise.copy(
            authorUid = existing.authorUid, createdAt = existing.createdAt, status = existing.status,
            version = existing.version, changeNote = existing.changeNote, hidden = existing.hidden,
            hiddenReason = existing.hiddenReason, likeCount = existing.likeCount,
            commentCount = existing.commentCount, updatedAt = now
        )
        if (existing.status == PublishStatus.PUBLISHED && updated.contentDiffers(existing)) {
            val note = changeNote?.trim().orEmpty()
            if (note.isEmpty()) return@guard ContentResult.NeedsChangeNote
            if (note.length > Exercise.MAX_CHANGE_NOTE) {
                return@guard ContentResult.Invalid(listOf("change note must be <= ${Exercise.MAX_CHANGE_NOTE} characters"))
            }
            updated = updated.copy(version = existing.version + 1, changeNote = note)
            val publishProblems = updated.publishProblems()
            if (publishProblems.isNotEmpty()) return@guard ContentResult.Invalid(publishProblems)
        }
        if (needsClaim(updated.visibility, updated.status) && !claims.isVerifiedTherapist(refresh = true)) {
            return@guard ContentResult.NeedsVerification
        }
        store.merge(COLLECTION, updated.id, ExerciseMapper.toMap(updated, forCreate = false))
        ContentResult.Ok(updated)
    }

    /** Publishes (FR-091): needs the claim and everything a published exercise must have. */
    suspend fun publish(id: String, authorUid: String): ContentResult<Exercise> = guard {
        val existing = load(id, authorUid) ?: return@guard notFoundOrNotAuthor(id)
        val next = existing.copy(status = PublishStatus.PUBLISHED, updatedAt = clock())
        val problems = next.publishProblems()
        if (problems.isNotEmpty()) return@guard ContentResult.Invalid(problems)
        if (!claims.isVerifiedTherapist(refresh = true)) return@guard ContentResult.NeedsVerification
        store.merge(COLLECTION, id, mapOf("status" to next.status.wire, "updatedAt" to next.updatedAt))
        ContentResult.Ok(next)
    }

    /**
     * Takes an exercise back to draft. Without the claim (for example after a suspension) a
     * public exercise is also made private, which the rules allow without the claim.
     */
    suspend fun unpublish(id: String, authorUid: String): ContentResult<Exercise> = guard {
        val existing = load(id, authorUid) ?: return@guard notFoundOrNotAuthor(id)
        var next = existing.copy(status = PublishStatus.DRAFT, updatedAt = clock())
        if (next.visibility == Visibility.PUBLIC && !claims.isVerifiedTherapist(refresh = true)) {
            next = next.copy(visibility = Visibility.PRIVATE)
        }
        store.merge(COLLECTION, id, mapOf("status" to next.status.wire, "visibility" to next.visibility.wire, "updatedAt" to next.updatedAt))
        ContentResult.Ok(next)
    }

    /** Public (everyone) or private (the therapist's own patients) (FR-092). */
    suspend fun setVisibility(id: String, authorUid: String, visibility: Visibility): ContentResult<Exercise> = guard {
        val existing = load(id, authorUid) ?: return@guard notFoundOrNotAuthor(id)
        val next = existing.copy(visibility = visibility, updatedAt = clock())
        if (needsClaim(next.visibility, next.status) && !claims.isVerifiedTherapist(refresh = true)) {
            return@guard ContentResult.NeedsVerification
        }
        store.merge(COLLECTION, id, mapOf("visibility" to visibility.wire, "updatedAt" to next.updatedAt))
        ContentResult.Ok(next)
    }

    /** Deletes the exercise; `exerciseDerivedFields` then removes its media, reference files, likes and comments. */
    suspend fun delete(id: String, authorUid: String): ContentResult<Unit> = guard {
        load(id, authorUid) ?: return@guard notFoundOrNotAuthor(id)
        store.delete(COLLECTION, id)
        ContentResult.Ok(Unit)
    }

    /** Uploads the demo video to `exerciseMedia/{uid}/{id}/demo.mp4` (needs the claim, storage.rules). */
    suspend fun uploadDemo(exerciseId: String, authorUid: String, localVideo: Uri): ContentResult<String> = guard {
        if (!claims.isVerifiedTherapist(refresh = true)) return@guard ContentResult.NeedsVerification
        val path = demoPath(authorUid, exerciseId)
        media.uploadFile(path, localVideo, "video/mp4")
        ContentResult.Ok(path)
    }

    /**
     * Stores an approved reference (FR-093, T062) and marks the exercise "live feedback available".
     * For a published exercise this is a new version, with a change note for patients.
     */
    suspend fun approveReference(
        id: String,
        authorUid: String,
        build: (version: Int) -> ByteArray
    ): ContentResult<Exercise> = guard {
        val existing = load(id, authorUid) ?: return@guard notFoundOrNotAuthor(id)
        if (!claims.isVerifiedTherapist(refresh = true)) return@guard ContentResult.NeedsVerification
        val published = existing.status == PublishStatus.PUBLISHED
        val version = if (published) existing.version + 1 else existing.version
        val path = ExerciseReferenceJson.storagePath(id, version)
        media.uploadBytes(path, build(version), "application/json")
        val next = existing.copy(
            feedbackMode = FeedbackMode.LIVE, referencePath = path, version = version, updatedAt = clock(),
            changeNote = if (published) NOTE_LIVE_ADDED else existing.changeNote
        )
        store.merge(COLLECTION, id, ExerciseMapper.toMap(next, forCreate = false))
        ContentResult.Ok(next)
    }

    /** Marks the exercise "timer only" (FR-014) and drops its reference. */
    suspend fun markTimerOnly(id: String, authorUid: String): ContentResult<Exercise> = guard {
        val existing = load(id, authorUid) ?: return@guard notFoundOrNotAuthor(id)
        if (existing.feedbackMode == FeedbackMode.TIMER && existing.referencePath == null) return@guard ContentResult.Ok(existing)
        val published = existing.status == PublishStatus.PUBLISHED
        val next = existing.copy(
            feedbackMode = FeedbackMode.TIMER, referencePath = null, updatedAt = clock(),
            version = if (published) existing.version + 1 else existing.version,
            changeNote = if (published) NOTE_TIMER_ONLY else existing.changeNote
        )
        if (needsClaim(next.visibility, next.status) && !claims.isVerifiedTherapist(refresh = true)) {
            return@guard ContentResult.NeedsVerification
        }
        store.merge(COLLECTION, id, ExerciseMapper.toMap(next, forCreate = false))
        ContentResult.Ok(next)
    }

    private suspend fun load(id: String, authorUid: String): Exercise? =
        store.get(COLLECTION, id)?.let { ExerciseMapper.fromMap(id, it) }?.takeIf { it.authorUid == authorUid }

    private suspend fun notFoundOrNotAuthor(id: String): ContentResult<Nothing> =
        if (store.get(COLLECTION, id) == null) ContentResult.NotFound else ContentResult.NotAuthor

    private inline fun <T> guard(block: () -> ContentResult<T>): ContentResult<T> = guardContent(block)

    companion object {
        const val COLLECTION = "exercises"
        const val NOTE_LIVE_ADDED = "Live form feedback is now available."
        const val NOTE_TIMER_ONLY = "This exercise now uses a timer instead of camera feedback."

        fun demoPath(authorUid: String, exerciseId: String) = "exerciseMedia/$authorUid/$exerciseId/demo.mp4"
    }
}

/**
 * Runs a repository call and turns failures into [ContentResult.Failed]. A timeout is a failure
 * the user can retry; any other cancellation is passed on. Error details are not shown or logged
 * (they can contain content text).
 */
internal inline fun <T> guardContent(block: () -> ContentResult<T>): ContentResult<T> = try {
    block()
} catch (e: kotlinx.coroutines.TimeoutCancellationException) {
    ContentResult.Failed(FAILED_MESSAGE)
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    ContentResult.Failed(FAILED_MESSAGE)
}

internal const val FAILED_MESSAGE = "Could not save. Check your connection and try again."
