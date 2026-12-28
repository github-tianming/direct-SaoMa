package com.saoma.quickwheel.ui.manage

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.WheelSide
import com.saoma.quickwheel.data.repo.EntryCapability
import com.saoma.quickwheel.data.repo.EntryLaunchPlanner
import com.saoma.quickwheel.data.repo.PackageManagerAvailability
import com.saoma.quickwheel.data.settings.AppSettings
import com.saoma.quickwheel.scanner.ScanMode
import com.saoma.quickwheel.scanner.ShortcutMerger
import com.saoma.quickwheel.ui.wheel.EntryIcon
import kotlinx.coroutines.launch

/**
 * 管理页（任务 4.8 / 3.5 / 7.2）：
 * - 条目列表：待确认 / 左轮盘 / 右轮盘，能力徽标（EntryLaunchPlanner）、未安装标识、启用开关、归类、排序、删除宏；
 * - SHORTCUT_ONLY / MACRO_HINT 条目一键「录制宏」（macroDraftFor 预填）；
 * - 权限与默认桌面引导（明确确认后才申请 HOME role）、无障碍服务引导、重新扫描；
 * - 音效 / 震动开关（独立持久化）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageScreen(
    app: SaoMaApp,
    onBack: () -> Unit,
    onCreateMacro: (Entry?) -> Unit,
    onOpenAbout: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val entries by app.repository.observeEntries().collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val scanState by app.scanCoordinator.state.collectAsStateWithLifecycle()
    val availability = remember { PackageManagerAvailability(context) }

    var roleHeld by remember { mutableStateOf(LauncherRole.isHeld(context)) }
    var a11yEnabled by remember { mutableStateOf(AccessibilityState.isServiceEnabled(context)) }
    var showLauncherConfirm by remember { mutableStateOf(false) }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        roleHeld = LauncherRole.isHeld(context)
    }
    LifecycleResumeEffect(Unit) {
        roleHeld = LauncherRole.isHeld(context)
        a11yEnabled = AccessibilityState.isServiceEnabled(context)
        onPauseOrDispose { }
    }

    val pending = entries.filter { it.wheel == WheelSide.PENDING }
    val left = entries.filter { it.wheel == WheelSide.LEFT }
    val right = entries.filter { it.wheel == WheelSide.RIGHT }

    fun reorder(wheel: WheelSide, list: List<Entry>, from: Int, to: Int) {
        if (to !in list.indices || from !in list.indices) return
        val ids = list.map { it.id }.toMutableList()
        val moved = ids.removeAt(from)
        ids.add(to, moved)
        scope.launch { runCatching { app.repository.reorderWheel(wheel, ids) } }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("管理与设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { app.scanCoordinator.refreshManual() }) {
                        Text(if (scanState.running) "扫描中…" else "重新扫描")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                val summary = scanState.let { st ->
                    st.lastMerge?.let { ShortcutMerger.summary(it) }
                        ?: st.lastError
                        ?: st.lastResult?.takeIf { it.mode == ScanMode.NORMAL }
                            ?.let { "已跳过（普通模式不读取快捷方式；设为默认桌面后可自动扫描）" }
                }
                ScanStatusCard(roleHeld = roleHeld, scanSummary = summary, running = scanState.running)
            }

            item {
                SettingsCard(
                    settings = settings,
                    onSound = { enabled -> scope.launch { app.settings.setSoundEnabled(enabled) } },
                    onHaptics = { enabled -> scope.launch { app.settings.setHapticsEnabled(enabled) } },
                )
            }

            item {
                GuideCard(
                    roleHeld = roleHeld,
                    a11yEnabled = a11yEnabled,
                    onRequestHome = { showLauncherConfirm = true },
                    onOpenAccessibility = { AccessibilityState.openSettings(context) },
                )
            }

            item { SectionHeader("待确认（${pending.size}）") }
            if (pending.isEmpty()) {
                item { HintText("没有待确认的快捷方式（普通模式下不会扫描他应用快捷方式）") }
            }
            items(pending, key = { it.id }) { entry ->
                EntryRow(
                    entry = entry,
                    installed = availability.isInstalled(entry.packageName),
                    capability = EntryLaunchPlanner.capabilityOf(entry, roleHeld),
                    canMoveUp = false,
                    canMoveDown = false,
                    onToggle = { enabled -> scope.launch { app.repository.setEnabled(entry.id, enabled) } },
                    onMoveUp = {},
                    onMoveDown = {},
                    onMoveTo = { wheel -> scope.launch { app.repository.setWheel(entry.id, wheel) } },
                    onRecordMacro = { onCreateMacro(entry) },
                    onDelete = null,
                    extraButtons = {
                        TextButton(onClick = { scope.launch { app.repository.setWheel(entry.id, WheelSide.LEFT) } }) { Text("加入左轮盘") }
                        TextButton(onClick = { scope.launch { app.repository.setWheel(entry.id, WheelSide.RIGHT) } }) { Text("加入右轮盘") }
                    },
                )
            }

            item { SectionHeader("左轮盘 · 扫一扫（${left.size}）") }
            if (left.isEmpty()) item { HintText("左侧暂无条目") }
            itemsIndexed(left, key = { _, e -> e.id }) { index, entry ->
                EntryRow(
                    entry = entry,
                    installed = availability.isInstalled(entry.packageName),
                    capability = EntryLaunchPlanner.capabilityOf(entry, roleHeld),
                    canMoveUp = index > 0,
                    canMoveDown = index < left.lastIndex,
                    onToggle = { enabled -> scope.launch { app.repository.setEnabled(entry.id, enabled) } },
                    onMoveUp = { reorder(WheelSide.LEFT, left, index, index - 1) },
                    onMoveDown = { reorder(WheelSide.LEFT, left, index, index + 1) },
                    onMoveTo = { wheel -> scope.launch { app.repository.setWheel(entry.id, wheel) } },
                    onRecordMacro = { onCreateMacro(entry) },
                    onDelete = if (entry.kind == EntryKind.MACRO) {
                        { scope.launch { app.repository.deleteEntry(entry.id) } }
                    } else null,
                )
            }

            item { SectionHeader("右轮盘 · 码（${right.size}）") }
            if (right.isEmpty()) item { HintText("右侧暂无条目") }
            itemsIndexed(right, key = { _, e -> e.id }) { index, entry ->
                EntryRow(
                    entry = entry,
                    installed = availability.isInstalled(entry.packageName),
                    capability = EntryLaunchPlanner.capabilityOf(entry, roleHeld),
                    canMoveUp = index > 0,
                    canMoveDown = index < right.lastIndex,
                    onToggle = { enabled -> scope.launch { app.repository.setEnabled(entry.id, enabled) } },
                    onMoveUp = { reorder(WheelSide.RIGHT, right, index, index - 1) },
                    onMoveDown = { reorder(WheelSide.RIGHT, right, index, index + 1) },
                    onMoveTo = { wheel -> scope.launch { app.repository.setWheel(entry.id, wheel) } },
                    onRecordMacro = { onCreateMacro(entry) },
                    onDelete = if (entry.kind == EntryKind.MACRO) {
                        { scope.launch { app.repository.deleteEntry(entry.id) } }
                    } else null,
                )
            }

            item {
                Button(
                    onClick = { onCreateMacro(null) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("＋ 新建自定义（录制宏）") }
            }
            item {
                OutlinedButton(
                    onClick = onOpenAbout,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("关于「扫！码！」") }
            }
        }
    }

    if (showLauncherConfirm) {
        AlertDialog(
            onDismissRequest = { showLauncherConfirm = false },
            title = { Text("设为默认桌面（高级模式）？") },
            text = {
                Text(
                    listOf(
                        "设置后，「扫！码！」会成为系统默认桌面（包括按 Home 键返回的界面），并可自动扫描 / 启动他应用的长按快捷方式（如云闪付扫一扫）。",
                        "",
                        "· 随时可在系统设置里换回原来的桌面；",
                        "· 普通模式（当前）不申请该角色，仅使用内置已验证模板 + 自定义宏；",
                        "· 本应用不联网，不会上传任何数据。",
                    ).joinToString("\n")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLauncherConfirm = false
                    LauncherRole.setHomeAliasEnabled(context, true)
                    val intent = LauncherRole.requestIntent(context)
                    if (intent != null) {
                        runCatching { roleLauncher.launch(intent) }
                    }
                }) { Text("设为默认桌面") }
            },
            dismissButton = {
                TextButton(onClick = { showLauncherConfirm = false }) { Text("暂不") }
            },
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.primary,
        fontSize = 14.sp,
        fontWeight = FontWeight.Black,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
        fontSize = 12.sp,
    )
}

@Composable
private fun ScanStatusCard(roleHeld: Boolean, scanSummary: String?, running: Boolean) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = if (roleHeld) "扫描模式：默认桌面高级模式" else "扫描模式：普通模式",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            Text(
                text = if (roleHeld) {
                    "已具备快捷方式宿主权限：冷启动与安装 / 更新 / 卸载应用后会自动扫描长按快捷方式并合并进轮盘。"
                } else {
                    "普通 App 无法读取他应用的长按快捷方式（Android 平台限制），当前使用内置已验证模板（微信 / 支付宝直达）+ 自定义宏。"
                },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
            )
            Text(
                text = when {
                    running -> "正在扫描…"
                    scanSummary != null -> "上次扫描：$scanSummary"
                    else -> "尚未扫描（普通模式不扫描）"
                },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }
    }
}

@Composable
private fun SettingsCard(settings: AppSettings, onSound: (Boolean) -> Unit, onHaptics: (Boolean) -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            SwitchRow(title = "音效", subtitle = "越项 tick、吸附 snap、展开与启动提示音", checked = settings.soundEnabled, onChange = onSound)
            SwitchRow(title = "震动", subtitle = "越项轻震、吸附 click、启动双脉冲", checked = settings.hapticsEnabled, onChange = onHaptics)
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun GuideCard(
    roleHeld: Boolean,
    a11yEnabled: Boolean,
    onRequestHome: () -> Unit,
    onOpenAccessibility: () -> Unit,
) {
    val ctx = LocalContext.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("权限引导", fontWeight = FontWeight.Black, fontSize = 14.sp)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (roleHeld) "✔ 默认桌面：已开启（可自动扫描快捷方式）" else "默认桌面：未开启（普通模式）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (roleHeld) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "读取他应用长按快捷方式需要本应用为默认桌面（实测「使用情况访问」权限不足）。不开启不影响内置模板与宏的使用。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                )
                if (!roleHeld) {
                    OutlinedButton(onClick = onRequestHome) { Text("设为默认桌面以开启自动扫描（高级）") }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (a11yEnabled) "✔ 无障碍服务：已开启（可录制 / 回放宏）" else "无障碍服务：未开启（无法录制 / 回放宏）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (a11yEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "仅在录制 / 回放你创建的宏时使用，仅本地执行；不采集密码与验证码文本。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                )
                if (!a11yEnabled) {
                    OutlinedButton(onClick = onOpenAccessibility) { Text("去开启无障碍服务") }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("后台启动", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "若启动被系统拦截（未跳到目标页），请在系统设置中为本应用允许「后台弹出界面」「自启动」，并关闭电池优化。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                )
                TextButton(onClick = {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text("打开本应用系统设置") }
            }
        }
    }
}

@Composable
private fun EntryRow(
    entry: Entry,
    installed: Boolean,
    capability: EntryCapability,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveTo: (WheelSide) -> Unit,
    onRecordMacro: () -> Unit,
    onDelete: (() -> Unit)?,
    extraButtons: @Composable () -> Unit = {},
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EntryIcon(entry = entry, size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = entry.label,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!installed) {
                            Tag("未安装", MaterialTheme.colorScheme.error)
                        }
                    }
                    Text(
                        text = listOf(entry.appName, capabilityBadge(capability), sourceLabel(entry.kind))
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(checked = entry.enabled, onCheckedChange = onToggle)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canMoveUp) {
                    IconButton(onClick = onMoveUp) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "上移") }
                }
                if (canMoveDown) {
                    IconButton(onClick = onMoveDown) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "下移") }
                }
                extraButtons()
                if (entry.wheel == WheelSide.LEFT) {
                    TextButton(onClick = { onMoveTo(WheelSide.RIGHT) }) { Text("移到右轮盘") }
                } else if (entry.wheel == WheelSide.RIGHT) {
                    TextButton(onClick = { onMoveTo(WheelSide.LEFT) }) { Text("移到左轮盘") }
                }
                if (capability == EntryCapability.SHORTCUT_ONLY || capability == EntryCapability.NEEDS_MACRO) {
                    TextButton(onClick = onRecordMacro) { Text("录制宏") }
                }
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("删除", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text = text,
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private fun capabilityBadge(capability: EntryCapability): String = when (capability) {
    EntryCapability.DIRECT -> "可直接启动"
    EntryCapability.MACRO -> "宏回放"
    EntryCapability.SHORTCUT_ONLY -> "需快捷方式（默认桌面）或宏"
    EntryCapability.NEEDS_MACRO -> "需录制宏"
}

private fun sourceLabel(kind: EntryKind): String = when (kind) {
    EntryKind.BUILTIN -> "内置"
    EntryKind.SCANNED -> "扫描"
    EntryKind.MACRO -> "自定义"
}
