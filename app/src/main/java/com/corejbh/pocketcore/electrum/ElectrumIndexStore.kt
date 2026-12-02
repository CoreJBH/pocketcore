package com.corejbh.pocketcore.electrum

import android.util.Log
import com.corejbh.pocketcore.core.AndroidKeySource
import com.corejbh.pocketcore.core.BitcoinNetwork
import com.corejbh.pocketcore.core.KeyLadder
import com.corejbh.pocketcore.core.keyIsUnusable
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Seals and opens the saved Electrum index, and nothing else.
 *
 * The interface exists so the stored form of the index can be tested without an
 * Android Keystore: the device implementation is [KeystoreIndexSealer], a unit
 * test can drive any implementation it likes, and [ElectrumIndexStore] - which
 * owns the file, the envelope and the migration - is the same code in both
 * cases.
 */
internal interface IndexSealer {

    /** Seals [plain], or null when no key can do it right now. */
    fun seal(plain: ByteArray): ByteArray?

    /** Opens what [seal] produced, or null when it cannot be opened. */
    fun open(stored: ByteArray): ByteArray?
}

/**
 * The saved index, sealed with a key that never leaves the Android Keystore.
 *
 * **What the file was** (before versionCode 30). `files/electrum/index-*.json`
 * held the wallet's scripthashes, its unspent outputs with their amounts, the
 * transactions it referenced and the block hashes it followed - in the clear,
 * under a name that says what it is. Anything that could read the app's files -
 * a rooted shell, a backup tool, a forensic copy of the phone - could read the
 * user's balances out of it without the app, and the same data at rest is
 * exactly what the descriptor is already sealed against.
 *
 * **What it is now.** The same JSON, under the same name, encrypted with
 * AES-256-GCM under the key [ALIAS] in the Android Keystore, which is the way
 * [com.corejbh.pocketcore.core.SecretStore] keeps the RPC password and the
 * descriptor. The file starts with [ENVELOPE] so a reader can tell a sealed copy
 * from a plaintext one without trying to decrypt it, and each write uses a fresh
 * IV. The key is its own entry, not the one the secrets share: an index that
 * cannot be opened costs a rescan, while a secret that cannot be opened costs the
 * daemon its credentials - the two recoveries should not be forced to happen
 * together.
 *
 * **A file from before this version** is plaintext JSON. It is read once and
 * re-written sealed in the same pass ([ElectrumIndexStore.load]), so the first
 * start after the upgrade both keeps the index and removes the plaintext copy.
 *
 * **When the Keystore cannot seal** - a broken provider, a key a lock screen
 * change invalidated - nothing is written: the previous file stays where it is
 * and the next save tries again. The index is never written in the clear, not
 * even as a fallback, for the same reason [com.corejbh.pocketcore.core.SecretStore]
 * never writes a secret in the clear: a value the app can only protect on some
 * days is a value it should not put on disk on the others.
 */
