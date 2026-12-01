package io.github.chenlongapps.modelatlas.ai.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.ProtocolLlmClient

@Module
@InstallIn(SingletonComponent::class)
abstract class LlmModule {
    @Binds
    internal abstract fun llmClient(client: ProtocolLlmClient): LlmClient
}
