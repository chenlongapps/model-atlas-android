package io.github.chenlongapps.modelatlas.ui.preview

import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatError
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import io.github.chenlongapps.modelatlas.ai.history.ChatSessionSummary
import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.ai.tools.ToolInvocation
import io.github.chenlongapps.modelatlas.ui.chat.ChatConfigDraft
import io.github.chenlongapps.modelatlas.ui.chat.ChatTurn
import io.github.chenlongapps.modelatlas.ui.chat.ChatUiState
import java.time.Instant

internal object ChatPreviewData {
    val draft = ChatConfigDraft(
        baseUrl = "https://example.org/v1",
        apiKey = "preview-key",
        modelId = ModelPreviewData.summary.id,
    )
    val ready = ChatUiState(modelId = draft.modelId)
    val composerDraft = ready.copy(input = "对比 Atlas Vision 和 Atlas Reasoner 的上下文窗口。\n也列出两者的基础报价。")

    val modelList = AssistantDataComponent.ModelList(ModelPreviewData.catalog.take(2))
    val modelDetail = ModelPreviewData.detail.let { model ->
        AssistantDataComponent.ModelDetail(model.id, model.name, model.metadata, model.license, model.parameters)
    }
    val ranking = AssistantDataComponent.BenchmarkRanking(BenchmarkPreviewData.board)
    val singleModelScores = AssistantDataComponent.BenchmarkScores(
        ModelPreviewData.detail.benchmarks.orEmpty().map { BenchmarkScoreRow(modelDetail.id, modelDetail.name, it) },
    )
    val comparisonScores = AssistantDataComponent.BenchmarkScores(
        listOf(ModelPreviewData.detail, ModelPreviewData.otherDetail).map { model ->
            BenchmarkScoreRow(model.id, model.name, model.benchmarks.orEmpty().first())
        },
    )
    val prices = AssistantDataComponent.ApiPriceComparison(
        listOf(ApiPriceRow(modelDetail.id, modelDetail.name, ModelPreviewData.provider.name,
            ModelPreviewData.offering.id, ModelPreviewData.offering.price)),
    )

    val markdown = """
        ### 上下文窗口
        - **Atlas Vision**：1,000,000 tokens
        - **Atlas Reasoner**：400,000 tokens

        ```text
        max_output_tokens = 4096
        ```
    """.trimIndent()

    fun conversation() = ready.copy(turns = listOf(
        turn(ChatReply(
            blocks = listOf(
                ChatContentBlock.Reasoning("比较两个模型的目录参数。", durationMillis = 1_240),
                ChatToolActivity("preview-search", ToolInvocation("search_models"), ChatToolStatus.SUCCEEDED, count = 2),
                ChatContentBlock.Markdown(markdown),
            ),
            status = ChatReplyStatus.COMPLETE,
        )),
    ))

    fun failedConversation() = ready.copy(turns = listOf(
        turn(ChatReply("已找到两个模型，正在读取详细参数。", ChatReplyStatus.FAILED, ChatError.NETWORK)),
    ))

    /** 固定时间供分组复用；当前会话与置顶条目分别示例。 */
    val history = ready.copy(
        conversationId = "preview-compare",
        history = listOf(
            ChatSessionSummary("preview-ranking", "Terminal-Bench 排名", Instant.parse("2026-10-17T09:00:00Z").toEpochMilli(), pinned = true),
            ChatSessionSummary("preview-compare", "比较两个模型的上下文窗口", Instant.parse("2026-10-17T08:00:00Z").toEpochMilli()),
            ChatSessionSummary("preview-prices", "查询基础报价", Instant.parse("2026-10-16T08:00:00Z").toEpochMilli()),
        ),
    )

    private fun turn(reply: ChatReply) = ChatTurn(1, "这两个模型的上下文窗口有什么差异？").apply { update(reply) }
}
