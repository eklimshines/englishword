package com.example.voca

import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.voca.core.pref
import com.example.voca.core.prefs
import com.example.voca.core.supabase
import com.example.voca.core.tts
import com.example.voca.ui.login.LoginScreen
import com.example.voca.ui.study.StudyScreen
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("voca", MODE_PRIVATE)
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) tts?.language = Locale.US }
        // 회전·최근 앱에서 다시 만들어질 땐 처음 받은 로그인 링크를 또 처리하지 않음 (로그아웃 후 다시 로그인되는 것 방지)
        if (savedInstanceState == null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) supabase.handleDeeplinks(intent)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        supabase.handleDeeplinks(intent)
    }

    override fun onDestroy() {
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}

/** 로그인 상태로 어느 화면을 보일지 정함 */
class AppViewModel : ViewModel() {
    val status = supabase.auth.sessionStatus
    var guest by pref("guest", false)

    fun logout() {
        guest = false
        viewModelScope.launch { runCatching { supabase.auth.signOut() } }
    }

    // 화면별 ViewModel 보관함: 회전해도 남고, 화면이 바뀌면(로그아웃 → 로그인) 비워서 새 상태로 시작
    private var screen: String? = null
    private var owner = newOwner()
    private fun newOwner() = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    fun ownerFor(s: String): ViewModelStoreOwner {
        if (s != screen) { owner.viewModelStore.clear(); owner = newOwner(); screen = s }
        return owner
    }
    override fun onCleared() = owner.viewModelStore.clear()
}

@Composable
fun App(vm: AppViewModel = viewModel()) {
    val status by vm.status.collectAsState()
    val screen = when {
        status is SessionStatus.Authenticated || status is SessionStatus.RefreshFailure || vm.guest -> "study" // RefreshFailure: 오프라인이라 갱신만 실패한 것
        status is SessionStatus.Initializing -> return
        else -> "login"
    }
    Box(Modifier.safeDrawingPadding()) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides vm.ownerFor(screen)) {
            if (screen == "study") StudyScreen(onLogout = vm::logout) else LoginScreen(onGuest = { vm.guest = true })
        }
    }
}
