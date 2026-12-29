package com.bruhascended.organiso.notifications

import android.app.NotificationManager
import android.app.Notification
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bruhascended.core.constants.LABEL_PERSONAL
import com.bruhascended.core.constants.MESSAGE_TYPE_SENT
import com.bruhascended.core.constants.NOTIFICATION_ID_GROUP
import com.bruhascended.core.db.Conversation
import com.bruhascended.core.db.Message
import com.bruhascended.organiso.R
import com.bruhascended.organiso.notifications.NotificationActionReceiver.Companion.cancelNotification
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in device test: posts synthetic message notifications through the real
 * [MessageNotificationManager] and checks the app leaves grouping to Android.
 *
 * Android 16 bundles an app's notifications itself. An app-posted group summary competes with
 * that bundle and, once the messages it summarised are gone, is turned into an ordinary
 * notification: a stray "Organiso" row beside the real ones.
 *
 * Run with `-e allowNotificationTest true` and POST_NOTIFICATIONS granted. It sends and imports
 * no SMS, posts silently (SENT messages), and clears every notification the app has posted.
 */
@RunWith(AndroidJUnit4::class)
class MessageNotificationGroupingDeviceTest {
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

    private fun id(number: String) = conversation(number).id

    private fun post(number: String) {
        val now = System.currentTimeMillis()
        // A SENT message posts silently, so the test makes no noise on the device.
        MessageNotificationManager(context).sendSmsNotification(
            Message("Test message to $number", MESSAGE_TYPE_SENT, now) to conversation(number)
        )
    }

    /**
     * Posts one message at a time, as they arrive in real use. Android drops updates to an
     * existing notification once an app enqueues more than about 5 a second.
     */
    private fun postAll(numbers: List<String>) = numbers.forEach {
        post(it)
        Thread.sleep(800)
    }

    private fun active() = manager.activeNotifications.toList()

    private fun messages(numbers: List<String>) = active().filter { n -> numbers.any { id(it) == n.id } }

    private fun legacySummaryPresent() = active().any { it.id == NOTIFICATION_ID_GROUP }

    private fun state() = "active=" + active().joinToString {
        "id=${it.id} group=${it.notification.group} sysGroupKey=${it.groupKey.substringAfter('|').substringAfter('|')} " +
            "flags=0x${Integer.toHexString(it.notification.flags)} isGroup=${it.isGroup}"
    }

