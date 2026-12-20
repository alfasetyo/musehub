package com.museaimanager.app.web

import android.content.Context
import android.content.Intent
import android.webkit.WebView
import com.museaimanager.app.data.MuseAccount

/**
 * Maps each [MuseAccount.slotIndex] to its dedicated isolated-process WebActivity & SyncService.
 */
object WebSlotLauncher {

    const val EXTRA_ACCOUNT = "extra_account"
    const val EXTRA_ALL_ACCOUNTS = "extra_all_accounts"
    const val EXTRA_CLEAR_SESSION = "extra_clear_session"
    const val EXTRA_FORCE_TOKEN_SYNC = "extra_force_token_sync"

    @Volatile
    private var processSuffixConfigured = false

    @Synchronized
    fun ensureProcessWebViewSuffix(slotIndex: Int) {
        if (!processSuffixConfigured) {
            WebView.setDataDirectorySuffix(dataDirectorySuffixForSlot(slotIndex))
            processSuffixConfigured = true
        }
    }

    fun createSyncServiceIntent(context: Context, target: MuseAccount): Intent {
        val serviceClass = when (target.slotIndex) {
            1 -> Account1SyncService::class.java
            2 -> Account2SyncService::class.java
            3 -> Account3SyncService::class.java
            4 -> Account4SyncService::class.java
            5 -> Account5SyncService::class.java
            6 -> Account6SyncService::class.java
            else -> Account1SyncService::class.java
        }
        return Intent(context, serviceClass).apply {
            putExtra(EXTRA_ACCOUNT, target)
        }
    }

    fun createIntent(
        context: Context,
        target: MuseAccount,
        allAccounts: List<MuseAccount>,
        clearSession: Boolean = false,
        forceTokenSync: Boolean = false
    ): Intent {
        val activityClass = when (target.slotIndex) {
            1 -> Account1WebActivity::class.java
            2 -> Account2WebActivity::class.java
            3 -> Account3WebActivity::class.java
            4 -> Account4WebActivity::class.java
            5 -> Account5WebActivity::class.java
            6 -> Account6WebActivity::class.java
            else -> Account1WebActivity::class.java
        }
        return Intent(context, activityClass).apply {
            putExtra(EXTRA_ACCOUNT, target)
            putExtra(EXTRA_ALL_ACCOUNTS, ArrayList(allAccounts))
            putExtra(EXTRA_CLEAR_SESSION, clearSession)
            putExtra(EXTRA_FORCE_TOKEN_SYNC, forceTokenSync)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
    }

    fun dataDirectorySuffixForSlot(slotIndex: Int): String = "muse_slot_$slotIndex"
}