internal class KeystoreIndexSealer(
    private val ladder: KeyLadder = KeyLadder(AndroidKeySource(ALIAS))
) : IndexSealer {

    override fun seal(plain: ByteArray): ByteArray? {
        val key = ladder.usableKey() ?: return null
        val first = runCatching { sealWith(key, plain) }
        first.getOrNull()?.let { return it }
        val error = first.exceptionOrNull()
        Log.w(TAG, "The Electrum index could not be sealed (${error?.javaClass?.simpleName}): ${error?.message}")
        // A cipher that failed for any other reason is not a licence to replace
        // the key: nothing else is sealed under this one, but a key the Keystore
        // merely failed to reach is still the key that reads yesterday's file.
        if (!keyIsUnusable(error)) return null
        val fresh = ladder.replaceKey() ?: return null
        return runCatching { sealWith(fresh, plain) }
            .onFailure { Log.w(TAG, "Keystore unavailable: ${it.message}") }
            .getOrNull()
    }

    override fun open(stored: ByteArray): ByteArray? {
        val text = String(stored, Charsets.UTF_8)
        if (!text.startsWith(ENVELOPE)) return null
        val parts = text.removePrefix(ENVELOPE).trim().split(':')
        if (parts.size != 2) return null
        val iv = decode(parts[0]) ?: return null
        val ciphertext = decode(parts[1]) ?: return null
        val key = ladder.usableKey() ?: return null
        val first = runCatching { openWith(key, iv, ciphertext) }
        first.getOrNull()?.let { return it }
        val error = first.exceptionOrNull()
        // A tag that does not match says this file is damaged or was sealed
        // under a key that is gone; the key itself still reads everything else,
        // so it is not replaced for one unreadable index.
        if (error is AEADBadTagException) {
            Log.w(TAG, "The saved Electrum index failed its authentication tag; it will be rescanned.")
            return null
        }
        if (!keyIsUnusable(error)) {
            Log.w(TAG, "The saved Electrum index could not be opened: ${error?.message}")
            return null
        }
        val fresh = ladder.replaceKey() ?: return null
        return runCatching { openWith(fresh, iv, ciphertext) }
            .onFailure { Log.w(TAG, "The saved Electrum index could not be opened: ${it.message}") }
            .getOrNull()
    }

    private fun sealWith(key: SecretKey, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ciphertext = cipher.doFinal(plain)
        val iv = Base64.getEncoder().encodeToString(cipher.iv)
        val body = Base64.getEncoder().encodeToString(ciphertext)
        return "$ENVELOPE$iv:$body".toByteArray(Charsets.UTF_8)
    }

    private fun openWith(key: SecretKey, iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun decode(text: String): ByteArray? =
        runCatching { Base64.getDecoder().decode(text) }.getOrNull()

    companion object {
        private const val TAG = "PocketCore"

        /**
         * The Keystore entry this index is sealed under.
         *
         * Its own name, so replacing it (which an index can survive - the answer
         * to an unreadable index is a scan) never touches the entry the RPC
         * credentials and the descriptor are sealed under.
         */
        const val ALIAS = "pocketcore-electrum-index"

        /**
         * The first bytes of a sealed file. A plaintext index starts with `{`,
         * so the two are never confused and a reader can say which it has
         * without a key.
         */
        const val ENVELOPE = "PCIX1:"

        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
    }
}

/**
 * The saved index on disk: one file per network, written sealed and read back
 * through [IndexSealer].
 *
 * The file keeps the name and the location it had before versionCode 30
 * (`files/electrum/index-<network>.json`), so an upgrade finds the index it
 * wrote last time and the backup exclusion that names this directory keeps
 * working.
 *
 * **A write is one atomic step.** The sealed bytes go to `index-<network>.json.tmp`
 * beside the file and are moved over it, so a process killed mid-write leaves the
 * previous complete copy rather than a truncated one - the rule versionCode 29
 * introduced, still the reason the temp file exists.
 *
 * **A read never guesses.** A file that is not sealed, not a JSON object, or not
 * openable is not a saved index: the caller rescans, which is the only honest
 * answer to an index this app cannot read.
 */
internal class ElectrumIndexStore(
    private val directory: File,
    private val sealer: IndexSealer
) {

    /** The file this network's index lives in. */
    fun fileFor(network: BitcoinNetwork): File =
        File(directory, "index-${network.name.lowercase()}.json")

    /**
     * Seals [payload] and moves it over this network's index file.
     *
     * Returns false when nothing was written - and writes nothing at all then,
     * in particular not the plaintext payload: a phone whose Keystore cannot seal
     * keeps the index it already has and rescans next time, rather than leaving
     * the user's balances readable in the app's files.
     */
    fun save(network: BitcoinNetwork, payload: JSONObject): Boolean =
        write(fileFor(network), payload.toString().toByteArray(Charsets.UTF_8))

    /**
     * This network's saved index, or null when there is none this app can read.
     *
     * A plaintext file from a build before versionCode 30 is returned **and
     * sealed in place** in the same pass: the caller gets the index it wrote, and
     * the next reader of the directory finds a ciphertext. A sealing failure
     * leaves the plaintext file alone rather than deleting an index nothing would
     * then be able to restore.
     */
    fun load(network: BitcoinNetwork): JSONObject? {
        val file = fileFor(network)
        if (!file.isFile) return null
        val stored = runCatching { file.readBytes() }.getOrNull() ?: return null
        val plain = when {
            isPlaintextIndex(stored) -> {
                migrate(file, stored)
                stored
            }
            else -> sealer.open(stored) ?: return null
        }
        return runCatching { JSONObject(String(plain, Charsets.UTF_8)) }.getOrNull()
    }

    /** Writes the sealed form of an index a build before versionCode 30 left in the clear. */
    private fun migrate(file: File, plaintext: ByteArray) {
        val sealed = sealer.seal(plaintext) ?: run {
            Log.w(TAG, "A plaintext Electrum index was found but could not be sealed; it is left as it is.")
            return
        }
        runCatching { replace(file, sealed) }.onFailure {
            Log.w(TAG, "A plaintext Electrum index could not be sealed in place: ${it.message}")
        }
    }

    private fun write(file: File, plaintext: ByteArray): Boolean {
        val sealed = sealer.seal(plaintext) ?: return false
        return runCatching {
            replace(file, sealed)
            true
        }.onFailure { error ->
            runCatching { File(file.parentFile, "${file.name}.tmp").delete() }
            Log.w(TAG, "The Electrum index could not be saved: ${error.message}")
        }.getOrDefault(false)
    }

    /** The temp file and the rename that make one write one step. */
    private fun replace(file: File, sealed: ByteArray) {
        val temp = File(file.parentFile, "${file.name}.tmp")
        file.parentFile?.mkdirs()
        temp.writeBytes(sealed)
        try {
            Files.move(
                temp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (error: Exception) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private companion object {
        private const val TAG = "PocketCore"

        /**
         * True for the file layout of a build before versionCode 30: the JSON
         * itself, which begins with `{` once whitespace is skipped.
         */
        fun isPlaintextIndex(stored: ByteArray): Boolean =
            stored.firstOrNull { !it.toInt().toChar().isWhitespace() }?.toInt()?.toChar() == '{'
    }
}
