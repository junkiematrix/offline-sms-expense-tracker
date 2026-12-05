package com.spendsense.offlinetracker.ai

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import java.util.Locale

data class ExtractedTransaction(
    val isTransaction: Boolean,
    val amount: Double,
    val currency: String,
    val recipient: String,
    val transactionType: String
)

sealed interface ParseResult {
    data class Success(val transaction: ExtractedTransaction) : ParseResult
    data object NotTransaction : ParseResult
    data class Malformed(val reason: String) : ParseResult
}

object TransactionJsonParser {

    const val SYSTEM_PROMPT = """You are an offline financial SMS parser.
Classify whether an SMS reports an actual completed financial transaction (debit, purchase, UPI payment, card charge, transfer, withdrawal, credit, or refund).
IMPORTANT RULES:
- If the SMS states a specific transaction happened (e.g., "Your txn of ...", "debited", "spent", "paid", "charged", "purchased", "credited", "withdrawn"), ALWAYS set "is_transaction": true — EVEN IF it also mentions rewards, cashback, points, or a helpline number ("Not you? Call...").
- Set "is_transaction": false ONLY for pure OTP/verification codes, pure promotional ads with no completed spend, payment due reminders, or balance-only alerts.
- If no currency symbol appears on an Indian bank SMS (e.g., "txn of 501.00"), default "currency" to "INR".

Examples:
SMS: "Your txn of 501.00 at Amazon India on your Scapia Federal RuPay credit card earned you 5% rewards! Not you? Call 18002961199. - Federal Bank"
{"is_transaction": true, "amount": 501.00, "currency": "INR", "recipient": "Amazon India", "transaction_type": "DEBIT"}

SMS: "OTP is 482910 for your Federal Bank card txn of INR 500. Do not share."
{"is_transaction": false, "amount": 0.0, "currency": "INR", "recipient": "", "transaction_type": "NONE"}

SMS: "Get 50% off on Swiggy orders this weekend with Federal cards!"
{"is_transaction": false, "amount": 0.0, "currency": "INR", "recipient": "", "transaction_type": "NONE"}

Respond ONLY with a single raw JSON object (no markdown, no explanation) with keys: is_transaction, amount, currency, recipient, transaction_type."""

    const val STRICT_RETRY_PROMPT = """STRICT MODE: Your previous output was not valid JSON.
Return ONLY raw JSON starting with { and ending with }. Do NOT use markdown fences or any prose.
Required keys: is_transaction (boolean), amount (number), currency (string), recipient (string), transaction_type (string)."""

    const val MISCLASSIFIED_TXN_RETRY_PROMPT = """CORRECTION: Re-read carefully. That SMS reports an actual completed financial transaction (mentions of rewards/cashback or 'Not you? Call...' are part of real bank transaction alerts, NOT promotional ads).
Return ONLY raw JSON with "is_transaction": true, the exact numeric "amount", "currency", "recipient", and "transaction_type" ("DEBIT" or "CREDIT")."""

    private val OTP_KEYWORDS = listOf(
        "otp", "one time password", "one-time password", "verification code",
        "security code", "do not share", "valid for"
    )

    private val PROMO_ONLY_KEYWORDS = listOf(
        "get ", "flat ", "upto ", "up to ", "win ", "apply now", "pre-approved",
        "offer valid", "use code", "coupon", "upgrade now", "statement generated",
        "minimum due", "payment due", "due date"
    )

    private val COMPLETED_TXN_PHRASES = listOf(
        "your txn of", "txn of", "transaction of", "debited", "credited",
        "spent", "paid ", "charged", "withdrawn", "deducted", "purchased",
        "transferred", "payment of", "earned you", "card was used",
        "sent rs", "sent inr", "received rs", "received inr"
    )

