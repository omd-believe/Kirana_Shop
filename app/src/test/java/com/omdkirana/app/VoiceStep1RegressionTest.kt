package com.omdkirana.app

import com.omdkirana.app.core.voice.VoiceIntent
import com.omdkirana.app.core.voice.VoiceIntentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceStep1RegressionTest {
    @Test
    fun coffeeAndToffeeAreItemsNotDiscounts() {
        listOf("2 coffee", "5 toffee").forEach {
            assertTrue(it, VoiceIntentParser.parse(it).single() is VoiceIntent.AddItem)
        }
    }

    @Test
    fun deDoIsNotQuantityTwo() {
        val item = VoiceIntentParser.parse("sakhar de do").single() as VoiceIntent.AddItem
        assertEquals(1000L, item.quantityMillis)
    }
}
