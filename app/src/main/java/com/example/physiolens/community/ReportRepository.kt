package com.example.physiolens.community

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** Files a report on content (FR-113). The `onReport` function hides it when enough people agree. */
interface ReportSink {
    suspend fun report(reporterUid: String, targetPath: String, reason: ReportReason, note: String): Result<Unit>
}

@Singleton
class ReportRepository @Inject constructor(private val firestore: FirebaseFirestore) : ReportSink {
    override suspend fun report(reporterUid: String, targetPath: String, reason: ReportReason, note: String): Result<Unit> =
        runCatching {
            require(ReportRules.isReportable(targetPath)) { "That cannot be reported" }
            val data = mutableMapOf<String, Any>(
                "targetPath" to targetPath,
                "reporterUid" to reporterUid,
                "reason" to reason.key,
                "createdAt" to System.currentTimeMillis()
            )
            ReportRules.cleanNote(note)?.let { data["note"] = it }
            // The id makes a second report of the same item by the same person a no-op for the person:
            // the rules refuse an overwrite, which we treat as "already reported".
            val ref = firestore.collection("reports").document(ReportRules.reportId(reporterUid, targetPath))
            try {
                ref.set(data).await()
            } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
                // Either already reported or the item is gone; both are fine for the reporter.
            }
        }
}
