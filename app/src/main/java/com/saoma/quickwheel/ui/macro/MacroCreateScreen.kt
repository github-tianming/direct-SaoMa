package com.saoma.quickwheel.ui.macro

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saoma.quickwheel.SaoMaApp
import com.saoma.quickwheel.a11y.AccessibilityState
import com.saoma.quickwheel.a11y.MacroSession
import com.saoma.quickwheel.a11y.SaoMaAccessibilityService
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.Macro
import com.saoma.quickwheel.data.model.MacroStep
import com.saoma.quickwheel.data.model.WheelSide
import com.saoma.quickwheel.data.repo.MacroFallbackDraft
import kotlinx.coroutines.launch
import java.util.UUID

private val IconOptions = listOf("扫", "码", "付", "🎫", "🏥", "🚀", "🍔", "💰", "🛒", "🎮", "📱", "⭐")

/**
 * 新建自定义 + 宏录制 / 编辑 / 保存（任务 7.7 / 7.5 / 7.4）：
 * 表单（名称 1–20 字 / 归属轮盘 / 图标 / 可选目标应用）→ 后台录制（悬浮条「结束 / 取消」，返回后自动进入预览）→
 * 步骤预览（删除、调整等待、插入「等待 / 启动应用 / 返回」）→ 保存为 MACRO 条目进入所选轮盘。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacroCreateScreen(
    app: SaoMaApp,
    draft: MacroFallbackDraft?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val recording by MacroSession.recording.collectAsStateWithLifecycle()
    val stepCount by MacroSession.stepCount.collectAsStateWithLifecycle()
    val entries by app.repository.observeEntries().collectAsStateWithLifecycle(initialValue = emptyList())

    var name by rememberSaveable { mutableStateOf(draft?.suggestedName ?: "") }
    var icon by rememberSaveable { mutableStateOf(draft?.icon?.takeIf { it != "app" } ?: "码") }
    var wheelName by rememberSaveable { mutableStateOf((draft?.wheel ?: WheelSide.RIGHT).name) }
    var pendingPackage by rememberSaveable { mutableStateOf(draft?.packageName) }
    var stage by rememberSaveable { mutableStateOf(StageForm) }
    var steps by remember { mutableStateOf<List<MacroStep>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var showAppPicker by remember { mutableStateOf(false) }
    var a11yEnabled by remember { mutableStateOf(AccessibilityState.isServiceEnabled(context) || SaoMaAccessibilityService.isConnected()) }

    LifecycleResumeEffect(Unit) {
        a11yEnabled = AccessibilityState.isServiceEnabled(context) || SaoMaAccessibilityService.isConnected()
        onPauseOrDispose { }
    }

    // 录制在后台结束（点悬浮条「结束」/「取消」）后，回到本页自动进入预览或表单
    LaunchedEffect(recording) {
        if (stage == StageRecording && !recording) {
            if (MacroSession.lastCancelled) {
                stage = StageForm
            } else {
                val recorded = MacroSession.recordedSteps
                if (recorded.isEmpty()) {
                    error = "没有录到任何步骤：请在目标 App 中点击后再结束"
                    stage = StageForm
                } else {
                    steps = withLaunchPrefix(recorded, pendingPackage)
                    stage = StageReview
                }
            }
        }
    }

    BackHandler(enabled = stage != StageForm) {
        if (stage == StageRecording && recording) {
            MacroSession.cancelRecording()
        }
        stage = StageForm
    }

    fun beginRecording() {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            error = "请先填写名称（1–20 字）"
            return
        }
        if (!a11yEnabled || !SaoMaAccessibilityService.isConnected()) {
            error = "请先开启「扫！码！」无障碍服务，再开始录制"
            return
        }
        if (!MacroSession.startRecording()) {
            error = "无障碍服务未连接，请在系统设置中重新开启本服务"
            return
        }
        error = null
        stage = StageRecording
        val pkg = pendingPackage
        if (!pkg.isNullOrBlank()) {
            val launch = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
            if (launch != null) {
                runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        } else {
            // 未指定目标应用：回到桌面，由用户自行打开任意 App 操作
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun save() {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            error = "名称必填"
            return
        }
        if (steps.isEmpty()) {
            error = "至少需要一个步骤"
            return
        }
        scope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val macroId = "macro_" + UUID.randomUUID().toString().take(8)
                val macro = Macro(id = macroId, name = trimmed, steps = steps, createdAt = now, updatedAt = now)
                app.repository.saveMacro(macro)
                val sortOrder = (entries.maxOfOrNull { it.sortOrder } ?: -1) + 1
                val entry = Entry(
                    id = "custom_" + macroId,
                    wheel = WheelSide.valueOf(wheelName),
                    kind = EntryKind.MACRO,
                    label = trimmed,
                    appName = packageNameToAppName(pendingPackage),
                    packageName = pendingPackage,
                    icon = icon,
                    status = EntryStatus.UNKNOWN,
                    launch = LaunchSpec.MacroRef(macroId),
                    sortOrder = sortOrder,
                    createdAt = now,
                    updatedAt = now,
                )
                app.repository.upsertEntry(entry)
            }.onSuccess {
                onSaved()
            }.onFailure { e ->
                error = "保存失败：${e.message ?: "未知错误"}"
            }
        }
    }

    val title = when (stage) {
        StageRecording -> "录制中"
        StageReview -> "步骤预览（${steps.size} 步）"
        else -> if (draft != null) "新建自定义" else "新建自定义"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (stage == StageRecording && recording) MacroSession.cancelRecording()
                        if (stage == StageForm) onBack() else stage = StageForm
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            when (stage) {
                StageForm -> FormStage(
                    name = name,
                    onNameChange = { name = it.take(20); error = null },
                    wheel = WheelSide.valueOf(wheelName),
                    onWheelChange = { wheelName = it.name },
                    icon = icon,
                    onIconChange = { icon = it },
                    pendingPackage = pendingPackage,
                    onPickApp = { showAppPicker = true },
                    onClearApp = { pendingPackage = null },
                    a11yEnabled = a11yEnabled,
                    error = error,
                    onRequestA11y = { AccessibilityState.openSettings(context) },
                    onStart = { beginRecording() },
                    onBack = onBack,
                )

                StageRecording -> RecordingStage(
                    stepCount = stepCount,
                    recording = recording,
                    error = error,
                    onStopAndPreview = {
                        val recorded = MacroSession.stopRecording()
                        if (recorded.isEmpty()) {
                            error = "没有录到任何步骤：请在目标 App 中点击后再结束"
                            stage = StageForm
                        } else {
                            steps = withLaunchPrefix(recorded, pendingPackage)
                            stage = StageReview
                        }
                    },
                    onCancel = {
                        MacroSession.cancelRecording()
                        stage = StageForm
                    },
                )

                else -> ReviewStage(
                    steps = steps,
                    error = error,
                    pendingPackage = pendingPackage,
                    onDelete = { index -> steps = steps.toMutableList().also { it.removeAt(index) } },
                    onAdjustDelay = { index, delta ->
                        val s = steps[index]
                        val nd = (s.delayBeforeMs + delta).coerceIn(0L, 10_000L)
                        steps = steps.toMutableList().also { it[index] = s.withDelay(nd) }
                    },
                    onInsert = { step ->
                        steps = if (step is MacroStep.LaunchApp) {
                            listOf(step) + steps.filterNot { it is MacroStep.LaunchApp }
                        } else {
                            steps + step
                        }
                    },
                    onSave = { save() },
                    onBackToForm = { stage = StageForm },
                )
            }
        }
    }

    if (showAppPicker) {
        AppPickerDialog(
            onDismiss = { showAppPicker = false },
            onPick = { pkg ->
                pendingPackage = pkg
                showAppPicker = false
            },
        )
    }
}

private const val StageForm = "form"
private const val StageRecording = "recording"
private const val StageReview = "review"

@Composable
private fun FormStage(
    name: String,
    onNameChange: (String) -> Unit,
    wheel: WheelSide,
    onWheelChange: (WheelSide) -> Unit,
    icon: String,
    onIconChange: (String) -> Unit,
    pendingPackage: String?,
    onPickApp: () -> Unit,
    onClearApp: () -> Unit,
    a11yEnabled: Boolean,
    error: String?,
    onRequestA11y: () -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text("名称（必填，1–20 字）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("归属轮盘", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = wheel == WheelSide.LEFT,
                    onClick = { onWheelChange(WheelSide.LEFT) },
                    label = { Text("左轮盘 · 扫一扫") },
                )
                FilterChip(
                    selected = wheel == WheelSide.RIGHT,
                    onClick = { onWheelChange(WheelSide.RIGHT) },
                    label = { Text("右轮盘 · 码") },
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("图标", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconOptions.forEach { option ->
                    val selected = option == icon
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .clickable { onIconChange(option) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = option,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("目标应用（可选）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(
                text = if (pendingPackage.isNullOrBlank()) "未指定：开始录制后回到桌面，由你自行切换到任意 App 操作"
                else "录制开始时自动打开：${packageNameToAppName(pendingPackage)}（$pendingPackage）",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickApp) { Text(if (pendingPackage == null) "选择应用" else "更换应用") }
                if (pendingPackage != null) {
                    TextButton(onClick = onClearApp) { Text("不指定") }
                }
            }
        }

        if (!a11yEnabled) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "需要开启「扫！码！」无障碍服务才能录制与回放宏（仅本地执行，不采集密码 / 验证码文本）。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                    )
                    Button(onClick = onRequestA11y) { Text("去开启无障碍服务") }
                }
            }
        }

        if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onStart, enabled = a11yEnabled, modifier = Modifier.weight(1f)) {
                Text("开始录制")
            }
            OutlinedButton(onClick = onBack) { Text("取消") }
        }
        Text(
            "录制时目标 App 顶部会出现悬浮条：点「结束」保留步骤，点「取消」丢弃本次录制。",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
        )
        Spacer(Modifier.size(12.dp))
    }
}

@Composable
private fun RecordingStage(
    stepCount: Int,
    recording: Boolean,
    error: String?,
    onStopAndPreview: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (recording) "● 录制中 · 已录 $stepCount 步" else "录制已结束 · 共 ${MacroSession.recordedSteps.size} 步",
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "请切换到目标 App 进行点击 / 滚动操作，页面切换会自动记录为等待锚点。完成后点击顶部悬浮条的「结束」（或回到本页点下方按钮）。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                )
            }
        }
        if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Button(onClick = onStopAndPreview, modifier = Modifier.fillMaxWidth()) { Text("结束并预览步骤") }
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("取消本次录制") }
    }
}

@Composable
private fun ReviewStage(
    steps: List<MacroStep>,
    error: String?,
    pendingPackage: String?,
    onDelete: (Int) -> Unit,
    onAdjustDelay: (Int, Long) -> Unit,
    onInsert: (MacroStep) -> Unit,
    onSave: () -> Unit,
    onBackToForm: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(steps) { index, step ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${index + 1}. ${describeStep(step)}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { onDelete(index) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除步骤", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        if (step !is MacroStep.Wait) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "执行前等待 ${step.delayBeforeMs}ms",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { onAdjustDelay(index, -200L) }) { Text("-200") }
                                TextButton(onClick = { onAdjustDelay(index, 200L) }) { Text("+200") }
                            }
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
            if (error != null) {
                Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { onInsert(MacroStep.Wait(ms = 1000L)) }) { Text("＋等待") }
                OutlinedButton(onClick = { onInsert(MacroStep.Back()) }) { Text("＋返回") }
                if (!pendingPackage.isNullOrBlank()) {
                    OutlinedButton(onClick = {
                        onInsert(MacroStep.LaunchApp(packageName = pendingPackage))
                    }) { Text("＋启动应用") }
                }
                OutlinedButton(onClick = onBackToForm) { Text("重录") }
            }
            Button(onClick = onSave, enabled = steps.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("保存到轮盘（${steps.size} 步）")
            }
        }
    }
}

@Composable
private fun AppPickerDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val apps = remember {
        runCatching {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(intent, 0)
                .mapNotNull { ri ->
                    ri.activityInfo?.let { ai ->
                        AppInfo(ai.packageName, runCatching { ri.loadLabel(pm).toString() }.getOrDefault(ai.packageName))
                    }
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }.getOrDefault(emptyList())
    }
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, apps) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps else apps.filter { it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择目标应用（录制开始时自动打开）") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("搜索应用名或包名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (filtered.isEmpty()) {
                    Text("没有匹配的应用", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                }
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(filtered, key = { it.packageName }) { app ->
                        Text(
                            text = "${app.label}  ·  ${app.packageName}",
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(app.packageName) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private data class AppInfo(val packageName: String, val label: String)

private fun packageNameToAppName(packageName: String?): String {
    if (packageName.isNullOrBlank()) return "自定义"
    return when (packageName) {
        "com.tencent.mm" -> "微信"
        "com.eg.android.AlipayGphone" -> "支付宝"
        "com.unionpay" -> "云闪付"
        else -> packageName
    }
}

private fun MacroStep.withDelay(ms: Long): MacroStep = when (this) {
    is MacroStep.TapNode -> copy(delayBeforeMs = ms)
    is MacroStep.TapXY -> copy(delayBeforeMs = ms)
    is MacroStep.Swipe -> copy(delayBeforeMs = ms)
    is MacroStep.Wait -> copy(delayBeforeMs = ms)
    is MacroStep.WaitWindow -> copy(delayBeforeMs = ms)
    is MacroStep.LaunchApp -> copy(delayBeforeMs = ms)
    is MacroStep.Scroll -> copy(delayBeforeMs = ms)
    is MacroStep.Back -> copy(delayBeforeMs = ms)
}

/** 指定了目标应用时，录制第一步通常是目标窗口的 WaitWindow；回放前需先启动目标应用。 */
internal fun withLaunchPrefix(steps: List<MacroStep>, pendingPackage: String?): List<MacroStep> {
    if (pendingPackage.isNullOrBlank()) return steps
    if (steps.firstOrNull() is MacroStep.LaunchApp) return steps
    return listOf(MacroStep.LaunchApp(packageName = pendingPackage)) + steps
}

internal fun describeStep(step: MacroStep): String = when (step) {
    is MacroStep.TapNode -> {
        val s = step.selector
        val label = s.text ?: s.contentDescription ?: s.viewId
        if (label != null) {
            "点击「$label」" + if (s.viewId != null && s.text != null) " (${s.viewId})" else ""
        } else {
            val b = s.bounds
            if (b != null) "点击坐标 (${b.centerX}, ${b.centerY})" else "点击节点"
        }
    }
    is MacroStep.TapXY -> "点击坐标 (${step.x}, ${step.y})"
    is MacroStep.Swipe -> "滑动 (${step.fromX},${step.fromY}) → (${step.toX},${step.toY})"
    is MacroStep.Wait -> "等待 ${step.ms}ms"
    is MacroStep.WaitWindow -> "等待页面「${step.title ?: step.activity ?: step.packageName ?: "目标页"}」"
    is MacroStep.LaunchApp -> "启动应用 ${packageNameToAppName(step.packageName)}"
    is MacroStep.Scroll -> "滚动 ${step.direction.name}" + (step.selector?.viewId?.let { " ($it)" } ?: "")
    is MacroStep.Back -> "系统返回"
}
