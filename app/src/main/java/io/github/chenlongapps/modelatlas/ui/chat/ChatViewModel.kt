package io.github.chenlongapps.modelatlas.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatError
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmConfigField
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.config.ConfigFailure
import io.github.chenlongapps.modelatlas.ai.config.ConfigStorageException
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigPrefill
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigRepository
import io.github.chenlongapps.modelatlas.ai.history.ChatHistoryRepository
import io.github.chenlongapps.modelatlas.ai.history.ChatHistoryTurn
import io.github.chenlongapps.modelatlas.ai.history.ChatScrollPosition
import io.github.chenlongapps.modelatlas.ai.history.ChatSession
import io.github.chenlongapps.modelatlas.ai.history.ChatSessionSummary
import io.github.chenlongapps.modelatlas.ai.invalidLlmConfigFields
import io.github.chenlongapps.modelatlas.ai.thinkingOptions
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatEvent
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatLimitReached
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatOrchestrator
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@HiltViewModel
internal class ChatViewModel @Inject constructor(
    private val orchestrator: ChatOrchestrator,
    private val configs: LlmConfigRepository,
    private val prefill: LlmConfigPrefill,
    private val history: ChatHistoryRepository,
    private val clock: Clock,
) : ViewModel() {
    private val state = MutableStateFlow(ChatUiState(configLoading = true))
    val uiState = state.asStateFlow()
    private var config: LlmConfig? = null
    private var draftPrefill: LlmConfig? = null
    private var generation: Generation? = null
    private var nextId = 0L
    private val historyLock = Mutex()
    private var historyObserver: Job? = null
    private var pendingView: Job? = null
    private var currentScroll = ChatScrollPosition()
    private var savedView: ConversationView? = null
    private val failedViews = mutableMapOf<String, ConversationView>()
    private val failedReplies = mutableMapOf<Pair<String, Long>, ReplyCheckpoint>()

    init {
        restoreConfig()
        observeHistory()
    }

    private class Generation(val sessionId: String, val turn: ChatTurn, val conversationKey: Long) {
        val persisted = CompletableDeferred<Boolean>()
        lateinit var job: Job
        var checkpoint: Job? = null
        var finalEnqueued = false
    }

    private data class ConversationView(val id: String, val input: String, val scroll: ChatScrollPosition)
    private data class ReplyCheckpoint(val sessionId: String, val turn: ChatHistoryTurn, val updatedAt: Long)

    private fun observeHistory() {
        historyObserver?.cancel()
        historyObserver = viewModelScope.launch {
            history.observeSessions().catch {
                state.update { it.copy(historyError = true) }
            }.collect { sessions -> state.update { it.copy(history = sessions) } }
        }
    }

    fun retryHistory() {
        if (state.value.historyLoading) return
        state.update { it.copy(historyError = false) }
        flushHistory()
        writeHistory {
            failedViews.values.toList().forEach { saveView(it) }
            failedReplies.values.toList().forEach { saveReply(it) }
        }
        observeHistory()
    }

    fun selectConversation(id: String) {
        val current = state.value
        if (!current.canManageHistory || current.conversationId == id) return
        stop()
        persistView()
        state.update { it.copy(historyLoading = true, historyError = false) }
        writeHistory(onFailure = ::finishHistoryLoad) {
            val selected = checkNotNull(history.select(id))
            showConversation(selected)
        }
    }

    fun renameConversation(id: String, title: String) {
        val name = title.trim().limitChatTitle().trimEnd()
        if (!state.value.canManageHistory || name.isEmpty()) return
        writeHistory { history.rename(id, name) }
    }

    fun setConversationPinned(id: String, pinned: Boolean) {
        if (!state.value.canManageHistory) return
        writeHistory { history.setPinned(id, pinned) }
    }

    fun deleteConversation(id: String) {
        val current = state.value
        if (!current.canManageHistory) return
        val active = current.conversationId == id
        if (active) {
            stop()
            persistView()
            state.update { it.copy(historyLoading = true, historyError = false) }
        }
        writeHistory(onFailure = { if (active) finishHistoryLoad() }) {
            history.delete(id)
            failedViews.remove(id)
            failedReplies.keys.removeAll { (sessionId, _) -> sessionId == id }
            if (active) showConversation(null)
        }
    }

    private val ChatUiState.canManageHistory: Boolean
        get() = !historyLoading && !configSaving && configDraft == null

    private fun finishHistoryLoad() {
        state.update { it.copy(historyLoading = false) }
    }

    private fun showConversation(session: ChatSession?) {
        val workingView = session?.let { failedViews[it.id] }
        currentScroll = workingView?.scroll ?: session?.scroll ?: ChatScrollPosition()
        savedView = session?.let { ConversationView(it.id, it.input, it.scroll) }
        val turns = session?.turns?.map { stored ->
            val saved = failedReplies[session.id to stored.id]?.turn ?: stored
            ChatTurn(saved.id, saved.user).apply {
                exchange = saved.exchange
                update(saved.reply)
            }
        }.orEmpty()
        nextId = turns.lastOrNull()?.id ?: 0L
        state.update { it.copy(
            conversationId = session?.id,
            conversationKey = it.conversationKey + 1,
            turns = turns,
            input = workingView?.input ?: session?.input.orEmpty(),
            scroll = currentScroll,
            historyLoading = false,
        ) }
    }

    fun saveScroll(conversationKey: Long, position: ChatScrollPosition) {
        if (state.value.conversationKey != conversationKey || position == currentScroll) return
        currentScroll = position
        scheduleViewCheckpoint()
    }

    private fun scheduleViewCheckpoint() {
        if (state.value.conversationId == null || pendingView?.isActive == true) return
        pendingView = viewModelScope.launch {
            delay(VIEW_CHECKPOINT_DELAY)
            pendingView = null
            persistView()
        }
    }

    private fun persistView() {
        pendingView?.cancel()
        pendingView = null
        val current = state.value
        val id = current.conversationId ?: return
        val view = ConversationView(id, current.input, currentScroll)
        writeHistory { saveView(view) }
    }

    private suspend fun saveView(view: ConversationView) {
        if (view == savedView && view.id !in failedViews) return
        failedViews[view.id] = view
        history.saveView(view.id, view.input, view.scroll)
        failedViews.remove(view.id)
        if (state.value.conversationId == view.id) savedView = view
    }

    private suspend fun saveReply(checkpoint: ReplyCheckpoint) {
        val key = checkpoint.sessionId to checkpoint.turn.id
        failedReplies[key] = checkpoint
        history.checkpointTurn(checkpoint.sessionId, checkpoint.turn, checkpoint.updatedAt)
        failedReplies.remove(key)
    }

    private fun checkpoint(run: Generation) {
        run.checkpoint?.cancel()
        run.checkpoint = null
        val snapshot = ReplyCheckpoint(run.sessionId, run.turn.snapshot(), clock.millis())
        writeHistory {
            if (run.persisted.await()) saveReply(snapshot)
        }
    }

    fun flushHistory() {
        state.update { it.copy(scroll = currentScroll) }
        persistView()
        generation?.takeUnless { it.finalEnqueued }?.let(::checkpoint)
    }

    fun leaveAssistant() {
        stop()
        flushHistory()
    }

    override fun onCleared() {
        stop()
        persistView()
        super.onCleared()
    }

    private fun writeHistory(onFailure: () -> Unit = {}, write: suspend () -> Unit) {
        // 入队顺序就是用户操作顺序；已接收的本地写入继续完成，即使界面此时销毁。
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                try {
                    historyLock.withLock { write() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    state.update { it.copy(historyError = true) }
                    onFailure()
                }
            }
        }
    }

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

    fun setInput(text: String) {
        val current = state.value
        if (current.historyLoading || text == current.input) return
        state.update { it.copy(input = text) }
        scheduleViewCheckpoint()
    }

    fun startNewChat() {
        if (!state.value.canStartNewChat) return
        leaveConversation()
    }

    private fun leaveConversation() {
        val current = state.value
        stop()
        persistView()
        showConversation(null)
        if (current.conversationId != null) writeHistory { history.select(null) }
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
        protocol = source?.protocol ?: LlmProtocol.CHAT_COMPLETIONS,
        reasoningEffort = source?.reasoningEffort,
        thinkingBudget = source?.thinkingBudget?.toString().orEmpty(),
    )

    fun editCatalogTools(enabled: Boolean) {
        val current = state.value
        val draft = current.configDraft ?: return
        if (current.configSaving || current.configLoading || current.configLoadFailed) return
        state.update { it.copy(configDraft = draft.copy(catalogToolsEnabled = enabled)) }
    }

    fun usePlainChat() {
        val current = state.value
        if (!current.canStartRequest || current.turns.lastOrNull()?.reply?.value?.error != ChatError.TOOLS_UNSUPPORTED) return
        state.update { it.copy(catalogToolsEnabled = false) }
    }

    fun editConfig(baseUrl: String, apiKey: String, modelId: String) = updateConfigDraft {
        val options = it.protocol.thinkingOptions(modelId.trim())
        it.copy(
            baseUrl = baseUrl, apiKey = apiKey, modelId = modelId,
            reasoningEffort = it.reasoningEffort?.takeIf(options.efforts::contains),
            thinkingBudget = if (options.budget.isEmpty()) "" else it.thinkingBudget,
        )
    }

    fun editProtocol(protocol: LlmProtocol) = updateConfigDraft {
        if (it.protocol == protocol) it else it.copy(protocol = protocol, reasoningEffort = null, thinkingBudget = "")
    }

    fun editReasoningEffort(effort: LlmReasoningEffort?) = updateConfigDraft {
        if (effort == null || effort in it.protocol.thinkingOptions(it.modelId.trim()).efforts) {
            it.copy(reasoningEffort = effort, thinkingBudget = "")
        } else it
    }

    fun editThinkingBudget(budget: String) = updateConfigDraft {
        if (it.protocol.thinkingOptions(it.modelId.trim()).budget.isEmpty()) it
        else it.copy(thinkingBudget = budget, reasoningEffort = if (budget.isEmpty()) it.reasoningEffort else null)
    }

    private fun ChatConfigDraft.validateFields() = buildSet {
        addAll(invalidLlmConfigFields(baseUrl.trim(), apiKey, modelId.trim(), protocol))
        if (thinkingBudget.isNotBlank()) {
            val parsed = thinkingBudget.trim().toIntOrNull()
            if (parsed == null || !protocol.thinkingOptions(modelId.trim()).acceptsBudget(parsed)) {
                add(LlmConfigField.THINKING_BUDGET)
            }
        }
    }

    private fun updateConfigDraft(edit: (ChatConfigDraft) -> ChatConfigDraft) {
        val current = state.value
        val draft = current.configDraft ?: return
        if (current.configSaving || current.configLoading || current.configLoadFailed) return
        val edited = edit(draft)
        val changed = config?.let {
            it.baseUrl != edited.baseUrl.trim() || it.apiKey != edited.apiKey || it.modelId != edited.modelId.trim() ||
                it.protocol != edited.protocol || it.reasoningEffort != edited.reasoningEffort ||
                it.thinkingBudget?.toString().orEmpty() != edited.thinkingBudget.trim()
        } ?: true
        val invalidFields = if (draft.invalidFields.isEmpty()) emptySet()
            else edited.validateFields().intersect(draft.invalidFields)
        state.update { it.copy(
            configDraft = edited.copy(invalidFields = invalidFields, changed = changed), configFailure = null,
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
        val invalidFields = draft.validateFields()
        if (invalidFields.isNotEmpty()) {
            state.update { it.copy(configDraft = draft.copy(invalidFields = invalidFields)) }
            return
        }
        if (!draft.changed && draft.catalogToolsEnabled != state.value.catalogToolsEnabled) {
            state.update { it.copy(configDraft = null, catalogToolsEnabled = draft.catalogToolsEnabled) }
            return
        }
        val candidate = LlmConfig(
            baseUrl, draft.apiKey, modelId, protocol = draft.protocol,
            reasoningEffort = draft.reasoningEffort, thinkingBudget = draft.thinkingBudget.trim().toIntOrNull(),
        )
        state.update { it.copy(configSaving = true, configFailure = null) }
        viewModelScope.launch {
            try {
                configs.save(candidate)
                config = candidate
                draftPrefill = null
                if (draft.changed && state.value.conversationId != null) leaveConversation()
                state.update { it.copy(
                    modelId = candidate.modelId, configDraft = null, configSaving = false,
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
                leaveConversation()
                state.update { it.copy(modelId = null, configDraft = draftFromConfig(),
                    configSaving = false, configLoadFailed = false, confirmClearConfig = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // 删除可能已提交磁盘但密钥清理失败；禁用旧凭据，要求重试读取或清除。
                config = null
                state.update { it.copy(modelId = null, configDraft = draftFromConfig(),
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
        val current = state.value
        if (!current.canStartRequest || message.isEmpty()) return
        val id = current.conversationId ?: UUID.randomUUID().toString()
        val turn = ChatTurn(++nextId, message)
        val run = Generation(id, turn, current.conversationKey)
        val input = if (clearInput) "" else current.input
        currentScroll = ChatScrollPosition()
        state.update { it.copy(conversationId = id, turns = it.turns + turn, input = input) }
        val firstReply = turn.snapshot()
        val view = ConversationView(id, input, currentScroll)
        writeHistory(onFailure = {
            if (state.value.conversationKey == run.conversationKey && state.value.turns.lastOrNull() === turn) {
                state.update { it.copy(
                    conversationId = current.conversationId,
                    turns = current.turns,
                    input = it.input.ifEmpty { if (clearInput) text else current.input },
                ) }
            }
            run.persisted.complete(false)
        }) {
            val updatedAt = clock.millis()
            if (current.conversationId == null) {
                history.create(ChatSessionSummary(id, defaultTitle(message), updatedAt), firstReply, view.input, view.scroll)
            } else {
                history.appendTurn(id, firstReply, view.input, view.scroll, updatedAt)
            }
            if (state.value.conversationKey == run.conversationKey) savedView = view
            run.persisted.complete(true)
        }
        generate(run)
    }

    /** 仅末轮可重试；替换该轮失败内容，不再添加 user、不自动续接部分结果。 */
    fun retry() {
        val current = state.value
        if (!current.canStartRequest) return
        val id = current.conversationId ?: return
        val turn = current.turns.lastOrNull() ?: return
        val previous = turn.reply.value
        if (previous.status !in setOf(ChatReplyStatus.FAILED, ChatReplyStatus.STOPPED)) return
        val run = Generation(id, turn, current.conversationKey)
        turn.update(ChatReply(attempt = previous.attempt + 1))
        val waiting = turn.snapshot()
        writeHistory(onFailure = {
            turn.update(previous)
            run.persisted.complete(false)
        }) {
            history.checkpointTurn(id, waiting, clock.millis())
            run.persisted.complete(true)
        }
        generate(run)
    }

    fun stop() {
        val run = generation ?: return
        run.job.cancel()
        finishGeneration(run, interrupted = true)
    }

    private fun generate(run: Generation) {
        val currentConfig = config ?: return
        val current = state.value
        val turn = run.turn
        val history = current.turns.takeWhile { it !== turn }.mapNotNull(ChatTurn::exchange)
        state.update { it.copy(isGenerating = true) }
        // 先保存 Job 再启动；同帧重复发送／停止也有确定的防重入和取消对象。
        run.job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                if (!run.persisted.await()) return@launch
                val target = state.value
                if (target.conversationKey != run.conversationKey || target.turns.lastOrNull() !== turn) return@launch
                val completed = orchestrator.generate(currentConfig, history, turn.user, current.catalogToolsEnabled) { event ->
                    if (!run.job.isActive) return@generate
                    val reply = turn.reply.value
                    turn.update(when (event) {
                        is ChatEvent.TextDelta -> reply.endReasoning().appendText(event)
                        is ChatEvent.ReasoningDelta -> reply.appendReasoning(event)
                        ChatEvent.ReasoningEnded -> reply.endReasoning()
                        is ChatEvent.DataComponent -> reply.appendBlock(ChatContentBlock.Data(event.component))
                        is ChatEvent.ToolStarted -> reply.appendBlock(ChatToolActivity(
                            event.callId, event.invocation, call = event.call, visible = event.visible,
                        ))
                        is ChatEvent.ToolFinished -> reply.finishTool(event.callId, event.result)
                    })
                    scheduleCheckpoint(run)
                }
                ensureActive()
                turn.exchange = completed.exchange
                turn.update(turn.reply.value.copy(status = ChatReplyStatus.COMPLETE, finishReason = completed.finishReason))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val kind = when (error) {
                    is LlmException.Network -> ChatError.NETWORK
                    is LlmException.Timeout -> ChatError.TIMEOUT
                    is LlmException.Http -> ChatError.HTTP
                    is LlmException.Protocol -> ChatError.PROTOCOL
                    is LlmException.Remote -> ChatError.REMOTE
                    is LlmException.Incomplete, is LlmException.Terminated -> ChatError.REMOTE
                    is LlmException.ToolsUnsupported -> ChatError.TOOLS_UNSUPPORTED
                    is LlmException.UnsupportedContinuation -> ChatError.UNSUPPORTED_CONTINUATION
                    is ChatLimitReached -> ChatError.LIMIT
                    else -> ChatError.UNKNOWN
                }
                val toolError = if (kind == ChatError.TIMEOUT) ToolError.TIMEOUT else ToolError.QUERY_FAILED
                val partial = turn.reply.value.endReasoning(interrupted = true)
                    .endRunningTools(ChatToolStatus.FAILED, toolError)
                turn.update(partial.copy(
                    status = ChatReplyStatus.FAILED, error = kind, httpStatus = (error as? LlmException.Http)?.statusCode,
                ))
            }
        }
        generation = run
        run.job.invokeOnCompletion { cause ->
            finishGeneration(run, interrupted = cause is CancellationException)
            if (generation === run) {
                generation = null
                state.update { it.copy(isGenerating = false) }
            }
        }
        run.job.start()
    }

    private fun scheduleCheckpoint(run: Generation) {
        if (run.checkpoint?.isActive == true) return
        run.checkpoint = viewModelScope.launch {
            delay(REPLY_CHECKPOINT_DELAY)
            run.checkpoint = null
            checkpoint(run)
        }
    }

    private fun finishGeneration(run: Generation, interrupted: Boolean) {
        if (run.finalEnqueued) return
        run.finalEnqueued = true
        val reply = run.turn.reply.value
        if (interrupted && reply.status in setOf(ChatReplyStatus.WAITING, ChatReplyStatus.STREAMING)) {
            val partial = reply.endReasoning(interrupted = true).endRunningTools(ChatToolStatus.CANCELLED)
            run.turn.update(partial.copy(status = ChatReplyStatus.STOPPED))
        }
        // 在切换或删除前排入末次快照，且始终写回生成开始时绑定的会话。
        checkpoint(run)
    }

    private companion object {
        const val VIEW_CHECKPOINT_DELAY = 350L
        const val REPLY_CHECKPOINT_DELAY = 650L
    }

    private fun defaultTitle(message: String): String = message.lineSequence().first().trim().limitChatTitle().trimEnd()
}

private fun ChatTurn.snapshot() = ChatHistoryTurn(id, user, reply.value, exchange)

private fun ChatReply.appendBlock(block: ChatContentBlock): ChatReply =
    copy(blocks = blocks + block, status = ChatReplyStatus.STREAMING)

private fun ChatReply.appendText(event: ChatEvent.TextDelta): ChatReply {
    val previous = blocks.lastOrNull() as? ChatContentBlock.Markdown
        ?: return appendBlock(ChatContentBlock.Markdown(event.text))
    val separator = if (event.startsResponse) "\n\n" else ""
    return copy(blocks = blocks.dropLast(1) + previous.copy(text = previous.text + separator + event.text))
}

private fun ChatReply.appendReasoning(event: ChatEvent.ReasoningDelta): ChatReply {
    val previous = blocks.lastOrNull() as? ChatContentBlock.Reasoning
    if (previous?.startedAt == null) {
        val startedAt = if (event.completeInChunk) null else TimeSource.Monotonic.markNow()
        return appendBlock(ChatContentBlock.Reasoning(event.text, startedAt = startedAt))
    }
    return copy(blocks = blocks.dropLast(1) + previous.copy(text = previous.text + event.text))
}

private fun ChatReply.endReasoning(interrupted: Boolean = false): ChatReply {
    val previous = blocks.lastOrNull() as? ChatContentBlock.Reasoning ?: return this
    val duration = previous.startedAt?.elapsedNow() ?: return this
    return copy(blocks = blocks.dropLast(1) + previous.copy(
        startedAt = null, durationMillis = duration.inWholeMilliseconds, interrupted = interrupted,
    ))
}

private fun ChatReply.finishTool(callId: String, result: ToolResult): ChatReply {
    val index = blocks.indexOfLast { it is ChatToolActivity && it.callId == callId && it.status == ChatToolStatus.RUNNING }
    if (index < 0) return this
    val activity = blocks[index] as ChatToolActivity
    val content = result.toContent()
    val finished = when (result) {
        is ToolResult.Success -> activity.copy(
            status = ChatToolStatus.SUCCEEDED, count = result.count, truncated = result.truncated, resultContent = content,
        )
        is ToolResult.Failure -> activity.copy(status = ChatToolStatus.FAILED, error = result.error, resultContent = content)
        is ToolResult.Displayed -> activity.copy(
            status = ChatToolStatus.SUCCEEDED, count = result.rows, truncated = result.truncated, resultContent = content,
        )
    }
    return copy(blocks = blocks.toMutableList().apply { this[index] = finished })
}

private fun ChatReply.endRunningTools(status: ChatToolStatus, error: ToolError? = null): ChatReply =
    copy(blocks = blocks.map {
        if (it is ChatToolActivity && it.status == ChatToolStatus.RUNNING) it.copy(status = status, error = error) else it
    })
