package com.example.physiolens

import android.util.Base64
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.AppCheckProvider
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.AppCheckToken
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage

/**
 * Debug builds only: connects to the local Firebase emulators when the build was made with
 * `-Pphysiolens.useEmulators=true` (see firebase.emulators.json). 10.0.2.2 is the host machine
 * as seen from the Android emulator. Off by default, so ordinary debug builds use the project.
 */
object FirebaseEmulators {
    private val HOST: String get() = BuildConfig.EMULATOR_HOST

    val active: Boolean get() = BuildConfig.USE_FIREBASE_EMULATORS

    fun connectIfRequested() {
        if (!active) return
        FirebaseAuth.getInstance().useEmulator(HOST, 9099)
        FirebaseFirestore.getInstance().useEmulator(HOST, 8080)
        FirebaseStorage.getInstance().useEmulator(HOST, 9199)
        FirebaseFunctions.getInstance("us-central1").useEmulator(HOST, 5001)
        // Callables use enforceAppCheck. The Functions emulator does not verify token signatures,
        // so a local, unsigned token stands in for App Check. It is only ever sent to 10.0.2.2.
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(EmulatorAppCheckFactory)
    }

    private object EmulatorAppCheckFactory : AppCheckProviderFactory {
        override fun create(app: FirebaseApp): AppCheckProvider = AppCheckProvider {
            val now = System.currentTimeMillis()
            val project = app.options.projectId ?: "local"
            val appId = app.options.applicationId
            fun b64(s: String) = Base64.encodeToString(s.toByteArray(), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            val header = b64("""{"alg":"none","typ":"JWT"}""")
            val payload = b64(
                """{"iss":"https://firebaseappcheck.googleapis.com/local","sub":"$appId",""" +
                    """"aud":["projects/$project"],"iat":${now / 1000},"exp":${now / 1000 + 3600}}"""
            )
            val token = object : AppCheckToken() {
                override fun getToken() = "$header.$payload.emulator"
                override fun getExpireTimeMillis() = now + 3_600_000L
            }
            Tasks.forResult(token) as Task<AppCheckToken>
        }
    }
}
