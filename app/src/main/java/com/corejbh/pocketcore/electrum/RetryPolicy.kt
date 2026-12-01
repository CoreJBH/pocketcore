package com.corejbh.pocketcore.electrum

/**
 * When a wallet session that ended in an error may be built again by itself.
 *
 * The controller is driven by state emissions - the node's own state, twice a
 * second while it runs, and the settings - and every emission is an opportunity
 * to start a session. Without a policy, a build that fails the same way every
 * time (a descriptor the node will not read, a UTXO scan that cannot run, a port
 * that cannot be bound) became a loop: another `scantxoutset` walk of the chain
 * state, minutes of the node's time and the phone's battery, every two seconds,
 * with nothing on screen to say why.
 *
 * The policy is therefore counting, not guessing: a failure is retried after
 * [RETRY_AFTER_MS], at most [MAX_AUTOMATIC_RETRIES] times in a row, and after
 * that only when the user asks for it (RESCAN, or a change to the wallet list).
 * A successful build clears the count, so a transient failure - a node that was
 * busy for a minute - never escalates into "only the user can restart it".
 *
 * The clock is injected so the timing is a unit test rather than a sleep.
 */
internal class RetryPolicy(
    private val retryAfterMs: Long = RETRY_AFTER_MS,
    private val maxAutomaticRetries: Int = MAX_AUTOMATIC_RETRIES,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    private var failures = 0
    private var failedAt = 0L

    /** How many failures have happened in a row. */
    val failureCount: Int
        @Synchronized get() = failures

    /** Records a failed build. Called from the session coroutine and from the scan path. */
    @Synchronized
    fun recordFailure() {
        failedAt = clock()
        failures++
    }

    /** Records a build that finished, which is what makes the next failure a first one. */
    @Synchronized
    fun recordSuccess() {
        failures = 0
        failedAt = 0L
    }

    /** Whether a session may be started now without the user asking. */
    @Synchronized
    fun allowed(): Boolean {
        if (failures == 0) return true
        if (failures > maxAutomaticRetries) return false
        return clock() - failedAt >= retryAfterMs
    }

    companion object {
        /** How long a failed build waits before it is tried again on its own. */
        const val RETRY_AFTER_MS = 60_000L

        /** How many builds may fail in a row before only the user restarts them. */
        const val MAX_AUTOMATIC_RETRIES = 3
    }
}
