package com.example.physiolens.progress

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.core.database.di.IoDispatcher
import com.example.physiolens.exercise.CloudDoc
import com.example.physiolens.exercise.ExerciseSessionRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The person's own Firestore documents for the export; Firestore in the app, a fake in tests. */
interface ExportCloudSource {
    /** The person's profile document, or null when it cannot be read. */
    suspend fun profile(uid: String): Map<String, Any?>?

    /** Every document in `users/{uid}/{collection}`; throws when the network is unavailable. */
    suspend fun collection(uid: String, collection: String): List<CloudDoc>
}

@Singleton
class FirestoreExportSource @Inject constructor(private val db: FirebaseFirestore) : ExportCloudSource {

    override suspend fun profile(uid: String): Map<String, Any?>? = withTimeout(NETWORK_MS) {
        db.collection("users").document(uid).get(Source.SERVER).await().data
    }

    override suspend fun collection(uid: String, collection: String): List<CloudDoc> = withTimeout(NETWORK_MS) {
        db.collection("users").document(uid).collection(collection).get(Source.SERVER).await()
            .documents.map { CloudDoc(it.id, it.data ?: emptyMap()) }
    }

    private companion object {
        const val NETWORK_MS = 15_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataExportModule {
    @Binds
    abstract fun bindExportCloudSource(impl: FirestoreExportSource): ExportCloudSource
}

/**
 * Collects the person's data and writes it to one JSON file (FR-061, research R14). The file is
 * private to the app (cache folder) until the person shares it; it is replaced by the next export.
 */
@Singleton
class DataExportRepository @Inject constructor(
    private val sessions: ExerciseSessionRepository,
    private val pain: PainLogRepository,
    private val cloud: ExportCloudSource,
    @IoDispatcher private val io: CoroutineDispatcher
) {
    /**
     * Builds the export. Sessions and pain logs come from the phone; the profile and the other
     * collections are read from the cloud. A cloud part that cannot be read (offline) is listed in
     * [ExportResult.missing] instead of being silently left out, so the person knows what the file lacks.
     */
    suspend fun export(uid: String, now: Long, dir: File): ExportResult = withContext(io) {
        val missing = mutableListOf<String>()
        val profile = runCatching { cloud.profile(uid) }.getOrElse { missing += "profile"; null }
        val docs = linkedMapOf<String, List<CloudDoc>>()
        for (name in DataExport.CLOUD_COLLECTIONS) {
            runCatching { cloud.collection(uid, name) }
                .onSuccess { docs[name] = it }
                .onFailure { missing += name }
        }
        val json = DataExport.build(
            uid = uid, now = now,
            sessions = sessions.sessions(uid).first(),
            painLogs = pain.logs(uid).first(),
            cloud = docs, profile = profile
        )
        dir.mkdirs()
        // One export at a time: older copies would only leave health data lying around in the cache.
        dir.listFiles { f -> f.name.startsWith("physiolens-export-") }?.forEach { it.delete() }
        val file = File(dir, DataExport.fileName(now))
        file.writeText(json, Charsets.UTF_8)
        ExportResult(file, missing)
    }
}

data class ExportResult(val file: File, val missing: List<String>)

data class ExportUiState(
    val busy: Boolean = false,
    val result: ExportResult? = null,
    val error: String? = null
)

@HiltViewModel
class DataExportViewModel @Inject constructor(
    private val repo: DataExportRepository,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    internal var clock: () -> Long = { System.currentTimeMillis() }

    private val _state = MutableStateFlow(ExportUiState())
    val state: StateFlow<ExportUiState> = _state.asStateFlow()

    fun export(uid: String) {
        if (_state.value.busy) return
        _state.value = ExportUiState(busy = true)
        viewModelScope.launch {
            _state.value = runCatching { repo.export(uid, clock(), File(appContext.cacheDir, "shared_results")) }
                .fold(
                    onSuccess = { ExportUiState(result = it) },
                    onFailure = { ExportUiState(error = "The export could not be made. Please try again.") }
                )
        }
    }

    /** Call once the share sheet has been opened (or the person dismissed the result). */
    fun consume() {
        _state.value = ExportUiState()
    }
}

/** Opens the system share sheet for the exported [file]. The person chooses where it goes. */
fun shareExportFile(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/json"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Export my data").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
