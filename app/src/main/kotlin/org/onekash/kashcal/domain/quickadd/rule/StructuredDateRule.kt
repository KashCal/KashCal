package org.onekash.kashcal.domain.quickadd.rule

import org.onekash.kashcal.domain.quickadd.tokenizer.Token
import org.onekash.kashcal.domain.quickadd.tokenizer.TokenType
import org.onekash.kashcal.domain.quickadd.tokenizer.WordTokenizer
import java.time.LocalDate

object StructuredDateRule : ParseRule {

    override fun apply(tokens: List<Token>, context: ParseContext) {
        // A range's start stays with its end; see AbsoluteDateRule.
        if (context.endDate != null) return
        for ((index, token) in tokens.withIndex()) {
            if (context.isConsumed(index)) continue
            if (token.type != TokenType.STRUCTURED_DATE) continue

            // A dotted token before a meridiem ("3.30 pm") is a time; TimeRule takes it.
            if (isDotOnly(token.text)) {
                val nextIdx = context.findNextUnconsumed(tokens, index + 1)
                if (nextIdx != null && tokens[nextIdx].type == TokenType.MERIDIEM) continue
            }

            // "at 9.30" is a time when the pair is a valid H.MM; TimeRule takes it. "at 25.12"
            // isn't, so it stays a date.
            if (TimeRule.isPrecededByAtKeyword(tokens, index, context) && TimeRule.dottedTime(token.text) != null) {
                continue
            }

            // A number pair typed with an en or em dash ("Office hours 2\u20133") is a range or
            // plain text, never one date; a month range was read by DateRangeRule already.
            if ('\u2013' in token.originalText || '\u2014' in token.originalText) continue

            val parts = token.value as? WordTokenizer.DateParts ?: continue

            val date = context.resolveFutureDate(parts.day, parts.month, parts.year)
            val isDecimal = parts.year == null && isDotOnly(token.text)
            if (date != null && isDecimal && isTitleText(tokens, date, context)) continue
            if (date != null) {
                context.absoluteDate = date
                context.dateSet = true
                context.consume(index)
            }
            return
        }
    }

    /**
     * Returns whether a dotted pair read as [date] is title text ("Run 5.5 km tomorrow")
     * because "today", "tonight", "tomorrow", "yesterday", "day after tomorrow" or "day before
     * yesterday" names another day.
     *
     * Text that mentions a weekend never counts, and a weekday or a month date names no other
     * day here: each can be typed next to a real number date ("Weekend trip 14.1").
     */
    private fun isTitleText(tokens: List<Token>, date: LocalDate, context: ParseContext): Boolean {
        if (tokens.any { it.type == TokenType.DATE_KEYWORD && it.value == "weekend" }) return false
        // TimeRule reads "tonight" after this rule, so its date isn't in the context yet.
        val named = context.dateKeywordDate
            ?: context.reference.toLocalDate().takeIf { tokens.any { it.text == "tonight" } }
        return named != null && date != named
    }
}
