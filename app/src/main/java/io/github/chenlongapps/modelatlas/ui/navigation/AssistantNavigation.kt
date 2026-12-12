package io.github.chenlongapps.modelatlas.ui.navigation

import android.view.WindowInsets
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.util.lerp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.NavigationBackHandler
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import androidx.navigation3.scene.rememberNavigationEventState
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEventTransitionState
import com.kyant.backdrop.Backdrop
import io.github.chenlongapps.modelatlas.ui.chat.AssistantModelSelection
import io.github.chenlongapps.modelatlas.ui.components.glass.captureGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.components.glass.rememberGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.model.LocalModelSharedTransition
import io.github.chenlongapps.modelatlas.ui.model.ModelDetailContainer
import io.github.chenlongapps.modelatlas.ui.model.ModelDetailTransitionController
import io.github.chenlongapps.modelatlas.ui.model.ModelSharedTransition
import io.github.chenlongapps.modelatlas.ui.model.ModelTransitionDurationMillis
import io.github.chenlongapps.modelatlas.ui.transition.rememberRetainedPageVisibility
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.Serializable

@Serializable
private data object MainDestination : NavKey

@Serializable
private data object AssistantDestination : NavKey

@Serializable
private data class AssistantModelDestination(val modelId: String) : NavKey

/**
 * 管理助手入口和由回复打开的详情；Main 内部保留既有共享转场。
 * 共享底栏绘制在 NavDisplay 之外，路由切换时容器不会重建或闪烁。
 */
