package io.github.chenlongapps.modelatlas.ui.modeldetail

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

@Composable
internal fun BenchmarkLogo(benchmarkId: String?, modifier: Modifier = Modifier) {
    Box(modifier.size(40.dp, 40.dp)
        .clip(RoundedCornerShape(10.dp)).background(Color.White)
        .testTag("benchmark-logo:${benchmarkId.orEmpty()}")) {
        // 字标也完整等比显示，不能裁成方形；名称已提供身份，不重复朗读图片。
        Image(painterResource(benchmarkLogoResource(benchmarkId)), contentDescription = null,
            modifier = Modifier.fillMaxSize().padding(Spacing.ExtraSmall))
    }
}
