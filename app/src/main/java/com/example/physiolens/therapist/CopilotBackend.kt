package com.example.physiolens.therapist

import com.example.physiolens.core.database.di.IoDispatcher
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Calls the copilot Cloud Functions (spec 002). The server's reason travels in the HttpsError
 * details (`{reason, resetsAt}`); it is passed on so the app shows the right message.
 */
@Singleton
class FirebaseCopilotBackend @Inject constructor(
    private val functions: FirebaseFunctions,
    @IoDispatcher private val io: CoroutineDispatcher
) : CopilotBackend {

    @Suppress("UNCHECKED_CAST")
    override suspend fun call(name: String, data: Map<String, Any?>): Map<String, Any?> = withContext(io) {
        try {
            withTimeout(TIMEOUT_MS) { functions.getHttpsCallable(name).call(data).await() }
                .getData() as? Map<String, Any?> ?: emptyMap()
        } catch (e: FirebaseFunctionsException) {
            val details = e.details as? Map<*, *>
            val reason = details?.get("reason") as? String ?: when (e.code) {
                FirebaseFunctionsException.Code.DEADLINE_EXCEEDED -> "model-timeout"
                FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> "limit-reached"
                else -> null
            }
            throw CopilotBackendException(reason, (details?.get("resetsAt") as? Number)?.toLong(), e)
        } catch (e: TimeoutCancellationException) {
            throw CopilotBackendException("model-timeout", null, e)
        }
    }

    private companion object {
        /** The function itself stops after 30 s; allow for the network on top. */
        const val TIMEOUT_MS = 35_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CopilotModule {
    @Binds abstract fun bindCopilotBackend(impl: FirebaseCopilotBackend): CopilotBackend
}
