package com.example.ui.components

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle

@Immutable
data class TerminalSyntaxColors(
    val promptColor: Color,
    val commandColor: Color,
    val flagColor: Color,
    val pathColor: Color,
    val stringColor: Color,
    val numberColor: Color,
    val errorColor: Color,
    val metaColor: Color,
    val defaultColor: Color
) {
    companion object {
        fun fromColorScheme(scheme: ColorScheme): TerminalSyntaxColors = TerminalSyntaxColors(
            promptColor = scheme.secondary,
            commandColor = scheme.primary,
            flagColor = scheme.tertiary,
            pathColor = scheme.secondary,
            stringColor = scheme.tertiary,
            numberColor = scheme.primary,
            errorColor = scheme.error,
            metaColor = scheme.onSurfaceVariant,
            defaultColor = scheme.onSurface
        )
    }
}

private val FILE_EXT_REGEX = Regex("""\b[\w.\-]+\.(?:apk|zip|tar|gz|json|py|sh|kt|java|xml|pdf|txt|md|log|db)\b""", RegexOption.IGNORE_CASE)
private val PATH_REGEX = Regex("""(?:~/|/[\w.\-]+)(?:/[\w.\-*]+)*""")
private val FLAG_REGEX = Regex("""(?<!\S)--?[A-Za-z0-9][A-Za-z0-9\-_=]*""")
private val PERM_REGEX = Regex("""\b[dl\-][rwxstST\-]{9}\b""")
private val JSON_KEY_REGEX = Regex(""""[^"\n]{1,48}"\s*:""")
private val QUOTED_REGEX = Regex(""""[^"\n]*"|'[^'\n]*'""")
private val SIZE_OR_PCT_REGEX = Regex("""\b\d+(?:\.\d+)?(?:%|B|KB|MB|GB|K|M|G|ms)\b""")
private val OPERATOR_REGEX = Regex("""&&|\|\||\|>|>>|[|<>]""")

/**
 * Highlights multi-line shell output using Material 3 color tokens.
 */
fun highlightTerminalOutput(
    raw: String,
    colors: TerminalSyntaxColors
): AnnotatedString = buildAnnotatedString {
    val lines = raw.split('\n')
    lines.forEachIndexed { idx, line ->
        when {
            line.startsWith("$ ") || line.startsWith("> ") -> {
                val sigil = line.take(2)
                withStyle(SpanStyle(color = colors.promptColor, fontWeight = FontWeight.Bold)) {
                    append(sigil)
                }
                appendHighlightedCommand(line.drop(2), colors)
            }
            line.startsWith("[") && line.endsWith("]") -> {
                appendSessionHeaderLine(line, colors)
            }
            line.startsWith("STDERR:", ignoreCase = true) ||
                line.contains("error:", ignoreCase = true) ||
                line.contains("permission denied", ignoreCase = true) ||
                line.contains("not found", ignoreCase = true) ||
                line.contains("blocked by read-only", ignoreCase = true) -> {
                if (line.startsWith("STDERR:", ignoreCase = true)) {
                    withStyle(SpanStyle(color = colors.errorColor, fontWeight = FontWeight.Bold)) {
                        append(line.take(7))
                    }
                    withStyle(SpanStyle(color = colors.errorColor.copy(alpha = 0.92f))) {
                        append(line.drop(7))
                    }
                } else {
                    withStyle(SpanStyle(color = colors.errorColor)) {
                        append(line)
                    }
                }
            }
            else -> {
                appendHighlightedBodyLine(line, colors)
            }
        }
        if (idx < lines.lastIndex) append('\n')
    }
}

/**
 * Highlights a single shell command line for the input box and Command History drawer.
 */
fun highlightCommandLine(
    command: String,
    colors: TerminalSyntaxColors
): AnnotatedString = buildAnnotatedString {
    appendHighlightedCommand(command, colors)
}

/**
 * Live syntax-highlighting [VisualTransformation] for the terminal command input field.
 * Preserves 1:1 character offsets via [OffsetMapping.Identity].
 */
class TerminalCommandVisualTransformation(
    private val colors: TerminalSyntaxColors
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        return TransformedText(
            text = highlightCommandLine(text.text, colors),
            offsetMapping = OffsetMapping.Identity
        )
    }
}

