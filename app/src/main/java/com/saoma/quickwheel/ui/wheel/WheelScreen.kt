package com.saoma.quickwheel.ui.wheel

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import android.util.Log
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.Animatable
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.WheelSide
import com.saoma.quickwheel.fx.FeedbackController
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 轮盘条目基础尺寸（dp）；聚焦时放大到 ×1.5。 */
private val ItemSize = 40.dp

/** 中央焦点点击热区半径（覆盖大图标 + 下方标签）。 */
private val CenterTapRadius = 72.dp

/**
 * 双半轮盘主屏（任务 4.1–4.5 / 4.7）：
 * - 收起态（DualHalf）：左右两个半轮盘贴边预览（每侧至多 5 个），顶部水滴常驻；
 * - 展开态（Expanded）：按住半屏向内滑动超过阈值（48dp 或 600dp/s）展开对应轮盘，
 *   激活轮盘放大置顶、另一轮盘缩小下沉置底；垂直拨动切换条目并 spring 吸附；只允许单击中央大图标启动；
 *   反向滑回、点空白、返回键收起。
 */
@Composable
fun WheelScreen(
    leftEntries: List<Entry>,
    rightEntries: List<Entry>,
    latest: Entry?,
    unavailableIds: Set<String>,
    statusBarInset: Dp,
    feedback: FeedbackController,
    onLaunch: (Entry) -> Unit,
    onOpenManage: () -> Unit,
    onCreateCustom: () -> Unit,
    onEmptySideHint: (WheelSide) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf<WheelMode>(WheelMode.DualHalf) }
    val focusState = remember { mutableStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val expandedSide = (mode as? WheelMode.Expanded)?.side

    // 激活 / 下沉动画（0→1）：用 State 形式传入 graphicsLayer，逐帧读取不触发重组
    val leftActiveState = animateFloatAsState(if (expandedSide == WheelSide.LEFT) 1f else 0f, tween(260), label = "leftActive")
    val rightActiveState = animateFloatAsState(if (expandedSide == WheelSide.RIGHT) 1f else 0f, tween(260), label = "rightActive")
    val leftSunkenState = animateFloatAsState(if (expandedSide == WheelSide.RIGHT) 1f else 0f, tween(260), label = "leftSunken")
    val rightSunkenState = animateFloatAsState(if (expandedSide == WheelSide.LEFT) 1f else 0f, tween(260), label = "rightSunken")

    val activeList = when (expandedSide) {
        WheelSide.LEFT -> leftEntries
        WheelSide.RIGHT -> rightEntries
        else -> null
    }
    val activeCount = activeList?.size ?: 0

    fun doExpand(side: WheelSide) {
        val list = if (side == WheelSide.LEFT) leftEntries else rightEntries
        if (list.isEmpty()) {
            onEmptySideHint(side)
            return
        }
        settleJob?.cancel()
        focusState.value = WheelMath.initialFocusIndex(list, latest?.id).toFloat()
        mode = WheelMode.Expanded(side)
        Log.d("SaoMaWheel", "expand side=$side focus=${focusState.value} latest=${latest?.id}")
        feedback.onExpand()
    }

    fun doCollapse() {
        if (mode == WheelMode.DualHalf) return
        settleJob?.cancel()
        mode = WheelMode.DualHalf
        Log.d("SaoMaWheel", "collapse")
        feedback.onCollapse()
    }

    fun settleTo(target: Float) {
        settleJob?.cancel()
        settleJob = scope.launch {
            val anim = Animatable(focusState.value, visibilityThreshold = 0.01f)
            anim.animateTo(
                targetValue = target,
                animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
            ) {
                focusState.value = value
            }
            focusState.value = target
            feedback.onSnap()
        }
    }

    // 越项 tick：焦点下标变化时触发（拨动与吸附动画都会经过这里；30ms 内合并由 FeedbackController 处理）
    androidx.compose.runtime.LaunchedEffect(expandedSide, activeCount) {
        if (expandedSide != null && activeCount > 0) {
            var last = WheelMath.focusIndex(focusState.value, activeCount)
            snapshotFlow { WheelMath.focusIndex(focusState.value, activeCount) }.collect { idx ->
                if (idx != last) {
                    last = idx
                    feedback.onTick()
                }
            }
        }
    }

    BackHandler(enabled = expandedSide != null) { doCollapse() }

    val itemPx = with(density) { ItemSize.toPx() }
    val centerTapPx = with(density) { CenterTapRadius.toPx() }
    val statusTopPx = with(density) { statusBarInset.toPx() }
    val dropWidthPx = with(density) { DropMetrics.WIDTH.toPx() }
    val dropHeightPx = with(density) { DropMetrics.totalHeight(statusBarInset).toPx() }
    val thresholdPx = with(density) { WheelMath.EXPAND_THRESHOLD_DP.dp.toPx() }
    val flingPx = with(density) { WheelMath.FLING_THRESHOLD_DP_PER_SEC.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it }
            .background(
                Brush.verticalGradient(
                    listOf(
                        colors.background,
                        colors.background,
                        lerp(colors.background, colors.onBackground, 0.05f),
                    )
                )
            )
            .pointerInput(mode, leftEntries, rightEntries, latest?.id, canvasSize) {
                val w = canvasSize.width.toFloat()
                val h = canvasSize.height.toFloat()
                if (w <= 0f || h <= 0f) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop
                val radiusExp = WheelMath.expandedRadius(w, h)
                val focusY = h * 0.46f
                val focusX = w / 2f

                awaitPointerEventScope {
                  while (true) {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    Log.d("SaoMaWheel", "down=${down.position} mode=$mode")
                    // 水滴容器自己处理点击：落在其热区内不参与轮盘手势
                    if (latest != null &&
                        down.position.x in (w / 2f - dropWidthPx / 2f)..(w / 2f + dropWidthPx / 2f) &&
                        down.position.y <= dropHeightPx
                    ) {
                        continue
                    }
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var totalDx = 0f
                    var totalDy = 0f
                    var dragDy = 0f
                    var draggingVertically = false
                    var dragStartFocus = 0f
                    var consumedExpand = false
                    var finished = false

                    while (!finished) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            finished = true
                            break
                        }
                        if (!change.pressed) {
                            val vel = tracker.calculateVelocity()
                            when (val m = mode) {
                                WheelMode.DualHalf -> {
                                    if (!consumedExpand) {
                                        val side = if (down.position.x < w / 2f) WheelSide.LEFT else WheelSide.RIGHT
                                        if (WheelMath.shouldExpand(side, totalDx, vel.x, thresholdPx, flingPx)) {
                                            consumedExpand = true
                                            doExpand(side)
                                        }
                                    }
                                }
                                is WheelMode.Expanded -> {
                                    val side = m.side
                                    val list = if (side == WheelSide.LEFT) leftEntries else rightEntries
                                    val count = list.size
                                    val spacingPx = radiusExp * Math.toRadians(WheelMath.spacingDeg(count).toDouble()).toFloat()
                                    if (draggingVertically && count > 0) {
                                        val target = WheelMath.snapTargetAfterFling(focusState.value, vel.y, spacingPx)
                                        settleTo(target)
                                    } else if (WheelMath.shouldCollapse(side, totalDx, vel.x, thresholdPx, flingPx)) {
                                        doCollapse()
                                    } else {
                                        // 轻点：中央热区 → 启动；非中央条目 → 忽略；其余空白 → 收起
                                        val p = down.position
                                        val dist = hypot(p.x - focusX, p.y - focusY)
                                        when {
                                            count == 0 -> doCollapse()
                                            dist <= centerTapPx -> {
                                                val idx = WheelMath.focusIndex(focusState.value, count)
                                                val entry = list.getOrNull(idx)
                                                Log.d("SaoMaWheel", "center tap idx=$idx entry=${entry?.id} dist=$dist")
                                                if (entry != null) {
                                                    doCollapse()
                                                    onLaunch(entry)
                                                }
                                            }
                                            hitsNonCentralItem(side, list, focusState.value, w, h, radiusExp, itemPx, p.x, p.y) -> Unit
                                            else -> doCollapse()
                                        }
                                    }
                                }
                            }
                            Log.d("SaoMaWheel", "release mode=$mode dragging=$draggingVertically totalDx=$totalDx totalDy=$totalDy vel=(${vel.x},${vel.y})")
                            finished = true
                        } else {
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y
                            tracker.addPosition(change.uptimeMillis, change.position)
                            when (val m = mode) {
                                WheelMode.DualHalf -> {
                                    if (!consumedExpand) {
                                        val side = if (down.position.x < w / 2f) WheelSide.LEFT else WheelSide.RIGHT
                                        if (WheelMath.shouldExpand(side, totalDx, 0f, thresholdPx, flingPx)) {
                                            consumedExpand = true
                                            change.consume()
                                            doExpand(side)
                                        }
                                    }
                                }
                                is WheelMode.Expanded -> {
                                    val side = m.side
                                    val list = if (side == WheelSide.LEFT) leftEntries else rightEntries
                                    val count = list.size
                                    if (!draggingVertically && abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                        draggingVertically = true
                                        settleJob?.cancel()
                                        dragStartFocus = focusState.value
                                        dragDy = 0f
                                    }
                                    if (draggingVertically && count > 0) {
                                        dragDy += delta.y
                                        val spacingPx = radiusExp * Math.toRadians(WheelMath.spacingDeg(count).toDouble()).toFloat()
                                        val target = WheelMath.focusAfterDrag(dragStartFocus, dragDy, spacingPx)
                                        // 循环规范化无关紧要：signedDelta / focusIndex 对任意实数都成立
                                        focusState.value = target
                                        change.consume()
                                    } else if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy)) {
                                        // 水平滑动：反向滑满阈值即收起（惯性情况在松手时再判）
                                        if (WheelMath.shouldCollapse(side, totalDx, 0f, thresholdPx, flingPx)) {
                                            change.consume()
                                            consumedExpand = true
                                            doCollapse()
                                            finished = true
                                        }
                                    }
                                }
                            }
                        }
                    }
                  }
                }
            }
    ) {
        val widthPx = canvasSize.width.toFloat()
        val heightPx = canvasSize.height.toFloat()

        // 左右两个轮盘图层（先画在底层，水滴最后画以置顶）
        if (widthPx > 0f && heightPx > 0f) {
            WheelLayer(
                side = WheelSide.LEFT,
                entries = leftEntries,
                unavailableIds = unavailableIds,
                focusState = focusState,
                activeState = leftActiveState,
                sunkenState = leftSunkenState,
                expanded = expandedSide == WheelSide.LEFT,
                widthPx = widthPx,
                heightPx = heightPx,
                itemPx = itemPx,
                modifier = Modifier.zIndex(if (expandedSide == WheelSide.LEFT) 2f else 1f),
            )
            WheelLayer(
                side = WheelSide.RIGHT,
                entries = rightEntries,
                unavailableIds = unavailableIds,
                focusState = focusState,
                activeState = rightActiveState,
                sunkenState = rightSunkenState,
                expanded = expandedSide == WheelSide.RIGHT,
                widthPx = widthPx,
                heightPx = heightPx,
                itemPx = itemPx,
                modifier = Modifier.zIndex(if (expandedSide == WheelSide.RIGHT) 2f else 1f),
            )
        }

        // 收起态：空轮盘占位 + 侧标题 + 底部入口
        if (mode == WheelMode.DualHalf) {
            if (leftEntries.isEmpty()) {
                EmptySidePlaceholder(
                    text = "左侧暂无扫一扫入口",
                    onAdd = onOpenManage,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 12.dp, end = 0.dp)
                        .width(170.dp),
                )
            }
            if (rightEntries.isEmpty()) {
                EmptySidePlaceholder(
                    text = "右侧暂无码类入口",
                    onAdd = onOpenManage,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 12.dp)
                        .width(170.dp),
                )
            }
            if (leftEntries.isNotEmpty()) {
                Text(
                    text = "扫一扫  →",
                    color = colors.onBackground.copy(alpha = 0.62f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 18.dp, top = statusBarInset + 14.dp),
                )
            }
            if (rightEntries.isNotEmpty()) {
                Text(
                    text = "←  码",
                    color = colors.onBackground.copy(alpha = 0.62f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 18.dp, top = statusBarInset + 14.dp),
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp, start = 16.dp, end = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "按住左半屏右滑 · 扫一扫　|　按住右半屏左滑 · 码",
                    color = colors.onBackground.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = onOpenManage) { Text("管理与设置") }
                    Button(onClick = onCreateCustom) { Text("＋ 新建自定义") }
                }
            }
        }

        // 展开态：中央条目标签 + 来源角标（仅中央项显示）
        if (expandedSide != null && activeList != null && activeList.isNotEmpty()) {
            val list = activeList
            val focusedIndex by remember(expandedSide, list) {
                derivedStateOf { WheelMath.focusIndex(focusState.value, list.size) }
            }
            val focused = list.getOrNull(focusedIndex)
            if (focused != null) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 44.dp)
                        .width(300.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = focused.label,
                        color = colors.onBackground,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    val sourceBadge = when {
                        focused.kind == EntryKind.MACRO -> "宏"
                        focused.kind == EntryKind.SCANNED -> "扫描"
                        focused.status == EntryStatus.VERIFIED -> "内置 · 已验证"
                        focused.status == EntryStatus.SHORTCUT_ONLY -> "内置 · 需快捷方式"
                        else -> "内置 · 需录制宏"
                    }
                    Text(
                        text = if (focused.appName.isNotBlank()) "${focused.appName} · $sourceBadge" else sourceBadge,
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (focused.id in unavailableIds) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "目标应用未安装",
                            color = colors.error,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // 顶部水滴式「最近使用」容器（无记录 / 无可用条目时隐藏）
        if (latest != null) {
            RecentDrop(
                entry = latest,
                statusBarInset = statusBarInset,
                onClick = { onLaunch(latest) },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(5f),
            )
        }
    }
}

