package com.corejbh.pocketcore.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The bind a start's debug.log showed, after the log has moved on: the case in
 * which STOP took a healthy daemon for a stranger and killed it.
 */
class BindEvidenceTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val startMillis = 1_795_324_329_000L // 2026-11-22T05:12:09Z
    private val staleBind = "2026-11-22T04:00:00Z [http] Binding RPC on address 127.0.0.1 port 8332\n"
    private val bind = "2026-11-22T05:12:10Z [http] Binding RPC on address 127.0.0.1 port 8332\n"
    private val tip = "2026-11-22T05:20:00Z UpdateTip: new best=00000000 height=123456 version=0x20000000\n"

    private fun lines(bytes: Int) = tip.repeat(bytes / tip.length + 1)

    /** A log of more than 11 MB at the start, which Core cuts to its last 10 MB. */
    private fun startWithALogThatIsShortened(evidence: BindEvidence): File {
        val log = folder.newFile("debug.log")
        log.writeText(lines(12_000_000))
        evidence.begin(log, startMillis)
        log.writeText(lines(10_000_000) + staleBind)
        return log
    }

    @Test
    fun aBindThatWasSeenOnceStaysTrueWhileTheLogGrows() {
        val evidence = BindEvidence()
        val log = startWithALogThatIsShortened(evidence)
        assertFalse("the bind of the run before is no evidence", evidence.confirms(8332))
        log.appendText(bind)
        assertTrue(evidence.confirms(8332))

        // A few minutes of a sync: the line is no longer in the megabyte that is read.
        log.appendText(lines(1_200_000))
        assertTrue(evidence.confirms(8332))
        // Hours of it: the file is longer again than it was at the start.
        log.appendText(lines(2_000_000))
        assertTrue(evidence.confirms(8332))
    }

    @Test
    fun anotherPortIsNotVouchedFor() {
        val evidence = BindEvidence()
        val log = startWithALogThatIsShortened(evidence)
        log.appendText(bind)
        assertTrue(evidence.confirms(8332))
        assertFalse(evidence.confirms(8333))
        assertTrue(evidence.confirms(8332))
    }

    @Test
    fun aNewStartHasToShowItsOwnBind() {
        val evidence = BindEvidence()
        val log = startWithALogThatIsShortened(evidence)
        log.appendText(bind)
        assertTrue(evidence.confirms(8332))

        evidence.begin(log, startMillis + 3_600_000L)
        assertFalse(evidence.confirms(8332))
        log.appendText(bind.replace("05:12:10", "06:12:11"))
        assertTrue(evidence.confirms(8332))
    }

    @Test
    fun nothingIsConfirmedBeforeAStart() {
        assertFalse(BindEvidence().confirms(8332))
        assertFalse(BindEvidence().confirms(0))
    }
}
