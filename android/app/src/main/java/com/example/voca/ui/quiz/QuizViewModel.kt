package com.example.voca.ui.quiz

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.example.voca.core.Word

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

class QuizViewModel : ViewModel() {
    private var words = listOf<Word>()
    var qs by mutableStateOf(listOf<Question>()); private set
    var retry by mutableStateOf(false); private set // 틀린 문제만 다시 풀 때
    var i by mutableIntStateOf(0); private set
    var picked by mutableStateOf<String?>(null); private set
    var wrong by mutableStateOf(listOf<Question>()); private set

    val question get() = qs.getOrNull(i)

    /** DAY 가 바뀌었을 때만 새로 출제 (회전·탭 오가기로는 안 바뀜) */
    fun load(words: List<Word>) {
        if (words.map { it.id } == this.words.map { it.id }) return
        this.words = words
        restart()
    }

    fun restart() = start(makeQuiz(words), false)
    fun retryWrong() = start(wrong.shuffled().map { it.copy(choices = it.choices.shuffled()) }, true)

    private fun start(next: List<Question>, r: Boolean) { qs = next; retry = r; i = 0; picked = null; wrong = emptyList() }

    /** 보기 고르기. 이미 골랐으면 null, 아니면 정답 여부 */
    fun pick(choice: String): Boolean? {
        val q = question ?: return null
        if (picked != null) return null
        picked = choice
        return (choice == q.answer).also { if (!it) wrong = wrong + q }
    }

    fun next() { picked = null; i += 1 }
}
