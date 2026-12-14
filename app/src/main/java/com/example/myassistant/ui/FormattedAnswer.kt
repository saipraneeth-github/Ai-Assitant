package com.example.myassistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

internal sealed interface AnswerBlock {
    data class Body(val text: String) : AnswerBlock
    data class Heading(val text: String) : AnswerBlock
    data class Code(val text: String) : AnswerBlock
    data class Table(val rows: List<List<String>>) : AnswerBlock
}

private val heading = Regex("^#{1,4}\\s+(.+)$")
private val divider = Regex(":?-{3,}:?")
private val strong = Regex("\\*\\*([^*\\n]+)\\*\\*|`([^`\\n]+)`")

private fun cells(line: String): List<String> =
    line.trim().removeSurrounding("|").split('|').map { it.trim() }

/** A bounded, display-only subset. Never interpret links, HTML or model text as actions. */
internal fun answerBlocks(text: String): List<AnswerBlock> {
    if (text.length > 16_384) return listOf(AnswerBlock.Body(text))
    val lines = text.lines()
    if (lines.size > 160) return listOf(AnswerBlock.Body(text))
    val blocks = mutableListOf<AnswerBlock>()
    val body = mutableListOf<String>()
    fun flush() {
        if (body.isNotEmpty()) blocks += AnswerBlock.Body(body.joinToString("\n"))
        body.clear()
    }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val title = heading.matchEntire(line)
        when {
            line.startsWith("```") -> {
                val end = (i + 1 until lines.size).firstOrNull { lines[it].trim() == "```" }
                if (end == null) {
                    body.addAll(lines.drop(i))
                    break
                }
                flush()
                blocks += AnswerBlock.Code(lines.subList(i + 1, end).joinToString("\n"))
                i = end
            }
            title != null -> {
                flush()
                blocks += AnswerBlock.Heading(title.groupValues[1])
            }
            '|' in line && i + 1 < lines.size && '|' in lines[i + 1] -> {
                val first = cells(line)
                val rule = cells(lines[i + 1])
                if (first.size in 2..8 && first.size == rule.size && rule.all { divider.matches(it) }) {
                    flush()
                    val rows = mutableListOf(first)
                    i++
                    while (i + 1 < lines.size && '|' in lines[i + 1]) {
                        val next = cells(lines[i + 1])
                        if (next.size != first.size) break
                        rows += next
                        i++
                    }
                    blocks += AnswerBlock.Table(rows)
                } else body += line
            }
            line.startsWith("- ") || line.startsWith("* ") -> body += "• " + line.drop(2)
            else -> body += line
        }
        i++
    }
    flush()
    return blocks
}

private fun inlineText(text: String) = buildAnnotatedString {
    var cursor = 0
    for (match in strong.findAll(text)) {
        append(text.substring(cursor, match.range.first))
        if (match.groups[1] != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(match.groupValues[1]) }
        } else {
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(match.groupValues[2]) }
        }
        cursor = match.range.last + 1
    }
    append(text.substring(cursor))
}

@Composable
internal fun FormattedAnswer(text: String) {
    val blocks = remember(text) { answerBlocks(text) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (block in blocks) {
            when (block) {
                is AnswerBlock.Body -> Text(
                    remember(block.text) { inlineText(block.text) },
                    style = type.bodyMedium, color = colors.onSurface,
                )
                is AnswerBlock.Heading -> Text(inlineText(block.text), style = type.titleMedium, color = colors.onSurface)
                is AnswerBlock.Code -> SelectionContainer {
                    Text(
                        block.text, style = type.bodySmall, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.background(colors.surfaceVariant, MaterialTheme.shapes.small)
                            .horizontalScroll(rememberScrollState()).padding(12.dp),
                        color = colors.onSurfaceVariant,
                    )
                }
                is AnswerBlock.Table -> Column(Modifier.horizontalScroll(rememberScrollState())) {
                    block.rows.forEachIndexed { index, row ->
                        Row(Modifier.background(if (index == 0) colors.surfaceVariant else colors.surface)) {
                            row.forEach { cell ->
                                Text(
                                    inlineText(cell), modifier = Modifier.width(136.dp).padding(8.dp),
                                    style = if (index == 0) type.labelLarge else type.bodyMedium,
                                    color = if (index == 0) colors.onSurfaceVariant else colors.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
