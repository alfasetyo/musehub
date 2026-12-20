package com.museaimanager.app.data

import org.json.JSONObject
import java.io.Serializable

/**
 * Represents one isolated Muse.ai account slot.
 * Each [slotIndex] (1..6) maps to a dedicated Android WebView process & cookie directory.
 */
data class MuseAccount(
    val slotIndex: Int,
    val label: String,
    val email: String = "",
    val notes: String = "",
    val apiKey: String = "",
    val startUrl: String = DEFAULT_MUSE_URL,
    val accentColorHex: String = DEFAULT_COLORS[(slotIndex - 1).coerceIn(0, DEFAULT_COLORS.lastIndex)],
    val lastOpenedAt: Long = 0L,
    val tokenUsage: String = "",
    val tokenUpdatedAt: Long = 0L,
    val weeklyRemainingPercent: Int = -1,
    val weeklyResetInfo: String = "",
    val extraTokenRemainingPercent: Int = -1
) : Serializable {

    fun toJson(): JSONObject = JSONObject().apply {
        put("slotIndex", slotIndex)
        put("label", label)
        put("email", email)
        put("notes", notes)
        put("apiKey", apiKey)
        put("startUrl", startUrl)
        put("accentColorHex", accentColorHex)
        put("lastOpenedAt", lastOpenedAt)
        put("tokenUsage", tokenUsage)
        put("tokenUpdatedAt", tokenUpdatedAt)
        put("weeklyRemainingPercent", weeklyRemainingPercent)
        put("weeklyResetInfo", weeklyResetInfo)
        put("extraTokenRemainingPercent", extraTokenRemainingPercent)
    }

    companion object {
        const val MAX_SLOTS = 6
        const val DEFAULT_MUSE_URL = "https://muse.ai"

        val DEFAULT_COLORS = listOf(
            "#6366F1", // Indigo
            "#10B981", // Emerald
            "#F59E0B", // Amber
            "#EC4899", // Pink
            "#3B82F6", // Blue
            "#8B5CF6"  // Violet
        )

        fun fromJson(obj: JSONObject): MuseAccount {
            val slot = obj.optInt("slotIndex", 1).coerceIn(1, MAX_SLOTS)
            return MuseAccount(
                slotIndex = slot,
                label = obj.optString("label", "Akun $slot"),
                email = obj.optString("email", ""),
                notes = obj.optString("notes", ""),
                apiKey = obj.optString("apiKey", ""),
                startUrl = obj.optString("startUrl", DEFAULT_MUSE_URL).ifBlank { DEFAULT_MUSE_URL },
                accentColorHex = obj.optString(
                    "accentColorHex",
                    DEFAULT_COLORS[(slot - 1).coerceIn(0, DEFAULT_COLORS.lastIndex)]
                ),
                lastOpenedAt = obj.optLong("lastOpenedAt", 0L),
                tokenUsage = obj.optString("tokenUsage", ""),
                tokenUpdatedAt = obj.optLong("tokenUpdatedAt", 0L),
                weeklyRemainingPercent = obj.optInt("weeklyRemainingPercent", -1),
                weeklyResetInfo = obj.optString("weeklyResetInfo", ""),
                extraTokenRemainingPercent = obj.optInt("extraTokenRemainingPercent", -1)
            )
        }
    }
}
