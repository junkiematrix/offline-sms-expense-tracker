package com.spendsense.offlinetracker

import com.spendsense.offlinetracker.ai.ParseResult
import com.spendsense.offlinetracker.ai.TransactionJsonParser
import org.junit.Assert.assertEquals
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
    }
}
