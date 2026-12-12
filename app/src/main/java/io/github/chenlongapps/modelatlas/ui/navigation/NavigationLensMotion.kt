package io.github.chenlongapps.modelatlas.ui.navigation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.tanh

/** Pager 拥有页面选择；底栏手势临时拥有绘制位置，两者通过显式所有权交接。 */
internal class NavigationLensMotion(
    private val pager: PagerState,
    private val scope: CoroutineScope,
    private val spec: NavigationLensSpec = NavigationLensSpec(),
) {
    private val range get() = 0f..(pager.pageCount - 1).coerceAtLeast(0).toFloat()
    private val pagerPosition get() = pager.currentPage + pager.currentPageOffsetFraction

    private val center = NavigationLensSpring(pagerPosition)
    private val forwardExtra = NavigationLensSpring()
    private val backwardExtra = NavigationLensSpring()
    private val pressSpring = NavigationLensSpring()
    private val liftSpring = NavigationLensSpring()
    /** 外部页面滑动开始时的透镜—页面位置差，按弹簧收敛到零。 */
    private val pagerOffset = NavigationLensSpring()
    /** 整个底栏的按压浮起量，0 为静止，1 为完全按下。 */
    private val barLiftSpring = NavigationLensSpring()

    /**
     * 所有高频值共用一个帧计数作为快照信号。几何与绘制读取这个计数，
     * 因此每帧只产生一次布局／绘制失效，而不是五个独立状态依次通知。
     */
    private var frameTick by mutableIntStateOf(0)
    private var visualPageState by mutableIntStateOf(pager.currentPage)

    private var dragging = false
    private var ownsMotion = false
    private var held = false
    private var barPressed = false
    private var settleFromDrag = false
    private var dragVelocity = 0f
    private var dragSampled = false
    private var dragQuietTime = 0f
    private var tapRemaining = 0f
    private var travelForward = true
    /** 图标形状只在来源与目标之间交接，不因透镜飞过中间标签而逐个点亮。 */
    private var originPage = pager.currentPage
    private var targetPage = pager.currentPage
    /** 拖动和页面滑动时让相邻两个标签随覆盖连续交接；点击飞行只交接来源与目标。 */
    private var continuousFill = false

    private var request: Job? = null
    private var requestedPage: Int? = null
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    val visualSelected: Int get() = visualPageState

    val position: Float
        get() {
            frameTick
            return center.value
        }

    val velocity: Float
        get() {
            frameTick
            return center.velocity
        }

    val press: Float
        get() {
            frameTick
            return pressSpring.value
        }

    val lift: Float
        get() {
            frameTick
            return liftSpring.value
        }

    private var currentOptics = NavigationLensOptics(0f)
    val optics: NavigationLensOptics
        get() {
            frameTick
            return currentOptics
        }

    val barLift: Float
        get() {
            frameTick
            return barLiftSpring.value
        }

    fun geometry(tabs: NavigationTabGeometry, baseHeight: Float): NavigationLensGeometry {
        frameTick
        return navigationLensGeometry(
            tabs = tabs,
            position = center.value,
            forwardExtra = forwardExtra.value,
            backwardExtra = backwardExtra.value,
            press = pressSpring.value,
            lift = liftSpring.value,
            baseHeight = baseHeight,
            spec = spec,
        )
    }

    fun coverage(index: Int): Float {
        frameTick
        return navigationLensCoverage(center.value, index)
    }

    /** 图标填色只发生在来源与目标标签，透镜路过时不会把中间标签连成一串选中态。 */
    fun fill(index: Int): Float {
        frameTick
        val engaged = if (continuousFill) {
            val low = floor(center.value).toInt()
            val high = ceil(center.value).toInt()
            index == low || index == high
        } else {
            index == originPage || index == targetPage
        }
        if (!engaged) return 0f
        return navigationLensCoverage(center.value, index)
    }

    /** 领先端是否在物理右侧；RTL 下由逻辑方向镜像。 */
    fun leadsRight(direction: Float): Boolean {
        frameTick
        val forward = boundedEdge(forwardExtra.value, spec.stretchLimit)
        val backward = boundedEdge(backwardExtra.value, spec.stretchLimit)
        if (abs(forward - backward) < 0.0005f) return true
        return if (forward > backward) direction > 0f else direction < 0f
    }

    fun lensShape(direction: Float): androidx.compose.foundation.shape.AbsoluteRoundedCornerShape {
        frameTick
        val leadRight = leadsRight(direction)
        val trailPercent = navigationLensTrailPercent(
            boundedEdge(forwardExtra.value, spec.stretchLimit),
            boundedEdge(backwardExtra.value, spec.stretchLimit),
            spec.stretchLimit,
        )
        val leftPercent = if (leadRight) trailPercent else 50
        val rightPercent = if (leadRight) 50 else trailPercent
        val left = androidx.compose.foundation.shape.CornerSize(leftPercent)
        val right = androidx.compose.foundation.shape.CornerSize(rightPercent)
        return androidx.compose.foundation.shape.AbsoluteRoundedCornerShape(
            topLeft = left,
            topRight = right,
            bottomRight = right,
            bottomLeft = left,
        )
    }

    suspend fun followPagerGestures() = coroutineScope {
        launch {
            pager.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) {
                    // 用户接管页面滑动：取消尚未完成的跳页请求，透镜带着现有位置差追平页面。
                    if (!dragging) {
                        pagerOffset.value = center.value - pagerPosition
                        // 页面手势立即接管速度：只继承位置差，避免旧点击的动量把透镜带离手指。
                        pagerOffset.velocity = 0f
                        pagerOffset.target = 0f
                    }
                    interruptRequest()
                    ownsMotion = false
                    wake()
                }
            }
        }
        launch {
            snapshotFlow { pagerPosition }.collect { positionNow ->
                if (!ownsMotion || dragging) {
                    wake()
                } else if (requestedPage == null && !pager.isScrollInProgress &&
                    abs(center.value - positionNow) > 0.05f
                ) {
                    // 外部程序化翻页：页面已经停稳且没有在途请求时，不再让旧目标压住页面。
                    pagerOffset.value = (center.value - positionNow).coerceIn(-2f, 2f)
                    pagerOffset.velocity = 0f
                    pagerOffset.target = 0f
                    ownsMotion = false
                    wake()
                }
            }
        }
    }

    fun select(page: Int, navigate: suspend (Int) -> Unit): Boolean {
        val target = page.coerceIn(range.start.toInt(), range.endInclusive.toInt())
        if (dragging || requestedPage == target) return false
        if (target == pager.currentPage && !pager.isScrollInProgress && requestedPage == null &&
            abs(center.value - target) < 0.01f
        ) {
            return false
        }
        val previous = interruptRequest()
        ownsMotion = true
        settleFromDrag = false
        continuousFill = false
        pagerOffset.snapTo(0f)
        originPage = center.value.roundToInt().coerceIn(range.start.toInt(), range.endInclusive.toInt())
        targetPage = target
        visualPageState = originPage
        travelForward = target >= center.value
        tapRemaining = 0.10f
        center.target = target.toFloat()
        wake()
        startRequest(target) {
            previous?.join()
            navigate(target)
            awaitLensSettled(target)
        }
        return true
    }

    fun press() {
        held = true
        wake()
    }

    /** 底栏任意位置按下时整条玻璃浮起；不消费触摸，交给标签或助手按钮处理。 */
    fun barPress() {
        barPressed = true
        wake()
    }

    fun barRelease() {
        barPressed = false
        wake()
    }

    fun drag(position: Float, velocity: Float) {
        if (!dragging) {
            interruptRequest()
            tapRemaining = 0f
            dragging = true
            ownsMotion = false
            pagerOffset.snapTo(0f)
        }
        held = true
        center.value = position.coerceIn(range)
        center.target = center.value
        center.velocity = velocity.coerceIn(-8f, 8f)
        dragVelocity = center.velocity
        dragSampled = true
        dragQuietTime = 0f
        val nearest = center.value.roundToInt().coerceIn(range.start.toInt(), range.endInclusive.toInt())
        originPage = nearest
        targetPage = nearest
        visualPageState = nearest
        continuousFill = true
        tick()
        wake()
    }

    fun release(navigate: (suspend (Int) -> Unit)? = null) {
        held = false
        if (!dragging) {
            // 只在透镜上点按、没有拖动时也要让抬起弹簧回落。
            wake()
            return
        }
        dragging = false
        val from = center.value
        val velocity = center.velocity
        dragVelocity = 0f
        if (navigate == null && pager.isScrollInProgress) {
            ownsMotion = false
            settleFromDrag = false
            pagerOffset.value = center.value - pagerPosition
            pagerOffset.velocity = 0f
            pagerOffset.target = 0f
            wake()
            return
        }
        val target = if (navigate == null) pager.currentPage else from.roundToInt().coerceIn(range.start.toInt(), range.endInclusive.toInt())
        val changed = navigate != null && (target != pager.currentPage || pager.isScrollInProgress)
        originPage = from.roundToInt().coerceIn(range.start.toInt(), range.endInclusive.toInt())
        targetPage = target
        visualPageState = originPage
        continuousFill = false
        settle(target, from, velocity, navigate.takeIf { changed })
    }

    /** 驱动所有弹簧；空闲时挂起在 [wakeSignal] 上，不占用帧回调。 */
    suspend fun run(initialFrameSeconds: Float, frameDelta: (suspend () -> Float)? = null) {
        var lastFrame = 0L
        while (true) {
            if (frameDelta != null) {
                // 外部时钟按序消费所有帧，包括静止帧，不能把暂停期间的步数留给下一次点击。
                val dt = frameDelta()
                if (wakeSignal.tryReceive().isSuccess || !isIdle()) advance(dt)
                continue
            }
            if (isIdle()) {
                wakeSignal.receive()
                lastFrame = 0L
            }
            val now = withFrameNanos { it }
            val rawDt = if (lastFrame == 0L) {
                initialFrameSeconds
            } else {
                ((now - lastFrame) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
            }
            lastFrame = now
            val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
            if (scale <= 0f) snapToTargets() else advance((rawDt / scale).coerceAtMost(1f))
        }
    }

    private fun advance(elapsed: Float) {
        // 点击的边缘与中心都用解析解。短子步让随速度变化的光学驱动在不同帧率下同步。
        val count = if (ownsMotion && !settleFromDrag) ceil(elapsed * 240f).toInt().coerceAtLeast(1) else 1
        repeat(count) { step(elapsed / count) }
        tick()
    }

    private fun step(dt: Float) {
        val oldPosition = center.value
        val oldVelocity = center.velocity
        val travelling = ownsMotion && !settleFromDrag
        if (dragging) {
            if (dragSampled) {
                dragQuietTime = 0f
                dragSampled = false
            } else {
                dragQuietTime += dt
            }
            if (dragQuietTime > 1f / 30f) {
                // 手指停住约 33 ms 后，残留速度开始衰减；不用墙钟，测试和预览帧时钟同样有效。
                dragVelocity *= exp(-dt / 0.06f)
                center.velocity = dragVelocity
            }
        }

        when {
            dragging -> {
                center.target = center.value
            }
            !ownsMotion -> {
                pagerOffset.step(dt, spec.pagerHandoffStiffness, spec.pagerHandoffDampingRatio)
                val target = (pagerPosition + pagerOffset.value).coerceIn(range)
                val followVelocity = if (dt > 0f) {
                    ((target - center.value) / dt).coerceIn(-12f, 12f)
                } else {
                    0f
                }
                center.value = target
                center.velocity = followVelocity
                center.target = target
                continuousFill = true
                val nearest = target.roundToInt().coerceIn(range.start.toInt(), range.endInclusive.toInt())
                if (nearest != targetPage) {
                    originPage = targetPage
                    targetPage = nearest
                    visualPageState = nearest
                }
            }
            else -> {
                val stiffness = if (settleFromDrag) spec.settleStiffness else spec.travelStiffness
                val damping = if (settleFromDrag) spec.settleDampingRatio else spec.travelDampingRatio
                center.step(dt, stiffness, damping)
                if (navigationLensCoverage(center.value, targetPage) >= 0.5f &&
                    visualPageState != targetPage
                ) {
                    // 文字选中态等透镜真正覆盖目标后再交接，避免中途先亮起结论。
                    visualPageState = targetPage
                }
                if (!pager.isScrollInProgress &&
                    abs(center.value - pagerPosition) < 0.02f &&
                    center.isSettled
                ) {
                    // Pager 已经落到同一标签：交还所有权，后续页面偏移直接跟随。
                    ownsMotion = false
                    settleFromDrag = false
                }
            }
        }

        if (travelling) {
            forwardExtra.travelEdge(1f, oldPosition, oldVelocity, center, travelForward, spec, dt)
            backwardExtra.travelEdge(-1f, oldPosition, oldVelocity, center, !travelForward, spec, dt)
        } else {
            stepShape(dt, center.velocity)
        }

        pressSpring.target = if (held) 1f else 0f
        pressSpring.step(dt, spec.pressStiffness, spec.pressDampingRatio)
        // 普通点击短暂成形，随后让速度接管衰减。连续点击续期，不重置高度或速度。
        val speed = tanh(abs(center.velocity) / spec.stretchSpeedReference)
        liftSpring.target = when {
            held -> 1f
            tapRemaining > 0f -> 0.60f
            travelling -> 0.60f * speed
            else -> 0f
        }
        tapRemaining = (tapRemaining - dt).coerceAtLeast(0f)
        val rising = liftSpring.target > liftSpring.value
        liftSpring.step(dt, if (rising) spec.liftStiffness else spec.subsideStiffness, spec.liftDampingRatio)
        barLiftSpring.target = if (barPressed) 1f else 0f
        barLiftSpring.step(
            dt,
            if (barPressed) spec.barPressStiffness else spec.barReleaseStiffness,
            if (barPressed) spec.barPressDampingRatio else spec.barReleaseDampingRatio,
        )
        // 松手后把亚像素残量归零，避免整栏长期保留 1.0000x 的缩放。
        if (!barPressed && barLiftSpring.isSettled) barLiftSpring.snapTo(0f)
    }

    private fun stepShape(dt: Float, driveVelocity: Float) {
        val speed = abs(driveVelocity)
        val normalized = (speed / spec.stretchSpeedReference).coerceIn(0f, 4f)
        val stretch = spec.stretchLimit * tanh(normalized)
        val lead = stretch
        val trail = stretch * spec.trailStretchRatio
        val movingForward = driveVelocity >= 0f
        forwardExtra.target = if (movingForward) lead else trail
        backwardExtra.target = if (movingForward) trail else lead
        if (movingForward) {
            forwardExtra.step(dt, 1400f, 0.85f)
            backwardExtra.step(dt, 520f, 0.8f)
        } else {
            forwardExtra.step(dt, 520f, 0.8f)
            backwardExtra.step(dt, 1400f, 0.85f)
        }
    }

    private fun snapToTargets() {
        tapRemaining = 0f
        if (dragging) {
            center.velocity = 0f
            center.target = center.value
            dragVelocity = 0f
        } else if (ownsMotion) {
            center.snapTo(center.target.coerceIn(range))
        } else {
            center.snapTo(pagerPosition.coerceIn(range))
        }
        settleFromDrag = false
        continuousFill = false
        pagerOffset.snapTo(0f)
        originPage = center.value.roundToInt().coerceIn(range.start.toInt(), range.endInclusive.toInt())
        targetPage = originPage
        visualPageState = originPage
        forwardExtra.snapTo(0f)
        backwardExtra.snapTo(0f)
        pressSpring.snapTo(if (held) 1f else 0f)
        liftSpring.snapTo(if (held) 1f else 0f)
        barLiftSpring.snapTo(if (barPressed) 1f else 0f)
        tick()
    }

    private fun isIdle(): Boolean {
        // 手指按住但没有移动时不占用帧回调；下一次 MOVE 会重新唤醒。
        if (!dragging && !ownsMotion && abs(center.value - pagerPosition) > 0.001f) return false
        return tapRemaining <= 0f && center.isSettled &&
            forwardExtra.isSettled &&
            backwardExtra.isSettled &&
            pressSpring.isSettled &&
            liftSpring.isSettled &&
            barLiftSpring.isSettled &&
            pagerOffset.isSettled
    }

    private fun tick() {
        val speed = tanh(abs(center.velocity) / spec.stretchSpeedReference)
        currentOptics = NavigationLensOptics((liftSpring.value + 0.22f * speed).coerceIn(0f, 1f))
        frameTick++
    }

    private fun settle(target: Int, from: Float, velocity: Float, navigate: (suspend (Int) -> Unit)?) {
        val previous = interruptRequest()
        ownsMotion = true
        settleFromDrag = true
        continuousFill = false
        pagerOffset.snapTo(0f)
        center.value = from.coerceIn(range)
        center.target = target.toFloat()
        center.velocity = velocity.coerceIn(-6f, 6f)
        wake()
        startRequest(target) {
            previous?.join()
            navigate?.invoke(target)
            awaitLensSettled(target)
        }
    }

    private suspend fun awaitLensSettled(target: Int) {
        if (reduceMotion()) return
        snapshotFlow { frameTick }.first {
            abs(center.value - target) < 0.012f && abs(center.velocity) < 0.02f
        }
    }

    private fun reduceMotion(): Boolean =
        scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f

    private fun startRequest(page: Int, block: suspend () -> Unit) {
        requestedPage = page
        request = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                // 新请求可能在本协程收到取消之前替换它；只有仍属当前请求时才清理。
                if (request === kotlinx.coroutines.currentCoroutineContext()[Job]) {
                    request = null
                    requestedPage = null
                }
            }
        }
        request?.start()
    }

    private fun interruptRequest(): Job? {
        val previous = request
        request = null
        requestedPage = null
        previous?.cancel()
        return previous
    }

    private fun wake() {
        wakeSignal.trySend(Unit)
    }
}

