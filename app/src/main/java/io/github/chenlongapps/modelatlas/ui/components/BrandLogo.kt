package io.github.chenlongapps.modelatlas.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.imageLoader
import io.github.chenlongapps.modelatlas.data.remote.atlas.LogoAsset
import io.github.chenlongapps.modelatlas.data.remote.atlas.LogoCatalog
import io.github.chenlongapps.modelatlas.data.remote.atlas.request
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions

internal val BrandLogoShape = RoundedCornerShape(25)
internal val LocalLogoCatalog = compositionLocalOf<LogoCatalog?> { LogoCatalog.Empty }
internal val LocalLogoImageLoader = compositionLocalOf<ImageLoader?> { null }

/** 底板圆角不裁切原图。列表和详情按同一最大尺寸解码，转场中复用内存缓存。 */
@Composable
internal fun BrandLogo(
    asset: LogoAsset?,
    @DrawableRes fallback: Int,
    imageModifier: Modifier,
    modifier: Modifier = Modifier,
    size: Dp = Dimensions.BrandLogo,
) {
    val image = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) asset?.dark else asset?.light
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
        val pixels = with(LocalDensity.current) { 88.dp.roundToPx() }
        key(image.sha256) {
            val request = remember(context, pixels, image) { image.request(context, pixels) }
            AsyncImage(
                model = request,
                imageLoader = LocalLogoImageLoader.current ?: context.imageLoader,
                contentDescription = null,
                placeholder = neutral,
                error = neutral,
                contentScale = ContentScale.Fit,
                modifier = imageModifier.fillMaxSize(),
            )
        }
    }
}
