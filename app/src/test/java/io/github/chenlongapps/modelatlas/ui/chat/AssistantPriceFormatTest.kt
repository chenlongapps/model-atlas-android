package io.github.chenlongapps.modelatlas.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantPriceFormatTest {
    @Test fun keepsEffectivePrecisionAndUsesOneCurrencyUnitForThePanel() {
        assertEquals("3", formatAssistantPrice(3.0))
        assertEquals("1.25", formatAssistantPrice(1.25))
        assertEquals("0.0000000123", formatAssistantPrice(0.0000000123))
        assertEquals("100000000000000000000", formatAssistantPrice(1e20))
    }

    @Test fun distinguishesZeroFromMissingOrNonFiniteAmounts() {
        assertEquals("0", formatAssistantPrice(0.0))
        assertEquals("0", formatAssistantPrice(-0.0))
        assertEquals("—", formatAssistantPrice(null))
        assertEquals("—", formatAssistantPrice(Double.NaN))
    }
}
