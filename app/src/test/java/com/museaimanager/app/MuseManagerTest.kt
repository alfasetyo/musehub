package com.museaimanager.app

import com.museaimanager.app.data.MuseAccount
import org.junit.Assert.assertEquals
import org.junit.Test

class MuseManagerTest {

    @Test
    fun museAccount_serializesAndRestoresUsageFields() {
        val original = MuseAccount(
            slotIndex = 1,
            label = "Motion",
            email = "setyoalfa1",
            notes = "Create motion Videos Fb",
            tokenUsage = "sisa 2 M token",
            tokenUpdatedAt = 1700000000000L,
            weeklyRemainingPercent = 88,
            weeklyResetInfo = "26 Des",
            extraTokenRemainingPercent = 100
        )

        val restored = MuseAccount.fromJson(original.toJson())
        assertEquals(1, restored.slotIndex)
        assertEquals("Motion", restored.label)
        assertEquals("sisa 2 M token", restored.tokenUsage)
        assertEquals(88, restored.weeklyRemainingPercent)
        assertEquals("26 Des", restored.weeklyResetInfo)
        assertEquals(100, restored.extraTokenRemainingPercent)
    }
}
