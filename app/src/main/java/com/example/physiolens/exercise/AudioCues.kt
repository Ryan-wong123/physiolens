package com.example.physiolens.exercise

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.exerciseAudioDataStore by preferencesDataStore(name = "exercise_audio")

/** The spoken-cues setting (FR-024, FR-081). On by default: sessions must work without reading the screen. */
@Singleton
class ExerciseAudioPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val key = booleanPreferencesKey("audio_cues_enabled")

    val enabled: Flow<Boolean> = context.exerciseAudioDataStore.data.map { it[key] ?: true }

    suspend fun setEnabled(on: Boolean) {
        context.exerciseAudioDataStore.edit { it[key] = on }
    }
}

/**
 * Speaks session cues with the phone's text-to-speech voice. When no voice is available
 * (no engine installed, language missing) counts and warnings fall back to a short tone, so
 * the user still hears each rep. Safe to call from the camera analysis thread.
 */
class AudioCues(context: Context) : TextToSpeech.OnInitListener {

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext, this)
    @Volatile private var voiceReady = false
    @Volatile private var released = false
    @Volatile var enabled: Boolean = true
    private val ids = AtomicInteger()
    private val tone: ToneGenerator? = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, TONE_VOLUME) }.getOrNull()

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS || released) return
        val result = runCatching { tts.setLanguage(Locale.getDefault()) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        voiceReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
    }

    fun speak(cue: SpokenCue) {
        if (!enabled || released) return
        if (voiceReady) {
            val queue = if (cue.flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            runCatching { tts.speak(cue.text, queue, null, "cue-${ids.incrementAndGet()}") }
        } else {
            runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, if (cue.flush) LONG_TONE_MS else SHORT_TONE_MS) }
        }
    }

    /** Stops speaking at once (pause, pain report). */
    fun silence() {
        if (released) return
        runCatching { tts.stop() }
    }

    fun release() {
        released = true
        runCatching { tts.stop() }
        runCatching { tts.shutdown() }
        runCatching { tone?.release() }
    }

    private companion object {
        const val TONE_VOLUME = 80
        const val SHORT_TONE_MS = 120
        const val LONG_TONE_MS = 400
    }
}
