package com.example.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsNotificationStoreTest {
    @Test
    fun messagesAreCachedUntilExplicitlyConsumed() {
        SmsNotificationStore.consumeRecent()
        SmsNotificationStore.remember("test-message", "آزمون", "متن آزمایشی", 100L)

        val firstRead = SmsNotificationStore.consumeRecent()
        assertEquals(1, firstRead.size)
        assertEquals("آزمون", firstRead.single().sender)
        assertEquals("متن آزمایشی", firstRead.single().body)
        assertTrue(SmsNotificationStore.consumeRecent().isEmpty())
    }

    @Test
    fun cacheIsBoundedToTenMessages() {
        SmsNotificationStore.consumeRecent()
        repeat(12) { index ->
            SmsNotificationStore.remember("message-$index", "فرستنده", "متن $index", index.toLong())
        }

        val messages = SmsNotificationStore.consumeRecent()
        assertEquals(10, messages.size)
        assertEquals("متن 2", messages.first().body)
        assertEquals("متن 11", messages.last().body)
    }
}
