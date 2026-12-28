package com.saoma.quickwheel.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.saoma.quickwheel.R

/**
 * 「扫！码！」艺术字品牌标（任务 8.x）：由 tools/gen_logo.ps1 从 Noto Sans SC Black 字形生成的
 * 自包含矢量（深蓝圆角底 + 暖白「扫」「码」+ 橙红「！」+ 斜切高光），浅/深主题下均可读。
 */
@Composable
fun BrandLogo(modifier: Modifier = Modifier) {
    Box(modifier = modifier.padding(4.dp), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(R.drawable.ic_brand_logo),
            contentDescription = "扫！码！",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
