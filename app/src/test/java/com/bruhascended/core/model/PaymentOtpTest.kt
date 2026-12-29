package com.bruhascended.core.model

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Message shapes follow common bank formats; every number and merchant is made up. */
class PaymentOtpTest {
    private val spent = "INR 775.00 spent on IndusInd Card XX9436 at TESTSTORE. Avl Lmt INR 41,200.00"

    private fun payment(message: String) =
        getPayment(message).also { assertNotNull("Not seen as a payment: $message", it) }!!

    private fun inr(value: String) = Money("INR", BigDecimal(value).stripTrailingZeros())

    @Test fun readsTheAmountPaidFromCompletedPayments() {
        mapOf(
            spent to "775",
            "Rs 1,299.00 debited from a/c XX1234 on 20-12-26 to TESTSHOP. Avl bal Rs 52,300.00" to "1299",
            "Sent Rs.500.00 From HDFC Bank A/C x1234 To TESTPERSON On 20/12/26 Ref 482913774512" to "500",
            "Avl bal Rs 52,300.00 after Rs.250 was debited from A/c XX1234" to "250",
            "Your a/c XX1234 is debited for Rs.90.50 and TESTPERSON credited. UPI Ref 482913774512" to "90.5",
            "Your transaction of ₹2,000 at TESTSTORE on card ending 9436 was successful" to "2000",
            "Rs.3000 withdrawn from A/c XX1234 at TEST ATM. Bal Rs.7000" to "3000",
            "INR 775.00 spent using TESTBANK Card XX1234 on 12-Mar-25 on TESTSTORE. Avl Limit: INR 1,41,200.00" to "775",
            "Rs.775.00 debited from A/c XX1234 on 12-03-25 to TESTSTORE. Never share OTP/PIN/CVV" to "775",
            "Debit INR 775.00 A/c no. XX1234 12-03-25 TESTSTORE" to "775",
            "Rs.775 Dr. from A/C XXXXXX1234 and Cr. to TESTPERSON" to "775",
            "Rs:775.00 debited from A/c *1234 on 12-03-25" to "775",
            "Dear Customer, transaction number 5071 for Rs.775.00 by TESTBANK Debit Card X1234 done at TESTSTORE" to "775",
            "Your TESTBANK Card XX1234 has been used for a transaction of INR 775.00 at TESTSTORE" to "775",
            "Txn Rs.775.00 On TESTBANK Card 1234 At TESTSTORE" to "775",
            "Your payment of Rs 775.00 for your order was successful" to "775"
        ).forEach { (message, amount) -> assertEquals(message, inr(amount), payment(message).amount) }
    }

    @Test fun ignoresMessagesThatDoNotConfirmAPayment() {
        listOf(
            "Your transaction of INR 775.00 on IndusInd Card XX9436 was declined due to insufficient funds",
            "Payment of Rs 775 to TESTSTORE failed. Any amount debited will be refunded",
            "Txn of INR 775.00 on card XX9436 was unsuccessful",
            "Rs 775.00 will be debited from your a/c XX1234 on 25-12-26 for TESTPLAN autopay",
            "Rs 775.00 has not been debited from your a/c XX1234",
            "Refund of Rs 775.00 for the amount debited has been processed",
            "INR 775.00 debited from a/c XX1234 on 20-12-26 has been reversed",
            "Rs 775.00 credited to your a/c XX1234 by TESTPERSON",
            "Your bill of Rs 775 is due on 25-12-26",
            "482913 is your OTP for transaction of INR 775.00 at TESTSTORE on card ending 9436",
            "OTP is 482913. Rs 775 will be debited from a/c XX1234",
            "Your SIP of Rs.5000 will get debited from A/c XX1234 on 25-12-26",
            "Transaction of Rs.775 on card XX1234 couldn't be completed",
            "Your txn of Rs.775 is pending. If amount is debited it will be credited back in 3 days",
            "Your payment of Rs.775 was cancelled. No amount was charged",
            "TESTSTORE has requested Rs.775. Request sent to your UPI app",
            "Rs 775 was sent to you by TESTPERSON",
            "Rs.775.00 credited to your A/c XX1234. Sent by TESTPERSON",
            "TESTPERSON paid you Rs.775",
            "482913 is the OTP for INR 775.00 at TESTSTORE. The transaction is completed once you enter it",
            "Hey, are you coming tonight?"
        ).forEach { assertNull(it, getPayment(it)) }
    }