/** Observe presses without intercepting selectable taps; horizontal slop transfers ownership once. */
internal fun Modifier.dragNavigationLens(
    motion: NavigationLensMotion,
    geometry: (Int) -> NavigationTabGeometry,
    onSlotChanged: () -> Unit,
    onDrop: () -> Unit,
): Modifier = pointerInput(motion, geometry) {
    val tracker = VelocityTracker()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val tabs = geometry(size.width)
        val startX = tabs.logicalX(down.position.x)
        if (tabs.tabAt(startX) == null) return@awaitEachGesture
        val origin = motion.position
        val onLens = abs(startX - tabs.center(origin)) <= tabs.itemWidth / 2f
        val grabOffset = if (onLens) origin - tabs.positionAt(startX) else 0f
        if (onLens) motion.press()
        tracker.resetTracking()
        tracker.addPosition(down.uptimeMillis, down.position)
        var dragging = false
        var lastSlot = origin.roundToInt()
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed || event.changes.size != 1) break
                if (change.changedToUpIgnoreConsumed()) {
                    if (dragging) {
                        change.consume()
                        onDrop()
                    }
                    break
                }
                if (!dragging) {
                    val delta = change.position - down.position
                    if (abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) > abs(delta.x)) break
                    dragging = abs(delta.x) > viewConfiguration.touchSlop
                }
                if (dragging) {
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    motion.drag(
                        tabs.positionAt(tabs.logicalX(change.position.x)) + grabOffset,
                        tracker.calculateVelocity().x * tabs.direction / tabs.step,
                    )
                    val slot = motion.position.roundToInt()
                    if (slot != lastSlot) {
                        lastSlot = slot
                        onSlotChanged()
                    }
                }
            }
        } finally {
            motion.release()
        }
    }
}
