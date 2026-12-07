package com.example.physiolens.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brand check for FR-070 / tasks.md T017: user-visible resources carry the PhysioLens name and no dance wording. */
class BrandResourcesTest {
    private val res = File("src/main/res")

    private fun resourceFiles() = res.walkTopDown().filter { it.isFile && it.extension == "xml" }.toList()

    @Test
    fun appNameIsPhysioLens() {
        val strings = File(res, "values/strings.xml").readText()
        assertTrue(Regex("<string name=\"app_name\">PhysioLens</string>").containsMatchIn(strings))
    }

    @Test
    fun noDanceOrOldProductWordingInResources() {
        val banned = Regex("danc|choreo|chorevo|groove", RegexOption.IGNORE_CASE)
        val hits = resourceFiles().filter { banned.containsMatchIn(it.readText()) }.map { it.path }
        assertEquals("Resources still mention dance or the old name: $hits", emptyList<String>(), hits)
    }

    @Test
    fun launcherIconLayersExist() {
        listOf(
            "drawable/ic_launcher_background.xml", "drawable/ic_launcher_foreground.xml",
            "drawable/ic_launcher_monochrome.xml", "mipmap-anydpi-v26/ic_launcher.xml"
        ).forEach { assertTrue(it, File(res, it).isFile) }
    }
}
