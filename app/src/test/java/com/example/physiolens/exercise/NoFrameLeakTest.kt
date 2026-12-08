package com.example.physiolens.exercise

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * T050, FR-025, SC-010: no camera frame is stored or transmitted.
 *
 * The live exercise path is: CameraX frame -> in-memory bitmap ([toUprightBitmap], via
 * ImageProxyUtils' in-memory JPEG) -> on-device pose model -> landmark numbers -> session
 * engine. This test reads the source of that path and fails if any of it gains a way to write
 * a file, use the media store, capture photos or video, upload to Storage, or put image data
 * into what is saved. It complements the manual network-trace check recorded in progress.md.
 */
class NoFrameLeakTest {

    private fun sourceRoot(): File {
        val candidates = listOf(
            File("src/main/java/com/example/physiolens"),
            File("app/src/main/java/com/example/physiolens")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("cannot find app sources from ${File(".").absolutePath}")
    }

    /** Files that handle camera frames or what a session saves. */
    private fun framePathFiles(root: File): List<File> {
        val exercise = File(root, "exercise").listFiles { f -> f.extension == "kt" }.orEmpty().toList()
        val pose = listOf("ImageProxyUtils.kt", "PoseLandmarkerHelper.kt", "CentralPersonSelector.kt")
            .map { File(root, "posedetection/$it") }
        val core = listOf("CameraPreview.kt", "CameraBinder.kt", "CameraUseCaseFactory.kt").map { File(root, "core/$it") }
        return (exercise + pose + core).also { files -> files.forEach { assertTrue("missing $it", it.isFile) } }
    }

    private val forbidden = listOf(
        "FileOutputStream", "openFileOutput", "File(", "Files.write", "writeBytes(",
        "MediaStore", "ImageCapture", "VideoCapture", "Recorder(", "MediaRecorder",
        ".putBytes(", ".putFile(", ".putStream(",
        "Bitmap.compress", ".compress(Bitmap.CompressFormat",
        "HttpURLConnection", "OkHttp", "Socket("
    )

    @Test
    fun `nothing on the frame path writes or sends image data`() {
        val problems = mutableListOf<String>()
        for (file in framePathFiles(sourceRoot())) {
            file.readLines().forEachIndexed { i, line ->
                val code = line.substringBefore("//").trim()
                if (code.startsWith("*") || code.startsWith("/*")) return@forEachIndexed
                forbidden.filter { code.contains(it) }.forEach { problems += "${file.name}:${i + 1} uses $it" }
            }
        }
        if (problems.isNotEmpty()) fail("Camera frame path must stay in memory (FR-025):\n" + problems.joinToString("\n"))
    }

    @Test
    fun `the only image compression is the in-memory jpeg in ImageProxyUtils`() {
        val utils = File(sourceRoot(), "posedetection/ImageProxyUtils.kt").readText()
        assertTrue("expected the in-memory buffer", utils.contains("ByteArrayOutputStream()"))
        // compressToJpeg writes into that in-memory stream only.
        val calls = utils.lines().filter { it.contains("compressToJpeg(") }
        assertTrue(calls.isNotEmpty())
        calls.forEach { assertTrue(it, it.trim().endsWith(", out)")) }
    }

    @Test
    fun `reading a reference from storage is the only storage use, and it downloads`() {
        val catalog = File(sourceRoot(), "exercise/ExerciseCatalog.kt").readText()
        assertTrue(catalog.contains(".getBytes("))
        listOf("putBytes", "putFile", "putStream", "delete()").forEach { assertTrue(it, !catalog.contains(it)) }
    }

    @Test
    fun `a saved session holds numbers and short codes only`() {
        val r = ExerciseSessionRecord.create(
            ownerUid = "u", exerciseId = "ex", exerciseVersion = 1, startedAt = 1, durationMs = 10,
            mode = SessionMode.LIVE, repsTotal = 1, repsGood = 1, formScore = 1.0, romDegrees = 80.0,
            painEvents = listOf(PainEvent(1, 2))
        )
        val doc = ExerciseSessionMapper.toFirestore(ExerciseSessionMapper.toEntity(r))
        fun check(v: Any?) {
            when (v) {
                is Number, is Boolean -> Unit
                is String -> assertTrue("string field too long to be an id or code: $v", v.length <= 128)
                is List<*> -> v.forEach(::check)
                is Map<*, *> -> v.values.forEach(::check)
                else -> fail("unexpected value type ${v?.javaClass} in a saved session")
            }
        }
        doc.values.forEach(::check)
    }
}
