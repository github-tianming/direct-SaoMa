package com.saoma.quickwheel.scanner

import com.saoma.quickwheel.data.model.WheelSide

/**
 * 快捷方式关键词分类器（任务 3.2，spec shortcut-catalog「关键词归类规则」）：
 * - 扫一扫类 → LEFT；(扫一扫 | 扫码 | 扫描 | 单独的「扫」| scan | scanner | qr)
 * - 码类 → RIGHT；(付款码 | 收付款 | 收款 | 支付码 | 乘车码 | 出行码 | 医保码 | 健康码 | 场所码 | code | pay | ride)
 * - 同时命中时「扫」优先；未命中 → PENDING（不上盘，仅在管理页待确认）。
 * 匹配前先 trim + 小写 + 去掉所有空白；输入为 短标签 + 长标签 + 快捷方式 id。
 */
object ShortcutClassifier {

    private val scanKeywords = listOf("扫一扫", "扫码", "扫描", "扫", "scan", "scanner", "qr")

    private val codeKeywords = listOf(
        "付款码", "收付款", "收款", "支付码", "乘车码", "出行码", "医保码", "健康码", "场所码",
        "code", "pay", "ride",
    )

    fun classify(label: String?, longLabel: String? = null, shortcutId: String? = null): WheelSide =
        classifyText(listOfNotNull(label, longLabel, shortcutId).joinToString(" "))

    fun classifyText(raw: String?): WheelSide {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) return WheelSide.PENDING
        val scanHit = scanKeywords.any { keyword ->
            if (keyword == "扫") normalized == "扫" else normalized.contains(keyword)
        }
        if (scanHit) return WheelSide.LEFT
        val codeHit = codeKeywords.any { normalized.contains(it) }
        return if (codeHit) WheelSide.RIGHT else WheelSide.PENDING
    }

    /** trim + 小写 + 去掉所有空白（含全角空格）。 */
    fun normalize(raw: String?): String =
        raw.orEmpty().lowercase().filterNot { it.isWhitespace() }
}
