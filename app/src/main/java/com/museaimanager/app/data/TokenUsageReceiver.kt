package com.museaimanager.app.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Runs in the main app process so isolated WebView processes (`:acc1`..`:acc6`)
 * can safely persist detected token usage into EncryptedSharedPreferences.
 */
class TokenUsageReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_UPDATE_TOKEN_USAGE) return
        val slotIndex = intent.getIntExtra(EXTRA_SLOT_INDEX, -1)
        val usage = intent.getStringExtra(EXTRA_TOKEN_USAGE).orEmpty()
        if (slotIndex in 1..MuseAccount.MAX_SLOTS && usage.isNotBlank()) {
            AccountRepository(context).updateTokenUsage(slotIndex, usage)
        }
    }

    companion object {
        const val ACTION_UPDATE_TOKEN_USAGE = "com.museaimanager.app.ACTION_UPDATE_TOKEN_USAGE"
        const val EXTRA_SLOT_INDEX = "extra_slot_index"
        const val EXTRA_TOKEN_USAGE = "extra_token_usage"
    }
}
