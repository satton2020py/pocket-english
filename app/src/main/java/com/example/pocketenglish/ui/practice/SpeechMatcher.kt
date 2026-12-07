package com.example.pocketenglish.ui.practice

/** お手本の1単語と、それが言えていたかどうか。 */
data class WordMatch(val word: String, val said: Boolean)

/** 発音チェックの結果。[words] はお手本の英文を単語ごとに区切ったもの（表示用の元の綴り）。 */
data class SpeechScore(val words: List<WordMatch>, val heard: String) {
    val saidCount: Int get() = words.count { it.said }

    /** 言えた単語の割合（0〜100）。 */
    val percent: Int get() = if (words.isEmpty()) 0 else saidCount * 100 / words.size
}

/**
 * 音声認識の結果とお手本の英文を単語単位で比べる。
 * 大文字小文字・句読点・短縮形（I'm / I am）・数字（5 / five）の違いは同じものとみなす。
 * 語順も見るため、最長共通部分列（LCS）で「順番どおりに言えた単語」を拾う。
 */
object SpeechMatcher {

    fun score(target: String, heard: String): SpeechScore {
        // 表示はお手本の元の綴りのまま、比較は正規化した単語で行う
        val displayWords = target.split(Regex("\\s+")).filter { it.isNotBlank() }
        val targetKeys = displayWords.map { normalizeWord(it) }
        val heardTokens = tokens(heard)

        // お手本の1語が正規化で2語以上（I'm → i am）になることがあるので、平らにして比べる
        val flatTarget = targetKeys.flatten()
        val matchedFlat = lcsMatches(flatTarget, heardTokens)

        var pos = 0
        val words = displayWords.mapIndexed { i, word ->
            val parts = targetKeys[i]
            val said = parts.isEmpty() || parts.indices.all { matchedFlat[pos + it] }
            pos += parts.size
            WordMatch(word, said)
        }
        return SpeechScore(words, heard)
    }

    private fun tokens(text: String): List<String> =
        text.split(Regex("\\s+")).filter { it.isNotBlank() }.flatMap { normalizeWord(it) }

    /** 1語を比較用に正規化する。短縮形は展開するので複数語になることがある。 */
    internal fun normalizeWord(raw: String): List<String> {
        val word = raw.lowercase()
            .replace('’', '\'')
            .replace("-", "") // Wi-Fi → wifi
            .filter { it.isLetterOrDigit() || it == '\'' }
            .trim('\'')
        if (word.isEmpty()) return emptyList()
        val expanded = CONTRACTIONS[word] ?: expandSuffix(word)
        return expanded.map { NUMBER_WORDS[it] ?: it }
    }

    private fun expandSuffix(word: String): List<String> = when {
        word.endsWith("n't") -> listOf(word.dropLast(3), "not")
        word.endsWith("'m") -> listOf(word.dropLast(2), "am")
        word.endsWith("'re") -> listOf(word.dropLast(3), "are")
        word.endsWith("'ll") -> listOf(word.dropLast(3), "will")
        word.endsWith("'ve") -> listOf(word.dropLast(3), "have")
        word.endsWith("'d") -> listOf(word.dropLast(2), "would")
        // 's は is / has / 所有格のどれか判別できないので、's を外した形だけで比べる
        word.endsWith("'s") -> listOf(word.dropLast(2))
        else -> listOf(word.replace("'", ""))
    }

    /** a の各要素が、順番を保ったまま b に含まれていたかどうか（LCS の復元）。 */
    private fun lcsMatches(a: List<String>, b: List<String>): BooleanArray {
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) {
            for (j in b.indices.reversed()) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val matched = BooleanArray(a.size)
        var i = 0
        var j = 0
        while (i < a.size && j < b.size) {
            when {
                a[i] == b[j] -> {
                    matched[i] = true
                    i++
                    j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        return matched
    }

    private val CONTRACTIONS = mapOf(
        "can't" to listOf("can", "not"),
        "cannot" to listOf("can", "not"),
        "won't" to listOf("will", "not"),
        "shan't" to listOf("shall", "not"),
        "i'm" to listOf("i", "am"),
        "let's" to listOf("let", "us"),
    )

    private val NUMBER_WORDS = mapOf(
        "zero" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4",
        "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9",
        "ten" to "10", "eleven" to "11", "twelve" to "12", "thirteen" to "13",
        "fourteen" to "14", "fifteen" to "15", "sixteen" to "16", "seventeen" to "17",
        "eighteen" to "18", "nineteen" to "19", "twenty" to "20", "thirty" to "30",
    )
}
