package com.bruhascended.organiso.services

import android.app.NotificationManager
import android.content.Intent
import android.os.SystemClock
import android.provider.Telephony
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bruhascended.core.constants.*
import com.bruhascended.core.data.MainDaoProvider
import com.bruhascended.core.db.MessageDbFactory
import com.bruhascended.organiso.ConversationActivity
import com.bruhascended.organiso.notifications.ChannelManager
import com.bruhascended.organiso.notifications.NotificationActionReceiver
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in device test (`-e allowSmsTest true`, the app holding the SMS role): feeds SMS PDUs to the
 * real [SMSReceiverService] and checks which messages survive a payment alert. It only ever adds
 * or removes messages from its own made-up senders.
 */
@RunWith(AndroidJUnit4::class)
class PaymentOtpDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    private val otpSender = "ORGTESTOTP"
    private val loginSender = "ORGTESTLOG"
    private val bankSender = "ORGTESTPAY"
    private val senders = arrayOf(otpSender, loginSender, bankSender)

    private val paymentOtp = "482913 is your OTP for transaction of INR 775.00 at TESTSTORE on card ending 9436"
    private val voucher = "Your TESTSHOP e-gift voucher worth Rs.775: card no 6001220012345678, PIN 482913. Never share OTP"
    private val loginOtp = "731642 is your OTP to log in to TESTAPP"
    private val paid = "INR 775.00 spent on IndusInd Card XX9436 at TESTSTORE. Avl Lmt INR 41,200.00"

    @Before fun setUp() {
        require(InstrumentationRegistry.getArguments().getString("allowSmsTest") == "true") {
            "Opt-in only: pass -e allowSmsTest true"
        }
        assertTrue("Make the app the default SMS app first", context.isDefaultSmsApp())
        assertFalse("Would delete real OTPs", prefs.getBoolean(PREF_DELETE_OTP, false))
        ChannelManager(context).createNotificationChannels()
        removeTestData()
        prefs.edit(commit = true) {
            putBoolean(PREF_DELETE_OTP_AFTER_PAYMENT, true)
            putBoolean(PREF_COPY_OTP, false) // leave the clipboard alone
        }
    }

    @After fun tearDown() {
        ConversationActivity.activeConversationNumber = null
        ConversationActivity.activeConversationDao = null
        prefs.edit(commit = true) {
            remove(PREF_DELETE_OTP_AFTER_PAYMENT)
            remove(PREF_COPY_OTP)
        }
        removeTestData()
    }

    private fun removeTestData() {
        context.contentResolver.delete(Telephony.Sms.CONTENT_URI, "address IN (?,?,?)", senders)
        senders.forEach { sender ->
            MainDaoProvider(context).getMainDaos().forEach { dao ->
                dao.findByNumber(sender)?.let { dao.delete(it) }
            }
            context.deleteDatabase(sender)
        }
        notifications.cancelAll()
    }

    /** SMS-DELIVER PDUs (3GPP TS 23.040) with an alphanumeric sender and UCS-2 text. */
    private fun pdus(sender: String, body: String): Array<ByteArray> = body.chunked(70).map { part ->
        val packed = ByteArrayOutputStream()
        var bits = 0
        var count = 0
        sender.forEach {
            bits = bits or (it.code shl count)
            count += 7
            while (count >= 8) { packed.write(bits and 0xFF); bits = bits shr 8; count -= 8 }
        }
        if (count > 0) packed.write(bits and 0xFF)
        val text = part.toByteArray(Charsets.UTF_16BE)
        ByteArrayOutputStream().apply {
            write(0x00) // no SMSC
            write(0x04) // SMS-DELIVER, no more messages
            write((sender.length * 7 + 3) / 4) // address length in semi-octets
            write(0xD0) // alphanumeric
            write(packed.toByteArray())
            write(byteArrayOf(0x00, 0x08)) // PID, UCS-2
            write(byteArrayOf(0x62, 0x21, 0x82.toByte(), 0x21, 0x00, 0x00, 0x00)) // timestamp
            write(text.size)
            write(text)
        }.toByteArray()
    }.toTypedArray()

    private fun stored(sender: String): List<String> = context.contentResolver.query(
        Telephony.Sms.CONTENT_URI, arrayOf("body"), "address = ?", arrayOf(sender), null
    )!!.use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }

    private fun inApp(sender: String): List<String> = MessageDbFactory(context).of(sender).run {
        manager().loadAllSync().map { it.text }.also { close() }
    }

    private fun conversation(sender: String) =
        MainDaoProvider(context).getMainDaos().firstNotNullOfOrNull { it.findByNumber(sender) }

    private fun otpNotifications() =
        notifications.activeNotifications.count { it.notification.extras.getBoolean(EXTRA_IS_OTP) }

    private fun lastId(sender: String) = MessageDbFactory(context).of(sender).run {
        manager().loadLastSync()!!.id!!.also { close() }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > deadline) {
                fail("Timed out waiting for $what; stored=${senders.associateWith { stored(it) }}")
            }
            Thread.sleep(100)
        }
    }

    private fun receive(sender: String, body: String) {
        context.startService(
            Intent(context, SMSReceiverService::class.java)
                .setAction(Telephony.Sms.Intents.SMS_DELIVER_ACTION)
                .putExtra("pdus", pdus(sender, body))
                .putExtra("format", "3gpp")
        )
        waitUntil("'$body' to be stored") { body in stored(sender) && conversation(sender) != null }
    }

    @Test fun aPaymentDeletesOnlyTheOtpItUsed() {
        receive(otpSender, paymentOtp)
        receive(loginSender, loginOtp)
        waitUntil("both OTP notifications") { otpNotifications() == 2 }

        receive(loginSender, voucher) // its PIN is offered for copying like an OTP
        waitUntil("the voucher's notification") { otpNotifications() == 3 }
        val otpId = lastId(otpSender)

        receive(bankSender, paid)
        waitUntil("the payment OTP to go") { stored(otpSender).isEmpty() && conversation(otpSender) == null }
        waitUntil("its notification to go") {
            notifications.activeNotifications.none { it.notification.extras.getInt(EXTRA_MESSAGE_ID, -1) == otpId }
        }
        assertEquals("The others keep theirs", 2, otpNotifications())

        assertEquals(emptyList<String>(), inApp(otpSender))
        assertEquals(setOf(loginOtp, voucher), stored(loginSender).toSet())
        assertEquals(setOf(loginOtp, voucher), inApp(loginSender).toSet())
        assertEquals(listOf(paid), stored(bankSender))
        assertEquals(listOf(paid), inApp(bankSender))
    }

    @Test fun anOtpFromTheSameSenderGoesAndTheAlertStaysUnread() {
        receive(bankSender, paymentOtp)
        receive(bankSender, paid)
        waitUntil("the OTP to go") { stored(bankSender) == listOf(paid) && inApp(bankSender) == listOf(paid) }
        assertFalse("The payment alert must stay unread", conversation(bankSender)!!.read)
    }

    @Test fun nothingIsDeletedWhenTheSettingIsOffOrThePaymentFails() {
        receive(otpSender, paymentOtp)
        receive(bankSender, "Your transaction of INR 775.00 on IndusInd Card XX9436 was declined")
        prefs.edit(commit = true) { putBoolean(PREF_DELETE_OTP_AFTER_PAYMENT, false) }
        receive(bankSender, paid)
        Thread.sleep(2000)
        assertEquals(listOf(paymentOtp), stored(otpSender))
        assertEquals(listOf(paymentOtp), inApp(otpSender))
    }

    /** The 15-minute deletion, or a tap on the notification's Delete, can come after the payment. */
    @Test fun deletingAnOtpThatIsAlreadyGoneIsHarmless() {
        receive(otpSender, paymentOtp)
        val conversation = conversation(otpSender)!!
        val id = lastId(otpSender)
        receive(bankSender, paid)
        waitUntil("the OTP to go") { conversation(otpSender) == null }

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            NotificationActionReceiver().onReceive(
                context, Intent(ACTION_DELETE_OTP)
                    .putExtra(EXTRA_NOTIFICATION_ID, 1)
                    .putExtra(EXTRA_MESSAGE_ID, id)
                    .putExtra(EXTRA_CONVERSATION_JSON, conversation.toString())
            )
        }
        assertEquals("The deleted conversation must not come back", null, conversation(otpSender))
    }

    @Test fun aMessageArrivingWhileAnotherConversationIsOpenIsFiledUnderItsOwnSender() {
        receive(loginSender, loginOtp)
        val open = MessageDbFactory(context).of(loginSender)
        ConversationActivity.activeConversationNumber = loginSender
        ConversationActivity.activeConversationDao = open.manager()
        receive(otpSender, paymentOtp)
        Thread.sleep(500)
        assertEquals("open conversation", listOf(loginOtp), open.manager().loadAllSync().map { it.text })
        assertEquals("sender's own conversation", listOf(paymentOtp), inApp(otpSender))
        open.close()
    }
}