@Composable
private fun EmptySidePlaceholder(
    text: String,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
            fontSize = 12.sp,
        )
        TextButton(onClick = onAdd) { Text("去添加") }
    }
}

/** 命中非中央可见条目（用于吞掉点击：非居中条目不响应启动，也不触发收起）。 */
private fun hitsNonCentralItem(
    side: WheelSide,
    entries: List<Entry>,
    focus: Float,
    widthPx: Float,
    heightPx: Float,
    radius: Float,
    itemPx: Float,
    x: Float,
    y: Float,
): Boolean {
    val count = entries.size
    if (count <= 0) return false
    val spacingDeg = WheelMath.spacingDeg(count)
    val (cx, cy) = WheelMath.expandedCenter(side, widthPx, heightPx, radius)
    val hitRadius = itemPx * 0.5f * 1.2f
    for (i in 0 until count) {
        val delta = WheelMath.signedDelta(i, focus, count)
        if (abs(delta) < 0.5f) continue
        val ang = delta * spacingDeg
        if (abs(ang) > 100f) continue
        val (ix, iy) = WheelMath.position(side, cx, cy, radius, ang)
        val r = hitRadius * WheelMath.scaleFor(ang)
        if (hypot(x - ix, y - iy) <= r) return true
    }
    return false
}

