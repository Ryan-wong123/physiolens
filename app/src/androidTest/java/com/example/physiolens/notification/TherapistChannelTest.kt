package com.example.physiolens.notification

import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** T090: the channel plan-change and pain-alert pushes use exists on the device, and pushes pick it by type. */
@RunWith(AndroidJUnit4::class)
class TherapistChannelTest {
    @Test
    fun theTherapistChannelExistsWithHighImportanceAndIsChosenByType() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        NotificationChannels.create(context)
        val channel = context.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(NotificationChannels.THERAPIST_CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(NotificationChannels.THERAPIST_CHANNEL_ID, PhysioLensMessagingService.channelFor("assignment_update"))
        assertEquals(NotificationChannels.THERAPIST_CHANNEL_ID, PhysioLensMessagingService.channelFor("pain_alert"))
        assertEquals(NotificationChannels.GROUP_INVITES_CHANNEL_ID, PhysioLensMessagingService.channelFor("group_invitation"))
    }
}
