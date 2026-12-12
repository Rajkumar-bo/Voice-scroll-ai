package com.example.security

import com.example.data.PiiCategory
import com.example.data.PrivacySettings
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class RedactionResult(
    val text: String,
    val redactionCount: Int,
    val matchedCategories: Set<String>
)

/**
 * Local bidirectional PII redaction & pseudonymization engine inspired by ARC MCP Privacy Mode.
 * Replaces sensitive personal data with deterministic session placeholders before leaving the
 * device, and restores original values locally when an AI agent types placeholders back in.
 */
object PiiPrivacyEngine {

    private val valueToToken = ConcurrentHashMap<String, String>()
    private val tokenToValue = ConcurrentHashMap<String, String>()
    private val categoryCounters = ConcurrentHashMap<String, AtomicInteger>()

    private val emailRegex = Regex("""\b[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}\b""")
    private val cardRegex = Regex("""\b(?:\d[ -]*?){13,19}\b""")
    private val ibanRegex = Regex("""\b[A-Z]{2}\d{2}[A-Z0-9]{11,30}\b""")
    private val ssnRegex = Regex("""\b\d{3}-\d{2}-\d{4}\b""")
    private val phoneRegex = Regex("""(?<!\d)(?:\+\d{1,3}[\s.-]?)?(?:\(\d{2,4}\)[\s.-]?|\d{2,4}[\s.-])\d{3,4}[\s.-]?\d{3,4}(?!\d)""")
    private val otpRegex = Regex("""(?i)\b(?:otp|code|pin|verification|passcode|2fa)\s*[:#\-]?\s*(\d{4,8})\b""")
    private val ipRegex = Regex("""\b(?:(?:25[0-5]|2[0-4]\d|[01]?\d\d?)\.){3}(?:25[0-5]|2[0-4]\d|[01]?\d\d?)\b""")
    private val placeholderRegex = Regex("""\[[A-Z_]+_\d+\]""")

    fun redact(input: String, settings: PrivacySettings): RedactionResult {
        if (!settings.enabled || input.isEmpty()) {
            return RedactionResult(input, 0, emptySet())
        }

        var working = input
        var count = 0
        val matched = mutableSetOf<String>()

        fun applyRegex(regex: Regex, prefix: String, label: String, groupIndex: Int = 0) {
            working = regex.replace(working) { match ->
                val target = if (groupIndex == 0) match.value else match.groupValues[groupIndex]
                if (target.isBlank() || placeholderRegex.matches(target)) {
                    match.value
                } else if (prefix == "CARD" && !looksLikeCardNumber(target)) {
                    match.value
                } else {
                    val token = tokenFor(prefix, target)
                    count++
                    matched.add(label)
                    if (groupIndex == 0) token else match.value.replace(target, token)
                }
            }
        }

        // Order matters: apply more specific structured patterns before general phone regex
        if (PiiCategory.EMAIL in settings.enabledCategories) {
            applyRegex(emailRegex, PiiCategory.EMAIL.placeholderPrefix, PiiCategory.EMAIL.label)
        }
        if (PiiCategory.IBAN in settings.enabledCategories) {
            applyRegex(ibanRegex, PiiCategory.IBAN.placeholderPrefix, PiiCategory.IBAN.label)
        }
        if (PiiCategory.NATIONAL_ID in settings.enabledCategories) {
            applyRegex(ssnRegex, PiiCategory.NATIONAL_ID.placeholderPrefix, PiiCategory.NATIONAL_ID.label)
        }
        if (PiiCategory.CREDIT_CARD in settings.enabledCategories) {
            applyRegex(cardRegex, PiiCategory.CREDIT_CARD.placeholderPrefix, PiiCategory.CREDIT_CARD.label)
        }
        if (PiiCategory.OTP_CODE in settings.enabledCategories) {
            applyRegex(otpRegex, PiiCategory.OTP_CODE.placeholderPrefix, PiiCategory.OTP_CODE.label, groupIndex = 1)
        }
        if (PiiCategory.IP_ADDRESS in settings.enabledCategories) {
            applyRegex(ipRegex, PiiCategory.IP_ADDRESS.placeholderPrefix, PiiCategory.IP_ADDRESS.label)
        }
        if (PiiCategory.PHONE in settings.enabledCategories) {
            applyRegex(phoneRegex, PiiCategory.PHONE.placeholderPrefix, PiiCategory.PHONE.label)
        }

        // Custom user keywords (passwords, names, internal projects, etc.)
        for (keyword in settings.customKeywords) {
            val trimmed = keyword.trim()
            if (trimmed.length >= 2) {
                val escaped = Regex(Regex.escape(trimmed), RegexOption.IGNORE_CASE)
                working = escaped.replace(working) { match ->
                    val token = tokenFor("SECRET", match.value)
                    count++
                    matched.add("Custom Secret")
                    token
                }
            }
        }

        return RedactionResult(working, count, matched)
    }

    /**
     * Locally restores pseudonymized placeholders (e.g. [EMAIL_1]) back into their real values
     * right before typing into an Android UI field so raw PII never passes through cloud LLMs.
     */
    fun restore(input: String, settings: PrivacySettings): String {
        if (!settings.enabled || !settings.restoreOnType || input.isEmpty()) return input
        return placeholderRegex.replace(input) { match ->
            tokenToValue[match.value] ?: match.value
        }
    }

    fun vaultSize(): Int = tokenToValue.size

    fun clearVault() {
        valueToToken.clear()
        tokenToValue.clear()
        categoryCounters.clear()
    }

    private fun tokenFor(prefix: String, rawValue: String): String {
        val key = "$prefix::$rawValue"
        return valueToToken.computeIfAbsent(key) {
            val counter = categoryCounters.computeIfAbsent(prefix) { AtomicInteger(0) }
            val nextId = counter.incrementAndGet()
            val token = "[${prefix}_$nextId]"
            tokenToValue[token] = rawValue
            token
        }
    }

    private fun looksLikeCardNumber(raw: String): Boolean {
        val digits = raw.filter { it.isDigit() }
        if (digits.length !in 13..19) return false
        // Luhn check so ordinary long numbers / timestamps aren't falsely flagged
        var sum = 0
        var alternate = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (alternate) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alternate = !alternate
        }
        return sum % 10 == 0
    }
}
