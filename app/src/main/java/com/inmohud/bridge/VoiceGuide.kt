package com.inmohud.bridge

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Android 내장 TextToSpeech(한국어) 음성 안내.
 * 발화 동안만 AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK를 잡아 음악/영상 볼륨을 낮추고, 끝나면 반환한다.
 * [shutdown]은 TTS 중지·해제와 오디오 포커스 반환을 수행한다(여러 번 호출해도 안전).
 */
class VoiceGuide(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private var released = false
    private var pending: String? = null
    private var focusRequest: AudioFocusRequest? = null
    private var utteranceSeq = 0
    private val deduper = TtsDeduper()

    init {
        tts = TextToSpeech(appContext) { status -> onInit(status) }
    }

    @Synchronized
    private fun onInit(status: Int) {
        val engine = tts
        if (released || engine == null) return
        if (status != TextToSpeech.SUCCESS) {
            failed = true
            InspectorLogStore.appendSimple("TTS 초기화 실패(status=$status)")
            return
        }
        val result = engine.setLanguage(Locale.KOREAN)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            failed = true
            InspectorLogStore.appendSimple("TTS 한국어 음성 데이터가 없습니다(설정 > 음성 출력에서 설치)")
            return
        }
        engine.setAudioAttributes(audioAttributes)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
                abandonFocus()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                abandonFocus()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                abandonFocus()
            }
        })
        ready = true
        pending?.let { speakNow(it) }
        pending = null
    }

    /** 필터(중복·촘촘한 발화 차단)를 통과한 문구만 발화한다. */
    @Synchronized
    fun speak(text: String, urgent: Boolean = false, nowMs: Long = System.currentTimeMillis()) {
        if (released || failed) return
        if (!deduper.allow(text, nowMs, urgent)) return
        if (!ready) {
            pending = text
            return
        }
        speakNow(text)
    }

    private fun speakNow(text: String) {
        val engine = tts ?: return
        requestFocus()
        utteranceSeq += 1
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "inmo-guide-$utteranceSeq")
        if (result != TextToSpeech.SUCCESS) {
            abandonFocus()
        }
    }

    private fun requestFocus() {
        if (focusRequest != null) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(audioAttributes)
            .setOnAudioFocusChangeListener { }
            .build()
        focusRequest = request
        audioManager.requestAudioFocus(request)
    }

    @Synchronized
    private fun abandonFocus() {
        val request = focusRequest ?: return
        focusRequest = null
        audioManager.abandonAudioFocusRequest(request)
    }

    @Synchronized
    fun shutdown() {
        if (released) return
        released = true
        pending = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        abandonFocus()
    }
}
