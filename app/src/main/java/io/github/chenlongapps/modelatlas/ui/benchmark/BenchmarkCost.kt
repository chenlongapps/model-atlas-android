package io.github.chenlongapps.modelatlas.ui.benchmark

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.BenchmarkCost
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale

internal fun formatCostAmount(amount: Double): String {
    val decimal = BigDecimal.valueOf(amount)
    return if (amount > 0 && amount < 0.01) decimal.round(MathContext(2, RoundingMode.HALF_UP)).toPlainString()
    else String.format(Locale.US, "%,.2f", decimal)
}

internal fun BenchmarkCost.compactAmount(): String {
    val value = formatCostAmount(amount)
    return when (val currency = unit.substringBefore('/')) {
        "USD" -> "$$value"
        "CNY" -> "¥$value"
        else -> "$currency $value"
    }
}

@Composable
internal fun BenchmarkCost?.costLabel(): String {
    if (this == null) return stringResource(R.string.benchmark_cost_missing)
    val amountText = formatCostAmount(amount)
    val label = when (unit) {
        "USD/task" -> R.string.benchmark_cost_task
        "USD/weighted task" -> R.string.benchmark_cost_weighted
        "USD/test" -> R.string.benchmark_cost_test
        "USD/evaluation" -> R.string.benchmark_cost_total
        else -> return stringResource(R.string.benchmark_cost_other, amountText, unit)
    }
    return stringResource(label, "$$amountText")
}