@Composable
private fun WheelLayer(
    side: WheelSide,
    entries: List<Entry>,
    unavailableIds: Set<String>,
    focusState: State<Float>,
    activeState: State<Float>,
    sunkenState: State<Float>,
    expanded: Boolean,
    widthPx: Float,
    heightPx: Float,
    itemPx: Float,
    modifier: Modifier = Modifier,
) {
    val n = entries.size
    val spacingDeg = WheelMath.spacingDeg(n)
    val radiusExp = WheelMath.expandedRadius(widthPx, heightPx)
    val (cxExp, cyExp) = WheelMath.expandedCenter(side, widthPx, heightPx, radiusExp)
    val rCol = widthPx * 0.36f
    val cyCol = heightPx * 0.50f
    // 收起态圆心：左轮盘贴左边缘（0），右轮盘贴右边缘（width），镜像排布
    val cxCol = if (side == WheelSide.LEFT) 0f else widthPx
    val stepCol = 30f
    val previewCount = minOf(n, WheelMath.COLLAPSED_PREVIEW_COUNT)
    val itemDp = with(LocalDensity.current) { itemPx.toDp() }
    val focusedIndex by remember(expanded, n) {
        derivedStateOf { if (expanded && n > 0) WheelMath.focusIndex(focusState.value, n) else -1 }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val s = sunkenState.value
                scaleX = 1f - 0.30f * s
                scaleY = 1f - 0.30f * s
                alpha = 1f - 0.78f * s
                translationX = (if (side == WheelSide.LEFT) -1f else 1f) * widthPx * 0.08f * s
                translationY = heightPx * 0.08f * s
                transformOrigin = TransformOrigin(if (side == WheelSide.LEFT) 0f else 1f, 0.5f)
            }
    ) {
        entries.forEachIndexed { index, entry ->
            val unavailable = entry.id in unavailableIds
            key(entry.id) {
                Box(
                    modifier = Modifier
                        .size(itemDp)
                        .zIndex(if (index == focusedIndex) 1f else 0f)
                        .graphicsLayer {
                            val p = activeState.value
                            val delta = WheelMath.signedDelta(index, focusState.value, n)
                            val ang = delta * spacingDeg
                            val (ex, ey) = WheelMath.position(side, cxExp, cyExp, radiusExp, ang)
                            val inPreview = index < previewCount
                            val colAng = (index - (previewCount - 1) / 2f) * stepCol
                            val (cxp, cyp) = WheelMath.position(side, cxCol, cyCol, rCol, colAng)
                            val x = cxp + (ex - cxp) * p
                            val y = cyp + (ey - cyp) * p
                            translationX = x - size.width / 2f
                            translationY = y - size.height / 2f
                            val scaleCol = 0.74f
                            val sc = scaleCol + (WheelMath.scaleFor(ang) - scaleCol) * p
                            scaleX = sc
                            scaleY = sc
                            val alphaCol = if (inPreview) 0.94f else 0f
                            val a = alphaCol + (WheelMath.alphaFor(ang) - alphaCol) * p
                            alpha = a * if (unavailable) 0.35f else 1f
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    EntryIcon(entry = entry, size = itemDp)
                }
            }
        }
    }
}
