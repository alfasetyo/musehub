package com.museaimanager.app

import com.museaimanager.app.data.MuseAccount
import org.junit.Assert.assertEquals
import org.junit.Test

class MuseManagerTest {

    @Test
    fun museAccount_serializesAndRestoresTokenUsage() {
        val original = MuseAccount(
            slotIndex = 2,
            label = "Dreamstime",
            email = "alias@example.com",
            notes = "Management Dreamstime",
            tokenUsage = "1,250 / 5,000 sisa",
            tokenUpdatedAt = 1700000000000L
        )

        val restored = MuseAccount.fromJson(original.toJson())
        assertEquals(2, restored.slotIndex)
        assertEquals("Dreamstime", restored.label)
        assertEquals("1,250 / 5,000 sisa", restored.tokenUsage)
        assertEquals(1700000000000L, restored.tokenUpdatedAt)
    }
}
