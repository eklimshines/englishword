package com.example.voca

import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.auth.providers.builtin.OTP
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

// Supabase 값은 루트 .env 에서 빌드할 때 읽음 (app/build.gradle.kts)
// API 는 web(nginx) 주소: /api 를 server 로 프록시함. 10.0.2.2 = 에뮬레이터에서 본 Mac 의 localhost (실기기면 Mac IP 로)
const val API = "http://10.0.2.2:8080"
const val REDIRECT = "voca://login-callback" // Supabase > Auth > URL Configuration 의 Redirect URLs 에 있어야 함 (iOS 와 같음)

val supabase = createSupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY) {
    install(Auth) { scheme = "voca"; host = "login-callback" }
}

data class Synonym(val word: String, val ref: Int?)
data class Word(val id: Int, val word: String, val pos: String, val meaning: String, val synonyms: List<Synonym>, val collocations: List<String>)

const val PER_DAY = 20
val KINDS = listOf("word" to "단어", "phrasal" to "구동사", "sentence" to "문장")
fun dayOf(id: Int) = (id + PER_DAY - 1) / PER_DAY // 단어(id 1~1000) 전용: 유의어 점프에만 씀

fun <T> JSONArray.map(f: JSONArray.(Int) -> T) = (0 until length()).map { f(it) }
fun parseWords(s: String) = JSONArray(s).map { i ->
    val o = getJSONObject(i)
    Word(o.getInt("id"), o.getString("word"), o.getString("pos"), o.getString("meaning"),
        o.getJSONArray("synonyms").map { val s = getJSONObject(it); Synonym(s.getString("word"), if (s.isNull("ref")) null else s.getInt("ref")) },
        o.getJSONArray("collocations").map { getString(it) })
}

var tts: TextToSpeech? = null
fun speak(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null) }
fun stopSpeaking() { tts?.stop() }

