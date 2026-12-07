package com.example.physiolens.core.routes


import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.physiolens.firebase.AuthScreen
import com.example.physiolens.firebase.UserProfile
import com.example.physiolens.firebase.viewmodel.AuthViewModel

/** Renders the authentication flow and forwards successful sign-in events. */
@Composable
fun AuthRoute(
    onAuthed: (UserProfile) -> Unit,
    vm: AuthViewModel = hiltViewModel()
) {
    AuthScreen(
        onAuthed = onAuthed,
        vm = vm
    )
}
