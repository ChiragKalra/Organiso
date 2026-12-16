package com.bruhascended.organiso.notifications

import android.app.Notification
import android.app.NotificationManager
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bruhascended.core.constants.LABEL_PERSONAL
import com.bruhascended.core.constants.MESSAGE_TYPE_SENT
import com.bruhascended.core.constants.NOTIFICATION_ID_GROUP
import com.bruhascended.core.db.Conversation
import com.bruhascended.core.db.Message
import com.bruhascended.organiso.notifications.NotificationActionReceiver.Companion.cancelNotification
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in device test: posts synthetic message notifications through the real
 * [MessageNotificationManager] and checks the group summary is never blank and never outlives
 * the messages under it (Android shows a lone summary as an empty "Organiso" notification).
 *
 * Run with `-e allowNotificationTest true` and POST_NOTIFICATIONS granted. It sends and imports
 * no SMS, posts silently (SENT messages), and clears every notification the app has posted.
 */
@RunWith(AndroidJUnit4::class)
class SummaryNotificationDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val senders = listOf("+15550101111", "+15550102222", "+15550103333", "+15550104444")

    @Before fun setUp() {
        require(InstrumentationRegistry.getArguments().getString("allowNotificationTest") == "true") {
            "Opt-in only: pass -e allowNotificationTest true"
        }
        assertTrue(
            "Grant POST_NOTIFICATIONS to the app first",
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        )
        ChannelManager(context).createNotificationChannels()
        manager.cancelAll()
    }

    @After fun tearDown() {
        manager.cancelAll()
    }

    private fun conversation(number: String) =
        Conversation(number, System.currentTimeMillis(), LABEL_PERSONAL)

    private fun post(number: String) {
        val now = System.currentTimeMillis()
        // A SENT message posts silently, so the test makes no noise on the device.
        MessageNotificationManager(context).sendSmsNotification(
            Message("Test message to $number", MESSAGE_TYPE_SENT, now) to conversation(number)
        )
    }

    /**
     * Posts one message at a time, as they arrive in real use. Android drops updates to an
     * existing notification once an app enqueues more than about 5 a second, and each message
     * enqueues two (itself and the summary), so a tight loop would lose the summary's text.
     */
    private fun postAll(numbers: List<String>) = numbers.forEach {
        post(it)
        Thread.sleep(800)
    }

    private fun messages() = manager.activeNotifications
        .filter { it.id != NOTIFICATION_ID_GROUP && it.notification.group == "MESSAGE_GROUP" }

    private fun summary() = manager.activeNotifications.firstOrNull { it.id == NOTIFICATION_ID_GROUP }

    private fun summaryTitle() =
        summary()?.notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun summaryText() =
        summary()?.notification?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun state() = "messages=${messages().size}, summary=" +
        (summary()?.let { "title='${summaryTitle()}' text='${summaryText()}'" } ?: "none")

    private fun waitUntil(what: String, timeoutMs: Long = 6000, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > deadline) fail("Timed out waiting for $what [${state()}]")
            Thread.sleep(100)
        }
    }

    private fun postThreeAndWaitForSummary() {
        postAll(senders.take(3))
        waitUntil("3 messages and a summary") { messages().size == 3 && summary() != null }
    }

    @Test fun summaryNamesTheAppAndKeepsItsCountCurrent() {
        postAll(senders)
        waitUntil("4 messages") { messages().size == 4 }
        waitUntil("a summary") { summary() != null }
        assertEquals("A blank summary shows as an empty notification", "Organiso", summaryTitle())
        waitUntil("'4 new messages'") { summaryText() == "4 new messages" }

        val expected = listOf("3 new messages", "2 new messages", "1 new message")
        expected.forEachIndexed { index, text ->
            conversation(senders[index]).let { context.cancelNotification(it.number, it.id) }
            waitUntil("'$text'") { summaryText() == text }
        }
        assertEquals(1, messages().size)

        conversation(senders[3]).let { context.cancelNotification(it.number, it.id) }
        waitUntil("no messages and no summary") { messages().isEmpty() && summary() == null }
    }

    /** Cancelling a summary also cancels everything under it, so it must only go when empty. */
    @Test fun clearingSomeMessagesLeavesTheOthersAlone() {
        postThreeAndWaitForSummary()
        senders.take(2).forEach { number ->
            conversation(number).let { context.cancelNotification(it.number, it.id) }
        }
        Thread.sleep(2000)
        assertEquals(
            "The remaining message must survive [${state()}]",
            listOf(conversation(senders[2]).id), messages().map { it.id }
        )
    }

    /** Opening a conversation, Mark as read, Delete and Report spam all clear through here. */
    @Test fun summaryDoesNotOutliveMessagesClearedByTheApp() {
        postThreeAndWaitForSummary()
        senders.take(3).forEach { number ->
            conversation(number).let { context.cancelNotification(it.number, it.id) }
        }
        waitUntil("no messages and no summary") { messages().isEmpty() && summary() == null }
        Thread.sleep(1500)
        assertNull("Nothing may bring the summary back [${state()}]", summary())
    }

    /** Swiping a message away: the system removes it and then fires the notification's delete intent. */
    @Test fun summaryDoesNotOutliveMessagesSwipedAway() {
        postThreeAndWaitForSummary()
        senders.take(3).forEach { number ->
            val id = conversation(number).id
            val posted = manager.activeNotifications.first { it.id == id }
            manager.cancel(id)
            posted.notification.deleteIntent.send()
        }
        waitUntil("no messages and no summary") { messages().isEmpty() && summary() == null }
        Thread.sleep(1500)
        assertNull("Nothing may bring the summary back [${state()}]", summary())
    }

    @Test fun twoMessagesGetNoSummary() {
        postAll(senders.take(2))
        waitUntil("2 messages") { messages().size == 2 }
        Thread.sleep(1500)
        assertNull("Too few messages for a summary [${state()}]", summary())
    }
}
