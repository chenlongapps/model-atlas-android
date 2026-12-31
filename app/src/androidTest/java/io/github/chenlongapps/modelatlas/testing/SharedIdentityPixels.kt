package io.github.chenlongapps.modelatlas.testing

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue

/** 共享层接管时语义节点依然存在，以原区域内的可见笔画检查首帧是否空白。 */
internal fun PixelMap.assertIdentityVisible(bounds: Rect) {
    var darkest = 1f
    var brightest = 0f
    for (y in bounds.top.toInt() until bounds.bottom.toInt()) {
        for (x in bounds.left.toInt() until bounds.right.toInt()) {
            val value = this[x, y].luminance()
            darkest = minOf(darkest, value)
            brightest = maxOf(brightest, value)
        }
    }
    assertTrue("共享元素首帧空白：$bounds", brightest - darkest > .1f)
}
