package io.github.chenlongapps.modelatlas.ui.navigation

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 透镜运动参数。位置、前后边缘、抬起与光学各自独立，但共享同一套速度基准。
 * 数值按 320dp 四标签栏调校：相邻切换约 0.3 秒，跨栏切换不靠更长时长堆出距离感。
 */
internal data class NavigationLensSpec(
    /** 点击切换的主弹簧；略微欠阻尼，落位只有少量回弹。 */
    val travelStiffness: Float = 340f,
    val travelDampingRatio: Float = 0.88f,
    /** 拖动松手后的吸附弹簧，比点击更稳，避免指尖离开后继续漂移。 */
    val settleStiffness: Float = 380f,
    val settleDampingRatio: Float = 0.94f,
    /** 点击时两条边分别追逐同一个目标槽，后沿略晚越过目标，形成落位挤压。 */
    val leadStiffness: Float = 530f,
    val leadDampingRatio: Float = 0.87f,
    val trailStiffness: Float = 238f,
    val trailDampingRatio: Float = 0.74f,
    val stretchLimit: Float = 0.15f,
    /** 跟手时没有远端目标，改由指速驱动。 */
    val stretchSpeedReference: Float = 5f,
    val trailStretchRatio: Float = 0.55f,
    val pressStiffness: Float = 850f,
    val pressDampingRatio: Float = 0.9f,
    val liftStiffness: Float = 1450f,
    val subsideStiffness: Float = 410f,
    val liftDampingRatio: Float = 0.86f,
    val pressExpansion: Float = 0.22f,
    val pressWidthExpansion: Float = 0.075f,
    /** Pager 手势接管在途点击时，让透镜以弹簧追平页面偏移，而不是瞬间归位。 */
    val pagerHandoffStiffness: Float = 260f,
    val pagerHandoffDampingRatio: Float = 0.95f,
    /** 整条底栏的按压浮起：按下快速起势，松手柔和回落。 */
    val barPressStiffness: Float = 900f,
    val barPressDampingRatio: Float = 0.85f,
    val barReleaseStiffness: Float = 300f,
    val barReleaseDampingRatio: Float = 0.95f,
)

/** 解析解弹簧：目标在一步内冻结，因此响应与屏幕刷新率无关。 */
internal class NavigationLensSpring(initial: Float = 0f) {
    var value: Float = initial
    var velocity: Float = 0f
    var target: Float = initial

    val isSettled: Boolean
        get() = abs(value - target) < 0.0005f && abs(velocity) < 0.01f

    fun snapTo(x: Float) {
        value = x
        target = x
        velocity = 0f
    }

    fun step(dt: Float, stiffness: Float, dampingRatio: Float) {
        if (dt <= 0f || stiffness <= 0f) return
        val offset = value - target
        if (offset == 0f && velocity == 0f) return
        val omega = sqrt(stiffness)
        val zeta = dampingRatio.coerceIn(0.01f, 1f)
        if (zeta >= 0.999f) {
            val decay = exp(-omega * dt)
            val nextOffset = decay * ((1f + omega * dt) * offset + dt * velocity)
            val nextVelocity = decay * ((1f - omega * dt) * velocity - omega * omega * dt * offset)
            value = target + nextOffset
            velocity = nextVelocity
        } else {
            val decay = zeta * omega
            val ring = omega * sqrt(1f - zeta * zeta)
            val envelope = exp(-decay * dt)
            val c = cos(ring * dt)
            val s = sin(ring * dt)
            val nextOffset = envelope * (offset * c + (velocity + decay * offset) * s / ring)
            val nextVelocity = envelope * (velocity * c - (decay * velocity + omega * omega * offset) * s / ring)
            value = target + nextOffset
            velocity = nextVelocity
        }
    }
}

