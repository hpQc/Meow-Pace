@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.infinite.progress.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.screen.createParsedTasks
import com.infinite.progress.ui.screen.tasks.TaskEditFormFields
import com.infinite.progress.ui.screen.tasks.TaskEditFormState
import com.infinite.progress.util.TaskTextParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 「文本加任务 / 新建·编辑任务」浮层的全局请求总线。
 *
 * 与 [TaskDetailOverlayBus] 同构：页面里点触发按钮时，把「按钮在 root 中的 bounds」投进来，
 * 由 AppRoot 顶层的 [TaskActionOverlayHost] 用 [ContainerTransformOverlay] 从按钮位置展开小卡片，
 * 关闭时反向收缩回原按钮，动效与任务详情浮层保持一致。
 */
object TaskActionOverlayBus {
    sealed interface Request {
        val origin: Rect

        /** 「文本加任务」：粘贴清单 / Markdown 自动拆成任务。 */
        data class QuickAdd(override val origin: Rect) : Request

        /** 「新建 / 编辑任务」：[taskId] 为 null 即新建。 */
        data class TaskEdit(override val origin: Rect, val taskId: String? = null) : Request
    }

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    fun openQuickAdd(origin: Rect) {
        _request.value = Request.QuickAdd(origin)
    }

    fun openTaskEdit(origin: Rect, taskId: String? = null) {
        _request.value = Request.TaskEdit(origin, taskId)
    }

    fun close() {
        _request.value = null
    }
}

/** 顶层宿主：订阅总线，用容器变换浮层渲染「文本加任务 / 新建·编辑任务」。 */
@Composable
fun TaskActionOverlayHost() {
    val request by TaskActionOverlayBus.request.collectAsStateWithLifecycle()
    val r = request ?: return
    ContainerTransformOverlay(
        origin = r.origin,
        onDismiss = { TaskActionOverlayBus.close() },
    ) { maxHeight, close ->
        when (r) {
            is TaskActionOverlayBus.Request.QuickAdd ->
                QuickAddOverlayContent(maxHeight = maxHeight, onClose = close)

            is TaskActionOverlayBus.Request.TaskEdit ->
                TaskEditOverlayContent(taskId = r.taskId, maxHeight = maxHeight, onClose = close)
        }
    }
}

/** 浮层标题栏：标题 + 关闭按钮。 */
@Composable
private fun OverlayHeader(title: String, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
            Icon(AppIcons.Close, contentDescription = "关闭")
        }
    }
}

/** 「文本加任务」浮层内容：复用 [TaskTextParser.parse]，支持粘贴清单 / Markdown 预览、添加、取消。 */
@Composable
private fun QuickAddOverlayContent(maxHeight: Dp, onClose: () -> Unit) {
    val repo = remember { ServiceLocator.taskRepository }
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    val parsed = remember(text) { if (text.isBlank()) emptyList() else TaskTextParser.parse(text) }

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OverlayHeader(title = "文本加任务", onClose = onClose)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("粘贴清单 / Markdown，自动拆成任务") },
            minLines = 4,
            maxLines = 10,
            modifier = Modifier.fillMaxWidth(),
        )
        if (parsed.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    "将添加 ${parsed.size} 条",
                    style = MaterialTheme.typography.titleSmall,
                )
                parsed.take(8).forEach { p ->
                    Text(
                        "· ${p.title}（${p.planDate}）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (parsed.size > 8) {
                    Text(
                        "… 还有 ${parsed.size - 8} 条",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text("取消") }
            Button(
                enabled = parsed.isNotEmpty(),
                onClick = {
                    scope.launch {
                        createParsedTasks(repo, parsed)
                        onClose()
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text(if (parsed.isEmpty()) "添加" else "添加 ${parsed.size} 条") }
        }
    }
}

/**
 * 「新建 / 编辑任务」浮层内容：复用 [TaskEditFormFields]（[TaskEditFormState]）的全部字段与日期选择逻辑。
 * 内容区带 `.imePadding()` 与 `.verticalScroll(...)`，键盘弹出时表单不会被遮挡。
 */
@Composable
private fun TaskEditOverlayContent(taskId: String?, maxHeight: Dp, onClose: () -> Unit) {
    val repo = remember { ServiceLocator.taskRepository }
    val all by repo.allTasks.collectAsStateWithLifecycle()
    val task = taskId?.let { id -> all.firstOrNull { it.id == id } }
    if (taskId != null && task == null) {
        // 任务被删掉（比如在别处删除）→ 自动收起，避免留下空壳
        LaunchedEffect(taskId) { TaskActionOverlayBus.close() }
        return
    }
    val state = remember(taskId) { TaskEditFormState(task) }
    val scope = rememberCoroutineScope()

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OverlayHeader(title = if (taskId == null) "新建任务" else "编辑任务", onClose = onClose)
        TaskEditFormFields(state)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text("取消") }
            Button(
                enabled = state.canSave,
                onClick = {
                    val draft = state.build(task)
                    scope.launch {
                        runCatching { repo.create(draft) }
                        onClose()
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text("保存") }
        }
    }
}
