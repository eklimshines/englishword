package com.example.voca.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.voca.BuildConfig

@Composable
fun LoginScreen(onGuest: () -> Unit, vm: LoginViewModel = viewModel()) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("VOCA 1000", fontSize = 34.sp, fontWeight = FontWeight.Bold)
        if (vm.sent) {
            Text("메일함에서 로그인 링크를 눌러주세요.")
        } else {
            OutlinedTextField(
                vm.email, { vm.email = it.trim() }, Modifier.widthIn(max = 320.dp),
                placeholder = { Text("email@example.com") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
            )
            Button({ vm.sendLink() }, enabled = vm.email.isNotEmpty()) { Text("로그인 링크 받기") }
            if (vm.error.isNotEmpty()) Text(vm.error, color = MaterialTheme.colorScheme.error)
        }
        if (BuildConfig.DEBUG) TextButton(onGuest) { Text("로그인 없이 보기 (DEBUG)", fontSize = 13.sp) }
    }
}
