package com.spendsense.offlinetracker

import com.spendsense.offlinetracker.ai.ParseResult
import com.spendsense.offlinetracker.ai.TransactionJsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionJsonParserTest {

    @Test
    fun `parses clean JSON for Federal Bank Swiggy 662 reference case`() {
        val modelJson = """
            {
              "is_transaction": true,
              "amount": 662.00,
              "currency": "INR",
              "recipient": "Swiggy",
              "transaction_type": "DEBIT"
            }
        """.trimIndent()

        val result = TransactionJsonParser.parse(modelJson)
        assertTrue(result is ParseResult.Success)
        val txn = (result as ParseResult.Success).transaction
        assertTrue(txn.isTransaction)
        assertEquals(662.00, txn.amount, 0.001)
        assertEquals("INR", txn.currency)
        assertEquals("Swiggy", txn.recipient)
        assertEquals("DEBIT", txn.transactionType)
    }

    @Test
    fun `strips markdown code fences and surrounding prose before parsing`() {
        val fenced = """
            Here is the extracted JSON:
            ```json
            {
              "is_transaction": true,
              "amount": "662.00",
              "currency": "₹",
              "recipient": "Swiggy",
              "transaction_type": "debit"
            }
            ```
        """.trimIndent()

        val result = TransactionJsonParser.parse(fenced)
        assertTrue(result is ParseResult.Success)
        val txn = (result as ParseResult.Success).transaction
        assertEquals(662.00, txn.amount, 0.001)
        assertEquals("INR", txn.currency)
        assertEquals("Swiggy", txn.recipient)
        assertEquals("DEBIT", txn.transactionType)
    }

    @Test
    fun `strips think blocks and markdown fences before parsing`() {
        val rawWithThink = """
            <think>
            Analyzing the transaction from Federal Bank at Swiggy for 662.00 INR.
            </think>
            ```json
            {"is_transaction": true, "amount": 662.00, "currency": "INR", "recipient": "Swiggy", "transaction_type": "DEBIT"}
            ```
        """.trimIndent()

        val result = TransactionJsonParser.parse(rawWithThink)
        assertTrue(result is ParseResult.Success)
        val txn = (result as ParseResult.Success).transaction
        assertEquals(662.00, txn.amount, 0.001)
        assertEquals("Swiggy", txn.recipient)
    }

    @Test
    fun `returns NotTransaction when is_transaction is false`() {
        val otpJson = """
            {"is_transaction": false, "amount": 0.0, "currency": "INR", "recipient": "", "transaction_type": "NONE"}
        """.trimIndent()

        val result = TransactionJsonParser.parse(otpJson)
        assertTrue(result is ParseResult.NotTransaction)
    }

    @Test
    fun `returns Malformed on invalid non-JSON output`() {
        val result = TransactionJsonParser.parse("Sorry, I cannot process this request.")
        assertTrue(result is ParseResult.Malformed)
    }

    @Test
    fun `deterministicDemoFallback accurately extracts Swiggy 662 reference SMS`() {
        val sms =
            "Your txn of ₹662.00 at Swiggy on your Scapia Federal Visa credit card earned you 10% rewards! Not you? Call 18002961199. - Federal Bank"
        val extracted = TransactionJsonParser.deterministicDemoFallback(sms)
        assertNotNull(extracted)
        assertEquals(662.00, extracted!!.amount, 0.001)
        assertEquals("INR", extracted.currency)
        assertEquals("Swiggy", extracted.recipient)
        assertEquals("DEBIT", extracted.transactionType)
    }

    @Test
    fun `deterministicDemoFallback discards OTP alerts`() {
        val otpSms = "Your OTP for Federal Bank netbanking login is 482910. Do not share with anyone."
        assertNull(TransactionJsonParser.deterministicDemoFallback(otpSms))
        assertFalse(TransactionJsonParser.looksLikeCompletedTransaction(otpSms))
    }

    @Test
    fun `transaction guard detects Amazon India 501 without currency symbol despite rewards text`() {
        val sms =
            "Your txn of 501.00 at Amazon India on your Scapia Federal RuPay credit card earned you 5% rewards! Not you? Call 18002961199. - Federal Bank"
        assertTrue(TransactionJsonParser.looksLikeCompletedTransaction(sms))

        val extracted = TransactionJsonParser.extractTransactionFallback(sms)
        assertNotNull(extracted)
        assertEquals(501.00, extracted!!.amount, 0.001)
        assertEquals("INR", extracted.currency)
        assertEquals("Amazon India", extracted.recipient)
        assertEquals("DEBIT", extracted.transactionType)
    }

    @Test
    fun `transaction guard rejects OTP referencing txn amount and pure promo ads`() {
        val otpWithAmount =
            "OTP is 482910 for your Federal Bank card txn of INR 500 at Amazon. Do not share."
        val promoSms =
            "Get 50% off up to Rs 200 on Swiggy orders this weekend with Federal cards!"

        assertFalse(TransactionJsonParser.looksLikeCompletedTransaction(otpWithAmount))
        assertNull(TransactionJsonParser.extractTransactionFallback(otpWithAmount))

        assertFalse(TransactionJsonParser.looksLikeCompletedTransaction(promoSms))
        assertNull(TransactionJsonParser.extractTransactionFallback(promoSms))
    }

    @Test
    fun `extractTransactionFallback extracts UPI debit with comma amount`() {
        val upiSms = "INR 1,249.50 debited from A/c XX1234 to Zomato via UPI Ref 987654."
        assertTrue(TransactionJsonParser.looksLikeCompletedTransaction(upiSms))

        val extracted = TransactionJsonParser.extractTransactionFallback(upiSms)
        assertNotNull(extracted)
        assertEquals(1249.50, extracted!!.amount, 0.001)
        assertEquals("INR", extracted.currency)
        assertEquals("Zomato", extracted.recipient)
        assertEquals("DEBIT", extracted.transactionType)
    }

    @Test
    fun `extractTransactionFallback extracts Federal Bank FASTag Rs 40 toll SMS`() {
        val fastagSms =
            "Rs.40.00 paid for ATTIBELLE on 05-Dec-2026 21:05:00 for KL01CD9886 via Federal Bank FASTag. Bal Rs.1315.00. Call 18002669520 for discrepancy."
        assertTrue(TransactionJsonParser.looksLikeCompletedTransaction(fastagSms))

        val extracted = TransactionJsonParser.extractTransactionFallback(fastagSms)
        assertNotNull(extracted)
        assertEquals(40.00, extracted!!.amount, 0.001)
        assertEquals("INR", extracted.currency)
        assertEquals("ATTIBELLE", extracted.recipient)
        assertEquals("DEBIT", extracted.transactionType)
    }
}
