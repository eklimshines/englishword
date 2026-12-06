package com.example.voca.ui.study

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.voca.core.Word
import com.example.voca.core.speak

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordCard(
    w: Word, covered: Boolean, isKnown: Boolean, missed: Int?,
    onReveal: () -> Unit, onJump: (Int) -> Unit, onToggle: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize()
            .border(1.dp, Color.Gray.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Column(
            Modifier.alpha(if (isKnown) 0.5f else 1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(buildAnnotatedString {
                withStyle(SpanStyle(fontSize = 12.sp, color = Color.Gray)) { append("%03d ".format(w.id)) }
                withStyle(SpanStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold)) { append(w.word) }
                withStyle(SpanStyle(fontSize = 12.sp, fontStyle = FontStyle.Italic, color = Color.Gray)) { append(" ${w.pos}") }
                missed?.let { withStyle(SpanStyle(fontSize = 15.sp, color = Color.Red)) { append(" ✗$it") } }
            }, textAlign = TextAlign.Center)
            TextButton({ speak(w.word) }, Modifier.semantics { contentDescription = "발음 듣기" }) { Text("🔊", fontSize = 22.sp) }
            Column(
                Modifier
                    .blur(if (covered) 6.dp else 0.dp)
                    .alpha(if (covered && Build.VERSION.SDK_INT < 31) 0f else 1f) // blur 는 Android 12+ 에서만 됨: 그 아래는 그냥 숨김
                    .then(if (covered) Modifier.clickable(onClick = onReveal) else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(w.meaning, fontSize = 20.sp, textAlign = TextAlign.Center)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    w.synonyms.forEach { s ->
                        if (s.ref != null) TextButton({ onJump(s.ref) }, enabled = !covered) { Text("≈ ${s.word}", fontSize = 18.sp) }
                        else Text("≈ ${s.word}", Modifier.align(Alignment.CenterVertically), fontSize = 18.sp)
                    }
                }
                w.collocations.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c, Modifier.weight(1f, fill = false).alpha(0.85f), fontSize = 18.sp, textAlign = TextAlign.Center)
                        TextButton({ speak(c) }, Modifier.semantics { contentDescription = "예문 듣기" }, enabled = !covered) { Text("🔊") }
                    }
                }
            }
        }
        Checkbox(isKnown, { onToggle() }, Modifier.padding(top = 16.dp).scale(1.6f).semantics { contentDescription = "외움" })
    }
}

