package com.infinite.progress.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * 猫猫提醒的系统权限行（使用情况访问 / 悬浮窗）。
 *
 * 「设置」和「猫猫提醒」两个页面都要申请同一组权限，之前各写了一份
 * （`SettingsScreen.PermissionRow` 与 `CatReminderScreen.CatPermissionRow`），
 * 文案和点击行为容易跑偏。统一到这里，两处共用。
 */
@Composable
fun CatPermissionRow(
    label: String,
    hint: String,
    granted: Boolean,
    statusText: String? = null,
    onGrant: () -> Unit,
) {
    val clickable = !granted || statusText != null
    val status = statusText ?: if (granted) "已授权" else "去授权"
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(enabled = clickable, role = Role.Button, onClick = onGrant)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label，$status"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            status,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                statusText != null -> MaterialTheme.colorScheme.primary
                granted -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.error
            },
        )
    }
}
