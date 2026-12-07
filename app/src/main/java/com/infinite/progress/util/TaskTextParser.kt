package com.infinite.progress.util

import com.infinite.progress.data.model.Priority
import java.time.LocalDate

/** 从语音/粘贴文本里解析出的一条任务。 */
data class ParsedTask(
    val title: String,
    val planDate: String,
    val priority: Priority = Priority.MEDIUM,
)

/**
 * 把「语音转写」或「第三方 AI 复制来的文案 / Markdown 清单」解析成任务列表。
 *
 * 支持：
 * - 列表符号：`-`、`*`、`•`、`1.`、`1)`、`- [ ]`、`> `
 * - 日期：`2026-12-05`、`12月5日`、今天 / 明天 / 后天 / 大后天
 * - 优先级：`高优先级`、`紧急`、`!!!` → HIGH/URGENT
 * - Markdown 标题行（`#`）与分隔线（`---`）会被跳过
 */
object TaskTextParser {

    private val bullet = Regex("^\\s*(?:[-*•·]|\\d+[.)]|\\[[ xX]]|>)\\s*")
    private val header = Regex("^\\s*#{1,6}\\s*")
    private val separator = Regex("^\\s*([-*_]\\s*){3,}$")
    private val isoDate = Regex("(\\d{4})-(\\d{2})-(\\d{2})")
    private val cnDate = Regex("(\\d{1,2})月(\\d{1,2})日")

    fun parse(text: String, today: String = DateUtils.today()): List<ParsedTask> {
        val out = LinkedHashMap<String, ParsedTask>()
        text.lineSequence().forEach { raw ->
            if (separator.matches(raw)) return@forEach
            var line = raw.trim()
            if (line.isEmpty()) return@forEach
            val isHeader = header.containsMatchIn(line)
            line = line.replace(header, "")
            // 列表符号可能叠加（"- [ ] xxx"），反复剥到稳定为止
            while (true) {
                val next = line.replace(bullet, "").trim()
                if (next == line) break
                line = next
            }
            if (line.isEmpty()) return@forEach
            // 纯标题行不当任务，避免把「## 明天」也建成任务
            if (isHeader && line.length <= 12) return@forEach

            val (date, withoutDate) = extractDate(line, today)
            val (priority, title) = extractPriority(withoutDate)
            val clean = title.trim().trimEnd('。', '，', ',', '.', '；', ';', '：', ':')
            if (clean.isEmpty()) return@forEach
            out.putIfAbsent(clean, ParsedTask(clean, date, priority))
        }
        return out.values.toList()
    }

    private fun extractDate(line: String, today: String): Pair<String, String> {
        isoDate.find(line)?.let { m ->
            return m.value to line.removeRange(m.range)
        }
        cnDate.find(line)?.let { m ->
            val month = m.groupValues[1].toIntOrNull() ?: return@let
            val day = m.groupValues[2].toIntOrNull() ?: return@let
            val year = LocalDate.parse(today).year
            val date = runCatching { LocalDate.of(year, month, day).toString() }.getOrNull()
                ?: return@let
            return date to line.removeRange(m.range)
        }
        val base = LocalDate.parse(today)
        val offsets = listOf("大后天" to 3L, "后天" to 2L, "明天" to 1L, "今天" to 0L, "今日" to 0L)
        // 取句子里最靠前的日期词（"明天…，后天…" 应以「明天」为准）
        val earliest = offsets
            .mapNotNull { (word, plus) -> line.indexOf(word).takeIf { it >= 0 }?.let { it to (word to plus) } }
            .minByOrNull { it.first }
        if (earliest != null) {
            val (word, plus) = earliest.second
            return base.plusDays(plus).toString() to line.replace(word, "")
        }
        return today to line
    }

    private fun extractPriority(line: String): Pair<Priority, String> {
        var text = line
        var priority = Priority.MEDIUM
        if (text.contains("紧急") || text.contains("!!!")) {
            priority = Priority.URGENT
            text = text.replace("紧急", "").replace("!!!", "")
        } else if (text.contains("高优先级") || text.contains("!!")) {
            priority = Priority.HIGH
            text = text.replace("高优先级", "").replace("!!", "")
        } else if (text.contains("低优先级")) {
            priority = Priority.LOW
            text = text.replace("低优先级", "")
        }
        return priority to text
    }
}
