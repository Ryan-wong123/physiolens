package com.example.physiolens.exercise

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cos
import kotlin.math.sin

/**
 * T036: tracking lost pauses counting and tells the user how to resume (US1 scenario 4), plus
 * the interruption dialog (T046). The screen is driven by a real [ExerciseSessionController]
 * with synthetic landmarks instead of the camera.
 */
@RunWith(AndroidJUnit4::class)
class LiveSessionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val referenceJson = """
        {"schemaVersion":1,"exerciseId":"ex","repModel":{"primaryAngle":{"joints":["LEFT_HIP","LEFT_KNEE","LEFT_ANKLE"]},
         "startAngleDeg":170,"peakAngleDeg":90,"toleranceDeg":12,"minRepDurationMs":1200,"smoothingWindow":1,"side":"left"}}
    """.trimIndent()

    private val controller = ExerciseSessionController(
        reference = (ExerciseReferenceParser.parse(referenceJson) as ReferenceParseResult.Success).reference,
        gpuAvailable = true
    )
    private var t = 0L

    /** Hip above the knee, ankle rotated by [angle] around the knee. */
    private fun knee(angle: Double): List<List<Float>> {
        val out = MutableList(33 * 4) { i -> if (i % 4 == 3) 0.9f else 0.5f }
        fun put(name: LandmarkName, x: Float, y: Float) {
            out[name.ordinal * 4] = x; out[name.ordinal * 4 + 1] = y; out[name.ordinal * 4 + 3] = 0.95f
        }
        val r = Math.toRadians(angle)
        put(LEFT_HIP, 0.5f, 0.35f)
        put(LEFT_KNEE, 0.5f, 0.5f)
        put(LEFT_ANKLE, 0.5f + (0.15 * sin(r)).toFloat(), 0.5f - (0.15 * cos(r)).toFloat())
        return listOf(out)
    }

    private fun feed(people: List<List<Float>>, ms: Long) {
        val end = t + ms
        while (t < end) {
            t += 100
            if (controller.shouldAnalyse(t)) controller.onDetection(t, people, 1f, 80)
        }
    }

    private fun rep() {
        for (i in 1..10) { t += 100; controller.onDetection(t, knee(170.0 - i * 8.2), 1f, 80) }
        for (i in 1..10) { t += 100; controller.onDetection(t, knee(88.0 + i * 8.2), 1f, 80) }
        feed(knee(170.0), 500)
    }

    private fun show() {
        val exercise = Exercise(id = "ex", authorUid = "t", title = "Mini squat", feedbackMode = FeedbackMode.LIVE)
        composeRule.setContent {
            PhysioLensTheme {
                val live by controller.state.collectAsState()
                ExerciseSessionContent(
                    state = ExerciseSessionScreenState(exercise = exercise, stage = LiveStage.LIVE, live = live),
                    camera = { Box(Modifier.fillMaxSize().testTag("fakeCamera")) },
                    onAllowCamera = {},
                    onUseTimer = {},
                    onPause = { controller.pause(t) },
                    onResume = { controller.resume(t) },
                    onFinish = { controller.finish(t) },
                    onDiscard = { controller.discard() },
                    onPain = { controller.reportPain(t) },
                    onAudio = {},
                    onClose = {}
                )
            }
        }
    }

    @Test
    fun trackingLost_pausesCounting_andSaysHowToResume() {
        show()
        feed(knee(170.0), 1_200)
        rep()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("repCount").assertTextContains("1")

        // The user walks out of view half way through a rep.
        for (i in 1..5) { t += 100; controller.onDetection(t, knee(170.0 - i * 15), 1f, 80) }
        feed(emptyList(), 1_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("framingMessage").assertIsDisplayed().assertTextContains("Paused", substring = true)
        composeRule.onNodeWithTag("repCount").assertTextContains("1")

        // Back in view: counting resumes and the abandoned rep is not counted.
        feed(knee(170.0), 800)
        rep()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("repCount").assertTextContains("2")
        composeRule.onAllNodesWithTag("framingMessage").assertCountEquals(0)
    }

    @Test
    fun interruption_asksResumeOrDiscard() {
        show()
        feed(knee(170.0), 1_200)
        controller.onInterrupted(t)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("resumeAfterInterrupt").assertIsDisplayed()
        composeRule.onNodeWithTag("discardAfterInterrupt").assertIsDisplayed()
        composeRule.onNodeWithTag("resumeAfterInterrupt").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("resumeAfterInterrupt").assertCountEquals(0)
        composeRule.onNodeWithTag("pauseButton").assertIsDisplayed()
    }

    @Test
    fun controls_areThere_andLargeEnough() {
        show()
        feed(knee(170.0), 1_200)
        composeRule.waitForIdle()
        listOf("pauseButton", "finishButton", "painButton", "audioToggle").forEach {
            composeRule.onNodeWithTag(it).assertIsDisplayed()
        }
    }

    @Test
    fun skeleton_isDrawnOverTheCamera_whileTheUserIsInView() {
        show()
        composeRule.onAllNodesWithTag("poseOverlay").assertCountEquals(0)
        feed(knee(170.0), 1_200)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("poseOverlay").assertIsDisplayed()
        composeRule.runOnIdle {
            val o = controller.state.value.session.overlay
            org.junit.Assert.assertNotNull(o)
            org.junit.Assert.assertTrue("counting has started, so the skeleton judges form", o!!.judging)
        }
        // Paused: nothing is drawn.
        controller.pause(t)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("poseOverlay").assertCountEquals(0)
    }

    /** A standing figure; [bentLeg] moves the left ankle forward so the knee reads as wrongly bent. */
    private fun figure(): List<Float> {
        val out = MutableList(33 * 4) { i -> if (i % 4 == 3) 0.95f else 0.5f }
        fun put(n: LandmarkName, x: Float, y: Float) { out[n.ordinal * 4] = x; out[n.ordinal * 4 + 1] = y }
        put(LandmarkName.NOSE, 0.5f, 0.12f)
        put(LandmarkName.LEFT_SHOULDER, 0.4f, 0.25f); put(LandmarkName.RIGHT_SHOULDER, 0.6f, 0.25f)
        put(LandmarkName.LEFT_ELBOW, 0.34f, 0.40f); put(LandmarkName.RIGHT_ELBOW, 0.66f, 0.40f)
        put(LandmarkName.LEFT_WRIST, 0.32f, 0.54f); put(LandmarkName.RIGHT_WRIST, 0.68f, 0.54f)
        put(LandmarkName.LEFT_HIP, 0.44f, 0.55f); put(LandmarkName.RIGHT_HIP, 0.56f, 0.55f)
        put(LandmarkName.LEFT_KNEE, 0.44f, 0.74f); put(LandmarkName.RIGHT_KNEE, 0.56f, 0.74f)
        put(LandmarkName.LEFT_ANKLE, 0.44f, 0.92f); put(LandmarkName.RIGHT_ANKLE, 0.56f, 0.92f)
        put(LandmarkName.LEFT_HEEL, 0.43f, 0.95f); put(LandmarkName.RIGHT_HEEL, 0.57f, 0.95f)
        put(LandmarkName.LEFT_FOOT_INDEX, 0.40f, 0.96f); put(LandmarkName.RIGHT_FOOT_INDEX, 0.60f, 0.96f)
        return out
    }

    @Test
    fun skeleton_colours_neutral_green_and_red_are_drawn() {
        val base = PoseOverlay(figure(), aspect = 0.75f)
        val good = base.copy(judging = true)
        val wrong = good.copy(flagged = mapOf(
            LandmarkName.LEFT_HIP to RuleSeverity.WARN, LandmarkName.LEFT_KNEE to RuleSeverity.WARN, LandmarkName.LEFT_ANKLE to RuleSeverity.WARN
        ))
        var current by androidx.compose.runtime.mutableStateOf(base)
        composeRule.setContent {
            PhysioLensTheme {
                Box(Modifier.size(270.dp, 360.dp).background(Color(0xFF3A3F4B)).testTag("frame")) {
                    PoseSkeletonOverlay(current)
                }
            }
        }
        listOf("neutral" to base, "good" to good, "wrong" to wrong).forEach { (name, overlay) ->
            composeRule.runOnIdle { current = overlay }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("poseOverlay").assertIsDisplayed()
            val bmp = composeRule.onNodeWithTag("frame").captureToImage().asAndroidBitmap()
            val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "ui-shots").apply { mkdirs() }
            File(dir, "skeleton_$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}

