package io.github.chenlongapps.modelatlas.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.config.ConfigFailure
import io.github.chenlongapps.modelatlas.ai.config.ConfigStorageException
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigPrefill
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigRepository
import io.github.chenlongapps.modelatlas.ai.invalidLlmConfigFields
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatEvent
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatLimitReached
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatOrchestrator
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
internal class ChatViewModel @Inject constructor(
    private val orchestrator: ChatOrchestrator,
    private val configs: LlmConfigRepository,
    private val prefill: LlmConfigPrefill = LlmConfigPrefill { null },
) : ViewModel() {
    private val state = MutableStateFlow(ChatUiState(configLoading = true))
    val uiState = state.asStateFlow()
    private var config: LlmConfig? = null
    private var draftPrefill: LlmConfig? = null
    private var generation: Job? = null
    private var nextId = 0L

    init { restoreConfig() }

    fun retryLoadConfig() {
        val current = state.value
        if (current.configLoading || current.configSaving || !current.configLoadFailed || current.confirmClearConfig) return
        restoreConfig()
    }

    private fun restoreConfig() {
        state.update { it.copy(configLoading = true, configFailure = null) }
        viewModelScope.launch {
            try {
                val restored = configs.load()
                config = restored
                draftPrefill = if (restored == null) prefill.load() else null
                state.update { it.copy(
                    modelId = restored?.modelId, configLoading = false, configLoadFailed = false,
                    configDraft = if (it.configDraft != null) draftFromConfig(restored ?: draftPrefill) else null,
                ) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.update { it.copy(configLoading = false, configLoadFailed = true, configFailure = failure(error)) }
            }
        }
    }

    fun setInput(text: String) { state.update { it.copy(input = text) } }

    fun startNewChat() {
        if (!state.value.canStartNewChat) return
        stop()
        // 生成完成回调负责解除发送限制，等待旧请求完全退出。
        state.update { it.copy(turns = emptyList(), input = "") }
    }

    fun openConfig() {
        val current = state.value
        if (current.isGenerating || current.configLoading || current.configSaving || current.configDraft != null) return
        val source = if (current.configLoadFailed) null else config ?: draftPrefill
        state.update { it.copy(configDraft = draftFromConfig(source)) }
    }

    private fun draftFromConfig(source: LlmConfig? = config) = ChatConfigDraft(
        source?.baseUrl.orEmpty(), source?.apiKey.orEmpty(), source?.modelId.orEmpty(),
        changed = config == null && source != null,
        catalogToolsEnabled = state.value.catalogToolsEnabled,
    )

    fun editCatalogTools(enabled: Boolean) {
        val current = state.value
        val draft = current.configDraft ?: return
        if (current.configSaving || current.configLoading || current.configLoadFailed) return
        state.update { it.copy(configDraft = ChatConfigDraft(
            draft.baseUrl, draft.apiKey, draft.modelId, draft.invalidFields, draft.changed, enabled,
        )) }
    }

    fun usePlainChat() {
        val current = state.value
        if (!current.canStartRequest || current.turns.lastOrNull()?.reply?.value?.error != ChatError.TOOLS_UNSUPPORTED) return
        state.update { it.copy(catalogToolsEnabled = false) }
    }

    fun editConfig(baseUrl: String, apiKey: String, modelId: String) {
        val current = state.value
        val draft = current.configDraft ?: return
        if (current.configSaving || current.configLoading || current.configLoadFailed) return
        val changed = config?.let { it.baseUrl != baseUrl.trim() || it.apiKey != apiKey || it.modelId != modelId.trim() } ?: true
        val invalidFields = if (draft.invalidFields.isEmpty()) emptySet()
            else invalidLlmConfigFields(baseUrl.trim(), apiKey, modelId.trim()).intersect(draft.invalidFields)
        state.update { it.copy(
            configDraft = ChatConfigDraft(baseUrl, apiKey, modelId, invalidFields, changed, draft.catalogToolsEnabled), configFailure = null,
        ) }
    }

    fun dismissConfig() {
        if (state.value.configSaving) return
        state.update { it.copy(configDraft = null, confirmClearConfig = false, configFailure = if (it.configLoadFailed) it.configFailure else null) }
    }

    fun applyConfig() {
        if (state.value.isGenerating || state.value.configLoading || state.value.configSaving || state.value.configLoadFailed) return
        val draft = state.value.configDraft ?: return
        val baseUrl = draft.baseUrl.trim()
        val modelId = draft.modelId.trim()
        val invalidFields = invalidLlmConfigFields(baseUrl, draft.apiKey, modelId)
        if (invalidFields.isNotEmpty()) {
            state.update { it.copy(configDraft = ChatConfigDraft(draft.baseUrl, draft.apiKey, draft.modelId, invalidFields, draft.changed, draft.catalogToolsEnabled)) }
            return
        }
        if (!draft.changed && draft.catalogToolsEnabled != state.value.catalogToolsEnabled) {
            state.update { it.copy(configDraft = null, catalogToolsEnabled = draft.catalogToolsEnabled) }
            return
        }
        val candidate = LlmConfig(baseUrl, draft.apiKey, modelId)
        state.update { it.copy(configSaving = true, configFailure = null) }
        viewModelScope.launch {
            try {
                configs.save(candidate)
                config = candidate
                draftPrefill = null
                state.update { it.copy(
                    modelId = candidate.modelId, configDraft = null, configSaving = false,
                    turns = if (draft.changed) emptyList() else it.turns,
                    catalogToolsEnabled = draft.catalogToolsEnabled,
                ) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.update { it.copy(configSaving = false, configFailure = failure(error)) }
            }
        }
    }

    fun requestClearConfig() {
        val current = state.value
        if (!current.configLoadFailed || current.isGenerating || current.configSaving || current.configLoading || current.configDraft == null) return
        state.update { it.copy(confirmClearConfig = true) }
    }

    fun cancelClearConfig() {
        if (!state.value.configSaving) state.update { it.copy(confirmClearConfig = false) }
    }

    fun clearConfig() {
        val current = state.value
        if (!current.configLoadFailed || !current.confirmClearConfig || current.configSaving || current.configLoading || current.isGenerating) return
        state.update { it.copy(configSaving = true, configFailure = null) }
        viewModelScope.launch {
            try {
                configs.clear()
                config = null
                state.update { it.copy(modelId = null, turns = emptyList(), input = "", configDraft = draftFromConfig(),
                    configSaving = false, configLoadFailed = false, confirmClearConfig = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // 删除可能已提交磁盘但密钥清理失败；禁用旧凭据，要求重试读取或清除。
                config = null
                state.update { it.copy(modelId = null, turns = emptyList(), configDraft = draftFromConfig(),
                    configSaving = false, configLoadFailed = true, confirmClearConfig = false, configFailure = failure(error)) }
            }
        }
    }

    private fun failure(error: Exception) = (error as? ConfigStorageException)?.failure ?: ConfigFailure.STORAGE

    fun send() = sendMessage(state.value.input, clearInput = true)

    fun sendSuggestion(text: String) {
        if (state.value.canSendSuggestion) sendMessage(text, clearInput = false)
    }

    private fun sendMessage(text: String, clearInput: Boolean) {
        val message = text.trim()
        if (!state.value.canStartRequest || message.isEmpty()) return
        val turn = ChatTurn(++nextId, message)
        state.update { it.copy(turns = it.turns + turn, input = if (clearInput) "" else it.input) }
        generate(turn)
    }

    /** 仅末轮可重试；替换该轮失败内容，不再添加 user、不自动续接部分结果。 */
    fun retry() {
        if (!state.value.canStartRequest) return
        val turn = state.value.turns.lastOrNull() ?: return
        if (turn.reply.value.status !in setOf(ChatReplyStatus.FAILED, ChatReplyStatus.STOPPED)) return
        generate(turn)
    }

    fun stop() { generation?.cancel() }

    private fun generate(turn: ChatTurn) {
        val currentConfig = config ?: return
        val current = state.value
        val history = current.turns.takeWhile { it !== turn }.mapNotNull(ChatTurn::exchange)
        turn.update(ChatReply())
        state.update { it.copy(isGenerating = true) }
        // 先保存 Job 再启动；同帧重复发送／停止也有确定的防重入和取消对象。
        generation = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val text = StringBuilder()
            try {
                val completed = orchestrator.generate(currentConfig, history, turn.user, current.catalogToolsEnabled) { event ->
                    val reply = turn.reply.value
                    when (event) {
                        is ChatEvent.TextDelta -> {
                            val blocks = reply.blocks
                            val prefix = if (blocks.lastOrNull() is ChatContentBlock.Markdown) blocks.dropLast(1) else blocks
                            text.append(event.text)
                            turn.update(reply.copy(
                                blocks = prefix + ChatContentBlock.Markdown(text.toString()),
                                status = ChatReplyStatus.STREAMING,
                            ))
                        }
                        is ChatEvent.DataComponent -> {
                            text.clear()
                            turn.update(reply.copy(
                                blocks = reply.blocks + ChatContentBlock.Data(event.component),
                                status = ChatReplyStatus.STREAMING,
                            ))
                        }
                        is ChatEvent.ToolStarted -> turn.update(reply.copy(
                            tools = reply.tools + ChatToolActivity(event.callId, event.invocation),
                        ))
                        is ChatEvent.ToolFinished -> turn.update(reply.finishTool(event.callId, event.result))
                    }
                }
                ensureActive()
                turn.exchange = completed.exchange
                turn.update(turn.reply.value.copy(status = ChatReplyStatus.COMPLETE, finishReason = completed.finishReason))
            } catch (cancelled: CancellationException) {
                turn.update(turn.reply.value.endRunningTools(ChatToolStatus.CANCELLED).copy(status = ChatReplyStatus.STOPPED))
                throw cancelled
            } catch (error: Exception) {
                val kind = when (error) {
                    is LlmException.Network -> ChatError.NETWORK
                    is LlmException.Timeout -> ChatError.TIMEOUT
                    is LlmException.Http -> ChatError.HTTP
                    is LlmException.Protocol -> ChatError.PROTOCOL
                    is LlmException.Remote -> ChatError.REMOTE
                    is LlmException.ToolsUnsupported -> ChatError.TOOLS_UNSUPPORTED
                    is ChatLimitReached -> ChatError.LIMIT
                    else -> ChatError.UNKNOWN
                }
                val toolError = if (kind == ChatError.TIMEOUT) ToolError.TIMEOUT else ToolError.QUERY_FAILED
                turn.update(turn.reply.value.endRunningTools(ChatToolStatus.FAILED, toolError).copy(
                    status = ChatReplyStatus.FAILED, error = kind, httpStatus = (error as? LlmException.Http)?.statusCode,
                ))
            }
        }.also { job ->
            job.invokeOnCompletion { cause ->
                // 停止可能发生在协程首次获得执行机会之前，此时 body 的 catch 不会运行。
                if (cause is CancellationException && turn.reply.value.status in setOf(ChatReplyStatus.WAITING, ChatReplyStatus.STREAMING)) {
                    turn.update(turn.reply.value.copy(status = ChatReplyStatus.STOPPED))
                }
                state.update { it.copy(isGenerating = false) }
            }
            job.start()
        }
    }
}

private fun ChatReply.finishTool(callId: String, result: ToolResult): ChatReply = copy(tools = tools.map { activity ->
    if (activity.callId != callId || activity.status != ChatToolStatus.RUNNING) activity
    else when (result) {
        is ToolResult.Success -> activity.copy(status = ChatToolStatus.SUCCEEDED, count = result.count, truncated = result.truncated)
        is ToolResult.Failure -> activity.copy(status = ChatToolStatus.FAILED, error = result.error)
        is ToolResult.Displayed -> activity.copy(status = ChatToolStatus.SUCCEEDED, count = result.rows, truncated = result.truncated)
    }
})

private fun ChatReply.endRunningTools(status: ChatToolStatus, error: ToolError? = null): ChatReply =
    copy(tools = tools.map { if (it.status == ChatToolStatus.RUNNING) it.copy(status = status, error = error) else it })
