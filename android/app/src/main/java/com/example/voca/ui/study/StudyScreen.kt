package com.example.voca.ui.study

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.example.voca.core.KINDS
import com.example.voca.core.stopSpeaking
import com.example.voca.ui.quiz.QuizScreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyScreen(onLogout: () -> Unit, vm: StudyViewModel = viewModel()) {
    val shown = vm.shown
    val pager = rememberPagerState { shown.size }
    val idx = pager.currentPage
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { vm.loadUser() }
    LaunchedEffect(vm.kind, vm.day) { vm.loadDay() }
    LaunchedEffect(vm.loads) { vm.takeStartPage()?.let { pager.scrollToPage(it) } }
    DisposableEffect(vm.kind, vm.day, idx) { onDispose { stopSpeaking() } } // 카드·DAY 이동하거나 화면 떠나면 읽던 음성 끊기

    Column(Modifier.fillMaxSize()) {
        // 헤더
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("VOCA 1000", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                Text("외운 것 ${vm.known.size} / ${vm.counts.values.sum()}", fontSize = 14.sp, color = Color.Gray)
                TextButton(onLogout) { Text("로그아웃") }
            }
            val tabs = KINDS + ("quiz" to "퀴즈")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { i, (k, label) ->
                    SegmentedButton(
                        selected = k == vm.tab,
                        onClick = { vm.selectTab(k) },
                        shape = SegmentedButtonDefaults.itemShape(i, tabs.size),
                        icon = {},
                    ) { Text(label, maxLines = 1) }
                }
            }
            Box {
                var open by remember { mutableStateOf(false) }
                TextButton({ open = true }) { Text("DAY ${vm.day} ▾") }
                DropdownMenu(open, { open = false }) {
                    (1..vm.days).forEach { d -> DropdownMenuItem({ Text("DAY $d") }, { vm.day = d; open = false }) }
                }
            }
            if (vm.mode == "study") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(vm.hide, { vm.hide = !vm.hide }, { Text("뜻 가리기") })
                    FilterChip(vm.onlyUnknown, { vm.onlyUnknown = !vm.onlyUnknown }, { Text("안 외운 것만") })
                    FilterChip(vm.onlyMissed, { vm.onlyMissed = !vm.onlyMissed }, { Text("틀린 것만") })
                }
            }
            HorizontalDivider()
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                vm.mode == "quiz" -> QuizScreen(vm.words) { id, ok -> vm.record(id, ok) }
                shown.isEmpty() -> Text(if (vm.words.isEmpty()) "아직 데이터가 없어요" else "조건에 맞는 카드가 없어요", color = Color.Gray)
                else -> HorizontalPager(
                    pager, Modifier.fillMaxSize().padding(top = 16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 16.dp,
                ) { p ->
                    val w = shown[p]
                    WordCard(
                        w, covered = vm.hide && w.id !in vm.revealed, isKnown = w.id in vm.known, missed = vm.mistakes[w.id],
                        onReveal = { vm.reveal(w.id) },
                        onJump = { id -> vm.jump(id)?.let { scope.launch { pager.animateScrollToPage(it) } } },
                        onToggle = { vm.toggleKnown(w.id) },
                    )
                }
            }
        }

        if (vm.mode == "study") {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton({ vm.day -= 1 }, Modifier.semantics { contentDescription = "이전 DAY" }, enabled = vm.day > 1) { Text("«") }
                OutlinedButton({ scope.launch { pager.animateScrollToPage(idx - 1) } }, enabled = idx > 0) { Text("‹") }
                Text("${if (shown.isEmpty()) 0 else idx + 1} / ${shown.size}", Modifier.widthIn(min = 64.dp), textAlign = TextAlign.Center)
                OutlinedButton({ scope.launch { pager.animateScrollToPage(idx + 1) } }, enabled = idx < shown.size - 1) { Text("›") }
                OutlinedButton({ vm.day += 1 }, Modifier.semantics { contentDescription = "다음 DAY" }, enabled = vm.day < vm.days) { Text("»") }
            }
        }
    }
}
