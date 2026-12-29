package com.bruhascended.core.model

import java.math.BigDecimal

/** An amount of money, comparable across the ways banks write it ("Rs.775", "INR 775.00"). */
data class Money(val currency: String, val value: BigDecimal)

/** A completed payment described by a message: how much, and the card or account endings named. */
data class Payment(val amount: Money, val accounts: Set<String>)

private val ignoreCase = RegexOption.IGNORE_CASE

private val amountRegex = Regex(
    "(?:(?<![a-z])(rs|inr|usd|eur|gbp|aed)\\.?|([₹$€£]))\\s*:?\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?)", ignoreCase
)

// "Avl Lmt INR 41,200.00": an amount that says what is left or owed, not what was paid.
private val balanceBeforeAmount = Regex(
    "\\b(?:bal|balance|limit|lmt|avl|avbl|available|outstanding|due)\\b[^\\d;\\n]*$", ignoreCase
)

private val accountRegex = Regex(
    "(?:[x*]{2,}|(?<![a-z0-9])[x*](?=\\d{3,4}(?!\\d))|\\bending(?:\\s+(?:with|in|no\\.?))?|\\bcard(?:\\s+no\\.?)?)" +
        "\\s*[-:]?\\s*(\\d{3,6})(?!\\d)", ignoreCase
)

private val paidRegex = Regex(
    "\\b(?:debited|spent|withdrawn|deducted|charged|paid)\\b|" +
        "\\b(?:sent|debit(?:\\s+of)?)\\s+(?:rs|inr|₹)|\\bdr\\.?\\s+from\\b|^\\W*txn\\s+(?:of\\s+)?(?:rs|inr|₹)|" +
        "\\bused\\s+for\\s+(?:a\\s+)?(?:transaction|txn|purchase)\\b|\\bmade\\s+a\\s+purchase\\b|" +
        "\\b(?:txn|transaction|payment|purchase)\\b.*\\b(?:successful|successfully|approved|completed|done\\s+at)\\b",
    setOf(ignoreCase, RegexOption.DOT_MATCHES_ALL)
)

private const val PAID = "(?:debited|deducted|charged|paid|sent|completed|approved)"

// Payments that did not happen, have not happened yet, were undone, or came in rather than out.
private val notPaidRegex = Regex(
    "\\b(?:unsuccessful|failed|failure|declined|rejected|reversed|reversal|refund|refunded|cancell?ed|" +
        "pending|scheduled|upcoming|requested|received|unable|cannot)\\b|" +
        "\\brequest\\s+sent\\b|\\bcould\\s*n['’o]t\\b|\\bcan['’]t\\b|\\bno\\s+(?:amount|money)\\b|" +
        "\\b(?:will|shall|would|may|to|can|should|must)\\s+(?:be|get)\\s+(?:auto[- ]?)?$PAID\\b|" +
        "\\bnot\\s+(?:been\\s+|be\\s+|yet\\s+)?(?:$PAID|successful)\\b|" +
        "\\bif\\b[^.;]{0,40}\\b(?:debited|deducted|charged|paid)\\b|" +
        "\\bcredited\\s+to\\s+(?:your|ur|you)\\b|\\bpaid\\s+(?:to\\s+)?you\\b|\\byou(?:['’]ve|\\s+have)\\s+been\\s+paid\\b",
    ignoreCase
)

// getOtp() offers a code to copy, so it also accepts PINs, order numbers and even dates. That is
// far too loose for deciding what to delete.
private val otpWordRegex = Regex("\\b(?:otp|one[- ]?time[- ]?(?:password|passcode|pin))\\b", ignoreCase)
private val otpCodeRegex = Regex("(?<![\\d.,*x/])\\d{6}(?![\\d/-]|[.,]\\d)", ignoreCase)
private val paymentWordRegex = Regex(
    "\\b(?:txn|transaction|payment|purchase|pay|debit|transfer|card|account)\\b|\\ba/c", ignoreCase
)
private val otherOtpRegex = Regex(
    "\\b(?:deliver\\w*|pick[- ]?up|orders?|bookings?|booked|vouchers?|gift|coupons?|parcel|courier|locker|" +
        "driver|rider|ride|trip|captain|technician|log[- ]?in|sign[- ]?in|regist\\w*)\\b", ignoreCase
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

private fun saysPaid(message: String) =
    paidRegex.containsMatchIn(message) && !notPaidRegex.containsMatchIn(message)

private fun carriesOtp(message: String) =
    otpWordRegex.containsMatchIn(message) && otpCodeRegex.containsMatchIn(message)

/** The payment [message] confirms, or null if it isn't a message saying money was paid. */
fun getPayment(message: String): Payment? {
    if (carriesOtp(message) || !saysPaid(message)) return null
    val amount = amountsIn(message).firstOrNull() ?: return null
    return Payment(amount, accountsIn(message))
}

/**
 * Whether [message] is an OTP sent to authorise this payment. Deleting a message can't be undone,
 * so when in doubt this is false: it must be worded as an OTP for a payment, name the same amount
 * and not name a different card. Receipts, orders, vouchers, deliveries and login codes often
 * carry the same amount or a six-digit number, and must never match.
 */
fun Payment.wasAuthorisedBy(message: String): Boolean {
    if (!carriesOtp(message) || !paymentWordRegex.containsMatchIn(message)) return false
    if (otherOtpRegex.containsMatchIn(message) || saysPaid(message)) return false
    val otpAccounts = accountsIn(message)
    return amount in amountsIn(message) &&
        (accounts.isEmpty() || otpAccounts.isEmpty() || accounts.sharesAccountWith(otpAccounts))
}

/**
 * The OTPs among [newestFirst] that this payment used up. If several match, the newest is kept: a
 * late alert can arrive while the OTP for a second, identical payment is still needed.
 */
fun <T> Payment.usedOtps(newestFirst: List<T>, text: (T) -> String): List<T> =
    newestFirst.filter { wasAuthorisedBy(text(it)) }.let { if (it.size > 1) it.drop(1) else it }
