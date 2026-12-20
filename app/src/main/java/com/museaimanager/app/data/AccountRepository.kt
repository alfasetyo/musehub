package com.museaimanager.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray

/**
 * Persists Muse.ai account metadata locally using EncryptedSharedPreferences.
 * Only accessed from the main process to avoid cross-process SharedPreferences races.
 */
class AccountRepository(context: Context) {

    private val prefs: SharedPreferences = createPreferences(context.applicationContext)

    private fun createPreferences(appContext: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_FILE_ENCRYPTED,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback only if hardware keystore is unavailable on a custom ROM
            appContext.getSharedPreferences(PREFS_FILE_FALLBACK, Context.MODE_PRIVATE)
        }
    }

    fun getAccounts(): List<MuseAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS_JSON, null)
        if (raw.isNullOrBlank()) {
            val defaults = createDefaultFourAccounts()
            saveAccounts(defaults)
            return defaults
        }

        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<MuseAccount>()
            for (i in 0 until arr.length()) {
                list.add(MuseAccount.fromJson(arr.getJSONObject(i)))
            }
            list.sortedBy { it.slotIndex }
        } catch (_: Exception) {
            val defaults = createDefaultFourAccounts()
            saveAccounts(defaults)
            defaults
        }
    }

    fun saveAccount(account: MuseAccount) {
        val current = getAccounts().toMutableList()
        val idx = current.indexOfFirst { it.slotIndex == account.slotIndex }
        if (idx >= 0) {
            current[idx] = account
        } else {
            current.add(account)
        }
        saveAccounts(current.sortedBy { it.slotIndex })
    }

    fun addNextSlot(label: String, email: String, notes: String, apiKey: String, startUrl: String): MuseAccount? {
        val current = getAccounts()
        val usedSlots = current.map { it.slotIndex }.toSet()
        val freeSlot = (1..MuseAccount.MAX_SLOTS).firstOrNull { it !in usedSlots } ?: return null
        val newAccount = MuseAccount(
            slotIndex = freeSlot,
            label = label.ifBlank { "Akun $freeSlot" },
            email = email.trim(),
            notes = notes.trim(),
            apiKey = apiKey.trim(),
            startUrl = startUrl.trim().ifBlank { MuseAccount.DEFAULT_MUSE_URL }
        )
        saveAccount(newAccount)
        return newAccount
    }

    fun deleteSlot(slotIndex: Int) {
        val updated = getAccounts().filterNot { it.slotIndex == slotIndex }
        saveAccounts(updated)
    }

    fun markOpened(slotIndex: Int) {
        val current = getAccounts().toMutableList()
        val idx = current.indexOfFirst { it.slotIndex == slotIndex }
        if (idx >= 0) {
            current[idx] = current[idx].copy(lastOpenedAt = System.currentTimeMillis())
            saveAccounts(current)
        }
    }

    fun updateTokenUsage(
        slotIndex: Int,
        tokenUsage: String,
        weeklyRemainingPercent: Int = -1,
        weeklyResetInfo: String = "",
        extraTokenRemainingPercent: Int = -1
    ) {
        val cleaned = tokenUsage.trim()
        if (cleaned.isBlank() && weeklyRemainingPercent < 0) return
        val current = getAccounts().toMutableList()
        val idx = current.indexOfFirst { it.slotIndex == slotIndex }
        if (idx >= 0) {
            val prev = current[idx]
            current[idx] = prev.copy(
                tokenUsage = if (cleaned.isNotBlank()) cleaned else prev.tokenUsage,
                tokenUpdatedAt = System.currentTimeMillis(),
                weeklyRemainingPercent = if (weeklyRemainingPercent in 0..100) weeklyRemainingPercent else prev.weeklyRemainingPercent,
                weeklyResetInfo = weeklyResetInfo.ifBlank { prev.weeklyResetInfo },
                extraTokenRemainingPercent = if (extraTokenRemainingPercent in 0..100) extraTokenRemainingPercent else prev.extraTokenRemainingPercent
            )
            saveAccounts(current)
        }
    }

    private fun saveAccounts(accounts: List<MuseAccount>) {
        val arr = JSONArray()
        accounts.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_ACCOUNTS_JSON, arr.toString()).apply()
    }

    private fun createDefaultFourAccounts(): List<MuseAccount> =
        (1..4).map { slot ->
            MuseAccount(
                slotIndex = slot,
                label = "Akun Muse $slot",
                notes = "Tap Buka untuk login & simpan sesi terpisah"
            )
        }

    companion object {
        private const val PREFS_FILE_ENCRYPTED = "muse_accounts_secure_prefs"
        private const val PREFS_FILE_FALLBACK = "muse_accounts_prefs"
        private const val KEY_ACCOUNTS_JSON = "accounts_json"
    }
}
