package com.example.voca.ui.login

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.voca.core.REDIRECT
import com.example.voca.core.supabase
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.OTP
import kotlinx.coroutines.launch

class LoginViewModel : ViewModel() {
    var email by mutableStateOf("")
    var sent by mutableStateOf(false); private set
    var error by mutableStateOf(""); private set

    fun sendLink() = viewModelScope.launch {
        try {
            supabase.auth.signInWith(OTP, redirectUrl = REDIRECT) { email = this@LoginViewModel.email }
            sent = true
        } catch (e: Exception) { error = e.message ?: e.toString() }
    }
}
