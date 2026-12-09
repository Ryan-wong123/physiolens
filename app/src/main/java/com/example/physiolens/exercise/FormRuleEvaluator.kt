package com.example.physiolens.exercise

import kotlin.math.abs

/** A cue to show (and, with audio on, to speak). [text] is at most 60 characters. */
data class FormCue(
    val ruleId: String,
    val text: String,
    val severity: RuleSeverity,
    val atMs: Long
)

/** How the last repetition went against the form rules. */
data class RepFormResult(val goodForm: Boolean, val brokenRuleIds: Set<String>)

/**
 * Checks the reference's form rules and stop rules on every sample (FR-022, FR-023).
 *
 * - A rule is broken when its angle stays outside `minDeg..maxDeg` for [debounceMs]; short
 *   flickers from landmark noise do not count. With samples about every 100 ms and a 300 ms
 *   debounce, the cue appears well within the 2 second target (SC-003).
 * - The same rule is not repeated within [cooldownMs], so the user is not nagged.
 * - A broken `warn` or `stop` rule while a repetition is under way makes that rep "not good form";
 *   `info` rules only cue.
 * - The asymmetry stop rule compares the primary angle with the same angle on the other side.
 *
 * Cues are guidance, not diagnosis; their text comes from the therapist-approved reference.
 */
class FormRuleEvaluator(
    private val rules: List<FormRule>,
    private val stopRules: List<StopRule>,
    private val primaryJoints: List<LandmarkName>,
    private val visibilityThreshold: Float = PoseSample.DEFAULT_VISIBILITY,
    private val debounceMs: Long = 300L,
    private val cooldownMs: Long = 4_000L,
    private val stopDebounceMs: Long = 1_000L,
    /** A broken rule colours the skeleton after this long, a little before its cue appears. */
    private val colourDebounceMs: Long = 150L
) {
    private val violatedSince = mutableMapOf<String, Long>()
    private val lastCueAt = mutableMapOf<String, Long>()
    private val brokenThisRep = mutableSetOf<String>()

    /** The joints that currently break a rule, for colouring the skeleton; updated by [evaluate]. */
    var flaggedJoints: Map<LandmarkName, RuleSeverity> = emptyMap()
        private set

    /** When true every joint is read on the other body side (the session chose the mirrored side). */
    var mirrored: Boolean = false

    /** Clears what was recorded for the current repetition (call when a new rep starts). */
    fun startRep() = brokenThisRep.clear()

    /** Returns and clears the form result of the repetition that just ended. */
    fun finishRep(): RepFormResult {
        val result = RepFormResult(goodForm = brokenThisRep.isEmpty(), brokenRuleIds = brokenThisRep.toSet())
        brokenThisRep.clear()
        return result
    }

    /** Forgets ongoing violations (after tracking was lost or the session was paused). */
    fun resetTimers() {
        violatedSince.clear()
        brokenThisRep.clear()
        flaggedJoints = emptyMap()
    }

    fun evaluate(tMs: Long, sample: PoseSample, phase: RepPhase, aspectRatio: Float = 1f): List<FormCue> {
        val cues = mutableListOf<FormCue>()
        val flagged = mutableMapOf<LandmarkName, RuleSeverity>()
        fun flag(joints: List<LandmarkName>, severity: RuleSeverity) {
            joints.forEach { j -> flagged[j] = flagged[j]?.let { maxOf(it, severity) } ?: severity }
        }
        for (rule in rules) {
            val applies = when (rule.appliesTo) {
                RulePhase.THROUGHOUT -> true
                RulePhase.DURING_REP -> phase.inRep
                RulePhase.AT_PEAK -> phase == RepPhase.AT_PEAK
            }
            if (!applies) {
                violatedSince.remove(rule.id)
                continue
            }
            val angle = JointAngles.angleDeg(rule.joints.side(), sample, visibilityThreshold, aspectRatio)
            val outside = angle != null && (angle < rule.minDeg || angle > rule.maxDeg)
            if (!outside) {
                violatedSince.remove(rule.id)
                continue
            }
            val since = violatedSince.getOrPut(rule.id) { tMs }
            if (tMs - since >= colourDebounceMs) flag(rule.joints.side(), rule.severity)
            if (tMs - since < debounceMs) continue
            if (phase.inRep && rule.severity.spoilsRep) brokenThisRep += rule.id
            cueIfDue(rule.id, rule.cue, rule.severity, tMs)?.let { cues += it }
        }
        for (stop in stopRules) {
            val limit = stop.maxAsymmetryDeg ?: continue
            val joints = primaryJoints.side()
            val thisSide = JointAngles.angleDeg(joints, sample, visibilityThreshold, aspectRatio)
            val otherSide = JointAngles.angleDeg(joints.map { it.mirrored() }, sample, visibilityThreshold, aspectRatio)
            val uneven = thisSide != null && otherSide != null && abs(thisSide - otherSide) > limit
            val key = STOP_PREFIX + stop.id
            if (!uneven) {
                violatedSince.remove(key)
                continue
            }
            val since = violatedSince.getOrPut(key) { tMs }
            if (tMs - since >= colourDebounceMs) flag(joints, RuleSeverity.STOP)
            if (tMs - since < stopDebounceMs) continue
            if (phase.inRep) brokenThisRep += key
            cueIfDue(key, UNEVEN_CUE, RuleSeverity.STOP, tMs)?.let { cues += it }
        }
        flaggedJoints = flagged
        return cues
    }

    private fun cueIfDue(key: String, text: String, severity: RuleSeverity, tMs: Long): FormCue? {
        val last = lastCueAt[key]
        if (last != null && tMs - last < cooldownMs) return null
        lastCueAt[key] = tMs
        return FormCue(ruleId = key, text = limitCue(text), severity = severity, atMs = tMs)
    }

    private fun List<LandmarkName>.side(): List<LandmarkName> = if (mirrored) map { it.mirrored() } else this

    companion object {
        const val STOP_PREFIX = "stop:"

        /** Fixed wording for the asymmetry stop rule (the reference's description may be longer). */
        const val UNEVEN_CUE = "Very uneven movement. Consider stopping."

        /** Keeps a cue within 60 characters, cutting at a word boundary. */
        fun limitCue(text: String): String {
            val trimmed = text.trim()
            if (trimmed.length <= ExerciseReferenceParser.MAX_CUE_LENGTH) return trimmed
            val cut = trimmed.take(ExerciseReferenceParser.MAX_CUE_LENGTH - 1)
            val space = cut.lastIndexOf(' ')
            return (if (space > 20) cut.substring(0, space) else cut).trimEnd() + "…"
        }
    }
}
