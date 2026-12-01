package com.corejbh.pocketcore.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The one listener a controller owns, and the lock that decides who opens it.
 *
 * Both local servers are started from state emissions, and two sources feed each
 * controller: the node's state and its settings, or the wallet session and the
 * settings. They arrive on their own coroutines, so a start and a start can
 * meet. Binding is not instant - a port is searched until one is free - so
 * without a lock both callers pass the "nothing is open" check, both bind, and
 * the later assignment drops the first socket with nothing holding it: a port
 * that stays taken until the process ends, and a stop that closes only the
 * second listener.
 *
 * [open] makes that decision one at a time and keeps what it decided, so a
 * second caller is handed the listener that is already listening - or the one
 * being opened - instead of opening another. [close] takes the same lock, so a
 * stop cannot fall between a bind and the record of it.
 *
 * The listener type is the protocol's own server class; this class only decides
 * ownership, and [shutdown] is how the listener is asked to let go of its
 * socket.
 */
class ListenerSlot<T : Any>(private val shutdown: (T) -> Unit) {

    private val lock = Mutex()

    @Volatile
    private var held: T? = null

    /** The listener in use, for the callers that only read it: counters, notifications. */
    val current: T? get() = held

    /**
     * Returns the listener in use - the one already open, or what [create]
     * opens.
     *
     * [create] runs only when nothing is open and never while another caller is
     * opening one. It returns null when it could not open a listener (a port
     * that refused every attempt, say), and the slot then stays empty so the
     * next attempt starts from the truth rather than from a half-open record.
     */
    suspend fun open(create: suspend () -> T?): T? = lock.withLock {
        held?.let { return it }
        val created = create() ?: return null
        held = created
        created
    }

    /** Closes and forgets the listener. A close that throws still frees the slot. */
    suspend fun close() = lock.withLock {
        val open = held
        held = null
        if (open != null) runCatching { shutdown(open) }
    }
}
