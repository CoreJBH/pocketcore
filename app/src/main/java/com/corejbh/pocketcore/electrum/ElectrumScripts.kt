package com.corejbh.pocketcore.electrum

import com.corejbh.pocketcore.core.AddressCodec
import com.corejbh.pocketcore.core.BitcoinNetwork
import java.security.MessageDigest

/**
 * The script-level conversions the Electrum protocol is built on.
 *
 * An Electrum client never asks about an address. It asks about a *scripthash*:
 * the SHA-256 of the output script, with the digest bytes reversed before they
 * are written as hex (`blockchain.scripthash.*`). The wallet derives its own
 * keys and hashes its own scripts, so the server has to arrive at exactly the
 * same 32 bytes - which is why this file is the one place that turns an address
 * into a script and a script into a scripthash, and why both directions are unit
 * tested against published vectors (BIP 173 for bech32, BIP 350 for bech32m, the
 * genesis coinbase address for Base58Check).
 *
 * The reverse direction - a script back to an address - already exists as
 * [AddressCodec.fromScriptPubKey] and is used by the explorer and the watch-only
 * card; nothing here duplicates it.
 */
object ElectrumScripts {

    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private const val BECH32_CONST = 1
    private const val BECH32M_CONST = 0x2bc830a3

    /** The charset as a lookup table, because a decode walks every character. */
    private val CHARSET_INDEX = IntArray(128) { -1 }.also { table ->
        CHARSET.forEachIndexed { index, character -> table[character.code] = index }
    }

    private const val HEX = "0123456789abcdef"

    /** A bech32/bech32m address taken apart. */
    data class Bech32(
        val hrp: String,
        val witnessVersion: Int,
        val program: ByteArray,
        val bech32m: Boolean
    )

