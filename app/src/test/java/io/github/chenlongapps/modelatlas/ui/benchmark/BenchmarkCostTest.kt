package io.github.chenlongapps.modelatlas.ui.benchmark

import io.github.chenlongapps.modelatlas.data.model.BenchmarkCost
import org.junit.Assert.assertEquals
import org.junit.Test

class BenchmarkCostTest {
    @Test fun compactAmountsKeepCurrencyAndOmitTheBillingBasis() {
        assertEquals("$3,719.35", BenchmarkCost(3719.35, "USD/evaluation").compactAmount())
        assertEquals("$0.0032", BenchmarkCost(0.0032, "USD/weighted task").compactAmount())
        assertEquals("¥0.00", BenchmarkCost(0.0, "CNY/task").compactAmount())
        assertEquals("EUR 1.00", BenchmarkCost(1.0, "EUR/test").compactAmount())
    }

    @Test fun preservesPrecisionForSmallPositiveAmounts() {
        assertEquals("0.00", formatCostAmount(0.0))
        assertEquals("0.0032", formatCostAmount(0.00318))
        assertEquals("0.0000012", formatCostAmount(0.00000123))
        assertEquals("3,719.35", formatCostAmount(3719.351))
    }
}
