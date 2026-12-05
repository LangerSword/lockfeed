package com.nihal.lockfeed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageWindowTest {
    private val yt = "com.google.android.youtube"
    private val wa = "com.whatsapp"

    /**
     * The part of the service this test needs: a phone that publishes usage events when it gets round to it,
     * and a poll that reads whatever is inside the window, the way `newestApp()` does.
     */
    private class Phone(private val lateMs: Long = UsageWindow.LATE_MS) {
        private val window = UsageWindow(lateMs)
        /** (app, when it happened). Added in the order the phone wrote it, which is not always timestamp order. */
        private val published = ArrayList<Pair<String, Long>>()

        var front: String? = null
        /** The apps the lock asked a question for, in order. */
        val gated = ArrayList<String>()

        fun event(pkg: String, at: Long) {
            published.add(pkg to at)
        }

        fun screenOff() {
            front = null
        }

        fun screenOn() {
            window.restart()
        }

        /** One poll at [now]: returns the newest app it acted on. */
        fun poll(now: Long): String? {
            val from = window.start(now)
            var newest: String? = null
            var newestAt = 0L
            for ((pkg, at) in published) {
                if (at < from) continue
                if (window.isNews(at) && at >= newestAt) {
                    newest = pkg
                    newestAt = at
                }
            }
            window.take(newestAt)
            // onPolled: a new app in front is the only thing that asks the quiz (onFront -> gate).
            if (newest != null && newest != front) {
                front = newest
                gated.add(newest)
            }
            return newest
        }
    }

    @Test fun theWindowStartsAFullLateSpanBeforeTheLastPoll() {
        val w = UsageWindow(10_000)
        assertEquals(-9_000L, w.start(1_000))
        // The next window still starts at the same place, so the two overlap by the poll interval instead of
        // leaving a gap between them.
        assertEquals(-9_000L, w.start(1_400))
        assertEquals(-8_600L, w.start(5_000))
    }

    @Test fun anEventThePhonePublishedLateStillSwitchesTheApp() {
        val phone = Phone()
        phone.front = yt
        // The user opens WhatsApp at 1_000, but the phone only writes the event at 3_000.
        assertNull(phone.poll(1_000))
        assertNull(phone.poll(1_400))
        assertNull(phone.poll(1_800))
        assertNull(phone.poll(2_200))
        assertNull(phone.poll(2_600))
        phone.event(wa, 1_000)
        assertEquals(wa, phone.poll(3_000))
        assertEquals(listOf(wa), phone.gated)
    }

    @Test fun theOldWindowIsWhyTheEventWasMissed() {
        // The same phone and the same polls, with the 1.5 s lookback newestApp() used to read over: by the
        // time the event is written, the window has moved past it, and no later poll reaches it again.
        val phone = Phone(lateMs = 1_500)
        phone.front = yt
        assertNull(phone.poll(1_000))
        assertNull(phone.poll(1_400))
        assertNull(phone.poll(1_800))
        assertNull(phone.poll(2_200))
        assertNull(phone.poll(2_600))
        phone.event(wa, 1_000)
        assertNull(phone.poll(3_000))
        assertNull(phone.poll(5_000))
        assertEquals(yt, phone.front)
        assertEquals(emptyList<String>(), phone.gated)
    }

    @Test fun theSameLaunchIsGatedOnce() {
        val phone = Phone()
        phone.front = yt
        phone.event(wa, 1_000)
        assertEquals(wa, phone.poll(1_200))
        // The window is wide, so the next polls read the same event again. It must not ask a second time.
        for (t in 1_600L..5_200L step 400) assertNull(phone.poll(t))
        assertEquals(listOf(wa), phone.gated)
    }

    @Test fun anOlderResumeBehindANewerOneDoesNotSwitchBack() {
        val phone = Phone()
        phone.front = null
        // One batch, newest first: the order the events come back in is not guaranteed.
        phone.event(wa, 3_000)
        phone.event(yt, 2_000)
        assertEquals(wa, phone.poll(3_100))
        assertEquals(listOf(wa), phone.gated)
        // And the older one in that batch is not news later either.
        assertNull(phone.poll(3_500))
        assertEquals(listOf(wa), phone.gated)
    }

    @Test fun anEventOlderThanOneAlreadyActedOnIsNotUsed() {
        val phone = Phone()
        phone.front = null
        phone.event(yt, 1_000)
        assertEquals(yt, phone.poll(1_100))
        // Published late, but it happened before what the lock already acted on: going back would gate twice.
        phone.event(wa, 900)
        assertNull(phone.poll(1_500))
        assertEquals(yt, phone.front)
        assertEquals(listOf(yt), phone.gated)
    }

    @Test fun theScreenComingBackDoesNotReplayAStaleLaunch() {
        val phone = Phone()
        phone.front = yt
        phone.event(wa, 5_000)
        assertEquals(wa, phone.poll(5_200))
        phone.screenOff()
        phone.screenOn()
        // The wide window still holds the WhatsApp launch the lock already acted on: it is not news.
        assertNull(phone.poll(6_000))
        assertNull(phone.front)
        // Unlocking puts an app back in front, which is a new resume, so it is noticed.
        phone.event(wa, 6_100)
        assertEquals(wa, phone.poll(6_400))
    }

    @Test fun anAppShownAfterUnlockingIsNoticed() {
        val phone = Phone()
        phone.front = yt
        phone.screenOff()
        phone.screenOn()
        // Unlocking puts YouTube back in front, logged while the screen was coming on.
        phone.event(yt, 6_000)
        assertEquals(yt, phone.poll(6_400))
    }
}