package com.blink.randomcall.billing

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class SubscriptionPack(
    val title: String,
    val priceInr: Int,
    val matches: Int,
    val description: String
) {
    Preference(
        title = "Choice matches",
        priceInr = 99,
        matches = 10,
        description = "10 matches with people you’re interested in"
    ),
    HideVideo(
        title = "Hide video",
        priceInr = 199,
        matches = 10,
        description = "Turn your camera off for 10 matches"
    )
}

data class SubscriptionBalances(
    val preferenceCredits: Int = 0,
    val hideVideoCredits: Int = 0
)

/**
 * Local credit wallet. Demo purchases grant credits immediately;
 * swap [purchase] with Play Billing / Razorpay for production.
 */
class SubscriptionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _balances = MutableStateFlow(readBalances())
    val balances: StateFlow<SubscriptionBalances> = _balances.asStateFlow()

    fun purchase(pack: SubscriptionPack) {
        when (pack) {
            SubscriptionPack.Preference -> {
                val next = prefs.getInt(KEY_PREFERENCE, 0) + pack.matches
                prefs.edit().putInt(KEY_PREFERENCE, next).apply()
            }
            SubscriptionPack.HideVideo -> {
                val next = prefs.getInt(KEY_HIDE, 0) + pack.matches
                prefs.edit().putInt(KEY_HIDE, next).apply()
            }
        }
        _balances.value = readBalances()
    }

    fun canUsePreferenceFilter(): Boolean = _balances.value.preferenceCredits > 0

    fun canHideVideo(): Boolean = _balances.value.hideVideoCredits > 0

    fun consumePreferenceCredit(): Boolean {
        val current = prefs.getInt(KEY_PREFERENCE, 0)
        if (current <= 0) return false
        prefs.edit().putInt(KEY_PREFERENCE, current - 1).apply()
        _balances.update { it.copy(preferenceCredits = current - 1) }
        return true
    }

    fun consumeHideVideoCredit(): Boolean {
        val current = prefs.getInt(KEY_HIDE, 0)
        if (current <= 0) return false
        prefs.edit().putInt(KEY_HIDE, current - 1).apply()
        _balances.update { it.copy(hideVideoCredits = current - 1) }
        return true
    }

    private fun readBalances() = SubscriptionBalances(
        preferenceCredits = prefs.getInt(KEY_PREFERENCE, 0),
        hideVideoCredits = prefs.getInt(KEY_HIDE, 0)
    )

    companion object {
        private const val PREFS = "blink_subscriptions"
        private const val KEY_PREFERENCE = "preference_credits"
        private const val KEY_HIDE = "hide_video_credits"
    }
}
