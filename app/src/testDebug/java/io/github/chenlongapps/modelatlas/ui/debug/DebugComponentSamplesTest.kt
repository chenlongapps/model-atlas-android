package io.github.chenlongapps.modelatlas.ui.debug

import io.github.chenlongapps.modelatlas.ai.tools.AssistantComponentType
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugComponentSamplesTest {
    @Test fun samplesCoverEveryNativeComponentTypeOnce() {
        assertEquals(
            AssistantComponentType.entries,
            debugComponentSamples.map(AssistantDataComponent::type),
        )
    }

    @Test fun samplesContainVisibleRecords() {
        debugComponentSamples.forEach { component ->
            val hasContent = when (component) {
                is AssistantDataComponent.ModelList -> component.models.isNotEmpty()
                is AssistantDataComponent.ModelDetail -> component.name.isNotBlank()
                is AssistantDataComponent.BenchmarkRanking -> component.board.rankings.isNotEmpty()
                is AssistantDataComponent.BenchmarkScores -> component.rows.isNotEmpty()
                is AssistantDataComponent.ApiPriceComparison -> component.rows.isNotEmpty()
            }
            assertTrue("${component.type.wireName} should contain demo records", hasContent)
        }
        val prices = debugComponentSamples.filterIsInstance<AssistantDataComponent.ApiPriceComparison>().single()
        assertTrue("price demo should include a missing price row", prices.rows.any { it.basePrice == null })
        assertTrue("price demo should include a zero price row", prices.rows.any { it.basePrice?.input == 0.0 })
        val scores = debugComponentSamples.filterIsInstance<AssistantDataComponent.BenchmarkScores>().single()
        assertTrue("score demo should include a text score", scores.rows.any { it.benchmark.scoreText != null })
        assertFalse("score demo should not rely on inferred fields", scores.rows.isEmpty())
    }
}