package com.nihal.lockfeed

/**
 * The span of usage events one poll reads, and which of the resumes and pauses in it are news.
 *
 * The phone writes an event into the usage database a moment after it happens. Reading only from just before the
 * last poll (1.5 s) lost an app whose event the phone published later than that: the poll moved on, every later
 * query started after the event, and it was never seen, so the lock never asked that app anything.
 *
 * Reading a wider window fixes that, but then every poll re-reads the same events, and a batch that comes back
 * out of order can put an older app in front of a newer one - which switches the front app back and asks the
 * same app twice. [isNews] and [take] stop that: only a resume newer than the newest one already acted on
 * counts, so one launch is acted on once.
 *
 * Pauses need the same rule for a different reason. The recents peek reads "a launcher paused" as "the user came
 * back from Recents", so a pause the poll re-reads would look like the launcher leaving a second time and put
 * the old app in front while Recents is still on screen. [isNewsPause] and [takePause] keep that on first sight
 * only. Pure logic, so it can be unit tested.
 */
class UsageWindow(
    /** How far back each poll reads: long enough to still catch an event the phone published late. */
    private val lateMs: Long = LATE_MS,
) {
    // Written from the screen receiver (main thread) and read on the poll thread, so all three are volatile.
    @Volatile private var lastQuery = 0L
    @Volatile private var taken = 0L
    @Volatile private var takenPause = 0L

    /**
     * Where this poll starts reading, for a poll at [now]. Remembers [now] as the last poll, so the next window
     * starts where this one did and overlaps it by [lateMs].
     */
    fun start(now: Long): Long {
        val last = lastQuery
        // The clock went backward: a network time correction, or someone setting it back by hand. Every stamp on
        // the new clock is older than what has already been acted on, so nothing would count as news again and
        // the lock would stay quiet for as long as the change was. Start again from the new clock instead. The
        // overlap is let through a second time, which can cost one extra question; the alternative is the lock
        // not asking at all, which is what a clock change would otherwise buy.
        if (last != 0L && now < last - BACK_STEP_MS) {
            taken = now - lateMs
            takenPause = now - lateMs
            lastQuery = now
            return now - lateMs
        }
        val from = if (last == 0L) now - lateMs else last - lateMs
        lastQuery = now
        return from
    }

    /** A resume at [at] is newer than everything already acted on, so this poll should act on it. */
    fun isNews(at: Long): Boolean = at > taken

    /** This poll acted on a resume at [at]. */
    fun take(at: Long) {
        if (at > taken) taken = at
    }

    /** A pause or stop at [at] is newer than the newest one already reported. */
    fun isNewsPause(at: Long): Boolean = at > takenPause

    /** This poll reported a pause at [at]. */
    fun takePause(at: Long) {
        if (at > takenPause) takenPause = at
    }

    /** Read far back again: the screen just came back on and the app shown then must still be noticed. */
    fun restart() {
        lastQuery = 0L
    }

    companion object {
        /** About 25 polls. An event written to the usage database later than this is lost, as it was before. */
        const val LATE_MS = 10_000L

        /** A bigger step back than this is a clock change, not the jitter between two polls next to each other. */
        private const val BACK_STEP_MS = 2_000L
    }
}