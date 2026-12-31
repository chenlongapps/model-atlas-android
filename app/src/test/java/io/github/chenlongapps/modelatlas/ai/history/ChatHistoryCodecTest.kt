package io.github.chenlongapps.modelatlas.ai.history

import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatExchange
import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.ai.tools.ToolArgumentSummary
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolInvocation
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPriceTier
import io.github.chenlongapps.modelatlas.data.model.ModelParameterComponent
import io.github.chenlongapps.modelatlas.data.model.ModelParameters
import io.github.chenlongapps.modelatlas.data.model.ModelPriceSummary
import io.github.chenlongapps.modelatlas.data.model.ModelPriceTierSummary
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatError
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import kotlin.time.TimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatHistoryCodecTest {
    @Test fun preservesOrderedTextReasoningAndAllNativeDataSnapshots() {
        val source = "https://example.test/parameters"
        val params = ModelParameters(
            totalBillion = "123.456789012345678900".toBigDecimal(),
            sources = listOf(source),
            components = listOf(ModelParameterComponent("Text", "6.00".toBigDecimal(), sources = listOf(source))),
        )
        val basePrice = ModelDetailPrice(
            input = 0.0, reasoning = 0.2, tiers = listOf(ModelDetailPriceTier("context", 10L, ModelDetailPrice(input = 4.0))),
        )
        val components = listOf(
            AssistantDataComponent.ModelList(listOf(
                ModelSummary("lab/model", "Historical name", contextLimitTokens = 0, openWeights = false,
                    inputModalities = emptyList(), license = "MIT", price = ModelPriceSummary(
                        "provider", "Provider", true, input = 0.0, offeringId = "offer",
                        tiers = listOf(ModelPriceTierSummary("context", 10L, outputAudio = 0.5)),
                    )),
                ModelSummary("lab/other", "Other", labDisplayName = "Lab & Co."),
            )),
            AssistantDataComponent.ModelDetail(
                "lab/model", "Historical name", ModelDetailMetadata(sourceLastUpdated = "2026", toolCall = false),
                "MIT", params, labDisplayName = "Lab & Co.",
            ),
            AssistantDataComponent.BenchmarkRanking(BenchmarkBoard(
                "bench/v2", "bench", "Benchmark", "2", "Accuracy", "%", "text", "Board notes", true, 0.0, 100.0,
                rankings = listOf(BenchmarkBoardEntry("score", "lab/model", "Historical name", "lab", 2.0, null,
                    rank = 1, dataset = "test", toolsEnabled = false)),
                popularity = 0.0,
            )),
            AssistantDataComponent.BenchmarkScores(listOf(BenchmarkScoreRow(
                "lab/model", "Historical name", ModelBenchmark("Benchmark", null, scoreText = "2 ± 1",
                    benchmarkDefinitionVersion = "2", toolsEnabled = false),
            ))),
            AssistantDataComponent.ApiPriceComparison(listOf(
                ApiPriceRow("lab/model", "Historical name", "Provider", "offer", basePrice),
                ApiPriceRow("lab/model", "Historical name", "Provider", "no-quote", null),
            )),
        )
        val reply = ChatReply(
            blocks = listOf(ChatContentBlock.Reasoning("推理内容"), ChatContentBlock.Markdown("Before\n`code`")) +
                components.map { ChatContentBlock.Data(it) } + ChatContentBlock.Markdown("After"),
            status = ChatReplyStatus.COMPLETE,
            finishReason = "stop",
        )
        assertEquals(reply, decodeReply(encodeReply(reply)))
    }

    @Test fun keepsRawToolResultsIndependentOfRequestContextAndStopsIncompleteRows() {
        val call = LlmToolCall("call-1", "search_models", """{"query":"a"}""")
        val rawResult = """{"ok":true,"data":{"returned_count":1,"models":[{"id":"lab/a"}]}}"""
        // 历史已保存的回执原样恢复。
        val archivedReceipt = """{"ok":true,"compacted":true,"data":{"returned_count":1}}"""
        val completedTool = ChatToolActivity(
            callId = call.id,
            invocation = ToolInvocation(call.name, listOf(ToolArgumentSummary("query", "a"))),
            status = ChatToolStatus.SUCCEEDED,
            count = 1,
            call = call,
            resultContent = rawResult,
        )
        val pendingTool = ChatToolActivity(
            callId = "call-2",
            invocation = ToolInvocation("show_data", listOf(ToolArgumentSummary("data_refs", null))),
            visible = false,
        )
        val failedTool = ChatToolActivity(
            callId = "call-3",
            invocation = ToolInvocation("get_model_detail"),
            status = ChatToolStatus.FAILED,
            error = ToolError.NOT_FOUND,
        )
        val reasoning = ChatContentBlock.Reasoning("First stage", durationMillis = 3456)
        val pendingReasoning = ChatContentBlock.Reasoning("Still streaming", startedAt = TimeSource.Monotonic.markNow())
        val reply = ChatReply(listOf(
            reasoning, completedTool, ChatContentBlock.Markdown("Partial"), failedTool, pendingTool, pendingReasoning,
        ), ChatReplyStatus.STREAMING, attempt = 2)
        assertEquals(
            ChatReply(listOf(
                reasoning, completedTool, ChatContentBlock.Markdown("Partial"), failedTool,
                pendingTool.copy(status = ChatToolStatus.CANCELLED),
                pendingReasoning.copy(startedAt = null, interrupted = true),
            ), ChatReplyStatus.STOPPED, attempt = 2),
            decodeReply(encodeReply(reply)),
        )
        val exchange = ChatExchange(listOf(
            LlmMessage(LlmRole.USER, "Find a model"),
            LlmMessage(LlmRole.ASSISTANT, null, listOf(call)),
            LlmMessage(LlmRole.TOOL, archivedReceipt, toolCallId = call.id),
        ))
        assertEquals(exchange, decodeExchange(encodeExchange(exchange)))
        assertNull(decodeExchange("[]"))
        assertNull(decodeExchange("invalid JSON"))
        assertEquals(rawResult, decodeReply(encodeReply(reply)).blocks.filterIsInstance<ChatToolActivity>().first().resultContent)
        val failed = ChatReply(status = ChatReplyStatus.FAILED, error = ChatError.HTTP, httpStatus = 429)
        assertEquals(failed, decodeReply(encodeReply(failed)))
        val archivedFailure = """{"status":"FAILED","error":"LIMIT","blocks":[{"type":"markdown","text":"partial"}]}"""
        assertEquals(ChatReply("partial", ChatReplyStatus.FAILED, error = ChatError.UNKNOWN), decodeReply(archivedFailure))
        for (error in listOf(ChatError.CONTEXT_EXCEEDED, ChatError.TEXT_LOOP)) {
            val reply = failed.copy(error = error, httpStatus = null)
            assertEquals(reply, decodeReply(encodeReply(reply)))
        }
    }

    @Test fun priorSnapshotsRestoreToolsBeforeContentAndKeepMissingDurationUnknown() {
        val previousJson = """
            {"blocks":[{"type":"reasoning","text":"Thinking"},{"type":"markdown","text":"Answer"}],
             "status":"STREAMING","tools":[
                {"callId":"a","name":"search_models","argumentSummaries":[],"status":"SUCCEEDED","count":3},
                {"callId":"b","name":"get_model_detail","argumentSummaries":[],"status":"RUNNING"}
             ]}
        """.trimIndent()
        val reply = decodeReply(previousJson)
        assertEquals(ChatReplyStatus.STOPPED, reply.status)
        assertEquals(listOf(
            ChatToolActivity("a", ToolInvocation("search_models"), ChatToolStatus.SUCCEEDED, count = 3),
            ChatToolActivity("b", ToolInvocation("get_model_detail"), ChatToolStatus.CANCELLED),
            ChatContentBlock.Reasoning("Thinking"),
            ChatContentBlock.Markdown("Answer"),
        ), reply.blocks)
        assertEquals(reply, decodeReply(encodeReply(reply)))
    }
}
