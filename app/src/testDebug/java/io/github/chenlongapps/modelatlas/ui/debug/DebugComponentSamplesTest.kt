package io.github.chenlongapps.modelatlas.ui.debug

import io.github.chenlongapps.modelatlas.ai.tools.AssistantComponentType
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ui.chat.assistantBenchmarkGroups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugComponentSamplesTest {
    @Test fun samplesCoverEveryNativeComponentTypeWithUniqueSampleIds() {
        assertEquals(
            AssistantComponentType.entries,
            debugComponentSamples.map { it.component.type }.distinct(),
        )
        assertEquals(debugComponentSamples.size, debugComponentSamples.map { it.id }.distinct().size)
    }

    @Test fun samplesContainVisibleRecords() {
        val components = debugComponentSamples.map { it.component }
        components.forEach { component ->
            val hasContent = when (component) {
                is AssistantDataComponent.ModelList -> component.models.isNotEmpty()
                is AssistantDataComponent.ModelDetail -> component.name.isNotBlank()
                is AssistantDataComponent.BenchmarkRanking -> component.board.rankings.isNotEmpty()
                is AssistantDataComponent.BenchmarkScores -> component.rows.isNotEmpty()
                is AssistantDataComponent.ApiPriceComparison -> component.rows.isNotEmpty()
            }
            assertTrue("${component.type.wireName} should contain demo records", hasContent)
        }
        val prices = components.filterIsInstance<AssistantDataComponent.ApiPriceComparison>().single().rows
        assertTrue(prices.any { it.basePrice == null })
        assertTrue(prices.any { it.basePrice?.input == 0.0 && it.basePrice.output == 0.0000000123 })
        assertTrue(prices.groupBy { it.modelId to it.offeringId }.values.any { group ->
            group.map { it.providerName }.distinct().size > 1 && group.first().offeringId.length > 50
        })
        val scores = components.filterIsInstance<AssistantDataComponent.BenchmarkScores>()
        assertEquals(listOf(1, 3), scores.map { sample -> sample.rows.distinctBy { it.modelId }.size })
        scores.forEach { sample ->
            assertTrue(sample.rows.any { it.benchmark.scoreText != null })
            assertTrue(sample.rows.any { it.benchmark.score == null && it.benchmark.scoreText == null })
        }
        val groups = assistantBenchmarkGroups(scores.last().rows)
        assertTrue(groups.any { it.runs.any { run -> run.range != null } && it.differingConditions.isNotEmpty() })
    }
}
