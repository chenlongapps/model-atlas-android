package io.github.chenlongapps.modelatlas.ai.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigPrefill
import io.github.chenlongapps.modelatlas.ai.invalidLlmConfigFields
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import java.io.IOException
import java.util.Properties
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Module
@InstallIn(SingletonComponent::class)
internal object LlmConfigPrefillModule {
    @Provides
    fun prefill(@ApplicationContext context: Context, @IoDispatcher io: CoroutineDispatcher): LlmConfigPrefill =
        LlmConfigPrefill { withContext(io) { readPrefill(context) } }

    private fun readPrefill(context: Context): LlmConfig? {
        val properties = Properties()
        try {
            context.assets.open("llm-debug-prefill.properties").bufferedReader(Charsets.UTF_8).use { properties.load(it) }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        val baseUrl = properties.getProperty("LLM_TEST_BASE_URL").orEmpty().trim()
        val apiKey = properties.getProperty("LLM_TEST_API_KEY").orEmpty()
        val modelId = properties.getProperty("LLM_TEST_MODEL_ID").orEmpty().trim()
        return if (invalidLlmConfigFields(baseUrl, apiKey, modelId).isEmpty()) LlmConfig(baseUrl, apiKey, modelId) else null
    }
}
