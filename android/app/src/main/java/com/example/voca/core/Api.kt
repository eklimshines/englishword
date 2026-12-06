package com.example.voca.core

import com.example.voca.BuildConfig
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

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
