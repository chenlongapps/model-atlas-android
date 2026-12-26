package io.github.chenlongapps.modelatlas.ui.modeldetail

import io.github.chenlongapps.modelatlas.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderLogoTest {
    @Test fun knownProviderIdsUseTheirOwnAssets() {
        mapOf(
            "openrouter" to R.drawable.atlas_openrouter,
            "openai" to R.drawable.atlas_openai,
            "anthropic" to R.drawable.atlas_anthropic,
            "google" to R.drawable.atlas_gemini,
            "deepseek" to R.drawable.atlas_deepseek,
            "amazon-bedrock" to R.drawable.atlas_bedrock,
            "google-vertex" to R.drawable.atlas_vertexai,
            "azure" to R.drawable.atlas_azure,
            "togetherai" to R.drawable.atlas_togetherai,
            "fireworks-ai" to R.drawable.atlas_fireworks,
            "deepinfra" to R.drawable.atlas_deepinfra,
            "siliconflow" to R.drawable.atlas_siliconflow,
            "novita-ai" to R.drawable.atlas_novita_ai,
            "huggingface" to R.drawable.atlas_huggingface,
            "302ai" to R.drawable.atlas_302ai,
        ).forEach { (id, res) ->
            assertEquals(id, res, providerLogoResOrNull(id))
            assertEquals(id, res, providerLogoRes(id))
        }
    }

    @Test fun explicitProviderAliasesAndDistinctBrands() {
        assertEquals(providerLogoRes("azure"), providerLogoRes("azure-cognitive-services"))
        assertEquals(providerLogoRes("alibaba"), providerLogoRes("alibaba-cn"))
        assertNotEquals(providerLogoRes("google"), providerLogoRes("google-vertex"))
        assertNotEquals(providerLogoRes("openai"), providerLogoRes("openrouter"))
        assertEquals(R.drawable.atlas_chutes, providerLogoRes("chutes"))
    }

    @Test fun unknownMissingDisplayNamesAndModelIdsDoNotInferAnotherBrand() {
        listOf(null, "", " ", "unknown", "OpenAI", "OpenRouter", "openai/example",
            "openai-unknown", " openai ", "fireworks").forEach(::assertFallback)
    }

    private fun assertFallback(id: String?) {
        assertNull(id, providerLogoResOrNull(id))
        assertEquals(id, R.drawable.ic_provider_logo_fallback, providerLogoRes(id))
    }
}
