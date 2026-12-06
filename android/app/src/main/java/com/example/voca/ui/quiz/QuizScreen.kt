package com.example.voca.ui.quiz

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.voca.core.Word
import com.example.voca.core.speak
import com.example.voca.core.stopSpeaking

@Composable
fun QuizScreen(words: List<Word>, vm: QuizViewModel = viewModel(), onAnswer: (Int, Boolean) -> Unit) {
    LaunchedEffect(words) { vm.load(words) }
    DisposableEffect(vm.i) { onDispose { stopSpeaking() } } // 다음 문제로 넘어가거나 퀴즈를 떠나면 읽던 음성 끊기

    Column(
        Modifier.widthIn(max = 480.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val q = vm.question
        if (q == null) {
            if (vm.qs.isNotEmpty()) {
                Text("${vm.qs.size - vm.wrong.size} / ${vm.qs.size}", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                if (vm.wrong.isNotEmpty()) OutlinedButton({ vm.retryWrong() }) { Text("틀린 문제 다시 풀기 (${vm.wrong.size})") }
                OutlinedButton({ vm.restart() }) { Text("새로 풀기") }
            }
        } else {
            Text("${if (vm.retry) "오답 · " else ""}${vm.i + 1} / ${vm.qs.size} · ${q.kind}", color = Color.Gray)
            Text(q.prompt, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (!Regex("[가-힣]").containsMatchIn(q.prompt)) {
                // 빈칸은 쉬고 넘어감 (정답 안 알려줌)
                TextButton({ speak(q.prompt.replace("_____", "...")) }, Modifier.semantics { contentDescription = "문제 듣기" }) {
                    Text("🔊", fontSize = 22.sp)
                }
            }
            q.choices.forEach { c ->
                val tint = when {
                    vm.picked == null -> null
                    c == q.answer -> Color(0xFF2E7D32)
                    c == vm.picked -> Color(0xFFC62828)
                    else -> Color.Gray
                }
                OutlinedButton(
                    onClick = { vm.pick(c)?.let { onAnswer(q.id, it) } },
                    modifier = Modifier.fillMaxWidth(),
                    colors = tint?.let { ButtonDefaults.outlinedButtonColors(containerColor = it.copy(alpha = 0.15f), contentColor = it) }
                        ?: ButtonDefaults.outlinedButtonColors(),
                ) { Text(c, Modifier.padding(vertical = 8.dp), textAlign = TextAlign.Center) }
            }
            if (vm.picked != null) Button({ vm.next() }) { Text("다음") }
        }
    }
}
