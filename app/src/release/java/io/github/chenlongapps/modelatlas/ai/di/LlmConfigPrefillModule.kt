package io.github.chenlongapps.modelatlas.ai.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigPrefill

@Module
@InstallIn(SingletonComponent::class)
internal object LlmConfigPrefillModule {
    @Provides fun prefill(): LlmConfigPrefill = LlmConfigPrefill { null }
}
