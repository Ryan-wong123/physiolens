package com.example.physiolens.therapist

import android.net.Uri
import com.example.physiolens.exercise.BodySide
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.RepModel
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.program.ProgramItem
import com.example.physiolens.therapist.ProgramBuilderViewModel.Companion.clamped
import com.example.physiolens.therapist.ReferenceReviewViewModel.Companion.sanitized
import io.mockk.mockk
import kotlin.math.abs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure logic behind the therapist screens (T056, T060, T062, T064, T065). */
class TherapistUiLogicTest {

    // ---- T056 verification form (data-model.md Therapist verification.body, .licenceRef) ----

    private fun doc(mime: String, size: Long) = VerificationDocument(mockk<Uri>(relaxed = true), "licence scan.PDF", mime, size)

    @Test
    fun verificationFormMirrorsTheServerLimits() {
        assertTrue(VerificationForm.problems("Council", "PT-1", null).isEmpty())
        assertEquals(2, VerificationForm.problems("  ", "", null).size)
        assertEquals(1, VerificationForm.problems("b".repeat(101), "PT-1", null).size)
        assertTrue(VerificationForm.problems("b".repeat(100), "l".repeat(60), null).isEmpty())
        assertEquals(1, VerificationForm.problems("Council", "l".repeat(61), null).size)
    }

    @Test
    fun verificationDocumentMustBeAnImageOrPdfUpTo10Mb() {
        assertTrue(VerificationForm.problems("C", "L", doc("application/pdf", 10L * 1024 * 1024)).isEmpty())
        assertTrue(VerificationForm.problems("C", "L", doc("image/jpeg", 1000)).isEmpty())
        assertEquals(1, VerificationForm.problems("C", "L", doc("application/pdf", 10L * 1024 * 1024 + 1)).size)
        assertEquals(1, VerificationForm.problems("C", "L", doc("application/zip", 10)).size)
    }

    @Test
    fun documentNamesAreMadeSafeForTheStorageRule() {
        val rule = Regex("[A-Za-z0-9._-]{1,128}")
        for ((name, mime) in listOf("licence scan.PDF" to "application/pdf", "../../etc/passwd" to "image/png",
                "認定証.jpg" to "image/jpeg", "" to "image/webp", "x".repeat(300) + ".pdf" to "application/pdf")) {
            val safe = VerificationForm.safeFileName(name, mime)
            assertTrue(safe, rule.matches(safe))
            assertFalse(safe, safe.contains(".."))
        }
        assertEquals("licence_scan.pdf", VerificationForm.safeFileName("licence scan.PDF", "application/pdf"))
    }

    @Test
    fun verificationStatusReadsTheWireValues() {
        assertEquals(VerificationStatus.PENDING, VerificationStatus.fromWire("pending"))
        assertEquals(VerificationStatus.SUSPENDED, VerificationStatus.fromWire("suspended"))
        assertEquals(VerificationStatus.NONE, VerificationStatus.fromWire(null))
        assertEquals(VerificationStatus.NONE, VerificationStatus.fromWire("admin"))
    }

    @Test
    fun aRequestCanBeSentOnlyWithoutOneOrAfterARejection() {
        fun state(s: VerificationStatus) = VerificationUiState(loading = false, record = VerificationRecord(s))
        assertTrue(state(VerificationStatus.NONE).canSubmit)
        assertTrue(state(VerificationStatus.REJECTED).canSubmit)
        assertFalse(state(VerificationStatus.PENDING).canSubmit)
        assertFalse(state(VerificationStatus.VERIFIED).canSubmit)
        assertFalse(state(VerificationStatus.SUSPENDED).canSubmit)
    }

    // ---- T060 wizard saves no blank entries ----

    @Test
    fun blankStepsAndPrecautionsAreNeverStored() = runTest {
        val store = FakeContentStore()
        val repo = ExerciseRepository(store, FakeMediaUploader(), FakeClaims(true)) { 1L }
        repo.save(Exercise(id = "e1", authorUid = "t1", title = "  Squat  ", bodyArea = "KNEE",
            instructions = listOf("Stand", " ", ""), precautions = listOf("", "  Stop if pain ")))
        val d = store.docs["exercises/e1"]!!
        assertEquals("Squat", d["title"])
        assertEquals(listOf("Stand"), d["instructions"])
        assertEquals(listOf("Stop if pain"), d["precautions"])
    }

    // ---- T065 status words (not colour alone) ----

    @Test
    fun statusLabelsSayStateVisibilityVersionAndWhyHidden() {
        assertEquals(listOf("Draft", "Private (your patients)"),
            contentStatusLabels(PublishStatus.DRAFT, Visibility.PRIVATE, false, null, 1))
        assertEquals(listOf("Published", "Public", "Version 3", "Hidden: account suspended"),
            contentStatusLabels(PublishStatus.PUBLISHED, Visibility.PUBLIC, true, "suspension", 3))
        assertTrue(contentStatusLabels(PublishStatus.PUBLISHED, Visibility.PUBLIC, true, "invalid", 1).contains("Hidden: needs fixing"))
    }

    // ---- T062 edited thresholds stay valid for the reference parser ----

    @Test
    fun editedThresholdsAreKeptValid() {
        val m = RepModel(listOf(LandmarkName.LEFT_HIP, LandmarkName.LEFT_KNEE, LandmarkName.LEFT_ANKLE), 170.0, 90.0, 12.0, 1200, 0, 5, BodySide.LEFT)
        val dragged = m.copy(peakAngleDeg = 160.0, toleranceDeg = 30.0, startAngleDeg = 250.0).sanitized()!!
        assertEquals(180.0, dragged.startAngleDeg, 0.0)
        assertTrue(abs(dragged.startAngleDeg - dragged.peakAngleDeg) > 2 * dragged.toleranceDeg)
        val ok = m.sanitized()
        assertEquals(m, ok)
        assertEquals(0L, m.copy(holdMs = -5).sanitized()!!.holdMs)
    }

    // ---- T064 item targets stay inside data-model.md limits while editing ----

    @Test
    fun itemTargetsAreClamped() {
        val c = ProgramItem("e1", sets = 0, reps = 99, holdSeconds = 500, restSeconds = -3).clamped()
        assertEquals(1, c.sets)
        assertEquals(50, c.reps)
        assertEquals(120, c.holdSeconds)
        assertEquals(0, c.restSeconds)
        assertTrue(c.problems().isEmpty())
    }
}
