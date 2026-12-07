package com.example.pocketenglish.feature

/** 有料化を見込んで、利用できるかどうかを切り替えられるようにしておく機能。 */
enum class Feature {
    LISTENING_PRACTICE,
    SPEAKING_PRACTICE,
}

/**
 * 機能ごとの利用可否を判定する入口。画面はこれだけを見て、課金の仕組みは知らなくてよいようにする。
 * いまは課金を入れていないので全機能を許可する。将来 Google Play Billing を入れるときは、
 * 購入状態を見る実装に差し替える（呼び出し側は変えない）。
 */
interface FeatureGate {
    fun isEnabled(feature: Feature): Boolean
}

/** 現在の実装：すべて無料で使える。 */
object AllowAllFeatureGate : FeatureGate {
    override fun isEnabled(feature: Feature): Boolean = true
}
