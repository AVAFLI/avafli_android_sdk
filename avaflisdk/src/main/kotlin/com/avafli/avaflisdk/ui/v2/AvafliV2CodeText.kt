package com.avafli.avaflisdk.ui.v2

/**
 * Pulls a 6-digit verification code out of free text — what the person
 * copied from the email ("Your code is 123456", "123 456", "123-456") or
 * typed/pasted into the field (3.4.0).
 */
internal object AvafliV2CodeText {

    /** A run of exactly six digits, not part of a longer number. */
    private val sixDigits = Regex("(?<!\\d)\\d{6}(?!\\d)")

    /** Digits with spaces or dashes between them ("123 456", "12-34-56"). */
    private val groupedDigits = Regex("\\d(?:[\\d \\-\u2011\u2013]*\\d)?")

    /**
     * The first six-digit code in [text], or null when there is none. A plain
     * run of six digits wins; otherwise a digit group whose spaces and dashes
     * strip down to exactly six ("123 456" → "123456"). Anything else — seven
     * digits, two codes glued together, no digits at all — is nothing usable.
     */
    fun extractCode(text: String?): String? {
        if (text.isNullOrBlank()) return null
        sixDigits.find(text)?.let { return it.value }
        return groupedDigits.findAll(text)
            .map { match -> match.value.filter { it.isDigit() } }
            .firstOrNull { it.length == 6 }
    }

    /**
     * Field input → the digits to keep: a complete code anywhere in it (so a
     * paste of "Code: 123 456" or "1234567" lands right), else the digits
     * typed so far, capped at six.
     */
    fun digitsForField(input: String): String =
        extractCode(input) ?: input.filter { it.isDigit() }.take(6)
}
