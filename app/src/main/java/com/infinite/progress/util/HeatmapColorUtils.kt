package com.infinite.progress.util

import androidx.compose.ui.graphics.Color

data class HeatmapColorPreset(val label: String, val hex: String)

/** 热力图与主热力图标记共用的预设色板（Hex 统一大写 #RRGGBB）。 */
val HEATMAP_COLOR_PRESETS: List<HeatmapColorPreset> = listOf(
    HeatmapColorPreset("森系绿", "#2E7D32"),
    HeatmapColorPreset("晴空蓝", "#1976D2"),
    HeatmapColorPreset("薰衣草紫", "#7B1FA2"),
    HeatmapColorPreset("暖阳橙", "#E65100"),
    HeatmapColorPreset("樱花粉", "#C2185B"),
    HeatmapColorPreset("青瓷绿", "#00796B"),
    HeatmapColorPreset("琥珀金", "#F59E0B"),
    HeatmapColorPreset("绯红", "#DC2626"),
)

const val DEFAULT_HEATMAP_COLOR_HEX = "#2E7D32"
const val DEFAULT_HIDDEN_HEATMAP_COLOR_HEX = "#7B1FA2"
const val DEFAULT_HIDDEN_MARKER_COLOR_HEX = "#C2185B"

/**
 * 规范化用户输入的 Hex 色值：
 * 支持 `#RGB`、`RGB`、`#RRGGBB`、`RRGGBB`（不区分大小写、自动 trim）；
 * 非法输入返回 null。
 */
fun normalizeHexColor(raw: String?): String? {
    val cleaned = raw?.trim()?.removePrefix("#")?.uppercase() ?: return null
    val expanded = when (cleaned.length) {
        3 -> buildString(6) {
            cleaned.forEach { c ->
                if (!c.isHexDigit()) return null
                append(c); append(c)
            }
        }
        6 -> {
            if (!cleaned.all { it.isHexDigit() }) return null
            cleaned
        }
        else -> return null
    }
    return "#$expanded"
}

private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'A'..'F'

/** 把 Hex 字符串解析为 Compose [Color]；非法或空值返回 null。 */
fun parseHexColorOrNull(raw: String?): Color? {
    val normalized = normalizeHexColor(raw) ?: return null
    val rgb = normalized.substring(1).toLongOrNull(16) ?: return null
    return Color(0xFF000000L or rgb)
}
