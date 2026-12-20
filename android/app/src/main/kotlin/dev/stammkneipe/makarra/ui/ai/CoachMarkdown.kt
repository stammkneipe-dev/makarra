package dev.stammkneipe.makarra.ui.ai

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

private val bullet = Regex("""^\s*[-*+]\s+""")
private val heading = Regex("""^\s*#{1,6}\s+""")

/**
 * The Markdown subset the coach writes: `**bold**`, `-`/`*` bullets, numbered lists and `#` headings
 * (shown bold). Everything else stays literal text, so a half-streamed `**` shows as typed until it closes.
 */
internal fun coachMarkdown(text: String): AnnotatedString =
    buildAnnotatedString {
        text.lines().forEachIndexed { index, raw ->
            if (index > 0) append('\n')
            when {
                heading.containsMatchIn(raw) ->
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { inline(raw.replace(heading, "")) }
                bullet.containsMatchIn(raw) -> {
                    append("•  ")
                    inline(raw.replace(bullet, ""))
                }
                else -> inline(raw)
            }
        }
    }

private fun AnnotatedString.Builder.inline(line: String) {
    var rest = line
    while (true) {
        val open = rest.indexOf("**")
        val close = if (open < 0) -1 else rest.indexOf("**", open + 2)
        if (close < 0) break
        append(rest.substring(0, open))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(rest.substring(open + 2, close)) }
        rest = rest.substring(close + 2)
    }
    append(rest)
}
