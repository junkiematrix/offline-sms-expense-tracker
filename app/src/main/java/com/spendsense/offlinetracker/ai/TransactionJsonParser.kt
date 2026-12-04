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
Analyze the SMS message and decide if it represents a financial transaction (debit, credit, purchase, transfer, UPI, card spend).
Ignore OTPs, promotional offers, marketing alerts, payment reminders, or pure balance inquiries.
Respond ONLY with a single valid JSON object matching this exact schema (no markdown, no explanation):
{
  "is_transaction": true,
  "amount": 662.00,
  "currency": "INR",
  "recipient": "Swiggy",
  "transaction_type": "DEBIT"
}
If it is NOT a financial transaction, respond ONLY with:
{"is_transaction": false, "amount": 0.0, "currency": "INR", "recipient": "", "transaction_type": "NONE"}"""

    const val STRICT_RETRY_PROMPT = """STRICT MODE: Your previous output was not valid JSON.
Return ONLY raw JSON starting with { and ending with }. Do NOT use markdown fences or any prose.
Required keys: is_transaction (boolean), amount (number), currency (string), recipient (string), transaction_type (string)."""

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

    /**
     * Used exclusively when the user tests the parser pipeline in Settings before
     * downloading a .litertlm model, so the end-to-end notification and confirmation
     * sheet UX can be verified immediately.
     */
    fun deterministicDemoFallback(smsBody: String): ExtractedTransaction? {
        val lower = smsBody.lowercase(Locale.US)
        val isOtpOrPromo = (lower.contains("otp") || lower.contains("one time password") || lower.contains("verification code")) &&
            !lower.contains("debited") && !lower.contains("spent") && !lower.contains("txn")
        if (isOtpOrPromo) return null

        val amountRegex = Regex("""(?:₹|rs\.?|inr|\$|usd|€|eur)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
        val match = amountRegex.find(smsBody) ?: return null
        val amount = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        if (amount <= 0.0) return null

        val currency = when {
            smsBody.contains("₹") || lower.contains("inr") || lower.contains("rs") -> "INR"
            smsBody.contains("$") || lower.contains("usd") -> "USD"
            smsBody.contains("€") || lower.contains("eur") -> "EUR"
            else -> "INR"
        }

        val recipientRegex = Regex("""\b(?:at|to|towards|for|merchant)\s+([A-Za-z0-9 &._-]{2,32}?)(?:\s+(?:on|via|using|from|earned|ref|upi|avl|bal)|[.,!]|$)""", RegexOption.IGNORE_CASE)
        val recipient = recipientRegex.find(smsBody)?.groupValues?.getOrNull(1)?.trim()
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
