package com.bruhascended.core.model

import java.math.BigDecimal

/** An amount of money, comparable across the ways banks write it ("Rs.775", "INR 775.00"). */
data class Money(val currency: String, val value: BigDecimal)

/** A completed payment described by a message: how much, and the card or account endings named. */
data class Payment(val amount: Money, val accounts: Set<String>)

private val ignoreCase = RegexOption.IGNORE_CASE

private val amountRegex = Regex(
    "(?:(?<![a-z])(rs|inr|usd|eur|gbp|aed)\\.?|([₹$€£]))\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?)", ignoreCase
)

// "Avl Lmt INR 41,200.00": an amount that says what is left or owed, not what was paid.
private val balanceBeforeAmount = Regex(
    "\\b(?:bal|balance|limit|lmt|avl|avbl|available|outstanding|due)\\b[^\\d;\\n]*$", ignoreCase
)

private val accountRegex = Regex(
    "(?:[x*]{2,}|(?<![a-z])x|\\bending(?:\\s+(?:with|in|no\\.?))?)\\s*[-:]?\\s*(\\d{3,6})(?!\\d)", ignoreCase
)

private val paidRegex = Regex(
    "\\b(?:debited|spent|withdrawn|deducted|charged|paid|sent)\\b|" +
        "\\b(?:txn|transaction|payment|purchase)\\b.*\\b(?:successful|successfully|approved|completed)\\b",
    setOf(ignoreCase, RegexOption.DOT_MATCHES_ALL)
)

// Payments that did not happen, have not happened yet, or were undone.
private val notPaidRegex = Regex(
    "\\b(?:unsuccessful|failed|failure|declined|rejected|reversed|reversal|refund|refunded)\\b|" +
        "\\b(?:will|shall|would|may|to|can)\\s+be\\s+(?:auto[- ]?)?(?:debited|deducted|charged|paid|sent)\\b|" +
        "\\bnot\\s+(?:been\\s+|be\\s+)?(?:debited|deducted|charged|paid|successful|completed|approved)\\b",
    ignoreCase
)

private fun currencyOf(symbol: String) = when (symbol.lowercase()) {
    "rs", "inr", "₹" -> "INR"
    "usd", "$" -> "USD"
    "eur", "€" -> "EUR"
    "gbp", "£" -> "GBP"
    else -> symbol.uppercase()
}

private fun amountsIn(message: String): List<Money> = amountRegex.findAll(message)
    .filter { !balanceBeforeAmount.containsMatchIn(message.substring(0, it.range.first).takeLast(30)) }
    .map {
        val (code, sign, number) = it.destructured
        Money(currencyOf(code.ifEmpty { sign }), BigDecimal(number.replace(",", "")).stripTrailingZeros())
    }.toList()

private fun accountsIn(message: String): Set<String> =
    accountRegex.findAll(message).map { it.groupValues[1] }.toSet()

private fun Set<String>.sharesAccountWith(other: Set<String>) =
    any { mine -> other.any { mine.endsWith(it) || it.endsWith(mine) } }

/** The payment [message] confirms, or null if it isn't a message saying money was paid. */
fun getPayment(message: String): Payment? {
    if (getOtp(message) != null) return null
    if (!paidRegex.containsMatchIn(message) || notPaidRegex.containsMatchIn(message)) return null
    val amount = amountsIn(message).firstOrNull() ?: return null
    return Payment(amount, accountsIn(message))
}

/**
 * Whether [message] is the OTP that authorised this payment. Deleting a message can't be undone,
 * so this needs evidence: the same amount with no different card named, or, for an OTP that
 * names no amount, the same card. An OTP with neither, such as a login code, never matches.
 */
fun Payment.wasAuthorisedBy(message: String): Boolean {
    if (getOtp(message) == null) return false
    val otpAmounts = amountsIn(message)
    val otpAccounts = accountsIn(message)
    val sameAccount = accounts.sharesAccountWith(otpAccounts)
    return if (otpAmounts.isEmpty()) sameAccount
    else amount in otpAmounts && (sameAccount || accounts.isEmpty() || otpAccounts.isEmpty())
}
