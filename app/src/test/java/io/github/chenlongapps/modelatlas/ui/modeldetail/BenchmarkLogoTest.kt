package io.github.chenlongapps.modelatlas.ui.modeldetail

import io.github.chenlongapps.modelatlas.R
import org.junit.Assert.assertEquals
import org.junit.Test

class BenchmarkLogoTest {
    @Test fun explicitBenchmarkIdsUseTheCollectedArtwork() {
        mapOf(
            "modeldial-coding" to R.drawable.atlas_modeldial,
            "modeldial-writing" to R.drawable.atlas_modeldial,
            "terminal-bench-v4.1" to R.drawable.atlas_terminal_bench,
            "artificial-analysis-intelligence-index-v5.1.1" to R.drawable.atlas_artificial_analysis,
            "gdpval-aa-v2.1" to R.drawable.atlas_artificial_analysis,
            "automationbench-v1.0.6" to R.drawable.atlas_zapier,
            "chartography" to R.drawable.atlas_surge_ai,
            "deepswe-v1.1" to R.drawable.atlas_datacurve,
            "humanitys-last-exam" to R.drawable.atlas_humanitys_last_exam,
            "osworld-v2.1" to R.drawable.atlas_osworld,
            "swe-bench-pro-v2" to R.drawable.atlas_scale_ai,
            "terminal-bench-science-v0.1" to R.drawable.atlas_terminal_bench_science,
            "terminal-bench-v4" to R.drawable.atlas_terminal_bench,
            "vals-index-v2.3" to R.drawable.atlas_vals_ai,
        ).forEach { (id, resource) -> assertEquals(id, resource, benchmarkLogoResource(id)) }
    }

    @Test fun missingNamesUnmappedResultsAndUncollectedVersionsDoNotBorrowArtwork() {
        listOf(null, "", " ", "GDPval-AA", "gdpval-aa", "gdpval-aa-v9", "unmapped:gdpval-aa-v2.1",
            "terminal-bench-science", "terminal-bench-science-v9", "SWE-bench Pro", " osworld-v2.1 ").forEach {
            assertEquals(it, R.drawable.ic_benchmark_logo_fallback, benchmarkLogoResource(it))
        }
    }
}
