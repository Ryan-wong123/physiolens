package com.example.physiolens.core

import com.example.physiolens.core.viewmodel.Screen
import com.example.physiolens.firebase.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bottom navigation sets per role and back targets (tasks.md T016). */
class NavigationDestinationsTest {

    @Test
    fun patientSetIsHomeExercisesProgressCommunityProfile() {
        assertEquals(
            listOf("Home", "Exercises", "Progress", "Community", "Profile"),
            BottomNavItem.forRole(UserRole.PATIENT).map { it.label }
        )
    }

    @Test
    fun therapistSetIsMyContentMyPatientsCommunityProfile() {
        assertEquals(
            listOf("My Content", "My Patients", "Community", "Profile"),
            BottomNavItem.forRole(UserRole.THERAPIST).map { it.label }
        )
    }

    @Test
    fun danceDestinationsAreGoneFromBothSets() {
        UserRole.entries.forEach { role ->
            val labels = BottomNavItem.forRole(role).map { it.label.lowercase() }
            assertTrue(labels.none { it in listOf("upload", "groups", "score", "leaderboard") })
        }
    }

    @Test
    fun everyTabMapsToAScreenAndBack() {
        val roots = mapOf(UserRole.PATIENT to Screen.HOME, UserRole.THERAPIST to Screen.MY_CONTENT)
        UserRole.entries.forEach { role ->
            val items = BottomNavItem.forRole(role)
            assertEquals(roots.getValue(role), Screen.rootFor(role))
            assertEquals(items.first(), BottomNavItem.forScreen(Screen.rootFor(role)))
        }
        // Each screen reachable from a tab selects exactly that tab.
        assertEquals(BottomNavItem.EXERCISES, BottomNavItem.forScreen(Screen.EXERCISES))
        assertEquals(BottomNavItem.PROGRESS, BottomNavItem.forScreen(Screen.PROGRESS))
        assertEquals(BottomNavItem.MY_PATIENTS, BottomNavItem.forScreen(Screen.MY_PATIENTS))
        assertEquals(BottomNavItem.PROFILE, BottomNavItem.forScreen(Screen.SETTINGS))
    }

    @Test
    fun backTargetsFollowTheRoleRoot() {
        assertNull(Screen.HOME.backTarget(UserRole.PATIENT))
        assertNull(Screen.AUTH.backTarget(UserRole.PATIENT))
        assertEquals(Screen.HOME, Screen.PROGRESS.backTarget(UserRole.PATIENT))
        assertNull(Screen.MY_CONTENT.backTarget(UserRole.THERAPIST))
        assertEquals(Screen.MY_CONTENT, Screen.MY_PATIENTS.backTarget(UserRole.THERAPIST))
        assertEquals(Screen.PROFILE, Screen.SETTINGS.backTarget(UserRole.THERAPIST))
        // The patient shortcut property stays as before.
        assertEquals(Screen.HOME, Screen.COMMUNITY.backTarget)
    }
}
