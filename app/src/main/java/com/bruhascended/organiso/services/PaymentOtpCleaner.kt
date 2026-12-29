package com.bruhascended.organiso.services

import android.app.NotificationManager
import android.content.Context
import android.provider.Telephony
import androidx.preference.PreferenceManager
import com.bruhascended.core.constants.EXTRA_IS_OTP
import com.bruhascended.core.constants.EXTRA_MESSAGE_ID
import com.bruhascended.core.constants.PREF_DELETE_OTP_AFTER_PAYMENT
import com.bruhascended.core.data.ContactsManager
import com.bruhascended.core.data.MainDaoProvider
import com.bruhascended.core.db.Message
import com.bruhascended.core.db.MessageDao
import com.bruhascended.core.db.MessageDbFactory
import com.bruhascended.core.model.getPayment
import com.bruhascended.core.model.usedOtps
import com.bruhascended.organiso.ConversationActivity

/** Deletes the OTP a payment used once a message confirms the payment, if the user opted in. */
class PaymentOtpCleaner(private val mContext: Context) {

    /** Call from a background thread after [message] has been stored. */
    fun onMessageReceived(message: Message) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(mContext)
        if (!prefs.getBoolean(PREF_DELETE_OTP_AFTER_PAYMENT, false)) return
        val payment = getPayment(message.text) ?: return

        // Banks often send OTPs and alerts from different senders, so look across all of them.
        val recent = ArrayList<Received>()
        mContext.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
            "${Telephony.Sms.DATE} BETWEEN ? AND ?",
            arrayOf((message.time - OTP_WINDOW_MS).toString(), System.currentTimeMillis().toString()),
            "${Telephony.Sms.DATE} DESC"
        )?.use {
            while (it.moveToNext()) {
                val address = it.getString(1) ?: continue
                val body = it.getString(2) ?: continue
                if (it.getInt(0) != message.id) recent.add(Received(it.getInt(0), address, body))
            }
        }
        val used = payment.usedOtps(recent) { it.body }
        if (used.isEmpty()) return

        val contacts = ContactsManager(mContext)
        used.forEach {
            if (deleteOtp(contacts.getClean(it.address), it)) cancelOtpNotification(it.id)
        }
    }

    private fun deleteOtp(number: String, received: Received): Boolean {
        // An open conversation only refreshes when changed through its own database instance.
        val openDao = ConversationActivity.activeConversationDao
            .takeIf { ConversationActivity.activeConversationNumber == number }
        if (openDao != null) return deleteOtp(openDao, number, received)
        val db = MessageDbFactory(mContext).of(number)
        return deleteOtp(db.manager(), number, received).also { db.close() }
    }

    private fun deleteOtp(dao: MessageDao, number: String, received: Received): Boolean {
        // MMS share this table with ids of their own, so make sure it is the same message.
        val otp = dao.getById(received.id)?.takeIf { it.text == received.body } ?: return false
        dao.delete(mContext, otp)

        val mainDaos = MainDaoProvider(mContext).getMainDaos()
        val conversation = mainDaos.firstNotNullOfOrNull { it.findByNumber(number) } ?: return true
        val last = dao.loadLastSync()
        if (last == null) {
            mainDaos[conversation.label].delete(conversation)
        } else if (last.time < otp.time) {
            // The OTP was the newest message; otherwise a newer one keeps its unread state.
            conversation.time = last.time
            conversation.read = true
            mainDaos[conversation.label].insert(conversation)
        }
        return true
    }

    private fun cancelOtpNotification(messageId: Int) {
        val manager = mContext.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter {
            val extras = it.notification.extras
            extras.getBoolean(EXTRA_IS_OTP, false) && extras.getInt(EXTRA_MESSAGE_ID, -1) == messageId
        }.forEach { manager.cancel(it.tag, it.id) }
    }

    private class Received(val id: Int, val address: String, val body: String)

    private companion object {
        // OTPs last about 10 minutes; the rest allows for a slow payment alert.
        const val OTP_WINDOW_MS = 30 * 60 * 1000L
    }
}
