package io.github.chenlongapps.modelatlas.ui.modellist

import io.github.chenlongapps.modelatlas.R
import org.junit.Assert.assertEquals
import org.junit.Test

class LabLogoTest {
    @Test fun knownLabsMapToTheirOwnLogo() {
        val expected = mapOf(
            "ai21" to R.drawable.atlas_ai21,
            "alibaba" to R.drawable.atlas_alibaba,
            "anthropic" to R.drawable.atlas_anthropic,
            "cohere" to R.drawable.atlas_cohere,
            "deepseek" to R.drawable.atlas_deepseek,
            "google" to R.drawable.atlas_google,
            "inception" to R.drawable.atlas_inception,
            "meta" to R.drawable.atlas_meta,
            "minimax" to R.drawable.atlas_minimax,
            "mistral" to R.drawable.atlas_mistral,
            "moonshotai" to R.drawable.atlas_moonshotai,
            "nvidia" to R.drawable.atlas_nvidia,
            "openai" to R.drawable.atlas_openai,
            "perplexity" to R.drawable.atlas_perplexity,
            "poolside" to R.drawable.atlas_poolside,
            "reflection" to R.drawable.atlas_reflection,
            "stepfun" to R.drawable.atlas_stepfun,
            "thinkingmachines" to R.drawable.atlas_thinkingmachines,
            "vispark" to R.drawable.atlas_vispark,
            "vivgrid" to R.drawable.atlas_vivgrid,
            "xai" to R.drawable.atlas_xai,
            "xiaomi" to R.drawable.atlas_xiaomi,
            "zhipuai" to R.drawable.atlas_zhipuai,
        )
        expected.forEach { (lab, res) ->
            assertEquals(res, labLogoResOrNull(lab))
            assertEquals(res, labLogoRes(lab))
        }
        assertEquals(23, expected.size)
    }

    @Test fun unknownLabDoesNotBorrowAnotherLogo() {
        listOf("acme", "openai-2", "OpenAI", "unknown").forEach { lab ->
            assertEquals(null, labLogoResOrNull(lab))
            assertEquals(R.drawable.ic_lab_logo_fallback, labLogoRes(lab))
        }
    }

    @Test fun modelBrandWinsAndUnknownModelsKeepTheLab() {
        assertEquals(R.drawable.atlas_gemini, labLogoRes("google", "google/gemini-2.0-flash"))
        assertEquals(R.drawable.atlas_google, labLogoRes("google", "google/future"))
        assertEquals(R.drawable.atlas_deepseek, labLogoRes("deepseek", "deepseek/future"))
    }

    @Test fun missingLabUsesFallback() {
        assertEquals(null, labLogoResOrNull(null))
        assertEquals(null, labLogoResOrNull(""))
        assertEquals(R.drawable.ic_lab_logo_fallback, labLogoRes(null))
        assertEquals(R.drawable.ic_lab_logo_fallback, labLogoRes(""))
    }

    @Test fun labComesFromStableIdPrefix() {
        // LAB 由稳定 ID 前缀派生，因此前缀决定 logo，名称不影响选取。
        assertEquals(R.drawable.atlas_openai, labLogoRes("openai/gpt-5".substringBefore('/')))
        assertEquals(
            R.drawable.ic_lab_logo_fallback,
            labLogoRes("unlinked".substringBefore('/', missingDelimiterValue = "")),
        )
    }
}
