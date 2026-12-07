package com.example.pocketenglish.ui.practice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.pocketenglish.ui.listening.HearingError
import com.example.pocketenglish.ui.listening.HearingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * スピーキング練習用の聞き取り。
 *
 * Android 標準の SpeechRecognizer は、話し始めが遅れたり途中で少し間が空いたりすると
 * 言い終わる前に打ち切ってしまう。練習では最後まで言ってから判定したいので、
 * 打ち切られたら自動で聞き直し、聞き取れた分をつなげていく。次のどれかで終わる。
 * - ユーザーが ■ を押した（いま話している分を確定させてから判定）
 * - [isComplete] がお手本を全部言えたと判断した
 * - 何か聞き取れた後、しばらく黙っていた（認識エンジンの無音タイムアウト）
 * - [MAX_SESSION_MS] を超えた
 *
 * SpeechRecognizer はメインスレッドからのみ操作すること（ViewModel から呼ぶ前提）。
 */
class PracticeSpeechInput(
    context: Context,
    private val isComplete: (String) -> Boolean,
    private val deliverResult: (String) -> Unit,
    private val deliverError: (HearingError) -> Unit,
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    private val _state = MutableStateFlow<HearingState>(HearingState.Idle)
    val state: StateFlow<HearingState> = _state.asStateFlow()

    val isAvailable: Boolean get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    /** 確定した分（打ち切られるたびに足していく）。 */
    private var heard = ""

    /** 今回の区切りで聞き取り中の途中経過。 */
    private var partial = ""
    private var active = false
    private var finishRequested = false
    private var startedAt = 0L

    fun start() {
        if (!isAvailable) {
            deliverError(HearingError.UNAVAILABLE)
            return
        }
        handler.removeCallbacksAndMessages(null)
        heard = ""
        partial = ""
        active = true
        finishRequested = false
        startedAt = SystemClock.elapsedRealtime()
        _state.value = HearingState.Listening()
        listenOnce()
    }

    /** ■ が押された：いま話している分を確定させてから判定する。 */
    fun finish() {
        if (!active) return
        finishRequested = true
        if (partial.isNotBlank()) {
            // 確定結果は onResults で届く。届かない端末のために少し待って打ち切る
            recognizer?.stopListening()
            handler.postDelayed({ if (active) complete() }, FINISH_GRACE_MS)
        } else {
            complete()
        }
    }

    fun cancel() {
        handler.removeCallbacksAndMessages(null)
        active = false
        recognizer?.cancel()
        _state.value = HearingState.Idle
    }

    fun destroy() {
        cancel()
        recognizer?.destroy()
        recognizer = null
    }

    private fun listenOnce() {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(appContext).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // 言葉の間の短い沈黙で打ち切らないよう長めに待つ（守らないエンジンもあるので、聞き直しでも補う）
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 4_000L)
        }
        partial = ""
        r.cancel()
        r.startListening(intent)
    }

    /** 1区切りが終わった。続けて聞くか、ここで判定するかを決める。 */
    private fun onSegmentEnd(text: String?, silent: Boolean) {
        if (!active) return
        if (!text.isNullOrBlank()) heard = join(heard, text)
        partial = ""
        publish()

        val timedOut = SystemClock.elapsedRealtime() - startedAt > MAX_SESSION_MS
        val saidSomething = heard.isNotBlank()
        when {
            finishRequested || timedOut -> complete()
            saidSomething && isComplete(heard) -> complete()
            // 何か言った後に黙っていたら、言い終わったとみなす
            saidSomething && silent -> complete()
            else -> handler.postDelayed({ if (active) listenOnce() }, RESTART_DELAY_MS)
        }
    }

    private fun complete() {
        handler.removeCallbacksAndMessages(null)
        val text = join(heard, partial)
        active = false
        recognizer?.cancel()
        _state.value = HearingState.Idle
        if (text.isBlank()) deliverError(HearingError.NO_MATCH) else deliverResult(text)
    }

    private fun publish() {
        if (active) _state.value = HearingState.Listening(join(heard, partial))
    }

    private fun join(a: String, b: String): String = listOf(a, b).filter { it.isNotBlank() }.joinToString(" ")

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults.firstResult() ?: return
            if (!active) return
            partial = text
            publish()
        }

        override fun onResults(results: Bundle?) {
            onSegmentEnd(results.firstResult() ?: partial, silent = false)
        }

        override fun onError(error: Int) {
            if (!active) return
            when (error) {
                // 何も聞こえないまま区切られた：まだ話していなければ聞き直す
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> onSegmentEnd(partial, silent = partial.isBlank())
                // 聞き直しが早すぎてエンジンが混み合っただけ
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT ->
                    if (SystemClock.elapsedRealtime() - startedAt > MAX_SESSION_MS) {
                        complete()
                    } else {
                        handler.postDelayed({ if (active) listenOnce() }, BUSY_RETRY_MS)
                    }
                else -> {
                    val text = join(heard, partial)
                    active = false
                    _state.value = HearingState.Idle
                    if (text.isNotBlank()) {
                        deliverResult(text)
                    } else {
                        deliverError(
                            when (error) {
                                SpeechRecognizer.ERROR_NETWORK,
                                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                                SpeechRecognizer.ERROR_SERVER -> HearingError.NETWORK
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> HearingError.PERMISSION
                                else -> HearingError.OTHER
                            },
                        )
                    }
                }
            }
        }
    }

    private fun Bundle?.firstResult(): String? =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()

    private companion object {
        const val MAX_SESSION_MS = 30_000L
        const val RESTART_DELAY_MS = 150L
        const val BUSY_RETRY_MS = 300L
        const val FINISH_GRACE_MS = 1_500L
    }
}
