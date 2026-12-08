package com.infinite.progress.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.unit.dp

/**
 * 自绘纯色线性图标（2px 圆头线段），随主题 tint 染色，不用 emoji、不用烂大街的
 * Icons.Filled.Home/Settings（总纲/老文档 5.6、6.1.2）。零第三方图标依赖。
 */
object AppIcons {

    private fun lineIcon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = PathData(block),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx + r, y1 = cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx - r, y1 = cy)
    }

    private fun PathBuilder.dot(x: Float, y: Float) {
        moveTo(x, y)
        lineTo(x + 0.1f, y)
    }

    val Home: ImageVector by lazy {
        lineIcon("Home") {
            moveTo(3f, 10.5f); lineTo(12f, 3f); lineTo(21f, 10.5f)
            moveTo(5f, 9.5f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 9.5f)
            moveTo(9f, 20f); lineTo(9f, 14f); lineTo(15f, 14f); lineTo(15f, 20f)
        }
    }

    val Tasks: ImageVector by lazy {
        lineIcon("Tasks") {
            moveTo(9f, 6f); lineTo(20f, 6f)
            moveTo(9f, 12f); lineTo(20f, 12f)
            moveTo(9f, 18f); lineTo(20f, 18f)
            dot(4f, 6f); dot(4f, 12f); dot(4f, 18f)
        }
    }

    val Star: ImageVector by lazy {
        lineIcon("Star") {
            moveTo(12f, 3.5f)
            lineTo(14.6f, 9f); lineTo(20.5f, 9.8f); lineTo(16.2f, 14f)
            lineTo(17.3f, 19.8f); lineTo(12f, 17f); lineTo(6.7f, 19.8f)
            lineTo(7.8f, 14f); lineTo(3.5f, 9.8f); lineTo(9.4f, 9f); close()
        }
    }

    /** 节拍器：倒三角摆锤 + 刻度，比星星更贴功能。 */
    val Metronome: ImageVector by lazy {
        lineIcon("Metronome") {
            // 梯形外壳
            moveTo(8f, 20f); lineTo(10.5f, 5f); lineTo(13.5f, 5f); lineTo(16f, 20f); close()
            // 摆杆
            moveTo(12f, 17f); lineTo(15.5f, 6.5f)
            // 底部基线
            moveTo(6.5f, 20f); lineTo(17.5f, 20f)
        }
    }

    /** 打卡待办：清单 + 勾。 */
    val Checklist: ImageVector by lazy {
        lineIcon("Checklist") {
            moveTo(4f, 7f); lineTo(6f, 9f); lineTo(9.5f, 5.5f)
            moveTo(4f, 17f); lineTo(6f, 19f); lineTo(9.5f, 15.5f)
            moveTo(12f, 7f); lineTo(20f, 7f)
            moveTo(12f, 17f); lineTo(20f, 17f)
        }
    }

    val More: ImageVector by lazy {
        lineIcon("More") {
            dot(7f, 7f); dot(17f, 7f); dot(7f, 17f); dot(17f, 17f)
        }
    }

    val Brush: ImageVector by lazy {
        lineIcon("Brush") {
            moveTo(4f, 20f); lineTo(5f, 16f); lineTo(16f, 5f); lineTo(19f, 8f); lineTo(8f, 19f); close()
            moveTo(14f, 7f); lineTo(17f, 10f)
        }
    }

    val Settings: ImageVector by lazy {
        lineIcon("Settings") {
            moveTo(4f, 7f); lineTo(20f, 7f)
            moveTo(4f, 12f); lineTo(20f, 12f)
            moveTo(4f, 17f); lineTo(20f, 17f)
            dot(9f, 7f); dot(15f, 12f); dot(8f, 17f)
        }
    }

    val Message: ImageVector by lazy {
        lineIcon("Message") {
            moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 16f); lineTo(10f, 16f)
            lineTo(5f, 20f); lineTo(5f, 16f); lineTo(4f, 16f); close()
        }
    }

    /** GitHub 仓库入口：极简 Octocat 猫头（双耳+双眼+嘴），辨识度够用。 */
    val GitHub: ImageVector by lazy {
        lineIcon("GitHub") {
            circle(12f, 12f, 8.5f)
            moveTo(5.6f, 6.2f); lineTo(8.6f, 8.2f)
            moveTo(18.4f, 6.2f); lineTo(15.4f, 8.2f)
            dot(9.2f, 11.4f); dot(14.8f, 11.4f)
            moveTo(11.2f, 14.2f); lineTo(12.8f, 14.2f)
            moveTo(12f, 14.2f); lineTo(12f, 15.8f)
        }
    }

    val Info: ImageVector by lazy {
        lineIcon("Info") {
            circle(12f, 12f, 8f)
            dot(12f, 8f)
            moveTo(12f, 11f); lineTo(12f, 16f)
        }
    }

    val ArrowBack: ImageVector by lazy {
        lineIcon("ArrowBack") {
            moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f)
        }
    }

    val ArrowUp: ImageVector by lazy {
        lineIcon("ArrowUp") {
            moveTo(12f, 19f); lineTo(12f, 5f)
            moveTo(6f, 11f); lineTo(12f, 5f); lineTo(18f, 11f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        lineIcon("ChevronRight") {
            moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f)
        }
    }

    val Check: ImageVector by lazy {
        lineIcon("Check") {
            moveTo(4f, 12f); lineTo(9f, 17f); lineTo(20f, 6f)
        }
    }

    val CheckCircle: ImageVector by lazy {
        lineIcon("CheckCircle") {
            circle(12f, 12f, 8f)
            moveTo(8f, 12f); lineTo(11f, 15f); lineTo(16f, 9f)
        }
    }

    val Edit: ImageVector by lazy {
        lineIcon("Edit") {
            moveTo(4f, 20f); lineTo(5f, 16f); lineTo(16f, 5f); lineTo(19f, 8f); lineTo(8f, 19f); close()
        }
    }

    val Delete: ImageVector by lazy {
        lineIcon("Delete") {
            moveTo(4f, 7f); lineTo(20f, 7f)
            moveTo(9f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 7f)
            moveTo(6f, 7f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 7f)
            moveTo(10f, 11f); lineTo(10f, 16f)
            moveTo(14f, 11f); lineTo(14f, 16f)
        }
    }

    val Add: ImageVector by lazy {
        lineIcon("Add") {
            moveTo(12f, 5f); lineTo(12f, 19f)
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    val Remove: ImageVector by lazy {
        lineIcon("Remove") {
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    val Play: ImageVector by lazy {
        lineIcon("Play") {
            moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
        }
    }

    val Pause: ImageVector by lazy {
        lineIcon("Pause") {
            moveTo(9f, 5f); lineTo(9f, 19f)
            moveTo(15f, 5f); lineTo(15f, 19f)
        }
    }

    val MoreVert: ImageVector by lazy {
        lineIcon("MoreVert") {
            dot(12f, 5f); dot(12f, 12f); dot(12f, 19f)
        }
    }

    val ExpandMore: ImageVector by lazy {
        lineIcon("ExpandMore") {
            moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
        }
    }

    val ExpandLess: ImageVector by lazy {
        lineIcon("ExpandLess") {
            moveTo(6f, 15f); lineTo(12f, 9f); lineTo(18f, 15f)
        }
    }

    val Bolt: ImageVector by lazy {
        lineIcon("Bolt") {
            moveTo(13f, 3f); lineTo(5f, 13f); lineTo(11f, 13f); lineTo(10f, 21f)
            lineTo(19f, 10f); lineTo(13f, 10f); close()
        }
    }

    val Archive: ImageVector by lazy {
        lineIcon("Archive") {
            moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 8f); lineTo(3f, 8f); close()
            moveTo(5f, 8f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 8f)
            moveTo(9f, 13f); lineTo(15f, 13f)
        }
    }

    val Unarchive: ImageVector by lazy {
        lineIcon("Unarchive") {
            moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 8f); lineTo(3f, 8f); close()
            moveTo(5f, 8f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 8f)
            moveTo(9f, 15f); lineTo(12f, 12f); lineTo(15f, 15f)
            moveTo(12f, 12f); lineTo(12f, 18f)
        }
    }

    val Restore: ImageVector by lazy {
        lineIcon("Restore") {
            circle(12f, 12f, 8f)
            moveTo(12f, 12f); lineTo(12f, 7f)
            moveTo(12f, 12f); lineTo(16f, 14f)
        }
    }

    val Cancel: ImageVector by lazy {
        lineIcon("Cancel") {
            circle(12f, 12f, 8f)
            moveTo(9f, 9f); lineTo(15f, 15f)
            moveTo(15f, 9f); lineTo(9f, 15f)
        }
    }

    val Close: ImageVector by lazy {
        lineIcon("Close") {
            moveTo(6f, 6f); lineTo(18f, 18f)
            moveTo(18f, 6f); lineTo(6f, 18f)
        }
    }

    val Refresh: ImageVector by lazy {
        lineIcon("Refresh") {
            circle(12f, 12f, 8f)
            moveTo(12f, 4f); lineTo(15f, 7f); lineTo(12f, 10f)
        }
    }

    /** 麦克风：语音输入。 */
    val Mic: ImageVector by lazy {
        lineIcon("Mic") {
            moveTo(12f, 3.5f)
            // 话筒主体
            moveTo(9.5f, 12f); lineTo(9.5f, 7f)
            arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 14.5f, y1 = 7f)
            moveTo(14.5f, 7f); lineTo(14.5f, 12f)
            arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 9.5f, y1 = 12f)
            // 支架
            moveTo(5.5f, 11f); lineTo(5.5f, 12f)
            arcTo(6.5f, 6.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 18.5f, y1 = 12f)
            moveTo(12f, 18.5f); lineTo(12f, 21f)
            moveTo(9f, 21f); lineTo(15f, 21f)
        }
    }

    /** 日历：用于「改时间/时间区间」。 */    val Calendar: ImageVector by lazy {
        lineIcon("Calendar") {
            moveTo(4f, 6.5f); lineTo(20f, 6.5f); lineTo(20f, 20f); lineTo(4f, 20f); close()
            moveTo(4f, 10.5f); lineTo(20f, 10.5f)
            moveTo(8f, 3.5f); lineTo(8f, 7f)
            moveTo(16f, 3.5f); lineTo(16f, 7f)
        }
    }
}