/** 相对中心存储两端的位置和速度。积分时还原到标签坐标，改向只更换目标和阻尼。 */
internal fun NavigationLensSpring.travelEdge(
    sign: Float,
    oldPosition: Float,
    oldVelocity: Float,
    center: NavigationLensSpring,
    leading: Boolean,
    spec: NavigationLensSpec,
    dt: Float,
) {
    value = oldPosition + sign * value
    velocity = oldVelocity + sign * velocity
    target = center.target
    step(
        dt,
        if (leading) spec.leadStiffness else spec.trailStiffness,
        if (leading) spec.leadDampingRatio else spec.trailDampingRatio,
    )
    value = sign * (value - center.value)
    velocity = sign * (velocity - center.velocity)
    target = 0f
}

/** 长距离跳转只限制显示形变，保留弹簧动量。收缩比拉伸更克制。 */
internal fun boundedEdge(extra: Float, limit: Float): Float {
    val bound = if (extra < 0f) limit * 0.36f else limit
    return if (bound > 0f) bound * tanh(extra / bound) else 0f
}

internal data class NavigationLensOptics(val activity: Float) {
    val band get() = 5f + 5f * activity
    val displacement get() = 2.2f + 2.6f * activity
    val highlight get() = 0.45f + 0.55f * activity
    val tint get() = 0.10f - 0.073f * activity
}

/** 透镜占据的物理矩形；两端的圆角半径由 [NavigationLensMotion.lensShape] 处理。 */
internal data class NavigationLensGeometry(
    val left: Float,
    val right: Float,
    val height: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
}

/**
 * 透镜几何是可独立验证的纯函数：位置按逻辑标签坐标表达，前后额外长度按运动方向分配，
 * 因此在 RTL 下只镜像摆放，不改变速度与弹簧。按压在左右两侧对称加宽，并把高度轻微撑大。
 */
internal fun navigationLensGeometry(
    tabs: NavigationTabGeometry,
    position: Float,
    forwardExtra: Float,
    backwardExtra: Float,
    press: Float,
    lift: Float,
    baseHeight: Float,
    spec: NavigationLensSpec,
): NavigationLensGeometry {
    val centerX = tabs.logicalX(tabs.center(position))
    val halfWidth = tabs.itemWidth / 2f
    val forwardPx = boundedEdge(forwardExtra, spec.stretchLimit) * tabs.step
    val backwardPx = boundedEdge(backwardExtra, spec.stretchLimit) * tabs.step
    val rightExtra = if (tabs.direction > 0f) forwardPx else backwardPx
    val leftExtra = if (tabs.direction > 0f) backwardPx else forwardPx
    val pressWidth = (spec.pressWidthExpansion * press.coerceIn(0f, 1f) +
        0.016f * lift.coerceIn(0f, 1f)) * minOf(tabs.step, baseHeight * 1.5f)
    val stretch = (forwardPx + backwardPx) / tabs.step.coerceAtLeast(1f)
    val height = baseHeight * (1f + spec.pressExpansion * lift.coerceIn(0f, 1f) - 0.32f * stretch)
    var left = centerX - halfWidth - leftExtra - pressWidth
    var right = centerX + halfWidth + rightExtra + pressWidth
    // 极端欠阻尼压缩也不能让形状反转；保留最小的可绘制宽度。
    val minimum = halfWidth * 0.45f
    if (right - left < minimum) {
        left = centerX - minimum / 2f
        right = centerX + minimum / 2f
    }
    return NavigationLensGeometry(left = left, right = right, height = height)
}

/** 图标填色按透镜实际覆盖范围渐进切换，不等到 Pager 选中态翻转。 */
internal fun navigationLensCoverage(position: Float, index: Int): Float {
    val distance = abs(position - index)
    val t = ((0.62f - distance) / (0.62f - 0.2f)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 不对称程度映射到后沿圆角：前沿保持胶囊半径，后沿略收，形成跟手拖尾。 */
internal fun navigationLensTrailPercent(
    forwardExtra: Float,
    backwardExtra: Float,
    stretchLimit: Float,
): Int {
    val asymmetry = if (stretchLimit <= 0f) {
        0f
    } else {
        (abs(forwardExtra - backwardExtra) / stretchLimit).coerceIn(0f, 1f)
    }
    return (50f - 8f * asymmetry).roundToInt().coerceIn(36, 50)
}