    /**
     * `blockchain.scripthash` for a scriptPubKey given as hex, or null when the
     * hex cannot be read.
     *
     * The digest is reversed byte by byte before it is written out: Electrum
     * defines the hash as the SHA-256 of the script **in the byte order the
     * digest is usually printed in, reversed**. A wallet that computes
     * `sha256(script)[::-1].hex()` sees this value, and a server that skips the
     * reversal matches no address at all.
     */
    fun scripthash(scriptHex: String): String? {
        val bytes = AddressCodec.hexToBytes(scriptHex.trim().lowercase()) ?: return null
        if (bytes.isEmpty()) return null
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val builder = StringBuilder(digest.size * 2)
        for (index in digest.indices.reversed()) {
            val value = digest[index].toInt() and 0xFF
            builder.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return builder.toString()
    }

    /**
     * The scriptPubKey an address pays to, as hex, or null when [address] is not
     * an address this build can read on [network].
     *
     * Only the address forms a watch-only descriptor can produce are handled:
     * P2PKH, P2SH, and witness programs v0 (P2WPKH/P2WSH) to v16 (P2TR and the
     * future versions bech32m reserves). An address of another network is
     * refused rather than guessed at: a mainnet wallet served by a signet node
     * would otherwise index scripts that can never receive a coin.
     */
    fun scriptPubKey(address: String, network: BitcoinNetwork): String? {
        val trimmed = address.trim()
        if (trimmed.isEmpty()) return null
        val lowered = trimmed.lowercase()
        if (lowered.contains('1') && runCatching { bech32Decode(trimmed) }.getOrNull() != null) {
            val decoded = bech32Decode(trimmed) ?: return null
            if (decoded.hrp !in humanReadableParts(network)) return null
            return witnessScript(decoded.witnessVersion, decoded.program, decoded.bech32m)
        }
        return base58Script(trimmed, network)
    }

    /**
     * `scripthash` of an address, or null when the address cannot be read.
     * The pair is what the index is built from.
     */
    fun scripthashOf(address: String, network: BitcoinNetwork): String? =
        scriptPubKey(address, network)?.let { scripthash(it) }

    /** "bc" on mainnet, "tb" on both public test networks (signet and testnet4). */
    fun hrp(network: BitcoinNetwork): String =
        if (network == BitcoinNetwork.MAINNET) "bc" else "tb"

    /**
     * The prefixes an address of [network] may carry.
     *
     * Regtest shares the test networks' Base58 version bytes and has its own
     * bech32 prefix ("bcrt"), so a developer's own regtest node - the chain the
     * live verification runs against - produces addresses this build can read on
     * a test network. A public node never derives one, so accepting the prefix
     * costs nothing there.
     */
    private fun humanReadableParts(network: BitcoinNetwork): Set<String> =
        if (network == BitcoinNetwork.MAINNET) setOf("bc") else setOf("tb", "bcrt")

    // --- witness programs ---------------------------------------------------

    /**
     * OP_n + a direct push of the program. The version opcode is the small
     * integer opcode (OP_0 is 0x00, OP_1..OP_16 are 0x51..0x60), and a witness
     * program is pushed with its length as a single byte because every valid
     * program is 2 to 40 bytes.
     */
    private fun witnessScript(version: Int, program: ByteArray, bech32m: Boolean): String? {
        if (version !in 0..16) return null
        if (program.size !in 2..40) return null
        // v0 is bech32 and every later version is bech32m (BIP 350). An address
        // that disagrees is not a valid segwit address on any network.
        if (version == 0 && bech32m) return null
        if (version != 0 && !bech32m) return null
        if (version == 0 && program.size != 20 && program.size != 32) return null
        val builder = StringBuilder(2 + program.size * 2)
        val opcode = if (version == 0) 0x00 else 0x50 + version
        builder.append(HEX[opcode ushr 4]).append(HEX[opcode and 0x0F])
        val length = program.size
        builder.append(HEX[length ushr 4]).append(HEX[length and 0x0F])
        for (byte in program) {
            val value = byte.toInt() and 0xFF
            builder.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return builder.toString()
    }

    /**
     * Decodes a bech32/bech32m address, or null when it is not one: mixed case,
     * a character outside the charset, a checksum over the wrong constant, or a
     * data part too short to hold a version and a program.
     */
    fun bech32Decode(address: String): Bech32? {
        if (address.length < 14 || address.length > 90) return null
        var hasLower = false
        var hasUpper = false
        for (character in address) {
            if (character.code > 126) return null
            if (character.isLowerCase()) hasLower = true
            if (character.isUpperCase()) hasUpper = true
        }
        if (hasLower && hasUpper) return null
        val lowered = address.lowercase()
        val separator = lowered.lastIndexOf('1')
        if (separator < 1 || separator + 7 > lowered.length) return null
        val hrp = lowered.substring(0, separator)
        if (hrp.any { it.code < 33 || it.code > 126 }) return null
        val data = IntArray(lowered.length - separator - 1)
        for (index in data.indices) {
            val character = lowered[separator + 1 + index]
            val value = if (character.code < 128) CHARSET_INDEX[character.code] else -1
            if (value < 0) return null
            data[index] = value
        }
        val constant = polymod(hrpExpand(hrp) + data.toList())
        val bech32m = when (constant) {
            BECH32_CONST -> false
            BECH32M_CONST -> true
            else -> return null
        }
        val payload = data.dropLast(6)
        if (payload.size < 2) return null
        val version = payload[0]
        if (version > 16) return null
        val program = convertBits(payload.drop(1), 5, 8, pad = false) ?: return null
        if (program.isEmpty()) return null
        return Bech32(hrp, version, ByteArray(program.size) { index -> program[index].toByte() }, bech32m)
    }

    private fun hrpExpand(hrp: String): List<Int> {
        val high = hrp.map { it.code shr 5 }
        val low = hrp.map { it.code and 31 }
        return high + listOf(0) + low
    }

    private fun polymod(values: List<Int>): Int {
        val generator = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var checksum = 1
        for (value in values) {
            val top = checksum shr 25
            checksum = ((checksum and 0x1ffffff) shl 5) xor value
            for (index in 0 until 5) {
                if ((top shr index) and 1 == 1) checksum = checksum xor generator[index]
            }
        }
        return checksum
    }

    /**
     * Base conversion for the data part. Without padding, the leftover bits must
     * be zero and shorter than one source group, exactly as BIP 173 requires of
     * a witness program.
     */
    private fun convertBits(data: List<Int>, from: Int, to: Int, pad: Boolean): List<Int>? {
        var accumulator = 0
        var bits = 0
        val out = ArrayList<Int>((data.size * from) / to + 1)
        val maxValue = (1 shl to) - 1
        for (value in data) {
            if (value < 0 || value shr from != 0) return null
            accumulator = (accumulator shl from) or value
            bits += from
            while (bits >= to) {
                bits -= to
                out.add((accumulator shr bits) and maxValue)
            }
        }
        if (pad) {
            if (bits > 0) out.add((accumulator shl (to - bits)) and maxValue)
        } else if (bits >= from || ((accumulator shl (to - bits)) and maxValue) != 0) {
            return null
        }
        return out
    }

    // --- Base58Check --------------------------------------------------------

    /**
     * P2PKH (OP_DUP OP_HASH160 <20> OP_EQUALVERIFY OP_CHECKSIG) and P2SH
     * (OP_HASH160 <20> OP_EQUAL), from the version byte of a Base58Check
     * address. The version decides the network: 0x00/0x05 on mainnet and
     * 0x6f/0xc4 on the test networks.
     */
    private fun base58Script(address: String, network: BitcoinNetwork): String? {
        val payload = AddressCodec.base58CheckPayload(address) ?: return null
        if (payload.size != 21) return null
        val version = payload[0].toInt() and 0xFF
        val hash = payload.copyOfRange(1, 21)
        val expectedP2pkh = if (network == BitcoinNetwork.MAINNET) 0x00 else 0x6f
        val expectedP2sh = if (network == BitcoinNetwork.MAINNET) 0x05 else 0xc4
        val hex = hash.joinToString("") { byte ->
            val value = byte.toInt() and 0xFF
            String(charArrayOf(HEX[value ushr 4], HEX[value and 0x0F]))
        }
        return when (version) {
            expectedP2pkh -> "76a914${hex}88ac"
            expectedP2sh -> "a914${hex}87"
            else -> null
        }
    }
}
