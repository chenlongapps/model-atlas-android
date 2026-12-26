package io.github.chenlongapps.modelatlas.ui.modeldetail

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/** 旁侧已有服务商名称，logo 仅作装饰；固定白底、不随主题着色或在 RTL 下镜像。 */
@Composable
internal fun ProviderLogo(providerId: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(RoundedCornerShape(25))
            .background(Color.White)
            .testTag("provider-logo:$providerId"),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(providerLogoRes(providerId)),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(0.8f)
                .testTag(if (providerLogoResOrNull(providerId) == null) "provider-logo-fallback" else "provider-logo"),
        )
    }
}
