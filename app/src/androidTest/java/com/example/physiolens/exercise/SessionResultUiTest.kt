package com.example.physiolens.exercise

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.progress.ProgressState
import com.example.physiolens.progress.SessionHistoryScreen
import com.example.physiolens.therapist.AdherenceSummary
import com.example.physiolens.therapist.LinkStatus
import com.example.physiolens.therapist.MyPatientsState
import com.example.physiolens.therapist.PatientDetailScreen
import com.example.physiolens.therapist.PatientSummary
import com.example.physiolens.therapist.SessionRow
import com.example.physiolens.therapist.SharedCategories
import com.example.physiolens.therapist.TherapistLink
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T194-T196: the form-score summary after a session, from the history, and as the physiotherapist sees it. */
@RunWith(AndroidJUnit4::class)
class SessionResultUiTest {
    @get:Rule val composeRule = createComposeRule()

    private fun live(good: Int = 8, total: Int = 10, best: Boolean = false) = SessionResult(
        title = "Squat", whenLabel = null, mode = SessionMode.LIVE, repsTotal = total, repsGood = good,
        durationMs = 95_000, romDegrees = 74.6, isPersonalBest = best, headline = "Nice work", savedNote = "Saved to your account"
    )

    @Test
    fun aCameraSessionShowsTheFormScoreRatingAndNumbers() {
        composeRule.setContent { PhysioLensTheme { SessionResultView(live()) } }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("resultScore").assertTextEquals("80")
        composeRule.onNodeWithTag("resultLabel").assertIsDisplayed().assertTextEquals("Good form")
        composeRule.onNodeWithTag("summary_Reps").assertIsDisplayed()
        composeRule.onNodeWithTag("summary_Good form").assertIsDisplayed()
        composeRule.onNodeWithTag("summary_Time").assertIsDisplayed()
        composeRule.onNodeWithTag("summary_Range of motion").assertIsDisplayed()
        composeRule.onNodeWithTag("personalBest").assertDoesNotExist()
    }

    @Test
    fun aPersonalBestShowsTheBanner() {
        composeRule.setContent { PhysioLensTheme { SessionResultView(live(best = true)) } }
        composeRule.onNodeWithTag("personalBest").assertIsDisplayed()
        composeRule.onNodeWithText("New personal best!").assertIsDisplayed()
    }

    @Test
    fun aTimerSessionShowsRepsAndSaysFormIsNotScored() {
        val timer = SessionResult("Bridge", null, SessionMode.TIMER, 10, 0, durationMs = 60_000, headline = "Nice work")
        composeRule.setContent { PhysioLensTheme { SessionResultView(timer) } }
        composeRule.onNodeWithTag("resultReps").assertTextEquals("10")
        composeRule.onNodeWithTag("resultNotScored").assertIsDisplayed()
        composeRule.onNodeWithTag("resultLabel").assertDoesNotExist()
        composeRule.onNodeWithTag("summary_Good form").assertDoesNotExist()
    }

    @Test
    fun aSessionStoppedForPainShowsTheCareMessage() {
        val stopped = live().copy(headline = "Session stopped", painNote = "You reported pain. If it is severe or does not settle, contact a healthcare professional.")
        composeRule.setContent { PhysioLensTheme { SessionResultView(stopped) } }
        composeRule.onNodeWithText("Session stopped").assertIsDisplayed()
        composeRule.onNodeWithTag("summaryPainNote").assertIsDisplayed()
    }

    @Test
    fun aPastSessionOpensFromTheHistoryWithItsSummary() {
        val record = ExerciseSessionRecord.create(
            ownerUid = "u1", exerciseId = "e1", exerciseVersion = 1, startedAt = 1_700_000_000_000, durationMs = 95_000,
            mode = SessionMode.LIVE, repsTotal = 10, repsGood = 9, formScore = 0.9, romDegrees = 80.0, painEvents = emptyList(),
            sessionId = "s1", tzOffsetMinutes = 0
        )
        composeRule.setContent {
            PhysioLensTheme {
                SessionHistoryScreen(
                    state = ProgressState(loading = false, sessions = listOf(record)),
                    onBack = {}, onDeleteSession = {}, onDeleteLog = {}, onClearMessage = {},
                    exerciseNames = mapOf("e1" to "Squat")
                )
            }
        }
        composeRule.onNodeWithTag("history_s_s1").performClick()
        composeRule.onNodeWithTag("view_s_s1").performClick()
        composeRule.onNodeWithTag("pastSummary").assertIsDisplayed()
        composeRule.onNodeWithText("Squat").assertIsDisplayed()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("resultScore").assertTextEquals("90")
        composeRule.onNodeWithText("Great form").assertIsDisplayed()
        composeRule.onNodeWithTag("pastSummaryClose").performClick()
        composeRule.onNodeWithTag("pastSummary").assertDoesNotExist()
    }

