package com.example.physiolens.therapist

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.core.database.di.IoDispatcher
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** data-model.md "Therapist verification.status". */
enum class VerificationStatus(val wire: String) {
    NONE(""), PENDING("pending"), VERIFIED("verified"), REJECTED("rejected"), SUSPENDED("suspended");

    companion object {
        fun fromWire(v: String?): VerificationStatus = entries.firstOrNull { it.wire == v && it != NONE } ?: NONE
    }
}

data class VerificationRecord(
    val status: VerificationStatus,
    val reviewNote: String? = null,
    val submittedAt: Long? = null
)

/** A chosen document: image or PDF, at most 10 MB (storage.rules, path `verification/{uid}/{file}`). */
data class VerificationDocument(val uri: Uri, val fileName: String, val mimeType: String, val sizeBytes: Long)

/** Server access for verification. */
interface VerificationBackend {
    suspend fun read(uid: String): VerificationRecord
    suspend fun uploadDocument(uid: String, document: VerificationDocument): String
    suspend fun submit(body: String, licenceRef: String, documentPath: String?)
}

/** Field rules for the request, mirroring data-model.md and `submitTherapistVerification`. */
object VerificationForm {
    const val BODY_MAX = 100
    const val LICENCE_MAX = 60
    const val DOCUMENT_MAX_BYTES = 10L * 1024 * 1024

    fun problems(body: String, licenceRef: String, document: VerificationDocument?): List<String> = buildList {
        val b = body.trim()
        val l = licenceRef.trim()
        if (b.isEmpty()) add("Enter your registration body.")
        if (b.length > BODY_MAX) add("Registration body: at most $BODY_MAX characters.")
        if (l.isEmpty()) add("Enter your licence or registration number.")
        if (l.length > LICENCE_MAX) add("Licence number: at most $LICENCE_MAX characters.")
        if (document != null) {
            if (!(document.mimeType.startsWith("image/") || document.mimeType == "application/pdf")) add("The document must be an image or a PDF.")
            if (document.sizeBytes > DOCUMENT_MAX_BYTES) add("The document must be 10 MB or smaller.")
        }
    }

    /** A Storage-safe file name (`[A-Za-z0-9._-]{1,128}`) keeping the extension. */
    fun safeFileName(original: String, mimeType: String): String {
        val ext = when {
            mimeType == "application/pdf" -> "pdf"
            mimeType == "image/png" -> "png"
            mimeType == "image/webp" -> "webp"
            else -> "jpg"
        }
        val base = original.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(80)
        return "${base.ifEmpty { "document" }}.$ext"
    }
}

@Singleton
class FirebaseVerificationBackend @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val storage: FirebaseStorage,
    private val functions: FirebaseFunctions,
    @IoDispatcher private val io: CoroutineDispatcher
) : VerificationBackend {

    override suspend fun read(uid: String): VerificationRecord = withContext(io) {
        val snap = withTimeout(TIMEOUT_MS) { firestore.collection("therapistVerification").document(uid).get().await() }
        if (!snap.exists()) VerificationRecord(VerificationStatus.NONE)
        else VerificationRecord(
            status = VerificationStatus.fromWire(snap.getString("status")),
            reviewNote = snap.getString("reviewNote"),
            submittedAt = snap.getLong("submittedAt")
        )
    }

    override suspend fun uploadDocument(uid: String, document: VerificationDocument): String {
        val path = "verification/$uid/${VerificationForm.safeFileName(document.fileName, document.mimeType)}"
        storage.reference.child(path)
            .putFile(document.uri, StorageMetadata.Builder().setContentType(document.mimeType).build())
            .await()
        return path
    }

    override suspend fun submit(body: String, licenceRef: String, documentPath: String?) {
        val data = buildMap<String, Any> {
            put("body", body)
            put("licenceRef", licenceRef)
            if (documentPath != null) put("documentPath", documentPath)
        }
        withTimeout(TIMEOUT_MS) { functions.getHttpsCallable("submitTherapistVerification").call(data).await() }
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class VerificationModule {
    @Binds abstract fun bindBackend(impl: FirebaseVerificationBackend): VerificationBackend
}

data class VerificationUiState(
    val loading: Boolean = true,
    val record: VerificationRecord = VerificationRecord(VerificationStatus.NONE),
    /** The token carries the therapist claim (what actually allows publishing). */
    val verifiedClaim: Boolean = false,
    val body: String = "",
    val licenceRef: String = "",
    val document: VerificationDocument? = null,
    val problems: List<String> = emptyList(),
    val submitting: Boolean = false,
    val error: String? = null
) {
    val canSubmit: Boolean
        get() = !submitting && (record.status == VerificationStatus.NONE || record.status == VerificationStatus.REJECTED)
}

/** T056: submit a verification request with an optional private document, and see its status (FR-090). */
@HiltViewModel
class VerificationViewModel @Inject constructor(
    private val backend: VerificationBackend,
    private val claims: TherapistClaims
) : ViewModel() {
    private val _state = MutableStateFlow(VerificationUiState())
    val state: StateFlow<VerificationUiState> = _state.asStateFlow()
    private var uid: String? = null

    fun bind(ownerUid: String) {
        if (uid == ownerUid) return
        uid = ownerUid
        refresh()
    }

    /** Reloads the status; a fresh token picks up a claim set since sign-in. */
    fun refresh() {
        val owner = uid ?: return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val record = runCatching { backend.read(owner) }
            val claim = runCatching { claims.isVerifiedTherapist(refresh = true) }.getOrDefault(false)
            _state.update {
                it.copy(
                    loading = false,
                    record = record.getOrDefault(it.record),
                    verifiedClaim = claim,
                    error = if (record.isFailure) "Your verification status could not be loaded. Check your connection." else null
                )
            }
        }
    }

    fun setBody(v: String) = _state.update { it.copy(body = v.take(VerificationForm.BODY_MAX + 20), problems = emptyList()) }
    fun setLicence(v: String) = _state.update { it.copy(licenceRef = v.take(VerificationForm.LICENCE_MAX + 20), problems = emptyList()) }
    fun setDocument(d: VerificationDocument?) = _state.update { it.copy(document = d, problems = emptyList()) }

    fun submit() {
        val owner = uid ?: return
        val s = _state.value
        if (!s.canSubmit) return
        val problems = VerificationForm.problems(s.body, s.licenceRef, s.document)
        if (problems.isNotEmpty()) {
            _state.update { it.copy(problems = problems) }
            return
        }
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            val result = runCatching {
                val path = s.document?.let { backend.uploadDocument(owner, it) }
                backend.submit(s.body.trim(), s.licenceRef.trim(), path)
            }
            val error = result.exceptionOrNull()?.let { e ->
                when ((e as? FirebaseFunctionsException)?.code) {
                    FirebaseFunctionsException.Code.ALREADY_EXISTS -> "A request is already being reviewed."
                    FirebaseFunctionsException.Code.FAILED_PRECONDITION -> "This account cannot send a new request. Contact support."
                    else -> "Your request could not be sent. Check your connection and try again."
                }
            }
            _state.update { it.copy(submitting = false, error = error) }
            if (error == null) refresh()
        }
    }
}
