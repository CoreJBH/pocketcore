package com.corejbh.pocketcore.core

import java.util.Locale
import kotlin.math.roundToLong
/**
 * Whether the phone has room for a snapshot before any of it is written.
 *
 * A UTXO snapshot is a few gigabytes. Without this check the import copies
 * hundreds of megabytes into a `.part` file and only then runs out of space, and
 * the load makes Core start writing a chainstate it cannot finish - both after
 * the user waited, and both leaving a half file behind. The check is a
 * [NodePaths.freeSpaceBytes] reading against the size the source reports, with a
 * reserve kept free so the node's own writes (the datadir, the log) do not take
 * the last bytes.
 *
 * The numbers are only ever compared as [Long]s, and an unknown free space (-1,
 * a StatFs that failed) never blocks: a check that cannot be made is not a
 * refusal, and the copy still fails cleanly on a full volume.
 */
internal object StorageBudget {

    /**
     * Bytes left free beside the copy.
     *
     * Loading the snapshot makes Core write a chainstate, and the daemon keeps
     * writing its log and its block files meanwhile; a volume filled to the last
     * byte would fail those writes after the user already paid for the copy.
     */
    const val RESERVE_BYTES = 64L * 1024 * 1024

    /**
     * LevelDB expansion of a snapshot file, as a fraction.
     *
     * The published mainnet snapshot (about 8.7 GiB) loads into a chainstate
     * whose `disk_size` is 13.29 GB - 1.53x - because leveldb stores a key and an
     * index beside every coin the `.dat` writes compactly. 16/10 keeps a margin
     * without asking a phone for space the load will not use.
     */
    const val LOAD_EXPANSION_NUMERATOR = 16L
    const val LOAD_EXPANSION_DENOMINATOR = 10L

    /** Bytes that have to be free to hold [sourceBytes] and keep the reserve. */
    fun requiredBytes(sourceBytes: Long): Long {
        if (sourceBytes <= 0L) return 0L
        return withReserve(sourceBytes)
    }

    /**
     * Bytes that have to be free to activate a snapshot with `loadtxoutset`.
     *
     * The older rule asked for the snapshot file's size plus the reserve, which
     * is the wrong quantity on two counts (versionCode 21):
     *
     *  - the file is **already on disk** when LOAD is pressed, so its bytes are
     *    not what the load still has to write;
     *  - the load writes a whole second chainstate (`chainstate_snapshot/`) and
     *    keeps the existing one beside it until background validation catches
     *    up, so the volume has to hold **both** at once.
     *
     * The new chainstate holds the same coins as the file, but not in the file's
     * compact serialization: Core replays the snapshot into its own leveldb
     * layout, with a key, an index and per-entry overhead for every coin, and the
     * published mainnet snapshot of block 935,000 (about 8.7 GiB of `.dat`) loads
     * into a `disk_size` of 13.29 GB - a factor of about 1.53. A new phone has no
     * chainstate of its own to measure that against, so the file's size alone
     * under-counted the load by more than a third and the phone could run out of
     * space in the middle of it (versionCode 29). The file's size is therefore
     * multiplied by [LOAD_EXPANSION_NUMERATOR] / [LOAD_EXPANSION_DENOMINATOR]
     * (1.6, a little above the published figure) before it is compared, and the
     * existing chainstate - when there is one - is still the other estimate.
     * The larger of the two is taken, and the reserve still has to stay free for
     * the daemon's own writes.
     *
     * Either figure may be unknown (-1, a provider that does not report a size
     * or a phone with no chainstate yet); the known one is then used alone.
     */
    fun requiredLoadBytes(snapshotBytes: Long, existingChainstateBytes: Long): Long {
        val estimate = maxOf(expandedSnapshotBytes(snapshotBytes), existingChainstateBytes)
        if (estimate <= 0L) return 0L
        return withReserve(estimate)
    }

    /**
     * What the snapshot file becomes once Core writes it as a chainstate.
     *
     * A `.dat` holds each coin as a compact serialized output; the chainstate
     * Core loads it into holds the same coins with leveldb keys and indexes on
     * top - about 1.53x the file on the published mainnet snapshot. 1.6 keeps a
     * margin on the phone that cannot afford to be exact. The multiplication
     * saturates rather than overflowing.
     */
    fun expandedSnapshotBytes(snapshotBytes: Long): Long {
        if (snapshotBytes <= 0L) return 0L
        if (snapshotBytes > Long.MAX_VALUE / LOAD_EXPANSION_NUMERATOR) return Long.MAX_VALUE
        return snapshotBytes * LOAD_EXPANSION_NUMERATOR / LOAD_EXPANSION_DENOMINATOR
    }

    /**
     * True when [availableBytes] can hold the chainstate a load writes beside
     * the one already there ([requiredLoadBytes]).
     */
    fun fitsLoad(
        availableBytes: Long,
        snapshotBytes: Long,
        existingChainstateBytes: Long = -1L
    ): Boolean {
        if (availableBytes < 0L) return true
        val need = requiredLoadBytes(snapshotBytes, existingChainstateBytes)
        if (need == 0L) return true
        return availableBytes >= need
    }