    private val CURRENCY_AMOUNT_REGEX = Regex(
        """(?:₹|rs\.?|inr|\$|usd|€|eur|£|gbp)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    private val PREPOSITION_AMOUNT_REGEX = Regex(
        """\b(?:txn\s+of|transaction\s+of|payment\s+of|amount\s+of|amount|of|for|spent|paid|debited(?:\s+by)?|credited(?:\s+with)?)\s+([0-9][0-9,]*(?:\.[0-9]{1,2})?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val RECIPIENT_REGEX = Regex(
        """\b(?:at|to|towards|merchant|vpa|for(?!\s+(?:your|my|the|a/c|card|account|upi|rs|inr|\d)))\s+([A-Za-z0-9 &._'-]{2,40}?)(?:\s+(?:on|via|using|from|for|earned|ref|upi|avl|bal|is|not\s+you)|[.,!]|$)""",
        RegexOption.IGNORE_CASE
    )

    fun stripMarkdownFences(raw: String): String {
        var text = raw.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "").trim()
        if (text.startsWith("```")) {
            text = text.removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .trim()
        }
        if (text.endsWith("```")) {
            text = text.removeSuffix("```").trim()
        }
        val firstBrace = text.indexOf('{')
        val lastBrace = text.lastIndexOf('}')
        return if (firstBrace >= 0 && lastBrace > firstBrace) {
            text.substring(firstBrace, lastBrace + 1)
        } else {
            text
        }
    }

    fun parse(rawOutput: String): ParseResult {
        val cleaned = stripMarkdownFences(rawOutput)
        if (cleaned.isBlank() || !cleaned.startsWith("{")) {
            return ParseResult.Malformed("No JSON object found in model output")
        }

        return runCatching {
            val json = JsonParser.parseString(cleaned).asJsonObject
            val isTxn = json.get("is_transaction")?.asBooleanSafe() ?: false
            if (!isTxn) {
                return@runCatching ParseResult.NotTransaction
            }

            val amount = json.get("amount")?.asDoubleSafe()
                ?: return@runCatching ParseResult.Malformed("Missing or invalid amount")
            if (amount <= 0.0) {
                return@runCatching ParseResult.Malformed("Transaction amount must be positive")
            }

            val rawCurrency = json.get("currency")?.asStringSafe()?.trim().orEmpty()
            val currency = normalizeCurrency(rawCurrency)
            val recipient = json.get("recipient")?.asStringSafe()?.trim().orEmpty()
                .ifBlank { "Unknown Merchant" }
            val txnType = json.get("transaction_type")?.asStringSafe()?.trim()?.uppercase(Locale.US)
                .orEmpty().ifBlank { "DEBIT" }

            ParseResult.Success(
                ExtractedTransaction(
                    isTransaction = true,
                    amount = amount,
                    currency = currency,
                    recipient = recipient,
                    transactionType = txnType
                )
            )
        }.getOrElse { err ->
            ParseResult.Malformed(err.localizedMessage ?: "JSON parse error")
        }
    }

    fun isLikelyOtpOrPurePromo(smsBody: String): Boolean {
        val lower = smsBody.lowercase(Locale.US)
        val hasStrongCompletedVerb = lower.contains("debited") ||
            lower.contains("credited") ||
            lower.contains("spent") ||
            lower.contains("withdrawn") ||
            lower.contains("earned you") ||
            lower.contains("your txn of") ||
            lower.contains("card was used")

        if (OTP_KEYWORDS.any { lower.contains(it) } && !hasStrongCompletedVerb) {
            return true
        }
        if (PROMO_ONLY_KEYWORDS.any { lower.contains(it) } && !hasStrongCompletedVerb) {
            return true
        }
        return false
    }

    fun looksLikeCompletedTransaction(smsBody: String): Boolean {
        if (isLikelyOtpOrPurePromo(smsBody)) return false
        val lower = smsBody.lowercase(Locale.US)
        val hasPhrase = COMPLETED_TXN_PHRASES.any { lower.contains(it) }
        val hasAmount = extractAmount(smsBody) != null
        return hasPhrase && hasAmount
    }

    /**
     * Rule-based extractor used both as a safety net when a small SLM misclassifies
     * a clear bank transaction alert (e.g. due to "rewards" text) and for Test Parser demo mode.
     */
    fun extractTransactionFallback(smsBody: String): ExtractedTransaction? {
        if (isLikelyOtpOrPurePromo(smsBody)) return null
        val lower = smsBody.lowercase(Locale.US)

        val amount = extractAmount(smsBody) ?: return null
        if (amount <= 0.0) return null

        val hasCompletedSignal = COMPLETED_TXN_PHRASES.any { lower.contains(it) } ||
            CURRENCY_AMOUNT_REGEX.containsMatchIn(smsBody)
        if (!hasCompletedSignal) return null

        val currency = when {
            smsBody.contains("₹") || lower.contains("inr") || lower.contains("rs") -> "INR"
            smsBody.contains("$") || lower.contains("usd") -> "USD"
            smsBody.contains("€") || lower.contains("eur") -> "EUR"
            smsBody.contains("£") || lower.contains("gbp") -> "GBP"
            else -> "INR"
        }

        val recipient = RECIPIENT_REGEX.find(smsBody)?.groupValues?.getOrNull(1)?.trim()
            ?.ifBlank { null } ?: "Merchant"

        val type = if (lower.contains("credited") || lower.contains("received") || lower.contains("refund")) {
            "CREDIT"
        } else {
            "DEBIT"
        }

        return ExtractedTransaction(
            isTransaction = true,
            amount = amount,
            currency = currency,
            recipient = recipient,
            transactionType = type
        )
    }

    fun deterministicDemoFallback(smsBody: String): ExtractedTransaction? =
        extractTransactionFallback(smsBody)

    private fun extractAmount(smsBody: String): Double? {
        val currencyMatch = CURRENCY_AMOUNT_REGEX.find(smsBody)
            ?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
        if (currencyMatch != null && currencyMatch > 0.0) return currencyMatch

        val prepMatch = PREPOSITION_AMOUNT_REGEX.find(smsBody)
            ?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
        return prepMatch?.takeIf { it > 0.0 }
    }

    private fun normalizeCurrency(raw: String): String {
        return when (raw.uppercase(Locale.US)) {
            "", "₹", "RS", "RS.", "INR" -> "INR"
            "$", "USD" -> "USD"
            "€", "EUR" -> "EUR"
            "£", "GBP" -> "GBP"
            else -> raw.uppercase(Locale.US)
        }
    }

    private fun JsonElement.asBooleanSafe(): Boolean? = runCatching {
        when {
            isJsonPrimitive && asJsonPrimitive.isBoolean -> asBoolean
            isJsonPrimitive && asJsonPrimitive.isString -> asString.equals("true", ignoreCase = true)
            else -> null
        }
    }.getOrNull()

    private fun JsonElement.asDoubleSafe(): Double? = runCatching {
        when {
            isJsonPrimitive && asJsonPrimitive.isNumber -> asDouble
            isJsonPrimitive && asJsonPrimitive.isString ->
                asString.replace(",", "").replace("₹", "").trim().toDoubleOrNull()
            else -> null
        }
    }.getOrNull()

    private fun JsonElement.asStringSafe(): String? = runCatching {
        if (isJsonPrimitive) asString else null
    }.getOrNull()
}