suspend fun api(path: String, method: String = "GET"): String {
    val token = supabase.auth.currentAccessTokenOrNull() // 게스트(DEBUG)면 토큰 없음: words 만 됨
    return withContext(Dispatchers.IO) {
        val c = URL("$API/api/$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }
}

lateinit var prefs: SharedPreferences

/** iOS @AppStorage 처럼 SharedPreferences 에 저장되는 상태 (Int/Boolean/String) */
@Suppress("UNCHECKED_CAST")
@Composable
fun <T> stored(key: String, default: T): MutableState<T> {
    val s = remember { mutableStateOf(prefs.all[key] as T? ?: default) }
    LaunchedEffect(s.value) {
        prefs.edit().apply {
            when (val v = s.value) { is Int -> putInt(key, v); is Boolean -> putBoolean(key, v); else -> putString(key, v.toString()) }
        }.apply()
    }
    return s
}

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

@Composable
fun App() {
    val status by supabase.auth.sessionStatus.collectAsState()
    var guest by stored("guest", false)
    val scope = rememberCoroutineScope()
    Box(Modifier.safeDrawingPadding()) {
        when {
            status is SessionStatus.Authenticated || status is SessionStatus.RefreshFailure || guest -> // RefreshFailure: 오프라인이라 갱신만 실패한 것
                StudyView(onLogout = { guest = false; scope.launch { runCatching { supabase.auth.signOut() } } })
            status is SessionStatus.Initializing -> {}
            else -> LoginView(onGuest = { guest = true })
        }
    }
}

@Composable
fun LoginView(onGuest: () -> Unit) {
    var email by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("VOCA 1000", fontSize = 34.sp, fontWeight = FontWeight.Bold)
        if (sent) {
            Text("메일함에서 로그인 링크를 눌러주세요.")
        } else {
            OutlinedTextField(
                email, { email = it.trim() }, Modifier.widthIn(max = 320.dp),
                placeholder = { Text("email@example.com") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
            )
            Button(
                onClick = {
                    scope.launch {
                        try {
                            supabase.auth.signInWith(OTP, redirectUrl = REDIRECT) { this.email = email }
                            sent = true
                        } catch (e: Exception) { error = e.message ?: e.toString() }
                    }
                },
                enabled = email.isNotEmpty(),
            ) { Text("로그인 링크 받기") }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
        if (BuildConfig.DEBUG) TextButton(onGuest) { Text("로그인 없이 보기 (DEBUG)", fontSize = 13.sp) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyView(onLogout: () -> Unit) {
    var kind by stored("kind", "word")
    var day by stored("day", 1)
    var mode by stored("mode", "study")
    var hide by stored("hide", false)
    var onlyUnknown by stored("onlyUnknown", false)
    var onlyMissed by stored("onlyMissed", false)
    var counts by remember { mutableStateOf(mapOf<String, Int>()) }
    var words by remember { mutableStateOf(listOf<Word>()) }
    var known by remember { mutableStateOf(setOf<Int>()) }
    var mistakes by remember { mutableStateOf(mapOf<Int, Int>()) } // word id → 틀린 횟수
    var revealed by remember { mutableStateOf(setOf<Int>()) }
    var jumpTo by remember { mutableStateOf<Int?>(null) }
    var loads by remember { mutableIntStateOf(0) } // DAY 를 불러온 횟수: 결과가 전과 같아도 스크롤/점프 처리하려고
    val scope = rememberCoroutineScope()

    val shown = words.filter { (!onlyUnknown || it.id !in known) && (!onlyMissed || it.id in mistakes) }
    val days = maxOf(1, ((counts[kind] ?: 0) + PER_DAY - 1) / PER_DAY)
    val pager = rememberPagerState { shown.size }
    val idx = pager.currentPage

    suspend fun loadKnown() { runCatching { known = JSONArray(api("progress")).map { getInt(it) }.toSet() } }
    suspend fun loadMistakes() {
        runCatching { mistakes = JSONArray(api("mistakes")).map { getJSONArray(it).let { r -> r.getInt(0) to r.getInt(1) } }.toMap() }
    }
    fun toggleKnown(id: Int) = scope.launch {
        val has = id in known
        known = if (has) known - id else known + id // 낙관적 업데이트
        if (runCatching { api("progress/$id", if (has) "DELETE" else "PUT") }.isFailure) loadKnown() // 실패하면 서버 상태로
    }
    // 퀴즈 결과: 틀리면 횟수 +1, 맞히면 틀린 목록에서 뺌
    fun record(id: Int, ok: Boolean) = scope.launch {
        mistakes = if (ok) mistakes - id else mistakes + (id to (mistakes[id] ?: 0) + 1)
        if (runCatching { api("mistakes/$id", if (ok) "DELETE" else "PUT") }.isFailure) loadMistakes()
    }
    fun jump(id: Int) {
        if (kind == "word" && dayOf(id) == day) {
            shown.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { scope.launch { pager.animateScrollToPage(it) } }
        } else {
            jumpTo = id
            kind = "word"
            day = dayOf(id)
        }
    }

    LaunchedEffect(Unit) {
        loadKnown()
        loadMistakes()
        runCatching { counts = JSONArray(api("kinds")).map { getJSONArray(it).let { r -> r.getString(0) to r.getInt(1) } }.toMap() }
    }
    LaunchedEffect(kind, day) {
        revealed = emptySet()
        words = runCatching { parseWords(api("words?kind=$kind&day=$day")) }.getOrDefault(emptyList())
        loads++
    }
    LaunchedEffect(loads) { // 새 DAY 를 불러오면 처음(또는 유의어로 점프한 단어)부터
        pager.scrollToPage(shown.indexOfFirst { it.id == jumpTo }.coerceAtLeast(0))
        jumpTo = null
    }
    DisposableEffect(kind, day, idx) { onDispose { stopSpeaking() } } // 카드·DAY 이동하거나 화면 떠나면 읽던 음성 끊기

    Column(Modifier.fillMaxSize()) {
        // 헤더
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("VOCA 1000", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                Text("외운 것 ${known.size} / ${counts.values.sum()}", fontSize = 14.sp, color = Color.Gray)
                TextButton(onLogout) { Text("로그아웃") }
            }
            // 퀴즈 탭은 마지막으로 보던 단어/구동사/문장 탭의 DAY 로 출제
            val tabs = KINDS + ("quiz" to "퀴즈")
            val selected = if (mode == "quiz") "quiz" else kind
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { i, (k, label) ->
                    SegmentedButton(
                        selected = k == selected,
                        onClick = {
                            if (k == "quiz") mode = "quiz"
                            else { mode = "study"; if (k != kind) { kind = k; day = 1 } }
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, tabs.size),
                        icon = {},
                    ) { Text(label, maxLines = 1) }
                }
            }
            Box {
                var open by remember { mutableStateOf(false) }
                TextButton({ open = true }) { Text("DAY $day ▾") }
                DropdownMenu(open, { open = false }) {
                    (1..days).forEach { d -> DropdownMenuItem({ Text("DAY $d") }, { day = d; open = false }) }
                }
            }
            if (mode == "study") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(hide, { hide = !hide }, { Text("뜻 가리기") })
                    FilterChip(onlyUnknown, { onlyUnknown = !onlyUnknown }, { Text("안 외운 것만") })
                    FilterChip(onlyMissed, { onlyMissed = !onlyMissed }, { Text("틀린 것만") })
                }
            }
            HorizontalDivider()
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                mode == "quiz" -> QuizView(words) { id, ok -> record(id, ok) }
                shown.isEmpty() -> Text(if (words.isEmpty()) "아직 데이터가 없어요" else "조건에 맞는 카드가 없어요", color = Color.Gray)
                else -> HorizontalPager(
                    pager, Modifier.fillMaxSize().padding(top = 16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 16.dp,
                ) { p ->
                    val w = shown[p]
                    WordCard(
                        w, covered = hide && w.id !in revealed, isKnown = w.id in known, missed = mistakes[w.id],
                        onReveal = { revealed = revealed + w.id }, onJump = { jump(it) }, onToggle = { toggleKnown(w.id) },
                    )
                }
            }
        }

        if (mode == "study") {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton({ day -= 1 }, Modifier.semantics { contentDescription = "이전 DAY" }, enabled = day > 1) { Text("«") }
                OutlinedButton({ scope.launch { pager.animateScrollToPage(idx - 1) } }, enabled = idx > 0) { Text("‹") }
                Text("${if (shown.isEmpty()) 0 else idx + 1} / ${shown.size}", Modifier.widthIn(min = 64.dp), textAlign = TextAlign.Center)
                OutlinedButton({ scope.launch { pager.animateScrollToPage(idx + 1) } }, enabled = idx < shown.size - 1) { Text("›") }
                OutlinedButton({ day += 1 }, Modifier.semantics { contentDescription = "다음 DAY" }, enabled = day < days) { Text("»") }
            }
        }
    }
}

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

data class Question(val id: Int, val kind: String, val prompt: String, val answer: String, val choices: List<String>)

/** 문장에서 단어(+어미, abate → abated)를 빈칸으로. 빈칸 말고 남는 게 없으면 null */
fun blank(sentence: String, word: String): String? {
    val m = Regex("\\b" + Regex.escape(word) + "\\w*", RegexOption.IGNORE_CASE).find(sentence) ?: return null
    if (sentence.removeRange(m.range).isBlank()) return null
    return sentence.replaceRange(m.range, "_____")
}

// DAY의 20단어로 단어당 1문제, 유형은 랜덤. 오답 보기는 같은 DAY의 다른 단어에서 뽑음
fun makeQuiz(words: List<Word>): List<Question> {
    fun pick(answer: String, pool: List<String>, exclude: List<String> = emptyList()) =
        (listOf(answer) + (pool.toSet() - (exclude + answer).toSet()).shuffled().take(3)).shuffled()
    return words.shuffled().map { w ->
        val others = words.filter { it.id != w.id }
        val sentence = w.collocations.shuffled().firstNotNullOfOrNull { blank(it, w.word) }
        val syn = w.synonyms.randomOrNull()?.word
        when (listOfNotNull("meaning", "word", syn?.let { "synonym" }, sentence?.let { "sentence" }).random()) {
            "meaning" -> Question(w.id, "알맞은 뜻 고르기", w.word, w.meaning, pick(w.meaning, others.map { it.meaning }))
            "synonym" -> Question(w.id, "유의어 고르기", w.word, syn!!,
                pick(syn, others.flatMap { o -> listOf(o.word) + o.synonyms.map { it.word } }, w.synonyms.map { it.word }))
            "sentence" -> Question(w.id, "빈칸에 알맞은 단어", sentence!!, w.word, pick(w.word, others.map { it.word }))
            else -> Question(w.id, "알맞은 영어 단어 고르기", w.meaning, w.word, pick(w.word, others.map { it.word }))
        }
    }
}

@Composable
fun QuizView(words: List<Word>, onAnswer: (Int, Boolean) -> Unit) {
    var qs by remember { mutableStateOf(listOf<Question>()) }
    var retry by remember { mutableStateOf(false) } // 틀린 문제만 다시 풀 때
    var i by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<String?>(null) }
    var wrong by remember { mutableStateOf(listOf<Question>()) }
    fun start(next: List<Question>, r: Boolean) { qs = next; retry = r; i = 0; picked = null; wrong = emptyList() }

    LaunchedEffect(words.map { it.id }) { start(makeQuiz(words), false) }
    DisposableEffect(i) { onDispose { stopSpeaking() } } // 다음 문제로 넘어가거나 퀴즈를 떠나면 읽던 음성 끊기

    Column(
        Modifier.widthIn(max = 480.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (i >= qs.size) {
            if (qs.isNotEmpty()) {
                Text("${qs.size - wrong.size} / ${qs.size}", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                if (wrong.isNotEmpty()) OutlinedButton({ start(wrong.shuffled().map { it.copy(choices = it.choices.shuffled()) }, true) }) {
                    Text("틀린 문제 다시 풀기 (${wrong.size})")
                }
                OutlinedButton({ start(makeQuiz(words), false) }) { Text("새로 풀기") }
            }
        } else {
            val q = qs[i]
            Text("${if (retry) "오답 · " else ""}${i + 1} / ${qs.size} · ${q.kind}", color = Color.Gray)
            Text(q.prompt, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (!Regex("[가-힣]").containsMatchIn(q.prompt)) {
                // 빈칸은 쉬고 넘어감 (정답 안 알려줌)
                TextButton({ speak(q.prompt.replace("_____", "...")) }, Modifier.semantics { contentDescription = "문제 듣기" }) {
                    Text("🔊", fontSize = 22.sp)
                }
            }
            q.choices.forEach { c ->
                val tint = when {
                    picked == null -> null
                    c == q.answer -> Color(0xFF2E7D32)
                    c == picked -> Color(0xFFC62828)
                    else -> Color.Gray
                }
                OutlinedButton(
                    onClick = {
                        if (picked == null) {
                            picked = c
                            onAnswer(q.id, c == q.answer)
                            if (c != q.answer) wrong = wrong + q
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = tint?.let { ButtonDefaults.outlinedButtonColors(containerColor = it.copy(alpha = 0.15f), contentColor = it) }
                        ?: ButtonDefaults.outlinedButtonColors(),
                ) { Text(c, Modifier.padding(vertical = 8.dp), textAlign = TextAlign.Center) }
            }
            if (picked != null) Button({ picked = null; i += 1 }) { Text("다음") }
        }
    }
}
