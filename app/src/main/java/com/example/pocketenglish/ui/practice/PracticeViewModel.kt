package com.example.pocketenglish.ui.practice

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.pocketenglish.PocketEnglishApp
import com.example.pocketenglish.data.PhraseData
import com.example.pocketenglish.feature.Feature
import com.example.pocketenglish.feature.FeatureGate
import com.example.pocketenglish.model.Phrase
import com.example.pocketenglish.model.PhraseCategory
import com.example.pocketenglish.tts.TtsManager
import com.example.pocketenglish.tts.TtsStatus
import com.example.pocketenglish.ui.listening.HearingError
import com.example.pocketenglish.ui.listening.HearingState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

enum class PracticeMode(val label: String, val feature: Feature) {
    LISTENING("リスニング", Feature.LISTENING_PRACTICE),
    SPEAKING("スピーキング", Feature.SPEAKING_PRACTICE),
}

/** 読み上げの速さ。rate は TextToSpeech の setSpeechRate に渡す値。 */
enum class PracticeSpeed(val label: String, val rate: Float) {
    SLOW("ゆっくり", 0.65f),
    NORMAL("ふつう", 0.95f),
    FAST("速め", 1.25f),
}

/** 練習の進み具合と画面の設定。フレーズの並びは [category] と [shuffled] から決まる。 */
private data class Session(
    val mode: PracticeMode = PracticeMode.LISTENING,
    val category: PhraseCategory? = null,
    val shuffled: Boolean = false,
    val shuffleSeed: Long = 0L,
    val index: Int = 0,
    val speed: PracticeSpeed = PracticeSpeed.NORMAL,
    // リスニング：英語・日本語それぞれ隠せる。revealed はいまのフレーズだけ一時的に見せている状態
    val hideEnglish: Boolean = false,
    val hideJapanese: Boolean = false,
    // スピーキング：日本語を見て英語を思い出す練習用
    val speakingHideEnglish: Boolean = false,
    val revealed: Boolean = false,
    val score: SpeechScore? = null,
)

data class PracticeUiState(
    val mode: PracticeMode = PracticeMode.LISTENING,
    val modeEnabled: Boolean = true,
    val category: PhraseCategory? = null,
    val shuffled: Boolean = false,
    val phrase: Phrase? = null,
    val position: Int = 0,
    val total: Int = 0,
    val speed: PracticeSpeed = PracticeSpeed.NORMAL,
    val hideEnglish: Boolean = false,
    val hideJapanese: Boolean = false,
    val speakingHideEnglish: Boolean = false,
    val revealed: Boolean = false,
    val score: SpeechScore? = null,
    val hearing: HearingState = HearingState.Idle,
    val isSpeaking: Boolean = false,
    val ttsStatus: TtsStatus = TtsStatus.Initializing,
) {
    /** いまのフレーズで英文を見せるか（隠していても「見る」を押したら見せる）。 */
    val showEnglish: Boolean
        get() = revealed || !(if (mode == PracticeMode.LISTENING) hideEnglish else speakingHideEnglish)
    val showJapanese: Boolean
        get() = revealed || mode == PracticeMode.SPEAKING || !hideJapanese
}

