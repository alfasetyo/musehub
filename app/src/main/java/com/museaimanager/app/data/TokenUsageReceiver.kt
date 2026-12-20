package com.museaimanager.app.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Runs in the main app process so isolated WebView processes (`:acc1`..`:acc6`)
 * can safely persist detected token & weekly usage into EncryptedSharedPreferences.
 */
class TokenUsageReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_UPDATE_TOKEN_USAGE) return
        val slotIndex = intent.getIntExtra(EXTRA_SLOT_INDEX, -1)
        val usage = intent.getStringExtra(EXTRA_TOKEN_USAGE).orEmpty()
        val weeklyPercent = intent.getIntExtra(EXTRA_WEEKLY_REMAINING_PERCENT, -1)
        val weeklyReset = intent.getStringExtra(EXTRA_WEEKLY_RESET_INFO).orEmpty()
        val extraPercent = intent.getIntExtra(EXTRA_EXTRA_REMAINING_PERCENT, -1)
        if (slotIndex in 1..MuseAccount.MAX_SLOTS && (usage.isNotBlank() || weeklyPercent >= 0)) {
            AccountRepository(context).updateTokenUsage(
                slotIndex = slotIndex,
                tokenUsage = usage,
                weeklyRemainingPercent = weeklyPercent,
                weeklyResetInfo = weeklyReset,
                extraTokenRemainingPercent = extraPercent
            )
        }
    }

    companion object {
        const val ACTION_UPDATE_TOKEN_USAGE = "com.museaimanager.app.ACTION_UPDATE_TOKEN_USAGE"
        const val EXTRA_SLOT_INDEX = "extra_slot_index"
        const val EXTRA_TOKEN_USAGE = "extra_token_usage"
        const val EXTRA_WEEKLY_REMAINING_PERCENT = "extra_weekly_remaining_percent"
        const val EXTRA_WEEKLY_RESET_INFO = "extra_weekly_reset_info"
        const val EXTRA_EXTRA_REMAINING_PERCENT = "extra_extra_remaining_percent"
    }
}