    @Test fun matchesTheOtpForTheSamePayment() {
        listOf(
            "482913 is your OTP for transaction of INR 775.00 at TESTSTORE on card ending 9436",
            "OTP is 482913 for INR 775.00 at TESTSTORE on your IndusInd card XX9436. Do not share",
            "OTP for online purchase of Rs. 775 at TESTSTORE thru card 6*****9436 is 482913",
            "482913 is the OTP for your payment of Rs.775 to TESTSTORE",
            "482913 is SECRET OTP for txn of INR 775.00 on TESTBANK card ending 9436 at TESTSTORE. Do not share with anyone",
            "One Time Password is 482913 for your purchase of Rs 775.00 on card X9436",
            "Your OTP: 482913. Txn of Rs.775.00 at TESTSTORE. It will be debited from A/c XX9436"
        ).forEach { assertTrue(it, payment(spent).wasAuthorisedBy(it)) }
    }

    @Test fun findsAnOtpThatStartsAMessageWithoutAFullStop() {
        assertEquals("482913", getOtp("482913 is your OTP to log in to TESTAPP"))
    }

    @Test fun keepsEveryOtherOtpAndMessage() {
        listOf(
            "482913 is your OTP to log in to TESTAPP. Valid for 10 minutes",
            "OTP is 482913 for INR 1,775.00 at TESTSTORE on card XX9436",
            "OTP is 482913 for USD 775.00 at TESTSTORE on card XX9436",
            "482913 is your OTP for transaction of INR 775.00 at TESTSTORE on card ending 1111",
            "Use OTP 482913 for the transaction on your card ending with 1111",
            "Use OTP 482913 for the transaction on your card ending with 9436",
            "Your TESTSHOP e-gift voucher worth Rs.775: card no 6001220012345678, PIN 482913. Valid for 12 months",
            "Delivery OTP for your order is 482913. Pay Rs 775.00 on delivery by cash or UPI",
            "Share OTP 482913 with your driver. Payment of Rs 775.00 is due at the end",
            "Your order number 482913 for Rs.775 has been placed with TESTSHOP",
            "Thank you. We received Rs.775.00 against your account number 1002003004 on 12-03-25",
            "Booking confirmed for Rs.775. Show code 482913 at the counter",
            "Your parcel is in locker 12. Pickup PIN 482913. Charges of Rs.775 paid online",
            "bro send me the code 482913 pls, will pay you Rs.775 tomorrow",
            "Rs.775.00 debited from A/c XX9436 on 12-03-25. Ref 482913. Never share OTP/PIN with anyone",
            "Rs.775 recharge done for mobile number 9000000000 on 12-03-25",
            "INR 775.00 spent on IndusInd Card XX9436 at TESTSTORE",
            "Your bill of INR 775.00 for card XX9436 is ready"
        ).forEach { assertFalse(it, payment(spent).wasAuthorisedBy(it)) }
    }

    @Test fun keepsTheNewestOfSeveralOtpsForTheSameAmount() {
        val otps = listOf("222222", "111111").map { "$it is your OTP for payment of INR 775.00 on card XX9436" }
        assertEquals(listOf(otps[1]), payment(spent).usedOtps(otps) { it })
        assertEquals(listOf(otps[0]), payment(spent).usedOtps(listOf("Hello", otps[0], "Bye")) { it })
        assertEquals(emptyList<String>(), payment(spent).usedOtps(listOf("Hello", "Bye")) { it })
    }

    @Test fun aNumberIsNotAnOtpJustBecauseTheMessageSaysNumber() {
        assertNull(getOtp("482913 is your order number"))
        assertNull(getOtp("We got Rs.775.00 against your account number 1002003004 on 12-03-25"))
        assertEquals("482913", getOtp("Your mobile number verification is 482913"))
    }

    @Test fun balanceIsNotMistakenForThePayment() {
        assertFalse(payment(spent).wasAuthorisedBy("OTP is 482913 for INR 41,200.00 at TESTSTORE on card XX9436"))
    }
}