    private fun link() = TherapistLink(
        id = "t1_p1", therapistUid = "t1", patientUid = "p1", status = LinkStatus.ACTIVE,
        shared = SharedCategories(sessionHistory = true), alertsOptIn = false,
        therapistUsername = "physio_amy", patientUsername = "sam", createdAt = 1L, assignment = null
    )

    private fun showPhysio(rows: List<SessionRow>) {
        val summary = PatientSummary(recentSessions = rows)
        composeRule.setContent {
            PhysioLensTheme {
                PatientDetailScreen(
                    state = MyPatientsState(loading = false, links = listOf(link()), selected = link(), summary = summary),
                    titles = mapOf("e1" to "Squat"), onBack = {}, onAssign = {}, onSaveNote = {}, onSetStatus = {},
                    onAskEnd = {}, onCancelEnd = {}, onEnd = {}, onRetrySummary = {}, onClearMessage = {}
                )
            }
        }
    }

    @Test
    fun aPhysiotherapistOpensTheSameSummaryFromARecentSession() {
        showPhysio(listOf(SessionRow("2026-12-08", "e1", 8, 10, mode = "live", durationSec = 95, romDegrees = 75.0)))
        composeRule.onNodeWithTag("session_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("sessionDetail").assertIsDisplayed()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("resultScore").assertTextEquals("80")
        composeRule.onNodeWithTag("summary_Time").assertIsDisplayed()
        composeRule.onNodeWithTag("summary_Range of motion").assertIsDisplayed()
        composeRule.onNodeWithTag("summaryPainNote").assertDoesNotExist()
        composeRule.onNodeWithTag("sessionDetailClose").performClick()
        composeRule.onNodeWithTag("sessionDetail").assertDoesNotExist()
    }

    @Test
    fun aSummaryMadeBeforeTheNewDetailExplainsWhatIsMissing() {
        showPhysio(listOf(SessionRow("2026-12-08", "e1", 8, 10)))
        composeRule.onNodeWithTag("session_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("resultReps").assertTextEquals("10")
        composeRule.onNodeWithText("Time and range of motion appear after the patient's next session.").assertIsDisplayed()
        composeRule.onNodeWithTag("resultLabel").assertDoesNotExist()
    }

    @Test
    fun aPhysiotherapistSeesATimerSessionAsRepsNotGoodForm() {
        showPhysio(listOf(SessionRow("2026-12-08", "e1", 0, 10, mode = "timer", durationSec = 60)))
        composeRule.onNodeWithText("8 Dec: Squat, 10 reps", substring = true).assertIsDisplayed()
    }

    private val timeline = SessionTimeline(
        listOf(TimelineSegment(0, 9_000, 2, 2), TimelineSegment(9_000, 21_000, 3, 2), TimelineSegment(21_000, 33_000, 3, 1)),
        listOf(TimelineCue(10_000, "Keep your back straight"))
    )

    @Test
    fun aCameraSessionShowsTheTimelineBreakdown() {
        composeRule.setContent {
            PhysioLensTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    SessionResultView(live().copy(timeline = timeline))
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timelineBreakdown").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("segmentsCard").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("legend_GOOD").performScrollTo().assertTextEquals("Good: 1 (33%)")
        composeRule.onNodeWithTag("legend_OK").performScrollTo().assertTextEquals("OK: 1 (33%)")
        composeRule.onNodeWithTag("legend_BAD").performScrollTo().assertTextEquals("Needs work: 1 (33%)")
        composeRule.onNodeWithTag("timelineGantt").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("segmentRow_2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("formTimeline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cueRow_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Keep your back straight").assertIsDisplayed()
    }

    @Test
    fun aSessionWithoutATimelineShowsNoBreakdown() {
        composeRule.setContent { PhysioLensTheme { SessionResultView(live()) } }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timelineBreakdown").assertDoesNotExist()
    }

    @Test
    fun theTimelineShowsWhenPainWasLogged() {
        composeRule.setContent {
            PhysioLensTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    SessionResultView(live().copy(timeline = timeline, pain = listOf(PainMark(12_000, 4, 3))))
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("painMarks").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("painRow_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Pain 4/10").assertIsDisplayed()
        composeRule.onNodeWithText("after rep 3").assertIsDisplayed()
    }

    @Test
    fun withoutPainThereIsNoPainCard() {
        composeRule.setContent { PhysioLensTheme { SessionResultView(live().copy(timeline = timeline)) } }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("painCard").assertDoesNotExist()
    }

    @Test
    fun aPhysiotherapistSeesWhereThePatientLoggedPain() {
        showPhysio(
            listOf(
                SessionRow(
                    "2026-12-08", "e1", 8, 10, mode = "live", durationSec = 33, romDegrees = 74.0,
                    segments = timeline.segments, cues = timeline.cues, pain = listOf(PainEvent(3, 5))
                )
            )
        )
        composeRule.onNodeWithTag("session_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("painCard").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Pain 5/10").assertIsDisplayed()
    }
}
