package com.infinite.progress.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.infinite.progress.util.DateSpan
import com.infinite.progress.util.StatsRange
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** 时间范围选择：本周 / 本月 / 今年 / 自定义（自定义弹日期区间）。 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun RangeChips(
    selected: StatsRange,
    onPick: (StatsRange, DateSpan?) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatsRange.entries.forEach { r ->
            FilterChip(
                selected = selected == r,
                onClick = { if (r == StatsRange.CUSTOM) showPicker = true else onPick(r, null) },
                label = { Text(r.label) },
            )
        }
    }
    if (showPicker) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val start = state.selectedStartDateMillis
                    val end = state.selectedEndDateMillis
                    if (start != null && end != null) {
                        fun fmt(ms: Long): String =
                            Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        onPick(StatsRange.CUSTOM, DateSpan(fmt(start), fmt(end)))
                        showPicker = false
                    }
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("取消") } },
        ) {
            DateRangePicker(state = state, showModeToggle = false)
        }
    }
}

/** 区间文案：自定义时显示 from ~ to；年区间不拼月份。 */
fun rangeLabel(range: StatsRange, span: DateSpan?): String = when (range) {
    StatsRange.CUSTOM -> span?.let { "${it.from} ~ ${it.to}" } ?: "自定义"
    StatsRange.YEAR, StatsRange.LAST_YEAR, StatsRange.ALL -> range.label
    else -> range.label + " · " + (span?.let { LocalDate.parse(it.from).monthValue.toString() + "月" } ?: "")
}
