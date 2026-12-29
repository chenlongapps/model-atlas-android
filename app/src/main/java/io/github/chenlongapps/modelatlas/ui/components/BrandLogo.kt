package io.github.chenlongapps.modelatlas.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.imageLoader
import io.github.chenlongapps.modelatlas.data.remote.atlas.LogoAsset
import io.github.chenlongapps.modelatlas.data.remote.atlas.LogoCatalog
import io.github.chenlongapps.modelatlas.data.remote.atlas.request
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions

internal val BrandLogoShape = RoundedCornerShape(25)
internal val LocalLogoCatalog = compositionLocalOf<LogoCatalog?> { LogoCatalog.Empty }
internal val LocalLogoImageLoader = compositionLocalOf<ImageLoader?> { null }

@Composable
internal fun useDarkLogo() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

@Composable
internal fun logoPixels() = with(LocalDensity.current) { 88.dp.roundToPx() }

/** 底板圆角不裁切原图。列表和详情按同一最大尺寸解码，转场中复用内存缓存。 */
@Composable
internal fun BrandLogo(
    asset: LogoAsset?,
    @DrawableRes fallback: Int,
    imageModifier: Modifier,
    modifier: Modifier = Modifier,
    size: Dp = Dimensions.BrandLogo,
) {
    val image = if (useDarkLogo()) asset?.dark else asset?.light
    val base = if (image?.darkBase == true) Color.Black else Color.White
    Box(
        modifier.size(size).background(base, BrandLogoShape),
        contentAlignment = Alignment.Center,
    ) {
        if (LocalLogoCatalog.current == null) return@Box
        val neutral = painterResource(fallback)
        if (image == null) {
            Image(neutral, contentDescription = null, modifier = imageModifier.fillMaxSize(0.8f))
            return@Box
        }
        val context = LocalContext.current
        val pixels = logoPixels()
        key(image.sha256, pixels) {
            val request = remember(context, pixels, image) { image.request(context, pixels) }
            var source by remember { mutableStateOf<DataSource?>(null) }
            val skipReveal = source == DataSource.MEMORY_CACHE ||
                rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
            val reveal = if (skipReveal) null else animateFloatAsState(
                targetValue = if (source == null) 0f else 1f,
                animationSpec = tween(500, easing = EaseInOut),
                label = "Logo reveal",
            )
            AsyncImage(
                model = request,
                imageLoader = LocalLogoImageLoader.current ?: context.imageLoader,
                contentDescription = null,
                onSuccess = { source = it.result.dataSource },
                onError = { source = null },
                contentScale = ContentScale.Fit,
                modifier = imageModifier.fillMaxSize().drawWithCache {
                    val circle = Path()
                    val fallbackSize = this.size * 0.8f
                    val insetX = this.size.width * 0.1f
                    val insetY = this.size.height * 0.1f
                    onDrawWithContent {
                        val progress = when (source) {
                            null -> 0f
                            DataSource.MEMORY_CACHE -> 1f
                            else -> reveal?.value ?: 1f
                        }
                        if (progress >= 1f) {
                            drawContent()
                            return@onDrawWithContent
                        }
                        // 圆内外互补裁切，透明图案下不会透出兜底图。
                        circle.rewind()
                        circle.addOval(Rect(center, center.getDistance() * progress))
                        clipPath(circle, ClipOp.Difference) {
                            translate(insetX, insetY) { with(neutral) { draw(fallbackSize) } }
                        }
                        clipPath(circle) { this@onDrawWithContent.drawContent() }
                    }
                },
            )
        }
    }
}
