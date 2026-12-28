package com.saoma.quickwheel.ui.wheel

import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saoma.quickwheel.data.model.Entry

/** 水滴容器尺寸常量（布局与手势命中区共用）。 */
object DropMetrics {
    val WIDTH: Dp = 216.dp
    /** 垂出状态栏之下的高度。 */
    val EXTRUDE: Dp = 60.dp

    fun totalHeight(statusBarInset: Dp): Dp = statusBarInset + EXTRUDE
}

/**
 * 顶部水滴式「最近使用」容器（任务 4.7）：
 * - 贴顶边、顶部收窄与背景无缝衔接，向下膨出为水滴形（Path 贝塞尔 + 渐变 + 高光 + 柔和投影）；
 * - 内含最近使用条目图标（28dp）+ 名称（单行省略）+「最近」角标；
 * - 整块可点（热区高度 ≥ 48dp），按下有缩放反馈；无最近条目时不显示（调用方不渲染）。
 */
@Composable
fun RecentDrop(
    entry: Entry,
    statusBarInset: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val totalHeight = DropMetrics.totalHeight(statusBarInset)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) 0.96f else 1f, label = "dropPress")

    val topColor = colors.background
    val bottomColor = colors.surface
    val shadowColor = Color.Black.copy(alpha = 0.28f)
    val highlightColor = colors.onBackground.copy(alpha = 0.16f)

    Box(
        modifier = modifier
            .width(DropMetrics.WIDTH)
            .height(totalHeight)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
            }
            .semantics { contentDescription = "最近使用：${entry.label}，点按启动" }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = "启动最近使用",
                onClick = onClick,
            ),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val half = w / 2f
            val topHalf = w * 0.26f   // 顶边收窄：与屏幕顶边平滑接合
            val bulgeHalf = w * 0.46f // 底部最宽处

            val path = Path().apply {
                moveTo(half - topHalf, 0f)
                cubicTo(
                    half - topHalf, h * 0.52f,
                    half - bulgeHalf, h * 0.94f,
                    half, h,
                )
                cubicTo(
                    half + bulgeHalf, h * 0.94f,
                    half + topHalf, h * 0.52f,
                    half + topHalf, 0f,
                )
                close()
            }

            // 柔和投影（向下偏移 + 高斯模糊）
            drawIntoCanvas { canvas ->
                val frameworkPaint = android.graphics.Paint().apply {
                    color = android.graphics.Color.argb(
                        (shadowColor.alpha * 255).toInt(), 0, 0, 0
                    )
                    maskFilter = BlurMaskFilter(14.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
                }
                val androidPath = path.asAndroidPath()
                canvas.nativeCanvas.save()
                canvas.nativeCanvas.translate(0f, 5.dp.toPx())
                canvas.nativeCanvas.drawPath(androidPath, frameworkPaint)
                canvas.nativeCanvas.restore()
            }

            // 容器本体：顶色 = 页面背景顶色 → 无缝；向下过渡到 surface
            drawPath(
                path = path,
                brush = Brush.verticalGradient(
                    colors = listOf(topColor, topColor, bottomColor),
                    startY = 0f,
                    endY = h,
                ),
            )

            // 底部弧线高光（一笔斜切高光感的亮边）
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        highlightColor.copy(alpha = 0f),
                        highlightColor,
                        highlightColor.copy(alpha = 0f),
                    ),
                ),
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round),
                alpha = 0.9f,
            )

            // 内部柔和光晕
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.primary.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(half, h * 0.82f),
                    radius = w * 0.42f,
                ),
                radius = w * 0.42f,
                center = Offset(half, h * 0.82f),
            )
        }

        // 内容区位于状态栏 inset 之下
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EntryIcon(entry = entry, size = 28.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.label,
                color = colors.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(colors.primary.copy(alpha = 0.18f))
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    text = "最近",
                    color = colors.primary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}
