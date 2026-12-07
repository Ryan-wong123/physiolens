package com.example.physiolens.core

import java.util.UUID

object Ids {
    /** Handles new session id. */
    fun newSessionId(): String = UUID.randomUUID().toString()
}
