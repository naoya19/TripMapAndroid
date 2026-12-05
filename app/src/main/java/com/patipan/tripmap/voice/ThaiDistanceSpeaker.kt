package com.patipan.tripmap.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import com.patipan.tripmap.tracking.VoiceMode
import kotlin.math.pow

class ThaiDistanceSpeaker(
    context: Context,
    private val onStatus: (String) -> Unit = {}
) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private val audio = appContext.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs).build()
    private var tts = TextToSpeech(appContext, this)
    @Volatile private var ready = false
    @Volatile private var pendingText: String? = null
    private var mode = VoiceMode.THAI
    private var retries = 0

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            ready = false
            onStatus("เปิดระบบเสียงไม่ได้")
            return
        }
        tts.setAudioAttributes(attrs)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { audio.abandonAudioFocusRequest(focusRequest) }
            @Deprecated("API < 21") override fun onError(utteranceId: String?) { audio.abandonAudioFocusRequest(focusRequest); recover() }
            override fun onError(utteranceId: String?, errorCode: Int) { audio.abandonAudioFocusRequest(focusRequest); recover() }
        })
        tts.setSpeechRate(0.90f)
        applyMode()
        pendingText?.let { pendingText = null; speakNow(it) }
    }

    /** ตั้งภาษา + เลือกเสียงที่ติดตั้งในเครื่องและไม่ต้องใช้เน็ต (เสียงออนไลน์จะเงียบเมื่อสัญญาณหาย) */
    private fun applyMode() {
        if (mode == VoiceMode.OFF) { onStatus("ปิดเสียง"); return }
        val locale = localeFor(mode)
        val result = tts.setLanguage(locale)
        ready = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        val name = if (mode == VoiceMode.THAI) "ภาษาไทย" else "ภาษาอังกฤษ"
        if (!ready) { onStatus("ไม่พบเสียง$name กรุณาติดตั้ง Speech Services by Google"); return }
        val candidates = try { tts.voices?.filter { it.locale.language == locale.language } } catch (_: Exception) { null } ?: emptyList()
        (candidates.firstOrNull { it.isOffline() } ?: candidates.firstOrNull())?.let { tts.voice = it }
        onStatus("เสียง$name พร้อม")
    }

    private fun Voice.isOffline() =
        !isNetworkConnectionRequired && !features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)

    /** เครื่องยนต์ TTS ล้ม (HyperOS มักฆ่า service ตอนประหยัดแบตฯ) → สร้างใหม่ แล้วพูดซ้ำข้อความล่าสุด */
    private fun recover(text: String? = null) {
        if (text != null) pendingText = text
        if (retries >= 3) { onStatus("เสียงขัดข้อง — ลองเปิดแอปใหม่"); return }
        retries++
        ready = false
        try { tts.shutdown() } catch (_: Exception) {}
        tts = TextToSpeech(appContext, this)
        onStatus("กำลังเปิดระบบเสียงใหม่")
    }

    fun setMode(newMode: VoiceMode) {
        mode = newMode
        retries = 0
        applyMode()
    }

    fun speakChainage(meters: Int): String {
        if (mode == VoiceMode.OFF) return ""
        val km = meters / 1000
        val remainder = meters % 1000
        val text = chainageSpeech(meters, mode == VoiceMode.THAI)
        if (ready) speakNow(text) else {
            pendingText = text
            onStatus("กำลังโหลดเสียง")
        }
        return text
    }

    private fun speakNow(text: String) {
        audio.requestAudioFocus(focusRequest)
        val rc = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "trip-distance-${System.currentTimeMillis()}")
        if (rc != TextToSpeech.SUCCESS) {
            audio.abandonAudioFocusRequest(focusRequest)
            recover(text)
        } else retries = 0
    }

    fun shutdown() {
        audio.abandonAudioFocusRequest(focusRequest)
        tts.shutdown()
    }

    private fun localeFor(value: VoiceMode) = if (value == VoiceMode.ENGLISH) Locale.US else Locale("th", "TH")
}

/** ข้อความพูดเลข กม. — ไม่พูดคำว่า "กิโลเมตร/เมตร" พูดแต่เลข: 0+100 → "ศูนย์ หนึ่งร้อย", 2+000 → "สอง" */
internal fun chainageSpeech(meters: Int, thai: Boolean): String {
    val km = meters / 1000
    val rest = meters % 1000
    return if (thai) {
        if (rest == 0) ThaiDistanceWords.number(km) else "${ThaiDistanceWords.number(km)} ${ThaiDistanceWords.number(rest)}"
    } else {
        if (rest == 0) "$km" else "$km $rest"
    }
}

object ThaiDistanceWords {
    private val digits = arrayOf("ศูนย์", "หนึ่ง", "สอง", "สาม", "สี่", "ห้า", "หก", "เจ็ด", "แปด", "เก้า")
    private val units = arrayOf("", "สิบ", "ร้อย", "พัน", "หมื่น", "แสน")

    fun number(value: Int): String {
        require(value >= 0)
        if (value == 0) return digits[0]
        if (value >= 1_000_000) {
            val high = value / 1_000_000
            val low = value % 1_000_000
            return number(high) + "ล้าน" + if (low == 0) "" else numberBelowMillion(low)
        }
        return numberBelowMillion(value)
    }

    private fun numberBelowMillion(value: Int): String {
        val text = StringBuilder()
        for (position in 5 downTo 0) {
            val power = 10.0.pow(position).toInt()
            val digit = (value / power) % 10
            if (digit == 0) continue
            when (position) {
                1 -> text.append(if (digit == 1) "" else if (digit == 2) "ยี่" else digits[digit]).append("สิบ")
                0 -> text.append(if (digit == 1 && value >= 10) "เอ็ด" else digits[digit])
                else -> text.append(digits[digit]).append(units[position])
            }
        }
        return text.toString()
    }
}
