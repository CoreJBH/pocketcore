package com.corejbh.pocketcore.electrum

import android.content.Context
import android.util.Log
import com.corejbh.pocketcore.core.BitcoinNetwork
import com.corejbh.pocketcore.core.Descriptors
import com.corejbh.pocketcore.core.NodeController
import com.corejbh.pocketcore.core.NodeSettingsState
import com.corejbh.pocketcore.core.NodeStatus
import com.corejbh.pocketcore.core.NodeUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Where the local Electrum server stands, as the card draws it. */
enum class ElectrumPhase {
    /** The switch is off. */
    OFF,

    /** On, but the node is not serving yet (stopped, starting or still syncing). */
    WAITING_NODE,

    /** Reading descriptors, deriving addresses and walking the UTXO set. */
    SCANNING,

    /** Listening, and following the chain. */
    RUNNING,

    /** Something went wrong and the server is not listening. */
    ERROR
}

/** One registered wallet as the card shows it. */
data class ElectrumWalletView(
    val id: String,
    val label: String,
    val shortForm: String,
    val ready: Boolean,
    val satoshis: Long,
    val utxoCount: Int,
    val error: String?
)

/** Everything the Electrum card draws. */
data class ElectrumState(
    val enabled: Boolean = false,
    val phase: ElectrumPhase = ElectrumPhase.OFF,
    /** "127.0.0.1:50001" while listening, empty otherwise. */
    val address: String = "",
    val port: Int = 0,
    val detail: String? = null,
    val error: String? = null,
    val progress: Double = 0.0,
    val scanHeight: Long = 0,
    val tipHeight: Long = 0,
    val wallets: List<ElectrumWalletView> = emptyList(),
    val utxoCount: Int = 0,
    val satoshis: Long = 0,
    val mempoolCount: Int = 0,
    val clients: Int = 0,
    val note: String? = null,
    val busy: Boolean = false,
    val message: String? = null
) {
    val running: Boolean get() = phase == ElectrumPhase.RUNNING
    val listening: Boolean get() = port > 0
}

/**
 * Owner of the local Electrum server: the switch, the wallet list, the scan and
 * the block and mempool following.
 *
 * It hangs off [NodeController]'s published state rather than being called by
 * the screens: the server has to start when the node becomes usable and stop the
 * moment it is not, whether the user is looking at the app or the foreground
 * service is the only thing alive. That also means a wallet that connects finds
 * the same index whether it arrived during a session or after the process was
 * recreated.
 *
 * Three rules shape the lifecycle:
 *
 *  - **The server never outlives the node.** A stopped node, a restart, a change
 *    of network: the listening socket is closed and the index is dropped. An
 *    Electrum server answering from a daemon that is gone would report balances
 *    that nothing backs.
 *  - **The port is released, not just quiet.** [ElectrumServer.stop] closes the
 *    listening socket and every client socket, so the next start can take
 *    `127.0.0.1:50001` back - or complete the fallback to the next free port if
 *    something else holds it.
 *  - **A scan is never aimed at a node this app cannot prove is its own.** The
 *    chainstate walk goes through the same sensitive gate the SETTINGS scan
 *    uses, so the credentials and the request are only ever sent to the daemon
 *    this app started on a port it verified.
 */
object ElectrumController {

    private const val TAG = "PocketCore"

    /** How often the mempool and the tip are looked at while the server runs. */
    private const val POLL_INTERVAL_MS = 8_000L

    /** How long to wait for the node's settings before reading the wallet list. */
    private const val SETTINGS_WAIT_MS = 20_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(ElectrumState())
    val state: StateFlow<ElectrumState> = _state.asStateFlow()

    private lateinit var appContext: Context

    @Volatile private var attached = false

    /** The registered wallets, in the order the user added them. */
    @Volatile private var wallets: List<ElectrumWallet> = emptyList()

    /** Why the node refused a wallet's descriptor, by wallet id. */
    @Volatile private var walletErrors: Map<String, String> = emptyMap()

