package io.github.chenlongapps.modelatlas.ai.config

import io.github.chenlongapps.modelatlas.ai.LlmConfig

/** 仅提供可编辑的预填值，与已提交配置的存储隔离。 */
internal fun interface LlmConfigPrefill {
    suspend fun load(): LlmConfig?
}
