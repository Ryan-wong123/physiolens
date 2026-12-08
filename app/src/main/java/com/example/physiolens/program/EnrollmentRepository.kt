package com.example.physiolens.program

import com.example.physiolens.core.database.di.IoDispatcher
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.therapist.ContentStore
import com.example.physiolens.therapist.ProgramMapper
import com.example.physiolens.therapist.ProgramRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** What a program operation came to. [Unavailable] is "not allowed now", not an error. */
sealed interface EnrollmentResult<out T> {
    data class Ok<T>(val value: T) : EnrollmentResult<T>

    /** The program cannot be started or the change does not fit the enrollment's state. */
    data object Unavailable : EnrollmentResult<Nothing>

    /** Reading or writing failed (offline, timeout, server). */
    data class Failed(val cause: Throwable) : EnrollmentResult<Nothing>
}

/** Firestore access for `users/{uid}/enrollments`. Only [EnrollmentRepository] calls it. */
interface EnrollmentStore {
    fun newId(uid: String): String
    suspend fun list(uid: String): List<Pair<String, Map<String, Any?>>>
    suspend fun create(uid: String, id: String, data: Map<String, Any?>)
    suspend fun updateStatus(uid: String, id: String, status: String, updatedAt: Long)
}

@Singleton
class FirestoreEnrollmentStore @Inject constructor(
    private val firestore: FirebaseFirestore,
    @IoDispatcher private val io: CoroutineDispatcher
) : EnrollmentStore {

    private fun col(uid: String) = firestore.collection("users").document(uid).collection("enrollments")

    override fun newId(uid: String): String = col(uid).document().id

    /** Reads from the server; when that is not possible the phone's copy is used, so today's plan works offline. */
    override suspend fun list(uid: String): List<Pair<String, Map<String, Any?>>> = withContext(io) {
        val snap = try {
            withTimeout(READ_MS) { col(uid).get(Source.SERVER).await() }
        } catch (e: TimeoutCancellationException) {
            col(uid).get(Source.CACHE).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            col(uid).get(Source.CACHE).await()
        }
        snap.documents.mapNotNull { d -> d.data?.let { d.id to it } }
    }

    // A write made offline is kept by Firestore and sent later, but its task only finishes once the
    // server has answered. Waiting a few seconds is enough to see a refusal from the rules (which
    // fail fast); a timeout means "queued on this phone", which the local copy already reflects.
    override suspend fun create(uid: String, id: String, data: Map<String, Any?>) = withContext(io) {
        withTimeoutOrNull(WRITE_MS) { col(uid).document(id).set(data).await() }
        Unit
    }

    override suspend fun updateStatus(uid: String, id: String, status: String, updatedAt: Long) = withContext(io) {
        withTimeoutOrNull(WRITE_MS) {
            col(uid).document(id).update(mapOf("status" to status, "updatedAt" to updatedAt)).await()
        }
        Unit
    }

    private companion object {
        const val READ_MS = 8_000L
        const val WRITE_MS = 6_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class EnrollmentModule {
    @Binds
    abstract fun bindEnrollmentStore(impl: FirestoreEnrollmentStore): EnrollmentStore
}

/**
 * Choosing, starting, pausing, restarting and switching programs (FR-031, T071, T074).
 *
 * A person has at most one open (active or paused) program. Starting another one creates the new
 * enrollment first and ends the old one afterwards, so a failure never leaves the person with no
 * program; if only the second step fails, the newest open enrollment is the current one. Ended and
 * completed enrollments stay as history. The schedule is copied into the enrollment (research R5).
 * Clients may only create `source == "self"` enrollments and change their status (T076); the
 * operations here refuse anything else.
 */
@Singleton
class EnrollmentRepository internal constructor(
    private val store: EnrollmentStore,
    private val content: ContentStore,
    private val clock: () -> Long,
    private val today: () -> LocalDate
) {
    @Inject constructor(store: EnrollmentStore, content: ContentStore) :
        this(store, content, System::currentTimeMillis, LocalDate::now)

    /** Public, published programs that have exercises, for the choose-a-program screen (FR-031). */
    suspend fun browse(): EnrollmentResult<List<Program>> = guard {
        EnrollmentResult.Ok(
            content.publicPublished(ProgramRepository.COLLECTION, BROWSE_LIMIT)
                .mapNotNull { (id, m) -> ProgramMapper.fromMap(id, m) }
                .filter { it.canBeStarted() }
                .sortedBy { it.title.lowercase() }
        )
    }

    /** The person's open program, newest first when there are two; null when there is none. */
    suspend fun current(uid: String): EnrollmentResult<Enrollment?> = guard {
        EnrollmentResult.Ok(all(uid).filter { it.status.isOpen }.maxByOrNull { it.createdAt })
    }

    /** Starts [program] today. The program is read again first: hidden, unpublished or edited programs are handled. */
    suspend fun enroll(uid: String, program: Program, exerciseTitles: Map<String, String>): EnrollmentResult<Enrollment> = guard {
        val fresh = freshProgram(program.id) ?: return@guard EnrollmentResult.Unavailable
        if (!fresh.canBeStarted()) return@guard EnrollmentResult.Unavailable
        val open = all(uid).filter { it.status.isOpen }
        val created = create(uid, fresh, exerciseTitles, startDate = today())
        open.forEach { endQuietly(uid, it) }
        EnrollmentResult.Ok(created)
    }

    /** Starts the same schedule again from today; the old run ends and stays as history. */
    suspend fun restart(uid: String, e: Enrollment): EnrollmentResult<Enrollment> = guard {
        if (e.source != EnrollmentSource.SELF || !e.status.isOpen) return@guard EnrollmentResult.Unavailable
        val created = createFrom(uid, e.programId, e.programVersion, e.programTitle, e.durationWeeks, e.weeks, e.exerciseTitles, today())
        endQuietly(uid, e)
        EnrollmentResult.Ok(created)
    }

    /**
     * The program's newer published version, or null when there is none, it cannot be read now, or
     * it was hidden or unpublished. A failed lookup never gets in the way of today's plan.
     */
    suspend fun newerVersion(e: Enrollment): Program? {
        if (e.source != EnrollmentSource.SELF || !e.status.isOpen) return null
        val p = runCatching { freshProgram(e.programId) }.getOrNull() ?: return null
        return p.takeIf { it.version > e.programVersion && it.canBeStarted() }
    }

    /**
     * Moves to a newer version of the program, keeping the original start date so the person stays
     * on the same place of the schedule (it follows what was done, see [ScheduleResolver]).
     */
    suspend fun moveTo(uid: String, e: Enrollment, newer: Program, exerciseTitles: Map<String, String>): EnrollmentResult<Enrollment> = guard {
        if (e.source != EnrollmentSource.SELF || !e.status.isOpen || newer.id != e.programId) return@guard EnrollmentResult.Unavailable
        val created = createFrom(uid, newer.id, newer.version, newer.title, newer.durationWeeks, newer.weeks, titlesFor(newer.weeks, exerciseTitles), e.startDate)
        endQuietly(uid, e)
        EnrollmentResult.Ok(created)
    }

    suspend fun pause(uid: String, e: Enrollment): EnrollmentResult<Enrollment> =
        change(uid, e, from = EnrollmentStatus.ACTIVE, to = EnrollmentStatus.PAUSED)

    suspend fun resume(uid: String, e: Enrollment): EnrollmentResult<Enrollment> =
        change(uid, e, from = EnrollmentStatus.PAUSED, to = EnrollmentStatus.ACTIVE)

    /** The person leaves the program; the record stays. */
    suspend fun end(uid: String, e: Enrollment): EnrollmentResult<Enrollment> = change(uid, e, from = null, to = EnrollmentStatus.ENDED)

    /** Every training day was done. */
    suspend fun complete(uid: String, e: Enrollment): EnrollmentResult<Enrollment> = change(uid, e, from = null, to = EnrollmentStatus.COMPLETED)

    // ── internals ────────────────────────────────────────────────────────────

    private suspend fun change(uid: String, e: Enrollment, from: EnrollmentStatus?, to: EnrollmentStatus): EnrollmentResult<Enrollment> = guard {
        val allowed = e.source == EnrollmentSource.SELF && (if (from != null) e.status == from else e.status.isOpen)
        if (!allowed) return@guard EnrollmentResult.Unavailable
        val now = clock()
        store.updateStatus(uid, e.id, to.wire, now)
        EnrollmentResult.Ok(e.copy(status = to, updatedAt = now))
    }

    private suspend fun create(uid: String, p: Program, exerciseTitles: Map<String, String>, startDate: LocalDate): Enrollment =
        createFrom(uid, p.id, p.version, p.title, p.durationWeeks, p.weeks, titlesFor(p.weeks, exerciseTitles), startDate)

    private suspend fun createFrom(
        uid: String, programId: String, version: Int, title: String, durationWeeks: Int,
        weeks: List<ProgramWeek>, titles: Map<String, String>, startDate: LocalDate
    ): Enrollment {
        val now = clock()
        val e = Enrollment(
            id = store.newId(uid), programId = programId, programVersion = version, programTitle = title,
            source = EnrollmentSource.SELF, assignedBy = null, therapistNote = null, durationWeeks = durationWeeks,
            weeks = weeks, exerciseTitles = titles, startDate = startDate, status = EnrollmentStatus.ACTIVE,
            createdAt = now, updatedAt = now
        )
        store.create(uid, e.id, EnrollmentMapper.toMap(e))
        return e
    }

    private suspend fun endQuietly(uid: String, e: Enrollment) {
        if (e.source != EnrollmentSource.SELF) return
        try {
            store.updateStatus(uid, e.id, EnrollmentStatus.ENDED.wire, clock())
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            // The new enrollment already exists and is the newest open one, so it is the current one.
        }
    }

    private suspend fun all(uid: String): List<Enrollment> =
        store.list(uid).mapNotNull { (id, m) -> EnrollmentMapper.fromMap(id, m) }

    private suspend fun freshProgram(id: String): Program? =
        content.get(ProgramRepository.COLLECTION, id)?.let { ProgramMapper.fromMap(id, it) }

    /** Titles only for the exercises the schedule uses, each at most 80 characters. */
    private fun titlesFor(weeks: List<ProgramWeek>, known: Map<String, String>): Map<String, String> {
        val ids = weeks.flatMap { w -> w.days.flatMap { d -> d.items.map { it.exerciseId } } }.toSet()
        return known.filterKeys { it in ids }.mapValues { it.value.take(MAX_TITLE) }
    }

    private fun Program.canBeStarted(): Boolean =
        visibility == Visibility.PUBLIC && status == PublishStatus.PUBLISHED && !hidden && publishProblems().isEmpty()

    private inline fun <T> guard(block: () -> EnrollmentResult<T>): EnrollmentResult<T> = try {
        block()
    } catch (c: CancellationException) {
        throw c
    } catch (e: Exception) {
        EnrollmentResult.Failed(e)
    }

    companion object {
        private const val BROWSE_LIMIT = 100L
        private const val MAX_TITLE = 80
    }
}