    private val index = ElectrumIndex()
    private val runtime = ElectrumRuntime(
        index = index,
        rpcProvider = { NodeController.client() },
        networkProvider = { NodeController.settings.state.value.network }
    )
    private val protocol = ElectrumProtocol(runtime)

    /**
     * The index the local servers answer from.
     *
     * The Esplora server ([com.corejbh.pocketcore.esplora.EsploraController]) is
     * a second front on this one session: it reads the same [ElectrumIndex], so
     * the UTXO scan, the block following and the mempool pass happen once for
     * both protocols. Handing out the object rather than a copy is deliberate -
     * a copy would have to be filled by a second scan, and Bitcoin Core refuses
     * two `scantxoutset` walks at the same time.
     */
    internal fun sharedIndex(): ElectrumIndex = index

    @Volatile private var server: ElectrumServer? = null
    private var sessionJob: Job? = null

    /**
     * Serialises the session decisions taken from a state emission.
     *
     * The node's state and its settings both feed [onNodeState], and they run on
     * their own coroutines: a start emitted by one can reach the middle of a
     * stop taken by the other, and two `scantxoutset` walks cannot be asked of
     * the node at once. The lock makes each decision see a finished one before
     * it.
     */
    private val lifecycle = Mutex()

    /**
     * Serialises the listener itself, separately from [lifecycle].
     *
     * [ensureServer] is called from two places - the state handler and the
     * running session - and binding tries ports until one is free, so two binds
     * interleaved would both pass the "no listener" check and the second would
     * replace [server], leaving the first socket listening with nothing holding
     * it. Kept apart from [lifecycle] because the session calls it without
     * holding that lock, and a single lock taken by both would deadlock.
     */
    private val listener = Mutex()

    /** The RPC port and network the current session was built for. */
    private var sessionKey: String? = null

    /** Identifies the descriptor set the running index was built for. */
    @Volatile private var sessionFingerprint: String = ""

    /**
     * When a build that ended in an error may be tried again by itself.
     *
     * It counts failures from every way a session can fail, not only from an
     * exception: a UTXO scan that reports an error and a listener that finds no
     * free port both leave the session in ERROR without throwing, and both used
     * to be retried on the next state emission - twice a second, each attempt a
     * full scan of the chainstate.
     */
    private val retry = RetryPolicy()

    /** Called from [NodeController.init], on the main thread but doing nothing there. */
    fun attach(context: Context) {
        if (attached) return
        attached = true
        appContext = context.applicationContext
        scope.launch { loadWallets() }
        // Two sources: the node's own state (a start, a stop, a sync finishing)
        // and the settings (the switch itself, which the node state does not
        // carry on its own). Either one can be the reason the server should be
        // listening or should not.
        scope.launch { NodeController.state.collect { nodeState -> onNodeState(nodeState) } }
        scope.launch {
            val settings = runCatching { NodeController.settings }.getOrNull() ?: return@launch
            settings.state.collect { onNodeState(NodeController.state.value) }
        }
    }

    // --- User actions ------------------------------------------------------

    fun setEnabled(enabled: Boolean) {
        scope.launch {
            NodeController.settings.setElectrumEnabled(enabled)
            _state.update { it.copy(enabled = enabled, message = if (enabled) "Electrum server on" else "Electrum server off") }
        }
    }

