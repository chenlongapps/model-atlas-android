package io.github.chenlongapps.modelatlas.ui.modellist

import io.github.chenlongapps.modelatlas.data.model.ModelPriceSummary
import io.github.chenlongapps.modelatlas.data.model.ModelPriceTierSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPriceFormatTest {
    @Test fun onlyDisplayedPricesTriggerCardTransitions() {
        val price = ModelPriceSummary("p", "Provider", false)
        assertTrue(price.sameDisplayedPrices(null))
        assertTrue(price.sameDisplayedPrices(price.copy(providerName = "Renamed",
            tiers = listOf(ModelPriceTierSummary("context", 100, input = 1.0)))))
        assertFalse(price.sameDisplayedPrices(price.copy(input = 0.0)))
        assertFalse(price.sameDisplayedPrices(price.copy(outputAudio = 1.0)))
    }

    @Test fun keepsAtLeastTwoDecimalPlaces() {
        assertEquals("$0.00", formatUsdPerMillionTokens(0.0))
        assertEquals("$4.00", formatUsdPerMillionTokens(4.0))
        assertEquals("$0.60", formatUsdPerMillionTokens(0.6))
    }

    @Test fun compactPricesRemoveOnlyInsignificantZeros() {
        assertEquals("$0", formatUsdPerMillionTokens(0.0, minimumFractionDigits = 0))
        assertEquals("$0", formatUsdPerMillionTokens(-0.0, minimumFractionDigits = 0))
        assertEquals("$4", formatUsdPerMillionTokens(4.0, minimumFractionDigits = 0))
        assertEquals("$0.6", formatUsdPerMillionTokens(0.60, minimumFractionDigits = 0))
        assertEquals("$0.0000001", formatUsdPerMillionTokens(0.0000001, minimumFractionDigits = 0))
        assertEquals("$6.25", formatUsdPerMillionTokens(6.25, minimumFractionDigits = 0))
    }

    @Test fun keepsSmallPricesAndSourcePrecision() {
        assertEquals("$0.003", formatUsdPerMillionTokens(0.003))
        assertEquals("$0.0000001", formatUsdPerMillionTokens(0.0000001))
        assertEquals("$6.25", formatUsdPerMillionTokens(6.25))
    }
}