private fun AnnotatedString.Builder.appendSessionHeaderLine(
    line: String,
    colors: TerminalSyntaxColors
) {
    val exitMatch = Regex("""exit=(-?\d+)""").find(line)
    if (exitMatch == null) {
        withStyle(SpanStyle(color = colors.metaColor, fontWeight = FontWeight.SemiBold)) {
            append(line)
        }
        return
    }
    val exitVal = exitMatch.groupValues[1].toIntOrNull() ?: 1
    val exitColor = if (exitVal == 0) colors.promptColor else colors.errorColor
    val start = exitMatch.range.first
    val end = exitMatch.range.last + 1

    withStyle(SpanStyle(color = colors.metaColor, fontWeight = FontWeight.SemiBold)) {
        append(line.substring(0, start))
    }
    withStyle(SpanStyle(color = exitColor, fontWeight = FontWeight.Bold)) {
        append(line.substring(start, end))
    }
    withStyle(SpanStyle(color = colors.metaColor, fontWeight = FontWeight.SemiBold)) {
        append(line.substring(end))
    }
}

private fun AnnotatedString.Builder.appendHighlightedCommand(
    cmd: String,
    colors: TerminalSyntaxColors
) {
    if (cmd.isEmpty()) return
    val spans = mutableListOf<Triple<Int, Int, SpanStyle>>()

    // Leading command verb (and verbs right after &&, ||, ;)
    val verbRegex = Regex("""(?:^|(?:&&|\|\||;|\|)\s*)([A-Za-z0-9_.\-/]+)""")
    verbRegex.findAll(cmd).forEach { m ->
        val group = m.groups[1] ?: return@forEach
        spans.add(Triple(group.range.first, group.range.last + 1, SpanStyle(color = colors.commandColor, fontWeight = FontWeight.Bold)))
    }
    OPERATOR_REGEX.findAll(cmd).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.errorColor, fontWeight = FontWeight.Bold)))
    }
    FLAG_REGEX.findAll(cmd).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.flagColor, fontWeight = FontWeight.Medium)))
    }
    PATH_REGEX.findAll(cmd).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.pathColor)))
    }
    QUOTED_REGEX.findAll(cmd).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.stringColor)))
    }

    appendNonOverlappingSpans(cmd, spans, colors.defaultColor)
}

private fun AnnotatedString.Builder.appendHighlightedBodyLine(
    line: String,
    colors: TerminalSyntaxColors
) {
    if (line.isEmpty()) return
    val spans = mutableListOf<Triple<Int, Int, SpanStyle>>()

    PERM_REGEX.findAll(line).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.flagColor, fontWeight = FontWeight.Medium)))
    }
    JSON_KEY_REGEX.findAll(line).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.commandColor, fontWeight = FontWeight.Bold)))
    }
    FILE_EXT_REGEX.findAll(line).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.promptColor, fontWeight = FontWeight.SemiBold)))
    }
    PATH_REGEX.findAll(line).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.pathColor)))
    }
    SIZE_OR_PCT_REGEX.findAll(line).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.numberColor, fontWeight = FontWeight.SemiBold)))
    }
    QUOTED_REGEX.findAll(line).forEach { m ->
        spans.add(Triple(m.range.first, m.range.last + 1, SpanStyle(color = colors.stringColor)))
    }

    appendNonOverlappingSpans(line, spans, colors.defaultColor)
}

private fun AnnotatedString.Builder.appendNonOverlappingSpans(
    text: String,
    rawSpans: List<Triple<Int, Int, SpanStyle>>,
    defaultColor: Color
) {
    if (rawSpans.isEmpty()) {
        withStyle(SpanStyle(color = defaultColor)) { append(text) }
        return
    }
    val sorted = rawSpans.sortedWith(compareBy<Triple<Int, Int, SpanStyle>> { it.first }.thenByDescending { it.second - it.first })
    var cursor = 0
    for ((start, end, style) in sorted) {
        if (start < cursor || start >= text.length) continue
        val safeEnd = end.coerceAtMost(text.length)
        if (start > cursor) {
            withStyle(SpanStyle(color = defaultColor)) {
                append(text.substring(cursor, start))
            }
        }
        withStyle(style) {
            append(text.substring(start, safeEnd))
        }
        cursor = safeEnd
    }
    if (cursor < text.length) {
        withStyle(SpanStyle(color = defaultColor)) {
            append(text.substring(cursor))
        }
    }
}