    /**
     * Registers a wallet from what the user pasted.
     *
     * The input is parsed here with the same [Descriptors] gate the watch-only
     * scan uses, so a private key is refused before it is stored. The node reads
     * the descriptor when the server next builds its index; until then the card
     * says the wallet is waiting.
     */
    fun addWallet(input: String): Boolean {
        val text = input.trim()
        if (text.isEmpty()) {
            _state.update { it.copy(message = "Paste an xpub, ypub, zpub or a full descriptor first.") }
            return false
        }
        when (val parsed = Descriptors.parse(text)) {
            is Descriptors.Parsed.Invalid -> {
                _state.update { it.copy(message = parsed.reason) }
                return false
            }
            is Descriptors.Parsed.Valid -> Unit
        }
        scope.launch {
            if (wallets.size >= ElectrumWallets.MAX_WALLETS) {
                _state.update {
                    it.copy(message = "Up to ${ElectrumWallets.MAX_WALLETS} wallets can be served. Remove one first.")
                }
                return@launch
            }
            val network = NodeController.settings.state.value.network
            val duplicate = wallets.firstOrNull { it.input.equals(text, ignoreCase = true) }
            if (duplicate != null) {
                _state.update { it.copy(message = "That wallet is already registered.") }
                return@launch
            }
            val wallet = ElectrumWallet(
                id = UUID.randomUUID().toString(),
                label = ElectrumWallets.defaultLabel(text, emptyList()),
                input = text,
                network = network.name,
                descriptors = emptyList(),
                addedAt = System.currentTimeMillis()
            )
            wallets = wallets + wallet
            persistWallets()
            // A new wallet is a new build, so a count of failures from the old one
            // no longer describes it.
            retry.recordSuccess()
            publish()
            _state.update { it.copy(message = "Wallet registered") }
            // A running session has to pick the new wallet up: its addresses have
            // not been derived and its coins are not in the index yet.
            if (sessionJob?.isActive == true) restartSession("Reading the new wallet")
        }
        return true
    }

    fun removeWallet(id: String) {
        scope.launch {
            val before = wallets.size
            wallets = wallets.filterNot { it.id == id }
            if (wallets.size == before) return@launch
            walletErrors = walletErrors - id
            persistWallets()
            retry.recordSuccess()
            // The removed wallet's scripts are no longer watched: its coins and
            // its history leave the index with it, so a balance cannot outlive
            // the row that showed it.
            runtime.refreshOwners(wallets)
            index.pruneUnowned()
            publish()
            _state.update { it.copy(message = "Wallet removed") }
        }
    }

