package com.example.physiolens

/** Release builds never connect to emulators. */
object FirebaseEmulators {
    const val active: Boolean = false

    fun connectIfRequested() = Unit
}
