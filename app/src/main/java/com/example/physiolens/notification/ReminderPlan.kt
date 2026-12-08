package com.example.physiolens.notification

import com.example.physiolens.program.Enrollment
import com.example.physiolens.program.EnrollmentStatus
import com.example.physiolens.program.PlanKind
import com.example.physiolens.program.TodayPlan
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Which days the daily reminder is for (FR-050). The reminder time is the person's own; this says
 * which days it fires on, following the program they are on:
 *
 * - [Daily]: no program, so every day, as the person set it.
 * - [Program]: an active program. It skips the rest weekdays (0 = Monday) of the week the plan is
 *   in, and skips today once today's training is done, so nobody is nagged after finishing.
 * - [Off]: the program is paused or finished, so there is nothing to remind about.
 *
 * Kept in the preferences as a short string so the alarm can be re-armed with no network (the
 * alarm receiver runs when the app is closed).
 */
sealed interface ReminderPlan {
    data object Daily : ReminderPlan
    data object Off : ReminderPlan
    data class Program(val restWeekdays: Set<Int>, val doneOn: LocalDate? = null) : ReminderPlan

    /** The next time to remind at [hour]:[minute] strictly after [now], or null when no reminder is due. */
    fun nextTrigger(now: ZonedDateTime, hour: Int, minute: Int): ZonedDateTime? {
        if (this is Off) return null
        val rest = (this as? Program)?.restWeekdays.orEmpty()
        val doneOn = (this as? Program)?.doneOn
        // A week always keeps one training weekday (see ScheduleResolver), so a fortnight is always enough.
        for (offset in 0..14) {
            val date = now.toLocalDate().plusDays(offset.toLong())
            val at = date.atTime(hour, minute).atZone(now.zone)
            if (!at.isAfter(now)) continue
            if (date == doneOn) continue
            if (this is Program && (date.dayOfWeek.value - 1) in rest) continue
            return at
        }
        return null
    }

    fun encode(): String = when (this) {
        Daily -> "daily"
        Off -> "off"
        is Program -> "program:${restWeekdays.sorted().joinToString(",")}:${doneOn ?: ""}"
    }

    companion object {
        /** Reads what [encode] wrote. Anything unreadable means [Daily], the person's own setting. */
        fun decode(text: String?): ReminderPlan {
            if (text == null) return Daily
            if (text == "off") return Off
            if (!text.startsWith("program:")) return Daily
            val parts = text.split(":")
            val rest = parts.getOrNull(1).orEmpty().split(",").mapNotNull { it.toIntOrNull() }.filter { it in 0..6 }.toSet()
            val done = parts.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            return Program(rest, done)
        }

        /**
         * The plan for the person's program today. No program is [Daily]; a paused or finished one is [Off].
         * The rest weekdays are those of the week the plan is in, as on the Home screen.
         */
        fun from(enrollment: Enrollment?, plan: TodayPlan?, today: LocalDate): ReminderPlan {
            if (enrollment == null || !enrollment.status.isOpen) return Daily
            if (enrollment.status != EnrollmentStatus.ACTIVE) return Off
            plan ?: return Program(emptySet())
            if (plan.kind == PlanKind.FINISHED || plan.kind == PlanKind.EMPTY || plan.programComplete) return Off
            val rest = enrollment.weeks.getOrNull((plan.weekNumber - 1).coerceAtLeast(0))
                ?.restDays?.filter { it in 0..6 }?.toSet().orEmpty()
            // Rest days only count when they leave a day to train, as in ScheduleResolver.
            val usable = if (rest.size < 7) rest else emptySet()
            return Program(usable, doneOn = today.takeIf { plan.kind == PlanKind.WORKOUT && plan.dayComplete })
        }

        /** Convenience for callers with a zone and an epoch time. */
        fun nowIn(zone: ZoneId, epochMs: Long): ZonedDateTime =
            ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(epochMs), zone)
    }
}

/** Receives the reminder plan whenever the program or today's progress changes. */
fun interface ReminderPlanSink {
    suspend fun update(plan: ReminderPlan)

    companion object {
        val None = ReminderPlanSink { }
    }
}
