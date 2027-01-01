package com.corejbh.pocketcore.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/**
 * When the daemon is asked to write its coins.
 *
 * Core writes them by itself every 50 to 70 minutes, when its cache is full and
 * when it deletes old blocks. Android can end an app at any moment, and the daemon
 * with it; everything validated since the last write is then validated again. An
 * hour of that on a phone that ends the app every hour is a sync that never gets
 * further, so while many blocks come in they are written every [INTERVAL_MS].
 *
 * A node that has caught up is left alone: a handful of blocks is done again in a
 * moment, and is not worth a write to the phone's flash. Neither is a node that
 * deletes old blocks all the time, because Core has just written then.
 */
internal class CoinSaves {

    private var next = 0L
    private var savedHeight = -1L
    private var prunedTo = -1L

    /** A new start: what it begins with is what the disk holds. */
    @Synchronized
    fun begin(nowMillis: Long) {
        next = nowMillis + INTERVAL_MS
        savedHeight = -1L
        prunedTo = -1L
    }

    /**
     * True when the coins should be written now. [height] is the newest validated
     * block and [pruneHeight] the oldest one that is still stored.
     */
    @Synchronized
    fun due(height: Long, pruneHeight: Long, nowMillis: Long): Boolean {
        if (savedHeight < 0L) savedHeight = height
        if (prunedTo >= 0L && pruneHeight > prunedTo) written(height, nowMillis)
        prunedTo = pruneHeight
        return nowMillis >= next && height - savedHeight >= WORTH_BLOCKS
    }

    /** The coins up to [height] are on the disk. */
    @Synchronized
    fun written(height: Long, nowMillis: Long) {
        savedHeight = height
        next = nowMillis + INTERVAL_MS
    }

    /** It did not work, or something else was looking through the coins. */
    @Synchronized
    fun postpone(nowMillis: Long) {
        next = nowMillis + RETRY_MS
    }

    companion object {
        const val INTERVAL_MS = 10 * 60_000L
        const val RETRY_MS = 60_000L
        const val WORTH_BLOCKS = 12L
    }
}

/**
 * Keeps the short search that makes Core write its coins apart from the scans the
 * owner asked for.
 *
 * Core runs one `scantxoutset` at a time and its "abort" ends whichever is running.
 * A scan waits the moment until the coins are written, and nothing is written while
 * a scan is waiting or running, so neither can refuse or end the other.
 */
internal class ScanTurns {

    private val saving = Mutex()
    private val scans = AtomicInteger()

    suspend fun <T> scan(block: suspend () -> T): T {
        scans.incrementAndGet()
        try {
            saving.withLock { }
            return block()
        } finally {
            scans.decrementAndGet()
        }
    }

    /** Runs [block] unless a scan is under way; null in that case. */
    suspend fun <T> save(block: suspend () -> T): T? {
        if (!saving.tryLock()) return null
        try {
            return if (scans.get() > 0) null else block()
        } finally {
            saving.unlock()
        }
    }
}

/**
 * Whether a daemon that was ended is started again.
 *
 * Android ends processes when it needs their memory, and a crash leaves the same
 * trace: a signal. Starting again is what the owner would do. A daemon that exits by
 * itself has written down why - a full disk, a damaged database - and another start
 * would end the same way, so that is reported.
 *
 * A node that ends again and again is not started for ever. After [MOST] starts in a
 * row it is left alone, and the count begins anew only once a daemon ran for
 * [RAN_WELL_MS] and came further than any before it.
 */
internal class RestartPolicy {

    private var inARow = 0
    private var furthest = 0L

    /** The owner asked for the node, so what happened before does not count. */
    @Synchronized
    fun reset() {
        inARow = 0
        furthest = 0L
    }

    /**
     * How long to wait before the daemon is started again, or null when it is not.
     *
     * [signal] is what ended it (null when it exited by itself), [ranMillis] how long
     * it ran and [height] the newest block it had validated.
     */
    @Synchronized
    fun delayBeforeRestart(signal: Int?, ranMillis: Long, height: Long): Long? {
        if (signal == null) return null
        if (ranMillis >= RAN_WELL_MS && height > furthest) inARow = 0
        furthest = maxOf(furthest, height)
        if (inARow >= MOST) return null
        return DELAYS_MS[inARow++]
    }

    companion object {
        const val MOST = 3
        const val RAN_WELL_MS = 10 * 60_000L

        /** Longer each time: what took the memory may need a moment to be done. */
        private val DELAYS_MS = longArrayOf(3_000L, 20_000L, 60_000L)

        /** The signal behind a process exit value, or null for an ordinary exit. */
        fun signalOf(exitValue: Int?): Int? =
            exitValue?.takeIf { it in 129..192 }?.minus(128)

        /** What the screen says once the node is left alone. */
        fun gaveUp(signal: Int): String =
            "bitcoind was ended ${MOST + 1} times in a row (signal $signal), so it is not started again. " +
                if (signal == KILLED) {
                    "Android does that when memory is short: close other apps or choose the Eco profile " +
                        "in SETTINGS, then press START NODE."
                } else {
                    "Restart the phone, then press START NODE."
                }

        private const val KILLED = 9
    }
}