class PracticeViewModel(
    context: Context,
    private val tts: TtsManager,
    private val featureGate: FeatureGate,
) : ViewModel() {

    private val session = MutableStateFlow(Session())

    private val _hearingErrors = Channel<HearingError>(Channel.CONFLATED)

    /** 聞き取りの失敗（スナックバーで1回だけ知らせる）。 */
    val hearingErrors: Flow<HearingError> = _hearingErrors.receiveAsFlow()

    private val speechInput = PracticeSpeechInput(
        context = context,
        // お手本を全部言えた時点で、黙るのを待たずに判定する
        isComplete = { heard -> currentPhrase()?.let { SpeechMatcher.score(it.english, heard).percent == 100 } ?: true },
        deliverResult = { heard -> onHeard(heard) },
        deliverError = { _hearingErrors.trySend(it) },
    )

    val isSpeechAvailable: Boolean get() = speechInput.isAvailable

    val uiState: StateFlow<PracticeUiState> = combine(
        session,
        speechInput.state,
        tts.speakingId,
        tts.status,
    ) { s, hearing, speakingId, ttsStatus ->
        val deck = deckOf(s)
        val phrase = deck.getOrNull(s.index)
        PracticeUiState(
            mode = s.mode,
            modeEnabled = featureGate.isEnabled(s.mode.feature),
            category = s.category,
            shuffled = s.shuffled,
            phrase = phrase,
            position = if (deck.isEmpty()) 0 else s.index + 1,
            total = deck.size,
            speed = s.speed,
            hideEnglish = s.hideEnglish,
            hideJapanese = s.hideJapanese,
            speakingHideEnglish = s.speakingHideEnglish,
            revealed = s.revealed,
            score = s.score,
            hearing = hearing,
            isSpeaking = phrase != null && speakingId == utteranceId(phrase),
            ttsStatus = ttsStatus,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PracticeUiState(),
    )

    fun setMode(mode: PracticeMode) {
        if (session.value.mode == mode) return
        stopAll()
        session.update { it.copy(mode = mode, revealed = false, score = null) }
    }

    fun setCategory(category: PhraseCategory?) {
        stopAll()
        session.update { it.copy(category = category, index = 0, revealed = false, score = null) }
    }

    fun toggleShuffle() {
        stopAll()
        session.update {
            it.copy(
                shuffled = !it.shuffled,
                shuffleSeed = System.currentTimeMillis(),
                index = 0,
                revealed = false,
                score = null,
            )
        }
    }

    fun setSpeed(speed: PracticeSpeed) {
        session.update { it.copy(speed = speed) }
    }

    fun toggleHideEnglish() {
        session.update {
            if (it.mode == PracticeMode.LISTENING) {
                it.copy(hideEnglish = !it.hideEnglish, revealed = false)
            } else {
                it.copy(speakingHideEnglish = !it.speakingHideEnglish, revealed = false)
            }
        }
    }

    fun toggleHideJapanese() {
        session.update { it.copy(hideJapanese = !it.hideJapanese, revealed = false) }
    }

    /** 隠している文字を、いまのフレーズだけ見せる／また隠す。 */
    fun toggleReveal() {
        session.update { it.copy(revealed = !it.revealed) }
    }

    /** 次のフレーズへ。リスニングでは移った先をすぐ読み上げる。 */
    fun next() = move(+1)

    fun previous() = move(-1)

    private fun move(step: Int) {
        val size = deckOf(session.value).size
        if (size == 0) return
        stopAll()
        session.update { it.copy(index = (it.index + step).mod(size), revealed = false, score = null) }
        if (session.value.mode == PracticeMode.LISTENING) play()
    }

    /** いまのフレーズを選んだ速さで読み上げる。再生中なら止める。 */
    fun togglePlay(): Boolean {
        val s = session.value
        val phrase = deckOf(s).getOrNull(s.index) ?: return true
        if (tts.speakingId.value == utteranceId(phrase)) {
            tts.stop()
            return true
        }
        return play()
    }

    private fun play(): Boolean {
        val s = session.value
        val phrase = deckOf(s).getOrNull(s.index) ?: return true
        speechInput.cancel()
        return tts.speakAtRate(phrase.english, utteranceId(phrase), s.speed.rate)
    }

    fun startListening() {
        tts.stop()
        session.update { it.copy(score = null) }
        speechInput.start()
    }

    /** ■ が押された：言い終わったので判定する。 */
    fun stopListening() {
        speechInput.finish()
    }

    private fun currentPhrase(): Phrase? {
        val s = session.value
        return deckOf(s).getOrNull(s.index)
    }

    private fun onHeard(heard: String) {
        val phrase = currentPhrase() ?: return
        session.update { it.copy(score = SpeechMatcher.score(phrase.english, heard)) }
    }

    /** タブを離れた・アプリを閉じたときに音とマイクを止める。 */
    fun onScreenHidden() = stopAll()

    private fun stopAll() {
        speechInput.cancel()
        tts.stop()
    }

    override fun onCleared() {
        speechInput.destroy()
        tts.stop()
    }

    private fun deckOf(s: Session): List<Phrase> {
        val base = s.category?.let { c -> PhraseData.all.filter { it.category == c } } ?: PhraseData.all
        return if (s.shuffled) base.shuffled(kotlin.random.Random(s.shuffleSeed)) else base
    }

    private fun utteranceId(phrase: Phrase) = "practice_${phrase.id}"

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as PocketEnglishApp
                PracticeViewModel(
                    context = app,
                    tts = app.container.ttsManager,
                    featureGate = app.container.featureGate,
                )
            }
        }
    }
}
