package com.infinite.progress.ui.screen.feature3

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Tab3 占位（03 §2、6.2.3）：禁用交互但按钮存在，读屏朗读"暂未开放"。 */
@Composable
fun PlaceholderScreen() {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("敬请期待", style = MaterialTheme.typography.headlineSmall)
        Text(
            "第三功能正在规划中",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {},
            enabled = false,
            modifier = Modifier.semantics { contentDescription = "暂未开放" },
        ) { Text("暂未开放") }
    }
}
