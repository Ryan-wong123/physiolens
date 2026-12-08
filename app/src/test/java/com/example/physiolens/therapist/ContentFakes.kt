package com.example.physiolens.therapist

import android.net.Uri

/** In-memory [ContentStore] that keeps documents the way Firestore would after each write. */
class FakeContentStore : ContentStore {
    val docs = mutableMapOf<String, MutableMap<String, Any?>>() // "collection/id" -> data
    val writes = mutableListOf<Pair<String, String>>() // (op, path)
    var failNext: Exception? = null
    private var ids = 0

    private fun maybeFail() {
        failNext?.let { failNext = null; throw it }
    }

    override fun newId(collection: String) = "id${++ids}"

    override suspend fun get(collection: String, id: String): Map<String, Any?>? {
        maybeFail()
        return docs["$collection/$id"]?.toMap()
    }

    override suspend fun create(collection: String, id: String, data: Map<String, Any?>) {
        maybeFail()
        writes += "create" to "$collection/$id"
        docs["$collection/$id"] = data.toMutableMap()
    }

    override suspend fun merge(collection: String, id: String, data: Map<String, Any?>) {
        maybeFail()
        writes += "merge" to "$collection/$id"
        docs.getOrPut("$collection/$id") { mutableMapOf() }.putAll(data)
    }

    override suspend fun delete(collection: String, id: String) {
        maybeFail()
        writes += "delete" to "$collection/$id"
        docs.remove("$collection/$id")
    }

    override suspend fun byAuthor(collection: String, authorUid: String) = docs
        .filterKeys { it.startsWith("$collection/") }
        .filterValues { it["authorUid"] == authorUid }
        .map { (k, v) -> k.substringAfter('/') to v.toMap() }

    override suspend fun publicPublished(collection: String, limit: Long): List<Pair<String, Map<String, Any?>>> {
        maybeFail()
        return docs
            .filterKeys { it.startsWith("$collection/") }
            .filterValues { it["visibility"] == "public" && it["status"] == "published" && it["hidden"] == false }
            .map { (k, v) -> k.substringAfter('/') to v.toMap() }
            .take(limit.toInt())
    }
}

class FakeMediaUploader : MediaUploader {
    val uploads = mutableListOf<Pair<String, String>>() // (path, contentType)
    val bytes = mutableMapOf<String, ByteArray>()

    override suspend fun uploadFile(path: String, localUri: Uri, contentType: String) {
        uploads += path to contentType
    }

    override suspend fun uploadBytes(path: String, bytes: ByteArray, contentType: String) {
        uploads += path to contentType
        this.bytes[path] = bytes
    }
}

class FakeClaims(var therapist: Boolean) : TherapistClaims {
    var refreshes = 0
    override suspend fun isVerifiedTherapist(refresh: Boolean): Boolean {
        if (refresh) refreshes++
        return therapist
    }
}