    /** Runs the whole build again: descriptors, addresses, scan. */
    fun rescan() {
        scope.launch {
            retry.recordSuccess()
            if (sessionJob?.isActive == true) {
                restartSession("Scanning again")
            } else {
                _state.update { it.copy(message = "Start the node first") }
            }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    // --- Node state --------------------------------------------------------

    private suspend fun onNodeState(nodeState: NodeUiState) {
        lifecycle.withLock { applyNodeState(nodeState) }
    }

    private suspend fun applyNodeState(nodeState: NodeUiState) {
        val settings = runCatching { NodeController.settings.state.value }.getOrNull() ?: NodeSettingsState()
        // Two switches sit on this one session. The Electrum listener answers an
        // Electrum client; the Esplora listener (owned by EsploraController)
        // answers HTTP. Both read the index this class builds, so the session is
        // built while either is on - and torn down only when neither is.
        val electrumEnabled = settings.electrumEnabled
        val serving = electrumEnabled || settings.esploraEnabled
        if (!serving) {
            stopSession()
            _state.update {
                it.copy(
                    enabled = false,
                    phase = ElectrumPhase.OFF,
                    address = "",
                    port = 0,
                    detail = null,
                    error = null,
                    progress = 0.0,
                    satoshis = 0,
                    utxoCount = 0,
                    clients = 0
                )
            }
            return
        }
        _state.update { it.copy(enabled = electrumEnabled) }
        val problem = when {
            nodeState.status != NodeStatus.RUNNING -> "Waiting for the node"
            nodeState.blockchain?.initialBlockDownload == true -> "Waiting for the node to finish syncing"
            else -> null
        }
        if (problem != null) {
            stopSession()
            _state.update {
                it.copy(
                    phase = ElectrumPhase.WAITING_NODE,
                    address = "",
                    port = 0,
                    detail = problem,
                    progress = 0.0,
                    clients = 0
                )
            }
            return
        }
        val key = "${nodeState.effectiveRpcPort}/${settings.network.name}"
        if (sessionJob?.isActive == true) {
            if (sessionKey != key) {
                // A different port or another chain: the old session's client and
                // index describe a node that is gone.
                stopSession()
            } else {
                // The session keeps running for whichever server is on; only the
                // Electrum listener follows its own switch.
                if (electrumEnabled) {
                    // A listener that could not bind is a failure like any other:
                    // it waits for the backoff instead of being retried on every
                    // state emission.
                    if (_state.value.phase != ElectrumPhase.ERROR || retry.allowed()) ensureServer()
                } else {
                    stopListener()
                    publish()
                }
                return
            }
        }
        if (_state.value.phase == ElectrumPhase.ERROR && !retryAllowed()) return
        startSession(key, settings.network)
    }

    /**
     * Whether a session that ended in an error may be tried again by itself.
     *
     * Every state emission - twice a second while the node runs - would otherwise
     * start another build, and a build that fails the same way (a descriptor the
     * node will not read, a scan that cannot run, a port that cannot be bound)
     * would become a loop that holds the node and burns battery. [RetryPolicy]
     * decides; RESCAN and a change to the wallet list clear the count.
     */
    private fun retryAllowed(): Boolean = retry.allowed()

    // --- Session -----------------------------------------------------------

    private fun startSession(key: String, network: BitcoinNetwork) {
        sessionJob?.cancel()
        sessionKey = key
        if (_state.value.phase != ElectrumPhase.ERROR) retry.recordSuccess()
        sessionJob = scope.launch {
            try {
                runSession(network)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Electrum session ended: ${error.message}")
                retry.recordFailure()
                _state.update {
                    it.copy(
                        phase = ElectrumPhase.ERROR,
                        error = error.message ?: "The Electrum server stopped.",
                        progress = 0.0
                    )
                }
            }
        }
    }

    private suspend fun restartSession(detail: String) {
        lifecycle.withLock {
            val key = sessionKey
            val network = NodeController.settings.state.value.network
            _state.update { it.copy(detail = detail) }
            if (key == null) return@withLock
            startSession(key, network)
        }
    }

    /** Closes the listener and drops the session; the wallets stay registered. */
    private suspend fun stopSession() {
        sessionJob?.cancel()
        sessionJob = null
        sessionKey = null
        stopListener()
        index.clearBalances()
    }

    /** Closes the TCP listener under [listener], so a bind cannot race it. */
    private suspend fun stopListener() {
        listener.withLock {
            server?.stop()
            server = null
        }
    }

    /**
     * The build and the tracking loop.
     *
     * Listening comes before scanning: a wallet that connects while the UTXO walk
     * is running gets its handshake, its headers and an empty history, and is
     * notified when the scan lands - which is a better experience than a
     * connection refused until a walk that can take minutes finishes.
     */
    private suspend fun runSession(network: BitcoinNetwork) {
        _state.update {
            it.copy(
                phase = ElectrumPhase.SCANNING,
                detail = "Reading wallet descriptors",
                progress = 0.0,
                error = null,
                note = null
            )
        }
        runtime.resetMempoolScan()
        index.clearBalances()
        // The index is worth building even with the Electrum listener off: the
        // Esplora server answers from it too. Only the listener that belongs to
        // this switch is opened here.
        if (electrumSwitchOn()) {
            ensureServer()
            if ((server?.port ?: 0) == 0) return
        }

        val prepared = runtime.prepare(wallets)
        walletErrors = prepared.filter { it.error != null }.associate { it.wallet.id to it.error!! }
        val updated = prepared.map { it.wallet }
        if (updated != wallets) {
            wallets = updated
            persistWallets()
        }
        val paths = prepared.flatMap { it.paths }
        runtime.derive(paths, network)
        sessionFingerprint = fingerprint(paths)
        publish()

        if (paths.isEmpty()) {
            retry.recordSuccess()
            _state.update {
                it.copy(
                    phase = ElectrumPhase.RUNNING,
                    detail = "No wallets registered",
                    note = "Add an xpub or descriptor to serve it to a wallet app.",
                    progress = 0.0
                )
            }
            trackLoop()
            return
        }

        // A saved index that still describes this chain spares the walk: the
        // blocks mined since it was written are read in a second or two, while
        // the scan is minutes of the node's time and the phone's battery.
        if (restoreIndex(network, sessionFingerprint)) {
            retry.recordSuccess()
            val tip = index.tip().first
            _state.update {
                it.copy(
                    phase = ElectrumPhase.RUNNING,
                    detail = "Restored the saved index at block $tip",
                    progress = 1.0,
                    scanHeight = index.scanHeight()
                )
            }
            val all = index.allScripthashes()
            server?.notifyScripthashes(all)
            publish()
            trackLoop()
            return
        }

        _state.update { it.copy(detail = "Scanning the UTXO set", progress = 0.0) }
        val open = NodeController.openSensitiveRpc()
        val call = open.call
        if (call == null) {
            _state.update {
                it.copy(phase = ElectrumPhase.WAITING_NODE, detail = open.refusal, error = null)
            }
            return
        }
        val outcome = runtime.scan(call.client, paths) { fraction ->
            _state.update { it.copy(progress = fraction) }
        }
        if (outcome.error != null) {
            // A scan that reports a failure is the most expensive way to fail:
            // count it, so the next attempt waits instead of walking the chain
            // state again on the following state emission.
            retry.recordFailure()
            _state.update { it.copy(phase = ElectrumPhase.ERROR, error = outcome.error, progress = 0.0) }
            return
        }
        val problem = NodeController.sensitiveReplyProblem(call)
        if (problem != null) {
            _state.update {
                it.copy(
                    phase = ElectrumPhase.WAITING_NODE,
                    detail = "The node changed while the scan ran: $problem",
                    progress = 0.0
                )
            }
            return
        }
        saveIndex(network, sessionFingerprint)
        // Everything the wallets were told before the scan is now stale: some of
        // it is the balance they are waiting for.
        val all = index.allScripthashes()
        server?.notifyScripthashes(all)
        server?.notifyHeaders()
        retry.recordSuccess()
        _state.update {
            it.copy(
                phase = ElectrumPhase.RUNNING,
                detail = null,
                progress = 1.0,
                scanHeight = outcome.height
            )
        }
        publish()
        trackLoop()
    }

    /** Follows new blocks and the mempool while the node keeps serving. */
    private suspend fun trackLoop() {
        while (scope.isActive && sessionJob?.isActive == true) {
            val nodeState = NodeController.state.value
            if (nodeState.status != NodeStatus.RUNNING) return
            val client = NodeController.client()
            if (client == null) {
                delay(POLL_INTERVAL_MS)
                continue
            }
            val tip = nodeState.blockchain?.blocks ?: 0L
            var height = index.tip().first
            if (tip > height) {
                while (height < tip) {
                    val follow = runtime.followBlocks(client, height + 1, tip)
                    if (follow.processed == 0) break
                    height = follow.nextHeight - 1
                    if (follow.changed.isNotEmpty()) server?.notifyScripthashes(follow.changed)
                    if (!scope.isActive) return
                    delay(40)
                }
                server?.notifyHeaders()
                saveIndex(nodeState.config.network, sessionFingerprint)
            }
            val changed = runtime.syncMempool(client)
            if (changed.isNotEmpty()) server?.notifyScripthashes(changed)
            runtime.note?.let { note -> _state.update { it.copy(note = note) } }
            publish()
            delay(POLL_INTERVAL_MS)
        }
    }

    /** The Electrum switch on its own, which decides whether the TCP listener opens. */
    private fun electrumSwitchOn(): Boolean =
        runCatching { NodeController.settings.state.value.electrumEnabled }.getOrDefault(false)

    /** Binds the listener once per session, keeping the port the wallet was told. */
    private suspend fun ensureServer() {
        listener.withLock {
            val existing = server
            if (existing != null && existing.port > 0) return
            val candidate = ElectrumServer(protocol) { count ->
                _state.update { it.copy(clients = count) }
            }
            val port = try {
                candidate.start()
            } catch (error: Exception) {
                // No free port is a failure of this build, not a permanent state: the
                // count is what keeps the next state emission from trying to bind
                // again immediately.
                retry.recordFailure()
                _state.update {
                    it.copy(
                        phase = ElectrumPhase.ERROR,
                        error = "No free port was found for the Electrum server: ${error.message}"
                    )
                }
                return
            }
            server = candidate
            _state.update {
                it.copy(
                    address = "${ElectrumServer.LOOPBACK}:$port",
                    port = port,
                    error = if (it.error?.startsWith("No free port") == true) null else it.error
                )
            }
        }
    }

    // --- Saved index -------------------------------------------------------

    /**
     * A short fingerprint of the descriptors the session watches.
     *
     * The saved index is only usable for the wallets it was built for: adding or
     * removing one changes which scripts exist, and a restored state that still
     * held the old set would answer for a wallet that is gone (or keep a balance
     * that belongs to nobody). The fingerprint is over the sorted descriptor
     * text, so it changes with either.
     */
    private fun fingerprint(paths: List<ElectrumRuntime.DescriptorPath>): String {
        val text = paths.map { it.descriptor }.sorted().joinToString("\n")
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun indexFile(network: BitcoinNetwork): File =
        File(File(appContext.filesDir, "electrum"), "index-${network.name.lowercase()}.json")

    private fun saveIndex(network: BitcoinNetwork, fingerprint: String) {
        if (fingerprint.isEmpty()) return
        runCatching {
            val file = indexFile(network)
            file.parentFile?.mkdirs()
            val payload = index.exportState()
                .put("network", network.name)
                .put("descriptors", fingerprint)
            file.writeText(payload.toString())
        }
    }

    /**
     * Restores the saved index when it still fits this chain and these wallets.
     *
     * The block the copy ends at has to still be the block the node has at that
     * height: a reorganisation, a switch of network or a node that was reset all
     * make the copy a description of a chain that is not there any more, and the
     * answer to that is a scan, not a guess.
     */
    private suspend fun restoreIndex(network: BitcoinNetwork, fingerprint: String): Boolean {
        if (fingerprint.isEmpty()) return false
        val file = indexFile(network)
        if (!file.isFile) return false
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return false
        if (json.optString("network") != network.name) return false
        if (json.optString("descriptors") != fingerprint) return false
        val loaded = runCatching { index.importState(json) }.getOrDefault(false)
        if (!loaded) return false
        val (height, hash) = index.tip()
        if (height <= 0L || hash.isEmpty()) return false
        val client = NodeController.client() ?: return false
        val onChain = runCatching { client.blockHash(height) }.getOrNull()
        if (onChain != hash) {
            index.clearBalances()
            return false
        }
        return true
    }

    // --- Persistence and publishing ---------------------------------------

    private suspend fun loadWallets() {
        val settings = runCatching { NodeController.settings }.getOrNull() ?: return
        var waited = 0L
        while (!settings.loaded && waited < SETTINGS_WAIT_MS) {
            delay(100)
            waited += 100
        }
        wallets = ElectrumWallets.decode(settings.state.value.electrumWallets)
        _state.update { it.copy(enabled = settings.state.value.electrumEnabled) }
        publish()
    }

    private suspend fun persistWallets() {
        runCatching { NodeController.settings.setElectrumWallets(ElectrumWallets.encode(wallets)) }
    }

    /** Republishes the card from the index, the wallets and the server. */
    private fun publish() {
        val summary = index.summary()
        val totals = index.walletTotals()
        val port = server?.port ?: 0
        val views = wallets.map { wallet ->
            val total = totals[wallet.id]
            ElectrumWalletView(
                id = wallet.id,
                label = wallet.label,
                shortForm = wallet.shortForm(),
                ready = wallet.ready,
                satoshis = total?.satoshis ?: 0L,
                utxoCount = total?.utxoCount ?: 0,
                error = walletErrors[wallet.id]
            )
        }
        _state.update { current ->
            current.copy(
                wallets = views,
                utxoCount = summary.utxoCount,
                satoshis = summary.satoshis,
                mempoolCount = summary.mempoolCount,
                tipHeight = summary.tipHeight,
                scanHeight = summary.scanHeight,
                address = if (port > 0) "${ElectrumServer.LOOPBACK}:$port" else "",
                port = port,
                clients = server?.connectionCount ?: current.clients
            )
        }
    }
}
