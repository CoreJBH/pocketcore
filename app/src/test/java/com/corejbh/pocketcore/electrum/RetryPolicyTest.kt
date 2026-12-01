package com.corejbh.pocketcore.electrum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wallet session's retry policy, on an injected clock.
 *
 * What this decides is how often the app may walk the whole chain state after a
 * failure: every state emission would otherwise start another `scantxoutset`,
 * which on a phone is minutes of work per attempt. The test walks the cases the
 * controller depends on - a first failure waits, a recovery clears the count, and
 * a build that keeps failing stops being retried by itself.
 */
class RetryPolicyTest {

    private var now = 1_000_000L
    private val policy = RetryPolicy(retryAfterMs = 60_000L, maxAutomaticRetries = 3, clock = { now })

    @Test
    fun `a session that has not failed may start at once`() {
        assertTrue(policy.allowed())
        assertEquals(0, policy.failureCount)
    }

    @Test
    fun `a failure waits before the next automatic attempt`() {
        policy.recordFailure()
        assertEquals(1, policy.failureCount)
        assertFalse(policy.allowed())

        now += 59_999L
        assertFalse("a second short of the backoff", policy.allowed())

        now += 1L
        assertTrue("the backoff has passed", policy.allowed())
    }

    @Test
    fun `every new failure restarts the wait`() {
        policy.recordFailure()
        now += 60_000L
        assertTrue(policy.allowed())

        policy.recordFailure()
        assertFalse("the second failure waits again", policy.allowed())
        now += 60_000L
        assertTrue(policy.allowed())
    }

    @Test
    fun `a success clears the count`() {
        policy.recordFailure()
        policy.recordFailure()
        assertEquals(2, policy.failureCount)

        policy.recordSuccess()
        assertEquals(0, policy.failureCount)
        assertTrue(policy.allowed())
    }

    @Test
    fun `after too many failures only the user restarts the build`() {
        repeat(3) {
            policy.recordFailure()
            now += 60_000L
        }
        assertTrue("the third failure is still retried automatically", policy.allowed())

        policy.recordFailure()
        assertEquals(4, policy.failureCount)
        now += 10 * 60_000L
        assertFalse("no amount of waiting retries a build that keeps failing", policy.allowed())
    }
}
