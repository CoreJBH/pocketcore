package com.corejbh.pocketcore.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A daemon that is ended by Android: how much is lost, and whether it comes back. */
class SurvivalTest {

    private val minute = 60_000L

    // --- CoinSaves -----------------------------------------------------------

    @Test
    fun duringASyncTheCoinsAreWrittenEveryTenMinutes() {
        val saves = CoinSaves()
        saves.begin(0L)
        assertFalse(saves.due(100L, 0L, minute))
        assertFalse(saves.due(5_000L, 0L, 9 * minute))
        assertTrue(saves.due(6_000L, 0L, 10 * minute))
        saves.written(6_010L, 10 * minute + 2_000L)
        assertFalse(saves.due(11_000L, 0L, 20 * minute))
        assertTrue(saves.due(12_000L, 0L, 20 * minute + 2_000L))
    }

    @Test
    fun aNodeThatHasCaughtUpIsLeftToCore() {
        val saves = CoinSaves()
        saves.begin(0L)
        assertFalse(saves.due(900_000L, 899_000L, minute))
        assertFalse(saves.due(900_006L, 899_000L, 60 * minute))
        assertTrue(saves.due(900_012L, 899_000L, 120 * minute))
    }

    @Test
    fun coreHasJustWrittenWhenOldBlocksAreGone() {
        val saves = CoinSaves()
        saves.begin(0L)
        assertFalse(saves.due(500_000L, 499_000L, minute))
        assertFalse(saves.due(500_400L, 499_300L, 11 * minute))
        assertFalse(saves.due(500_700L, 499_300L, 20 * minute))
        assertTrue(saves.due(500_710L, 499_300L, 21 * minute))
    }

    @Test
    fun aWriteThatFailedIsTriedAgainInAMinute() {
        val saves = CoinSaves()
        saves.begin(0L)
        saves.due(1L, 0L, 0L)
        assertTrue(saves.due(6_000L, 0L, 10 * minute))
        saves.postpone(10 * minute)
        assertFalse(saves.due(6_100L, 0L, 10 * minute + 59_000L))
        assertTrue(saves.due(6_200L, 0L, 11 * minute))
    }

    // --- ScanTurns -----------------------------------------------------------

    @Test
    fun nothingIsWrittenWhileAScanRuns() = runBlocking {
        val turns = ScanTurns()
        val end = CompletableDeferred<Unit>()
        val scan = async { turns.scan { end.await(); "scanned" } }
        yield()
        assertNull(turns.save { "saved" })
        end.complete(Unit)
        assertEquals("scanned", scan.await())
        assertEquals("saved", turns.save { "saved" })
    }

    @Test
    fun aScanWaitsForTheWriteAndThenRuns() = runBlocking {
        val turns = ScanTurns()
        val order = ArrayList<String>()
        val end = CompletableDeferred<Unit>()
        val save = launch { turns.save { end.await(); order.add("saved") } }
        yield()
        val scan = launch { turns.scan { order.add("scanned") } }
        yield()
        assertTrue(order.isEmpty())
        assertNull("one write at a time", turns.save { "second" })
        end.complete(Unit)
        save.join()
        scan.join()
        assertEquals(listOf("saved", "scanned"), order)
    }

    @Test
    fun aScanThatFailedDoesNotStandInTheWay() = runBlocking {
        val turns = ScanTurns()
        runCatching { turns.scan { throw RpcException(RpcCode.MISC, "no") } }
        runCatching { turns.save { throw RpcException(RpcCode.MISC, "no") } }
        assertEquals("saved", turns.save { "saved" })
    }

    // --- RestartPolicy -------------------------------------------------------

    @Test
    fun aKilledDaemonIsStartedAgainButNotForEver() {
        val policy = RestartPolicy()
        assertEquals(3_000L, policy.delayBeforeRestart(9, 30 * minute, 1_000L))
        assertEquals(20_000L, policy.delayBeforeRestart(9, 5_000L, 1_000L))
        assertEquals(60_000L, policy.delayBeforeRestart(9, 5_000L, 0L))
        assertNull(policy.delayBeforeRestart(9, 5_000L, 0L))
        policy.reset()
        assertNotNull(policy.delayBeforeRestart(9, 5_000L, 0L))
    }

    @Test
    fun aDaemonThatGetsFurtherEachTimeIsNotGivenUp() {
        val policy = RestartPolicy()
        for (run in 1L..20L) assertEquals(3_000L, policy.delayBeforeRestart(9, 11 * minute, run * 500L))
    }

    @Test
    fun aDaemonThatCrashesAtTheSameBlockIsGivenUp() {
        val policy = RestartPolicy()
        val waits = (1..5).map { policy.delayBeforeRestart(11, 40 * minute, 700_123L) }
        assertEquals(listOf(3_000L, 20_000L, 60_000L, null, null), waits)
    }

    @Test
    fun anExitOfItsOwnIsReportedInstead() {
        assertNull(RestartPolicy().delayBeforeRestart(null, 60 * minute, 5_000L))
        assertNull(RestartPolicy.signalOf(null))
        assertNull(RestartPolicy.signalOf(0))
        assertNull(RestartPolicy.signalOf(1))
        assertEquals(9, RestartPolicy.signalOf(137))
        assertEquals(11, RestartPolicy.signalOf(139))
    }
}
