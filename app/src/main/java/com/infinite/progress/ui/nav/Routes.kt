package com.infinite.progress.ui.nav

object Routes {
    const val HOME = "home"
    const val TASKS = "tasks"
    const val FEATURE3 = "feature3"
    const val MORE = "more"
    const val SETTINGS = "settings"
    const val GISCUS = "giscus"
    const val ABOUT = "about"
    const val DATA = "data"
    const val OMIKUJI = "omikuji"
    // 老吴对对碰：0.4.9 起入口隐藏、demo 资源已移除（接口占位见 ui/screen/data/LaowuDuelScreen.kt）
    const val LAOWU_DUEL = "laowu_duel"
    const val POMODORO = "pomodoro"
    const val CAT_REMIND = "cat_remind"
    const val AGENT_PLUGINS = "agent_plugins"
    const val AGENT_PLUGIN_PANEL = "agent_plugin_panel"
    const val ACHIEVEMENTS = "achievements"
    const val DIARY = "diary"

    /** 任务详情二级页：`task_detail/{taskId}`。id 里若含特殊字符做一次 URI 编码。 */
    const val TASK_DETAIL = "task_detail"

    fun taskDetail(taskId: String): String = "$TASK_DETAIL/${android.net.Uri.encode(taskId)}"
}