@Composable
internal fun AssistantNavigation(
    modifier: Modifier = Modifier,
    onChatClosed: () -> Unit,
    canReturnFromComposer: () -> Boolean,
    sampleNavigationBackdrop: () -> Boolean,
    revealAnchor: () -> AssistantRevealAnchor?,
    mainContent: @Composable (isActive: Boolean) -> Unit,
    chatContent: @Composable (isVisible: Boolean, onBack: () -> Unit, onOpenModel: (AssistantModelSelection) -> Unit) -> Unit,
    modelDetailContent: @Composable (modelId: String, onBack: () -> Unit) -> Unit,
    bottomBar: @Composable BoxScope.(
        isChatOpen: Boolean,
        chatOnStack: Boolean,
        onToggleChat: () -> Unit,
        backdrop: Backdrop?,
        revealProgress: () -> Float,
    ) -> Unit,
) {
    val background = MaterialTheme.colorScheme.surfaceContainerLowest
    val backdrop = rememberGlassBackdrop(background)
    if (LocalInspectionMode.current) {
        Box(modifier) {
            mainContent(true)
            bottomBar(false, false, {}, backdrop) { 0f }
        }
        return
    }
    val backStack = rememberNavBackStack(MainDestination)
    val destination = backStack.last()
    val chatOnStack = destination != MainDestination
    val detailVisible = destination is AssistantModelDestination
    val activeBackdrop = backdrop.takeIf { !detailVisible && (chatOnStack || sampleNavigationBackdrop()) }
    // 只保存已确认的退出意图，不保存入场或手势进度。重建时停在对应端点。
    var closing by rememberSaveable { mutableStateOf(false) }
    val reveal = remember { AssistantReveal(chatOnStack, closing) }
    val modelTransition = remember { ModelDetailTransitionController(detailVisible) }
    // 导航只保存规范 ID，来源和加载时的身份快照只留在本次组合中。
    var modelSelection by remember { mutableStateOf<AssistantModelSelection?>(null) }
    val chatVisible = destination == AssistantDestination && !closing
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    // 弹出助手路由后仍保留阅读／跟随位置；不存对话、草稿或配置。
    val chatReadingState = rememberSaveableStateHolder()
    val closeModel: () -> Unit = {
        if (backStack.last() is AssistantModelDestination) {
            focus.clearFocus(force = true)
            modelTransition.exit()
        }
    }
    val closeChat: () -> Unit = {
        if (backStack.last() == AssistantDestination && !closing) {
            closing = true
            reveal.phase = RevealPhase.Closing
            // 无 IME 时编辑器会随退场停用，圆钮的键盘焦点可以原位保留。
            if (view.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) focus.clearFocus()
            keyboard?.hide()
            onChatClosed()
        }
    }
    LaunchedEffect(reveal) {
        // 接到新方向即取消旧补间，直接用最后绘制的进度开始新一段。
        snapshotFlow { reveal.phase }.collectLatest { phase ->
            when (phase) {
                RevealPhase.Opening, RevealPhase.Restoring -> reveal.settle(phase, 1f, 420)
                RevealPhase.Closing -> {
                    if (reveal.settle(phase, 0f, 360) && closing && backStack.last() == AssistantDestination) {
                        backStack.removeAt(backStack.lastIndex)
                        closing = false
                    }
                }
                RevealPhase.Idle, RevealPhase.Dragging -> Unit
            }
        }
    }
    val currentAnchor by rememberUpdatedState(revealAnchor)
    val currentBackground by rememberUpdatedState(background)
    val latestChatContent by rememberUpdatedState(chatContent)
    val latestMainContent by rememberUpdatedState(mainContent)
    val latestDetailContent by rememberUpdatedState(modelDetailContent)
    val latestCloseChat by rememberUpdatedState(closeChat)
    val openModel: (AssistantModelSelection) -> Unit = { model ->
        if (backStack.last() == AssistantDestination && !closing && reveal.phase != RevealPhase.Dragging) {
            modelSelection = model
            backStack.add(AssistantModelDestination(model.identity.id))
            modelTransition.enter()
        }
    }
    val entries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
        entryProvider = entryProvider {
            entry<MainDestination> {
                latestMainContent(backStack.last() == MainDestination)
            }
            entry<AssistantDestination> {
                // 同 key 的旧 Scene 可能在弹栈后再绘制一帧，不重新开启助手交互。
                val visible = backStack.last() == AssistantDestination && !closing
                var position by remember { mutableStateOf(Offset.Zero) }
                AssistantRetainedPage(
                    interactive = visible,
                    modifier = Modifier
                        .onGloballyPositioned { position = it.positionInRoot() }
                        .circularReveal({ reveal.progress }, { currentAnchor() }, { position })
                        .background(currentBackground),
                ) {
                    chatReadingState.SaveableStateProvider("assistant-reading") {
                        latestChatContent(visible, latestCloseChat, openModel)
                    }
                }
            }
            entry<AssistantModelDestination> { key ->
                ModelDetailContainer(key.modelId) { latestDetailContent(key.modelId, closeModel) }
            }
        },
    )
    val strategies = remember(reveal, modelTransition, backStack) {
        listOf(AssistantSceneStrategy(reveal, modelTransition, { modelSelection }) {
            if (backStack.last() is AssistantModelDestination) backStack.removeAt(backStack.lastIndex)
            modelSelection = null
        })
    }
    val goBack = if (detailVisible) closeModel else closeChat
    val scene = rememberSceneState(entries, strategies, onBack = goBack)
    val back = rememberNavigationEventState(scene)
    // 在当前 Scene 内寻址助手揭示或详情共享转场。
    NavigationBackHandler(
        sceneState = scene,
        state = back,
        onBackCancelled = {
            if (backStack.last() is AssistantModelDestination) modelTransition.cancelBack()
            else if (reveal.phase == RevealPhase.Dragging) reveal.phase = RevealPhase.Restoring
        },
        onBackCompleted = goBack,
    )
    LaunchedEffect(back) {
        snapshotFlow { back.transitionState }.collect { state ->
            if (state is NavigationEventTransitionState.InProgress &&
                coroutineContext[MotionDurationScale]?.scaleFactor != 0f
            ) {
                when (backStack.last()) {
                    is AssistantModelDestination -> modelTransition.seekBack(state.latestEvent.progress)
                    AssistantDestination -> if (!closing) reveal.seekBack(state.latestEvent.progress)
                    else -> Unit
                }
            }
        }
    }
    Box(modifier) {
        NavDisplay(
            sceneState = scene,
            // 不把手势交给 NavDisplay 的场景动画，否则会提前切走同 key 的助手内容。
            navigationEventState = rememberNavigationEventState(scene),
            modifier = Modifier.fillMaxSize().captureGlassBackdrop(activeBackdrop),
            transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
            popTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
        )
        if (!detailVisible) bottomBar(chatVisible, chatOnStack, {
            // 读取实时方向，两个点击落在同一次重组前也能反转；预测性返回独占进度。
            if (back.transitionState !is NavigationEventTransitionState.InProgress) {
                when {
                    backStack.last() == MainDestination || closing -> {
                        if (backStack.last() == MainDestination) backStack.add(AssistantDestination)
                        closing = false
                        reveal.phase = RevealPhase.Opening
                    }
                    canReturnFromComposer() -> closeChat()
                }
            }
        }, activeBackdrop) { reveal.progress }
    }
}

/** Main 的场景身份不变，打开助手只在原布局上方增加一个独立 NavEntry。 */
private data class AssistantScene(
    override val entries: List<NavEntry<NavKey>>,
    private val reveal: AssistantReveal,
    private val modelTransition: ModelDetailTransitionController,
    private val modelSelection: () -> AssistantModelSelection?,
    private val onModelExited: () -> Unit,
) : Scene<NavKey> {
    override val key = entries.first().contentKey
    override val previousEntries = entries.dropLast(1)
    override val content: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            val chat = entries.getOrNull(1)
            val detail = entries.getOrNull(2)
            Box(Modifier.fillMaxSize().drawWithContent {
                if (chat == null || reveal.progress < 1f) drawContent()
            }) {
                entries.first().Content()
            }
            if (chat != null) {
                val selection = modelSelection()
                AssistantModelPages(modelTransition, selection, onModelExited, chat, detail)
            }
        }
    }
}

