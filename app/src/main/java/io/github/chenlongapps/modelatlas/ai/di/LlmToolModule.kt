package io.github.chenlongapps.modelatlas.ai.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.chenlongapps.modelatlas.ai.tools.LlmTool
import io.github.chenlongapps.modelatlas.ai.tools.ShowDataTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.GetBenchmarkRankingTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.GetModelBenchmarksTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.GetModelDetailTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.GetModelPricesTool
import io.github.chenlongapps.modelatlas.ai.tools.catalog.SearchModelsTool

@Module
@InstallIn(SingletonComponent::class)
internal abstract class LlmToolModule {
    @Binds @IntoSet
    abstract fun searchModels(tool: SearchModelsTool): LlmTool

    @Binds @IntoSet
    abstract fun getModelDetail(tool: GetModelDetailTool): LlmTool

    @Binds @IntoSet
    abstract fun getModelBenchmarks(tool: GetModelBenchmarksTool): LlmTool

    @Binds @IntoSet
    abstract fun getBenchmarkRanking(tool: GetBenchmarkRankingTool): LlmTool

    @Binds @IntoSet
    abstract fun getModelPrices(tool: GetModelPricesTool): LlmTool

    @Binds @IntoSet
    abstract fun showData(tool: ShowDataTool): LlmTool
}
