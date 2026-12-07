package com.example.pocketenglish.ui.practice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pocketenglish.model.PhraseCategory
import com.example.pocketenglish.tts.TtsStatus
import com.example.pocketenglish.ui.common.ComingSoonScreen
import com.example.pocketenglish.ui.common.DockAction
import com.example.pocketenglish.ui.common.VoiceDock
import com.example.pocketenglish.ui.common.icon
import com.example.pocketenglish.ui.listening.HearingError
import com.example.pocketenglish.ui.listening.HearingState
import com.example.pocketenglish.ui.theme.english

private const val TTS_ERROR_MESSAGE = "音声を再生できません。英語の音声データを確認してください"

/**
 * 「練習」タブ。内蔵フレーズを使って、リスニング（聞いて意味を取る）と
 * スピーキング（言ってみて音声認識で確かめる）を切り替えて練習する。
 */
@Composable
fun PracticeScreen(
    showMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PracticeViewModel = viewModel(factory = PracticeViewModel.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.startListening()
        } else {
            showMessage("マイクが許可されていないため、スピーキング練習の判定は使えません")
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.hearingErrors.collect { error ->
            showMessage(
                when (error) {
                    HearingError.UNAVAILABLE -> "この端末では音声認識が使えません"
                    HearingError.NO_MATCH -> "聞き取れませんでした。もう少し大きな声でどうぞ"
                    HearingError.NETWORK -> "音声認識に接続できません。電波を確認してください"
                    HearingError.PERMISSION -> "マイクの許可が必要です"
                    HearingError.OTHER -> "聞き取りに失敗しました。もう一度お試しください"
                },
            )
        }
    }

    // 別タブに移ったり、アプリを閉じたりしたら音とマイクを止める
    DisposableEffect(viewModel) { onDispose { viewModel.onScreenHidden() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onScreenHidden() }

    val onPlay = { if (!viewModel.togglePlay()) showMessage(TTS_ERROR_MESSAGE) }

    Column(modifier = modifier.fillMaxSize()) {
        Header(state = state, onToggleShuffle = viewModel::toggleShuffle)
        ModeSwitch(mode = state.mode, onSelect = viewModel::setMode)
        CategoryChips(selected = state.category, onSelect = viewModel::setCategory)

        if (!state.modeEnabled) {
            // 将来の有料機能用。いまは FeatureGate がすべて許可するので表示されない
            ComingSoonScreen(
                title = "${state.mode.label}練習",
                description = "この練習は有料プランで使えます",
                icon = Icons.Filled.Lock,
                modifier = Modifier.weight(1f),
            )
            return@Column
        }

        if (state.ttsStatus is TtsStatus.Unavailable) {
            Banner(TTS_ERROR_MESSAGE)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DisplayOptions(
                state = state,
                onToggleHideEnglish = viewModel::toggleHideEnglish,
                onToggleHideJapanese = viewModel::toggleHideJapanese,
            )
            SpeedSelector(speed = state.speed, onSelect = viewModel::setSpeed)
            PhraseCard(state = state, onToggleReveal = viewModel::toggleReveal)
            if (state.mode == PracticeMode.SPEAKING) {
                state.score?.let { ScoreCard(it) }
            }
        }

        when (state.mode) {
            PracticeMode.LISTENING -> VoiceDock(
                isListening = false,
                micIcon = if (state.isSpeaking) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                micContentDescription = if (state.isSpeaking) "再生を止める" else "英語を再生",
                onMicClick = onPlay,
                caption = if (state.isSpeaking) "再生中…" else "聞いて意味を考えよう。◀ ▶ で前後のフレーズへ",
                micEnabled = state.phrase != null,
                leading = DockAction(Icons.Filled.SkipPrevious, "前のフレーズ", viewModel::previous),
                trailing = DockAction(Icons.Filled.SkipNext, "次のフレーズ", viewModel::next),
            )
            PracticeMode.SPEAKING -> {
                val listening = state.hearing as? HearingState.Listening
                VoiceDock(
                    isListening = listening != null,
                    micIcon = if (listening != null) Icons.Filled.Stop else Icons.Filled.Mic,
                    micContentDescription = if (listening != null) "聞き取りを終える" else "英語で言ってみる",
                    onMicClick = {
                        when {
                            listening != null -> viewModel.stopListening()
                            !viewModel.isSpeechAvailable -> showMessage("この端末では音声認識が使えません")
                            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED -> viewModel.startListening()
                            else -> permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    caption = when {
                        listening == null -> "マイクを押して、英語で言ってみよう"
                        listening.partial.isEmpty() -> "聞いています…言い終わったら ■ を押してください"
                        else -> listening.partial
                    },
                    micEnabled = state.phrase != null,
                    leading = DockAction(
                        icon = if (state.isSpeaking) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (state.isSpeaking) "再生を止める" else "お手本を聞く",
                        onClick = onPlay,
                        selected = state.isSpeaking,
                    ),
                    trailing = DockAction(Icons.Filled.SkipNext, "次のフレーズ", viewModel::next),
                )
            }
        }
    }
}

@Composable
private fun Header(state: PracticeUiState, onToggleShuffle: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "練習", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = if (state.mode == PracticeMode.LISTENING) {
                    "フレーズを聞いて、意味を取る練習"
                } else {
                    "日本語を見て、英語で言ってみる練習"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconToggleButton(checked = state.shuffled, onCheckedChange = { onToggleShuffle() }) {
            Icon(
                Icons.Filled.Shuffle,
                contentDescription = if (state.shuffled) "順番どおりに戻す" else "シャッフル",
                tint = if (state.shuffled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSwitch(mode: PracticeMode, onSelect: (PracticeMode) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        PracticeMode.entries.forEachIndexed { index, m ->
            SegmentedButton(
                selected = mode == m,
                onClick = { onSelect(m) },
                shape = SegmentedButtonDefaults.itemShape(index, PracticeMode.entries.size),
                icon = {
                    Icon(
                        if (m == PracticeMode.LISTENING) Icons.AutoMirrored.Filled.VolumeUp else Icons.Filled.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                label = { Text(m.label) },
            )
        }
    }
}

@Composable
private fun CategoryChips(selected: PhraseCategory?, onSelect: (PhraseCategory?) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 4.dp),
    ) {
        item {
            FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("すべて") })
        }
        items(PhraseCategory.entries) { category ->
            FilterChip(
                selected = selected == category,
                onClick = { onSelect(category) },
                label = { Text(category.labelJa) },
                leadingIcon = { Icon(category.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
            )
        }
    }
}

@Composable
private fun DisplayOptions(
    state: PracticeUiState,
    onToggleHideEnglish: () -> Unit,
    onToggleHideJapanese: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val hideEnglish = if (state.mode == PracticeMode.LISTENING) state.hideEnglish else state.speakingHideEnglish
        HideChip(label = "英語を隠す", selected = hideEnglish, onClick = onToggleHideEnglish)
        if (state.mode == PracticeMode.LISTENING) {
            HideChip(label = "日本語を隠す", selected = state.hideJapanese, onClick = onToggleHideJapanese)
        }
    }
}

@Composable
private fun HideChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = {
            Icon(
                if (selected) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedSelector(speed: PracticeSpeed, onSelect: (PracticeSpeed) -> Unit) {
    Column {
        Text(
            "読み上げの速さ",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            PracticeSpeed.entries.forEachIndexed { index, s ->
                SegmentedButton(
                    selected = speed == s,
                    onClick = { onSelect(s) },
                    shape = SegmentedButtonDefaults.itemShape(index, PracticeSpeed.entries.size),
                    label = { Text(s.label) },
                )
            }
        }
    }
}

@Composable
private fun PhraseCard(state: PracticeUiState, onToggleReveal: () -> Unit) {
    val phrase = state.phrase ?: return
    val colors = MaterialTheme.colorScheme
    val hasHidden = if (state.mode == PracticeMode.LISTENING) {
        state.hideEnglish || state.hideJapanese
    } else {
        state.speakingHideEnglish
    }

    Surface(
        color = if (state.isSpeaking) colors.primaryContainer else colors.surface,
        contentColor = if (state.isSpeaking) colors.onPrimaryContainer else colors.onSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            if (state.isSpeaking) 2.dp else 1.dp,
            if (state.isSpeaking) colors.primary else colors.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(phrase.category.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    phrase.category.labelJa,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${state.position} / ${state.total}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))

            if (state.mode == PracticeMode.SPEAKING) {
                // スピーキングは日本語がお題。英語はお手本として下に添える
                Text(phrase.japanese, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                HiddenOr(show = state.showEnglish, label = "英語を見る", onReveal = onToggleReveal) {
                    Text(phrase.english, style = MaterialTheme.typography.titleLarge.english(), color = colors.onSurfaceVariant)
                }
            } else {
                HiddenOr(show = state.showEnglish, label = "英語を見る", onReveal = onToggleReveal) {
                    Text(phrase.english, style = MaterialTheme.typography.headlineSmall.english())
                }
                Spacer(Modifier.height(8.dp))
                HiddenOr(show = state.showJapanese, label = "日本語を見る", onReveal = onToggleReveal) {
                    Text(phrase.japanese, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                }
            }

            phrase.note?.let { note ->
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = colors.tertiaryContainer,
                    contentColor = colors.onTertiaryContainer,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            if (hasHidden && state.revealed) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "もう一度隠す",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.primary,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onToggleReveal)
                        .padding(vertical = 6.dp),
                )
            }
        }
    }
}

/** 隠しているときは「タップで表示」の枠を、見せるときは中身を出す。 */
@Composable
private fun HiddenOr(show: Boolean, label: String, onReveal: () -> Unit, content: @Composable () -> Unit) {
    if (show) {
        content()
        return
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onReveal),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(vertical = 14.dp),
        ) {
            Icon(Icons.Filled.Visibility, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = colors.primary)
        }
    }
}

/** スピーキングの判定結果。言えなかった単語を赤い下線で示す。 */
@Composable
private fun ScoreCard(score: SpeechScore) {
    val colors = MaterialTheme.colorScheme
    val (title, container, content) = when {
        score.percent == 100 -> Triple("完璧！ 全部言えました", colors.secondaryContainer, colors.onSecondaryContainer)
        score.percent >= 70 -> Triple("おしい！ あと少し", colors.tertiaryContainer, colors.onTertiaryContainer)
        else -> Triple("もう一度言ってみよう", colors.errorContainer, colors.onErrorContainer)
    }
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("${score.percent}%", style = MaterialTheme.typography.titleLarge.english())
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = buildAnnotatedString {
                    score.words.forEachIndexed { i, w ->
                        if (i > 0) append(' ')
                        if (w.said) {
                            append(w.word)
                        } else {
                            withStyle(SpanStyle(color = colors.error, textDecoration = TextDecoration.Underline)) {
                                append(w.word)
                            }
                        }
                    }
                },
                style = MaterialTheme.typography.titleMedium.english(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "聞き取った英語：${score.heard}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (score.percent < 100) {
                Text(
                    "下線の単語が聞き取れませんでした。お手本を聞いてもう一度どうぞ",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Start,
                )
            }
        }
    }
}

@Composable
private fun Banner(message: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.errorContainer,
        contentColor = colors.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
            Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