private class AssistantSceneStrategy(
    private val reveal: AssistantReveal,
    private val modelTransition: ModelDetailTransitionController,
    private val modelSelection: () -> AssistantModelSelection?,
    private val onModelExited: () -> Unit,
) : SceneStrategy<NavKey> {
    override fun SceneStrategyScope<NavKey>.calculateScene(entries: List<NavEntry<NavKey>>): Scene<NavKey> =
        AssistantScene(entries, reveal, modelTransition, modelSelection, onModelExited)
}

@Composable
private fun AssistantModelPages(
    transition: ModelDetailTransitionController,
    selection: AssistantModelSelection?,
    onExited: () -> Unit,
    chat: NavEntry<NavKey>,
    detail: NavEntry<NavKey>?,
) {
    val chatVisibility = rememberRetainedPageVisibility(transition.main, transition::onMainTargetComposed)
    val detailVisibility = rememberRetainedPageVisibility(transition.detail, transition::onDetailTargetComposed)
    val expansionProgress by detailVisibility.transition.animateFloat(
        transitionSpec = { tween(ModelTransitionDurationMillis) }, label = "assistant-model-expansion",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    val expansion = remember { { expansionProgress } }
    var exitFinished by remember { mutableStateOf(false) }
    LaunchedEffect(transition) { transition.run { exitFinished = true } }

    SharedTransitionLayout(Modifier.fillMaxSize()) {
        val sharedScope = this
        val sharedActive = isTransitionActive
        LaunchedEffect(detail, exitFinished, sharedActive) {
            if (detail == null) {
                exitFinished = false
            } else if (exitFinished && !sharedActive) {
                // NavDisplay 同步到新 Scene 前，旧详情仍保持停用。
                onExited()
            }
        }
        Box(Modifier.fillMaxSize().drawWithContent {
            // 保留聊天布局供返回匹配，详情稳定覆盖时不画聊天。
            if (detail == null || transition.active || isTransitionActive || exitFinished) drawContent()
        }) {
            CompositionLocalProvider(LocalModelSharedTransition provides ModelSharedTransition(
                sharedScope, chatVisibility, enabled = true, expansionProgress = expansion,
            )) { chat.Content() }
        }
        if (detail != null) {
            AssistantRetainedPage(interactive = transition.interactive && !exitFinished) {
                CompositionLocalProvider(LocalModelSharedTransition provides ModelSharedTransition(
                    sharedScope, detailVisibility, enabled = true, expansionProgress = expansion,
                    initialIdentity = selection?.identity, source = selection?.source,
                )) { detail.Content() }
            }
        }
    }
}

@Composable
private fun AssistantRetainedPage(
    interactive: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().then(modifier).then(
            if (interactive) Modifier
            else Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { hideFromAccessibility() },
        ),
    ) {
        content()
        if (!interactive) Box(Modifier.matchParentSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        })
    }
}

private enum class RevealPhase { Idle, Opening, Dragging, Restoring, Closing }

private class AssistantReveal(open: Boolean, closing: Boolean) {
    var phase by mutableStateOf(if (closing) RevealPhase.Closing else RevealPhase.Idle)
    var progress by mutableFloatStateOf(if (open && !closing) 1f else 0f)
        private set
    private var dragStart = 1f

    fun seekBack(backProgress: Float) {
        if (phase != RevealPhase.Dragging) dragStart = progress
        phase = RevealPhase.Dragging
        progress = dragStart * (1f - backProgress.coerceIn(0f, 1f))
    }

    suspend fun settle(command: RevealPhase, target: Float, durationMillis: Int): Boolean {
        val duration = (durationMillis * abs(target - progress)).roundToInt()
        if (duration > 0) {
            animate(progress, target, animationSpec = tween(duration, easing = FastOutSlowInEasing)) { value, _ ->
                if (phase == command) progress = value
            }
        }
        if (phase != command) return false
        progress = target
        phase = RevealPhase.Idle
        return true
    }
}

internal data class AssistantRevealAnchor(
    val center: Offset,
    val radius: Float,
    val innerScale: () -> Float = { 1f },
)

internal fun assistantRevealEndRadius(center: Offset, size: Size): Float =
    hypot(maxOf(abs(center.x), abs(size.width - center.x)), maxOf(abs(center.y), abs(size.height - center.y)))

private fun Modifier.circularReveal(
    progress: () -> Float,
    anchor: () -> AssistantRevealAnchor?,
    position: () -> Offset,
): Modifier = drawWithCache {
    val circle = Path()
    onDrawWithContent {
        val fraction = progress()
        val origin = if (fraction < 1f) anchor() else null
        if (origin == null) {
            drawContent()
        } else {
            val center = origin.center - position()
            val radius = lerp(origin.radius * origin.innerScale(), maxOf(origin.radius, assistantRevealEndRadius(center, size)), fraction)
            circle.rewind()
            circle.addOval(Rect(center, radius))
            clipPath(circle) { this@onDrawWithContent.drawContent() }
        }
    }
}