    private fun withReserve(bytes: Long): Long =
        if (bytes > Long.MAX_VALUE - RESERVE_BYTES) Long.MAX_VALUE else bytes + RESERVE_BYTES

    /**
     * Bytes that have to be free to dump the UTXO set into the app's cache.
     *
     * `dumptxoutset` writes the serialized UTXO set, and the chainstate it reads
     * is the same coin set in Core's leveldb layout, which carries keys, indexes
     * and per-entry overhead the serialized file does not. The chainstate's size
     * is therefore an upper bound on the dump that is produced, and an exact
     * figure needs no walk of the set to obtain (versionCode 22).
     *
     * The dump lands in the app's cache volume and is copied to the document the
     * user picked afterwards, so the room for the copy is a second volume the
     * export cannot measure; the copy reports its own failure if that one is
     * full.
     */
    fun requiredExportBytes(chainstateBytes: Long): Long {
        if (chainstateBytes <= 0L) return 0L
        return withReserve(chainstateBytes)
    }

    /**
     * True when [availableBytes] on the volume the daemon dumps into can hold the
     * UTXO set.
     *
     * The same rules as [fits]: an unreadable free space is not a refusal, and an
     * unknown chainstate size (a node that never ran) has nothing to compare.
     */
    fun fitsExport(availableBytes: Long, chainstateBytes: Long): Boolean {
        if (availableBytes < 0L || chainstateBytes <= 0L) return true
        return availableBytes >= requiredExportBytes(chainstateBytes)
    }

    /**
     * The sentence the export card shows when the dump cannot fit: what it needs,
     * what the phone has, and what has to be freed.
     */
    fun exportShortageMessage(chainstateBytes: Long, availableBytes: Long): String {
        val need = requiredExportBytes(chainstateBytes)
        val shortage = (need - availableBytes).coerceAtLeast(0L)
        return "Not enough free space to export the UTXO set: the dump can be as large as the " +
            "${humanBytes(chainstateBytes)} chainstate it is written from, so it needs " +
            "${humanBytes(need)} free and the phone has ${humanBytes(availableBytes)}. " +
            "Free up ${humanBytes(shortage)} and try again."
    }

    /**
     * True when [availableBytes] can hold [sourceBytes].
     *
     * [availableBytes] below zero is the unknown reading, and it is not a
     * refusal; a [sourceBytes] of zero or less means the size is unknown as
     * well, so there is nothing to compare.
     */
    fun fits(availableBytes: Long, sourceBytes: Long): Boolean {
        if (availableBytes < 0L || sourceBytes <= 0L) return true
        return availableBytes >= requiredBytes(sourceBytes)
    }

    /**
     * The sentence the card shows when a snapshot does not fit: what it needs,
     * what the phone has, and how much has to be freed - in that order, so the
     * user can act on it without arithmetic of their own.
     */
    fun shortageMessage(sourceBytes: Long, availableBytes: Long, action: String = "copy"): String {
        val need = requiredBytes(sourceBytes)
        val shortage = (need - availableBytes).coerceAtLeast(0L)
        return "Not enough free space to $action this snapshot: it needs ${humanBytes(need)} " +
            "and the phone has ${humanBytes(availableBytes)} free. Free up ${humanBytes(shortage)} " +
            "and try again."
    }

    /**
     * The sentence the card shows when a snapshot cannot be activated: the second
     * chainstate, the one already on disk, and what to free.
     *
     * The load message is separate from [shortageMessage] because the numbers are
     * different facts: the import is short of room for a copy, the load is short
     * of room for the chainstate that copy is replayed into, beside the existing
     * one (versionCode 21).
     */
    fun loadShortageMessage(
        snapshotBytes: Long,
        existingChainstateBytes: Long,
        availableBytes: Long
    ): String {
        val estimate = maxOf(expandedSnapshotBytes(snapshotBytes), existingChainstateBytes).coerceAtLeast(0L)
        val need = requiredLoadBytes(snapshotBytes, existingChainstateBytes)
        val shortage = (need - availableBytes).coerceAtLeast(0L)
        val beside = if (existingChainstateBytes > 0L) {
            "beside the ${humanBytes(existingChainstateBytes)} chainstate already on the phone"
        } else {
            "beside the chainstate already on the phone"
        }
        return "Not enough free space to activate this snapshot: Core writes a second chainstate of " +
            "about ${humanBytes(estimate)} $beside, so it needs ${humanBytes(need)} free and the " +
            "phone has ${humanBytes(availableBytes)}. Free up ${humanBytes(shortage)} and try again."
    }

    /** Bytes in the units the rest of the app shows storage in. */
    fun humanBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = 0
        while (value >= 1024.0 && index < units.lastIndex) {
            value /= 1024.0
            index++
        }
        val text = if (value >= 100.0 || index == 0) {
            value.roundToLong().toString()
        } else {
            String.format(Locale.US, "%.1f", value)
        }
        return "$text ${units[index]}"
    }
}
