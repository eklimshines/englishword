package com.example.voca.ui.study

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.voca.core.PER_DAY
import com.example.voca.core.Word
import com.example.voca.core.api
import com.example.voca.core.dayOf
import com.example.voca.core.map
import com.example.voca.core.parseWords
import com.example.voca.core.pref
import kotlinx.coroutines.launch
import org.json.JSONArray

class StudyViewModel : ViewModel() {
    var kind by pref("kind", "word"); private set
    var day by pref("day", 1)
    var mode by pref("mode", "study"); private set
    var hide by pref("hide", false)
    var onlyUnknown by pref("onlyUnknown", false)
    var onlyMissed by pref("onlyMissed", false)
    var counts by mutableStateOf(mapOf<String, Int>()); private set
    var words by mutableStateOf(listOf<Word>()); private set
    var known by mutableStateOf(setOf<Int>()); private set
    var mistakes by mutableStateOf(mapOf<Int, Int>()); private set // word id → 틀린 횟수
    var revealed by mutableStateOf(setOf<Int>()); private set
    var loads by mutableIntStateOf(0); private set // DAY 를 불러온 횟수: 결과가 전과 같아도 스크롤/점프 처리하려고
    private var loaded: String? = null // 지금 words 가 어느 kind/day 인지: 회전해도 다시 안 불러옴
    private var jumpTo: Int? = null
    private var fresh = false

    val shown get() = words.filter { (!onlyUnknown || it.id !in known) && (!onlyMissed || it.id in mistakes) }
    val days get() = maxOf(1, ((counts[kind] ?: 0) + PER_DAY - 1) / PER_DAY)
    val tab get() = if (mode == "quiz") "quiz" else kind // 퀴즈 탭은 마지막으로 보던 단어/구동사/문장 탭의 DAY 로 출제

    suspend fun loadUser() {
        loadKnown()
        loadMistakes()
        runCatching { counts = JSONArray(api("kinds")).map { getJSONArray(it).let { r -> r.getString(0) to r.getInt(1) } }.toMap() }
    }

    suspend fun loadDay() {
        val key = "$kind/$day"
        if (key == loaded) return
        revealed = emptySet()
        words = runCatching { parseWords(api("words?kind=$kind&day=$day")) }.getOrDefault(emptyList())
        loaded = key
        fresh = true
        loads++
    }

    /** 새 DAY 를 불러온 뒤 한 번만: 보여줄 카드 위치 (유의어로 점프한 단어, 없으면 처음) */
    fun takeStartPage(): Int? {
        if (!fresh) return null
        fresh = false
        return shown.indexOfFirst { it.id == jumpTo }.coerceAtLeast(0).also { jumpTo = null }
    }

    fun selectTab(k: String) {
        if (k == "quiz") { mode = "quiz"; return }
        mode = "study"
        if (k != kind) { kind = k; day = 1 }
    }

    fun reveal(id: Int) { revealed = revealed + id }

    /** 유의어 점프: 같은 DAY 면 그 카드 위치, 아니면 그 DAY 로 바꾸고 null (불러온 뒤 takeStartPage 가 그 카드를 줌) */
    fun jump(id: Int): Int? {
        if (kind == "word" && dayOf(id) == day) return shown.indexOfFirst { it.id == id }.takeIf { it >= 0 }
        jumpTo = id
        kind = "word"
        day = dayOf(id)
        return null
    }

    private suspend fun loadKnown() { runCatching { known = JSONArray(api("progress")).map { getInt(it) }.toSet() } }
    private suspend fun loadMistakes() {
        runCatching { mistakes = JSONArray(api("mistakes")).map { getJSONArray(it).let { r -> r.getInt(0) to r.getInt(1) } }.toMap() }
    }

    fun toggleKnown(id: Int) = viewModelScope.launch {
        val has = id in known
        known = if (has) known - id else known + id // 낙관적 업데이트
        if (runCatching { api("progress/$id", if (has) "DELETE" else "PUT") }.isFailure) loadKnown() // 실패하면 서버 상태로
    }

    // 퀴즈 결과: 틀리면 횟수 +1, 맞히면 틀린 목록에서 뺌
    fun record(id: Int, ok: Boolean) = viewModelScope.launch {
        mistakes = if (ok) mistakes - id else mistakes + (id to (mistakes[id] ?: 0) + 1)
        if (runCatching { api("mistakes/$id", if (ok) "DELETE" else "PUT") }.isFailure) loadMistakes()
    }
}
