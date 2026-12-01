package com.corejbh.pocketcore.electrum

import org.json.JSONArray
import org.json.JSONObject

/**
 * One wallet this server answers for, as the user registered it.
 *
 * What is stored is the *public* half only: whatever the user pasted (an
 * `xpub`/`ypub`/`zpub` or a full descriptor) and the descriptors the node
 * normalised it into - one per branch, each with the checksum the node computed.
 * There is no key here and none can be added: the registration path runs the
 * same [com.corejbh.pocketcore.core.Descriptors] parser the watch-only scan uses,
 * which refuses anything that carries a private key before a byte reaches the
 * node.
 *
 * [descriptors] is empty until the node has been asked to read the input: a
 * wallet can be registered while the node is stopped, and the screen says it is
 * waiting. The first time the node is running, the descriptor is normalised,
 * split into its branches, and written back here.
 */
data class ElectrumWallet(
    val id: String,
    val label: String,
    val input: String,
    /** Name of the network the wallet was registered on (BitcoinNetwork.name). */
    val network: String,
    val descriptors: List<String>,
    val addedAt: Long
) {

    /** True when the node has read this wallet and its addresses can be derived. */
    val ready: Boolean get() = descriptors.isNotEmpty()

    /** A one-line form for the screen: the script type and the key's tail. */
    fun shortForm(): String {
        val first = descriptors.firstOrNull() ?: return "waiting for the node"
        return ElectrumWallets.shortForm(first)
    }
}

/**
 * Reading, writing and shaping of the wallet list.
 *
 * The list is stored as one JSON string so that a change to a single wallet is
 * a single write; it goes through the same sealed [com.corejbh.pocketcore.core.SecretStore]
 * as the watch-only descriptor, because a descriptor is the address set of
 * somebody's wallet and a preference file is not the place for it.
 *
 * Nothing here talks to the node. The descriptor work that *does* - normalising,
 * adding the checksum a change branch needs, deriving addresses - is done by the
 * runtime when it has an RPC client, and the results come back through
 * [withDescriptors].
 */
object ElectrumWallets {

    /** A phone is not a block explorer: this many wallets is plenty, and it bounds memory. */
    const val MAX_WALLETS = 12

    fun decode(raw: String?): List<ElectrumWallet> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<ElectrumWallet>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id", "")
            if (id.isBlank()) continue
            val descriptors = ArrayList<String>()
            val list = item.optJSONArray("descriptors")
            if (list != null) {
                for (position in 0 until list.length()) {
                    list.optString(position, "").takeIf { it.isNotBlank() }?.let { descriptors.add(it) }
                }
            }
            out.add(
                ElectrumWallet(
                    id = id,
                    label = item.optString("label", "Wallet"),
                    input = item.optString("input", ""),
                    network = item.optString("network", "MAINNET"),
                    descriptors = descriptors,
                    addedAt = item.optLong("addedAt", 0L)
                )
            )
        }
        return out.take(MAX_WALLETS)
    }

    fun encode(wallets: List<ElectrumWallet>): String {
        val array = JSONArray()
        for (wallet in wallets) {
            val descriptors = JSONArray()
            wallet.descriptors.forEach { descriptors.put(it) }
            array.put(
                JSONObject()
                    .put("id", wallet.id)
                    .put("label", wallet.label)
                    .put("input", wallet.input)
                    .put("network", wallet.network)
                    .put("descriptors", descriptors)
                    .put("addedAt", wallet.addedAt)
            )
        }
        return array.toString()
    }

    fun withDescriptors(wallet: ElectrumWallet, descriptors: List<String>): ElectrumWallet =
        wallet.copy(descriptors = descriptors)

    /**
     * The change-branch descriptor for a single-path receive descriptor, or null
     * when there is nothing to change.
     *
     * A wallet that connects with an `xpub` derives two branches: index 0 for
     * the addresses it hands out and index 1 for the ones it pays change to. A
     * bare key pasted into this app becomes the receive branch with the wildcard
     * at index 0 (see
     * [com.corejbh.pocketcore.core.Descriptors]), and Core's own
     * `multipath_expansion` covers the `<0;1>` form - this covers the ordinary
     * case in between, so a wallet's change addresses are indexed too. Without
     * it a spend would look like a loss until the change output were confirmed
     * and the wallet asked about it.
     *
     * The checksum is dropped before the edit and must be recomputed by the
     * caller (`getdescriptorinfo`), because a checksum over different text is
     * not a checksum.
     */
    fun changeBranch(descriptor: String): String? {
        val body = descriptor.substringBefore('#')
        val marker = "/0/*"
        val at = body.lastIndexOf(marker)
        if (at < 0) return null
        // The marker sits inside the descriptor's function in the usual form
        // (wpkh(.../0/*)), so the text after it must be empty or just the
        // closing parenthesis - anything else is a different path, not the
        // receive branch.
        val after = body.substring(at + marker.length)
        if (after.any { it != ')' }) return null
        return body.substring(0, at) + "/1/*" + after
    }

    /** "wpkh(xpub.../0)" with its wildcard, for the screen: script type and key tail. */
    fun shortForm(descriptor: String): String {
        val body = descriptor.substringBefore('#')
        val type = body.substringBefore('(').ifBlank { "descriptor" }
        val tail = keyPart(body).takeLast(8)
        val branch = when {
            body.contains("<0;1>") -> "0/1"
            body.contains("/1/*") -> "1"
            body.contains("/0/*") -> "0"
            else -> "-"
        }
        return if (tail.isEmpty()) type else "$type ...$tail ($branch)"
    }

    /**
     * The extended key inside a descriptor function, without its origin and its
     * derivation path.
     *
     * The origin (`[fingerprint/84h/1h/0h]`) is full of slashes, so the path is
     * only looked for after the last bracket: taking the last eight characters of
     * the whole function would name the wildcard instead of the key.
     */
    private fun keyPart(body: String): String {
        val inside = body.substringAfter('(', "")
        if (inside.isEmpty()) return ""
        val originEnd = inside.indexOf(']')
        val searchFrom = if (originEnd >= 0) originEnd + 1 else 0
        val pathStart = inside.indexOf('/', searchFrom)
        return if (pathStart >= 0) inside.substring(0, pathStart) else inside.substringBefore(')')
    }

    /**
     * A label for a wallet the user did not name: the script type of the first
     * descriptor and the tail of the key that identifies it, which is what makes
     * two wallets distinguishable in a list of otherwise identical rows.
     */
    fun defaultLabel(input: String, descriptors: List<String>): String {
        val first = descriptors.firstOrNull()?.let { shortForm(it) }
        if (first != null) return first
        val trimmed = input.trim()
        return if (trimmed.length > 12) "Wallet ${trimmed.takeLast(6)}" else "Wallet"
    }
}
