package com.example.physiolens.exercise

import com.example.physiolens.posedetection.PoseTemplateJson

/** The debug-only demo exercise list (`seed-exercises/index.json`), see [SeedAndStorageExerciseCatalog]. */
object SeedExerciseIndex {
    /**
     * Ids of the bundled debug demos start with this. The demos are not in Firestore, so the rules
     * refuse their sessions (`exerciseReadable`); such sessions stay on the phone and say so (T161).
     */
    const val DEMO_ID_PREFIX = "demo-"

    /** True for a debug demo exercise id (never uploaded, see [DEMO_ID_PREFIX]). */
    fun isDemoId(exerciseId: String): Boolean = exerciseId.startsWith(DEMO_ID_PREFIX)

    /** Reads the seed index: `{"exercises":[{...Exercise fields...}]}`. Bad entries are skipped. */
    fun parse(text: String): List<Exercise> {
        val root = runCatching { PoseTemplateJson.parseJsonValue(text) as? Map<*, *> }.getOrNull() ?: return emptyList()
        return (root["exercises"] as? List<*>).orEmpty().mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val id = m["id"] as? String ?: return@mapNotNull null
            val title = m["title"] as? String ?: return@mapNotNull null
            Exercise(
                id = id,
                authorUid = m["authorUid"] as? String ?: "seed",
                authorUsername = m["authorUsername"] as? String ?: "",
                title = title,
                bodyArea = m["bodyArea"] as? String ?: "",
                goal = m["goal"] as? String ?: "",
                difficulty = (m["difficulty"] as? Number)?.toInt() ?: 1,
                purpose = m["purpose"] as? String ?: "",
                instructions = (m["instructions"] as? List<*>).orEmpty().filterIsInstance<String>(),
                commonMistakes = (m["commonMistakes"] as? List<*>).orEmpty().filterIsInstance<String>(),
                precautions = (m["precautions"] as? List<*>).orEmpty().filterIsInstance<String>(),
                feedbackMode = FeedbackMode.fromWire(m["feedbackMode"] as? String) ?: FeedbackMode.TIMER,
                referencePath = m["referencePath"] as? String,
                version = (m["version"] as? Number)?.toInt() ?: 1,
                visibility = Visibility.PRIVATE,
                status = PublishStatus.DRAFT
            ).takeIf { it.draftProblems().isEmpty() }
        }
    }
}
