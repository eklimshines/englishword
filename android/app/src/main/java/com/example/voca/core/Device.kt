package com.example.voca.core

import android.content.SharedPreferences
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.mutableStateOf
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

var tts: TextToSpeech? = null
fun speak(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null) }
fun stopSpeaking() { tts?.stop() }

lateinit var prefs: SharedPreferences

/** iOS @AppStorage 처럼 SharedPreferences 에 저장되는 Compose 상태 (Int/Boolean/String). ViewModel 에서 `var x by pref("x", 1)` */
@Suppress("UNCHECKED_CAST")
fun <T> pref(key: String, default: T): ReadWriteProperty<Any?, T> = object : ReadWriteProperty<Any?, T> {
    val s = mutableStateOf(prefs.all[key] as T? ?: default)
    override fun getValue(thisRef: Any?, property: KProperty<*>) = s.value
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        s.value = value
        prefs.edit().apply {
            when (value) { is Int -> putInt(key, value); is Boolean -> putBoolean(key, value); else -> putString(key, value.toString()) }
        }.apply()
    }
}