    /** Like [waitUntil], but reports whether the condition was met instead of failing. */
    private fun eventually(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > deadline) return false
            Thread.sleep(100)
        }
        return true
    }

    private fun waitUntil(what: String, timeoutMs: Long = 6000, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > deadline) fail("Timed out waiting for $what [${state()}]")
            Thread.sleep(100)
        }
    }

    private fun postLegacySummary() {
        NotificationManagerCompat.from(context).notify(
            NOTIFICATION_ID_GROUP,
            NotificationCompat.Builder(context, "0")
                .setSmallIcon(R.drawable.message)
                .setContentTitle("Organiso")
                .setGroup("MESSAGE_GROUP")
                .setGroupSummary(true)
                .build()
        )
    }

    @Test fun messagesAreNotGroupedByTheAppAndNoSummaryIsPosted() {
        postAll(senders)
        waitUntil("4 messages") { messages(senders).size == 4 }
        messages(senders).forEach { assertNull("The app must not set a group", it.notification.group) }
        Thread.sleep(1500)
        assertTrue("The app must not post a summary [${state()}]", !legacySummaryPresent())
    }

    /** The case in the bug report: three messages, one cleared, two left. */
    @Test fun clearingOneMessageLeavesNoExtraNotification() {
        postAll(senders.take(3))
        waitUntil("3 messages") { messages(senders.take(3)).size == 3 }
        conversation(senders[2]).let { context.cancelNotification(it.number, it.id) }
        waitUntil("only the two older messages") { messages(senders.take(3)).size == 2 }
        Thread.sleep(2000)
        assertEquals(
            "The two older messages must remain [${state()}]",
            senders.take(2).map { id(it) }.toSet(), messages(senders.take(3)).map { it.id }.toSet()
        )
        assertTrue("No stray summary row [${state()}]", !legacySummaryPresent())
        // Besides the messages, at most the system's own bundle summary may be present.
        assertTrue("An extra notification is showing [${state()}]", active().size <= 3)
    }

    @Test fun clearingEveryMessageLeavesNothingBehind() {
        postAll(senders)
        waitUntil("4 messages") { messages(senders).size == 4 }
        senders.forEach { conversation(it).let { c -> context.cancelNotification(c.number, c.id) } }
        waitUntil("nothing left from the app") { active().isEmpty() }
    }

    /** A summary posted by 1018 or earlier, left behind by an update, is cleaned up. */
    @Test fun leftoverSummaryFromAnOlderVersionIsRemoved() {
        postLegacySummary()
        waitUntil("the old summary") { legacySummaryPresent() }
        MessageNotificationManager.removeLegacySummary(context)
        waitUntil("the old summary to go") { !legacySummaryPresent() }
    }

    /** Cancelling a summary also cancels what is grouped under it, so it must wait for those. */
    @Test fun leftoverSummaryIsKeptWhileOlderMessagesAreStillUnderIt() {
        NotificationManagerCompat.from(context).notify(
            id(senders[0]),
            NotificationCompat.Builder(context, "0")
                .setSmallIcon(R.drawable.message)
                .setContentTitle("older message")
                .setGroup("MESSAGE_GROUP")
                .build()
        )
        postLegacySummary()
        waitUntil("the old message and summary") { legacySummaryPresent() && active().size >= 2 }
        MessageNotificationManager.removeLegacySummary(context)
        Thread.sleep(1500)
        assertTrue("The older message must survive [${state()}]", active().any { it.id == id(senders[0]) })
    }

    /**
     * The state 1018 left on Android 16: two messages, plus the app's own summary which Android
     * has turned into an ordinary row because the message it summarised was cleared. The summary
     * then has no summary flag left, which is what tells it apart from a live one.
     */
    @Test fun strayConvertedSummaryIsRemovedWhileOlderMessagesRemain() {
        assumeTrue("Android bundles notifications itself from Android 16", Build.VERSION.SDK_INT >= 36)
        fun legacyMessage(number: String) = NotificationManagerCompat.from(context).notify(
            id(number),
            NotificationCompat.Builder(context, "2")
                .setSmallIcon(R.drawable.message)
                .setContentTitle("older message")
                .setGroup("MESSAGE_GROUP")
                .build()
        )
        legacyMessage(senders[0]); Thread.sleep(4000)
        legacyMessage(senders[1])
        // Android 16 bundles the two messages itself a few seconds after the second one. Not
        // every Android version or device does; without that the stray state cannot arise.
        assumeTrue("Android did not regroup the app's notifications [${state()}]", eventually(15000) {
            active().filter { it.groupKey.contains("Aggregate") && it.id in senders.take(2).map { n -> id(n) } }.size == 2
        })
        legacyMessage(senders[2]); Thread.sleep(1500)
        postLegacySummary()
        waitUntil("the summary") { legacySummaryPresent() }
        manager.cancel(id(senders[2]))
        assumeTrue("Android did not demote the orphaned summary [${state()}]", eventually(10000) {
            active().firstOrNull { it.id == NOTIFICATION_ID_GROUP }
                ?.let { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 } == true
        })
        MessageNotificationManager.removeLegacySummary(context)
        waitUntil("the stray row to go") { !legacySummaryPresent() }
        Thread.sleep(1500)
        assertEquals(
            "The older messages must survive [${state()}]",
            senders.take(2).map { id(it) }.toSet(), messages(senders.take(3)).map { it.id }.toSet()
        )
    }
}
