package io.github.chenlongapps.modelatlas.ai.tools

import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class ToolRegistry @Inject constructor(tools: Set<@JvmSuppressWildcards LlmTool>) {
    private val byName = tools.associateBy(LlmTool::name).also {
        require(it.size == tools.size) { "Duplicate tool registration" }
    }
    val definitions = byName.values.sortedBy(LlmTool::name).map(LlmTool::definition)

    operator fun get(name: String) = byName[name]
}
