package com.example.physiolens.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

object NotificationChannels {
    const val REMINDER_CHANNEL_ID = "daily_reminders"
    /** Push notifications for group invitations (sent by the notifyGroupInvitation function). */
    const val GROUP_INVITES_CHANNEL_ID = "group_invites"
    /** The ongoing notification shown while an uploaded dance is analysed in the background. */
    const val DANCE_ANALYSIS_CHANNEL_ID = "dance_analysis"

    /** Plan changes from a physiotherapist and severe-pain alerts for them (T090); never any health detail. */
    const val THERAPIST_CHANNEL_ID = "therapist_updates"

    /** Shown while a physiotherapist's demo video is analysed for live feedback (T061). */
    const val EXERCISE_ANALYSIS_CHANNEL_ID = "exercise_analysis"

    /** Handles create. */
    fun create(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            REMINDER_CHANNEL_ID,
            "Daily reminders",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "PhysioLens practice reminders"
        }

        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(
            NotificationChannel(
                GROUP_INVITES_CHANNEL_ID,
                "Group invitations",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "When someone invites you to a dance group"
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                THERAPIST_CHANNEL_ID,
                "Physiotherapist updates",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "When a physiotherapist changes your plan, or a patient needs your attention"
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                DANCE_ANALYSIS_CHANNEL_ID,
                "Dance analysis",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shown while an uploaded dance is being analysed"
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                EXERCISE_ANALYSIS_CHANNEL_ID,
                "Exercise analysis",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shown while a demo video is analysed for live feedback"
            }
        )
    }
}
