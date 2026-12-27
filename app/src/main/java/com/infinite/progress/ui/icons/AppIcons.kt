package com.infinite.progress.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.graphics.vector.PathParser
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

    private fun PathBuilder.square(x: Float, y: Float, side: Float) {
        moveTo(x, y); lineTo(x + side, y); lineTo(x + side, y + side); lineTo(x, y + side); close()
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

    /** 底栏「更多」：四宫格「全部功能」，语义明确，不再用与其它图标混淆的四点。 */
    val More: ImageVector by lazy {
        lineIcon("More") {
            square(4f, 4f, 6.5f)
            square(13.5f, 4f, 6.5f)
            square(4f, 13.5f, 6.5f)
            square(13.5f, 13.5f, 6.5f)
        }
    }

    /** 每日抽签：签筒 + 签条（替代通用的星星图标，和「PEST/SWOT」等入口区分）。 */
    val Omikuji: ImageVector by lazy {
        lineIcon("Omikuji") {
            // 签筒（上宽下窄的杯子）
            moveTo(6.5f, 10f); lineTo(8f, 20f); lineTo(16f, 20f); lineTo(17.5f, 10f); close()
            moveTo(5.5f, 10f); lineTo(18.5f, 10f)
            // 三根签条
            moveTo(12f, 10f); lineTo(12f, 3.5f)
            moveTo(9.2f, 10f); lineTo(8.5f, 5.5f)
            moveTo(14.8f, 10f); lineTo(15.5f, 5.5f)
        }
    }

    /** 数据：数据库圆柱（区别于底栏「打卡待办」的 Checklist 清单图标）。 */
    val Database: ImageVector by lazy {
        lineIcon("Database") {
            // 顶面椭圆
            moveTo(5f, 6f)
            arcTo(7f, 2.6f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 19f, y1 = 6f)
            arcTo(7f, 2.6f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 5f, y1 = 6f)
            // 两侧
            moveTo(5f, 6f); lineTo(5f, 18f)
            moveTo(19f, 6f); lineTo(19f, 18f)
            // 底面弧
            moveTo(5f, 18f)
            arcTo(7f, 2.6f, 0f, isMoreThanHalf = false, isPositiveArc = false, x1 = 19f, y1 = 18f)
            // 中间层线
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    /** 番茄闹钟：秒表（区别于「记录打断」等复用的 Bolt 闪电）。 */
    val Timer: ImageVector by lazy {
        lineIcon("Timer") {
            circle(12f, 13.5f, 7f)
            moveTo(12f, 13.5f); lineTo(12f, 9.5f)
            moveTo(12f, 13.5f); lineTo(15.5f, 15.5f)
            moveTo(10f, 3.5f); lineTo(14f, 3.5f)
            moveTo(12f, 3.5f); lineTo(12f, 6.5f)
        }
    }

    /** 猫猫提醒：猫脸（区别于「每日抽签」的星星图标）。 */
    val CatFace: ImageVector by lazy {
        lineIcon("CatFace") {
            circle(12f, 13.5f, 6.5f)
            // 左右耳
            moveTo(6f, 9.5f); lineTo(5.5f, 4f); lineTo(10f, 6.5f)
            moveTo(18f, 9.5f); lineTo(18.5f, 4f); lineTo(14f, 6.5f)
            // 眼睛
            dot(9.5f, 13f); dot(14.5f, 13f)
            // 鼻子 / 嘴
            moveTo(11f, 16f); lineTo(13f, 16f)
            moveTo(12f, 16f); lineTo(12f, 17.5f)
        }
    }

    /** 拖动排序把手（设置页模块排序用，替代原来借用的 More 图标）。 */
    val DragHandle: ImageVector by lazy {
        lineIcon("DragHandle") {
            dot(9f, 6f); dot(15f, 6f)
            dot(9f, 12f); dot(15f, 12f)
            dot(9f, 18f); dot(15f, 18f)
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

    /**
     * GitHub 仓库入口：官方 Invertocat（Octocat 实心剪影）标准 24x24 路径。
     * 只有 fill（stroke = null），`Icon(tint = ...)` 的 ColorFilter 可以正常随主题着色。
     */
    val GitHub: ImageVector by lazy {
        ImageVector.Builder(
            name = "GitHub",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = PathParser().parsePathString(GITHUB_OCTOCAT_PATH).toNodes(),
            fill = SolidColor(Color.Black),
            stroke = null,
        ).build()
    }

    private const val GITHUB_OCTOCAT_PATH =
        "M12 0.297c-6.63 0-12 5.373-12 12 0 5.303 3.438 9.8 8.205 11.385.6.113.82-.258.82-.577 0-.285-.01-1.04-.015-2.04-3.338.724-4.042-1.61-4.042-1.61C4.422 18.07 3.633 17.7 3.633 17.7c-1.087-.744.084-.729.084-.729 1.205.084 1.838 1.236 1.838 1.236 1.07 1.835 2.809 1.305 3.495.998.108-.776.417-1.305.76-1.605-2.665-.3-5.466-1.332-5.466-5.93 0-1.31.465-2.38 1.235-3.22-.135-.303-.54-1.523.105-3.176 0 0 1.005-.322 3.3 1.23.96-.267 1.98-.399 3-.405 1.02.006 2.04.138 3 .405 2.28-1.552 3.285-1.23 3.285-1.23.645 1.653.24 2.873.12 3.176.765.84 1.23 1.91 1.23 3.22 0 4.61-2.805 5.625-5.475 5.92.42.36.81 1.096.81 2.22 0 1.606-.015 2.896-.015 3.286 0 .315.21.69.825.57C20.565 22.092 24 17.592 24 12.297c0-6.627-5.373-12-12-12"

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

    /** 展开的书本：打卡页顶栏「记日记」入口（左右两页对称折线 + 中缝竖线 + 极简书页横线）。 */
    val BookOpen: ImageVector by lazy {
        lineIcon("BookOpen") {
            // 左页
            moveTo(12f, 6.5f); lineTo(4f, 4.5f); lineTo(4f, 18f); lineTo(12f, 20f)
            // 右页
            moveTo(12f, 6.5f); lineTo(20f, 4.5f); lineTo(20f, 18f); lineTo(12f, 20f)
            // 中缝竖线
            moveTo(12f, 6.5f); lineTo(12f, 20f)
            // 书页横线（左右各两条，对称）
            moveTo(6.5f, 8.4f); lineTo(9.5f, 9.15f)
            moveTo(6.5f, 11.4f); lineTo(9.5f, 12.15f)
            moveTo(17.5f, 8.4f); lineTo(14.5f, 9.15f)
            moveTo(17.5f, 11.4f); lineTo(14.5f, 12.15f)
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

    /** 搜索：放大镜（打卡页「按日期找任务」的收起式搜索入口）。 */
    val Search: ImageVector by lazy {
        lineIcon("Search") {
            circle(10.5f, 10.5f, 6.5f)
            moveTo(15.4f, 15.4f); lineTo(21f, 21f)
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
