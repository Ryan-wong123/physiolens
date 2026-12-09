package com.example.physiolens

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug builds: the App Check debug provider.
 *
 * Normally the provider makes a new secret on every device that you must add to the Firebase console by
 * hand. Instead one token, registered once in the console, is used on every device and emulator: it comes
 * from `appcheck-debug.properties` in the repository root (or `local.properties` / `APP_CHECK_DEBUG_TOKEN`). Release builds ignore it and use Play Integrity.
 */
object AppCheckInstaller {
    fun install() {
        val fixed = BuildConfig.APP_CHECK_DEBUG_TOKEN
        if (fixed.isNotBlank()) {
            // The provider reads its secret from this preference file before making a new one.
            val app = FirebaseApp.getInstance()
            app.applicationContext
                .getSharedPreferences("com.google.firebase.appcheck.debug.store.${app.persistenceKey}", Context.MODE_PRIVATE)
                .edit().putString("com.google.firebase.appcheck.debug.DEBUG_SECRET", fixed).apply()
        }
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    }
}
