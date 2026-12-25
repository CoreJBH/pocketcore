package com.corejbh.pocketcore.esplora

import android.content.Context
import android.util.Log
import com.corejbh.pocketcore.core.BitcoinNetwork
import com.corejbh.pocketcore.core.ListenerSlot
import com.corejbh.pocketcore.core.NodeController
import com.corejbh.pocketcore.core.NodeSettingsState
import com.corejbh.pocketcore.electrum.ElectrumController
import com.corejbh.pocketcore.electrum.ElectrumIndexStore
import com.corejbh.pocketcore.electrum.ElectrumPhase
import com.corejbh.pocketcore.electrum.ElectrumState
import com.corejbh.pocketcore.electrum.KeystoreIndexSealer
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
import java.io.File

/** Where the Esplora server stands, as its card draws it. */
enum class EsploraPhase {
    /** The switch is off. */
    OFF,

    /** On, but the wallet session behind it is not serving yet. */
    WAITING_NODE,

    /** The UTXO scan that fills the wallet index is running. */
    SCANNING,

    /** Listening on loopback. */
    RUNNING,

    /** Something went wrong and the server is not listening. */
    ERROR
}

/** Everything the Esplora card draws. */
data class EsploraState(
    val enabled: Boolean = false,
    val phase: EsploraPhase = EsploraPhase.OFF,
    /** "http://127.0.0.1:3000" while listening, empty otherwise. */
    val url: String = "",
    val port: Int = 0,
    val detail: String? = null,
    val error: String? = null,
    val clients: Int = 0,
    val requests: Long = 0L,
    val tipHeight: Long = 0L,
    val message: String? = null
) {
    val listening: Boolean get() = port > 0
}

/**
 * Owner of the local Esplora server: its switch, its listener and its counters.
 *
 * The server itself is a second front on the wallet session [ElectrumController]
 * already runs. That is the whole reason this class is small: the UTXO scan, the
 * block following, the mempool pass and the saved index belong to one view of
 * one wallet, and running a second copy of them for a second protocol would mean
 * two `scantxoutset` walks of the same chainstate - which Bitcoin Core refuses to
 * do at the same time anyway ("Scan already in progress"). So the index is
 * shared, not rebuilt: whatever height the Electrum side has followed to, the
 * Esplora side answers from.
 *
 * The lifecycle follows from that:
 *
 *  - **The session runs while any local server is on.** [ElectrumController]
 *    keeps the wallet session alive when either switch is on, and this class
 *    only listens while that session can answer.
 *  - **This listener follows its own switch.** Turning Esplora off closes the
 *    HTTP socket and leaves the Electrum session alone; turning the node off
 *    closes both, because neither can answer from a daemon that is gone.
 *  - **The port is released, not just quiet.** [EsploraServer.stop] closes the
 *    listening socket and every client socket, so the next start can take
 *    `127.0.0.1:3000` back - or complete the fallback to the next free port.
 */
object EsploraController {

    private const val TAG = "PocketCore"

    /** How often the card's counters are refreshed while the server listens. */
    private const val STATUS_INTERVAL_MS = 2_000L

    /** How many of those pass between two saves of [chainWatch]. */
    private const val SAVE_EVERY_TICKS = 15

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(EsploraState())
    val state: StateFlow<EsploraState> = _state.asStateFlow()

    @Volatile private var attached = false

    /** What the server learned about outputs of no watched wallet; see [EsploraChainWatch]. */
    private val chainWatch = EsploraChainWatch()

    /**
     * Where [chainWatch] is kept between runs, sealed like the wallet index: the
     * outputs a wallet asks about are its channels.
     */
    private var watchStore: ElectrumIndexStore? = null
    private var watchNetwork: BitcoinNetwork? = null
    private var savedWatchRevision = -1L

    /** Answers from the wallet session's index; one instance, so caches are shared. */
    private val runtime = EsploraRuntime(
        index = ElectrumController.sharedIndex(),
        rpcProvider = { NodeController.client() },
        networkProvider = { NodeController.settings.state.value.network },
        watch = chainWatch
    )

    /** The HTTP listener; [ListenerSlot] decides who opens it and keeps it. */
    private val listener = ListenerSlot<EsploraServer> { it.stop() }

    private val server: EsploraServer? get() = listener.current

    private var statusJob: Job? = null

    /**
     * Serialises the decisions about the listener, so a start and a stop taken
     * from two state emissions cannot interleave.
     *
     * Two state sources call in - the wallet session and the settings - and
     * either can emit while the other is halfway through its decision. The slot
     * makes the bind itself atomic; this lock keeps a whole decision (read the
     * phase, open or close, publish) from being split by the other one.
     */
    private val lifecycle = Mutex()

    /** Called from [NodeController.init], after the Electrum controller is attached. */
    fun attach(context: Context) {
        if (attached) return
        attached = true
        watchStore = ElectrumIndexStore(File(context.applicationContext.filesDir, "esplora"), KeystoreIndexSealer())
        scope.launch { ElectrumController.state.collect { onWalletState(it) } }
        scope.launch {
            val settings = runCatching { NodeController.settings }.getOrNull() ?: return@launch
            settings.state.collect { onWalletState(ElectrumController.state.value) }
        }
        statusJob = scope.launch { statusLoop() }
    }

    // --- User actions ------------------------------------------------------

    fun setEnabled(enabled: Boolean) {
        scope.launch {
            NodeController.settings.setEsploraEnabled(enabled)
            _state.update {
                it.copy(enabled = enabled, message = if (enabled) "Esplora server on" else "Esplora server off")
            }
        }
    }

    /** Tries to listen again after an error (a port that could not be bound). */
    fun retry() {
        _state.update { it.copy(error = null, message = "Starting the Esplora server") }
        scope.launch { onWalletState(ElectrumController.state.value) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    // --- Lifecycle ---------------------------------------------------------

    private suspend fun onWalletState(electrum: ElectrumState) {
        lifecycle.withLock { applyWalletState(electrum) }
    }

    private suspend fun applyWalletState(electrum: ElectrumState) {
        val settings = runCatching { NodeController.settings.state.value }.getOrNull() ?: NodeSettingsState()
        val enabled = settings.esploraEnabled
        if (!enabled) {
            stopServer()
            _state.update {
                it.copy(
                    enabled = false,
                    phase = EsploraPhase.OFF,
                    url = "",
                    port = 0,
                    detail = null,
                    error = null,
                    clients = 0,
                    requests = 0L,
                    tipHeight = 0L
                )
            }
            return
        }
        _state.update { it.copy(enabled = true) }
        when (electrum.phase) {
            ElectrumPhase.RUNNING -> {
                startServer(electrum.tipHeight)
                return
            }
            ElectrumPhase.SCANNING -> {
                // Listening before the scan finishes is deliberate, exactly as the
                // Electrum listener does it: a wallet that connects now gets the
                // chain endpoints at once and a 503 naming the scan for the
                // wallet answers, instead of a refused connection.
                startServer(electrum.tipHeight)
                _state.update {
                    it.copy(
                        phase = EsploraPhase.SCANNING,
                        detail = electrum.detail ?: "Building the wallet index"
                    )
                }
            }
            ElectrumPhase.WAITING_NODE -> {
                stopServer()
                _state.update {
                    it.copy(
                        phase = EsploraPhase.WAITING_NODE,
                        url = "",
                        port = 0,
                        detail = electrum.detail ?: "Waiting for the node",
                        error = null
                    )
                }
            }
            ElectrumPhase.ERROR -> {
                stopServer()
                _state.update {
                    it.copy(
                        phase = EsploraPhase.ERROR,
                        url = "",
                        port = 0,
                        error = electrum.error ?: "The wallet session behind this server stopped."
                    )
                }
            }
            ElectrumPhase.OFF -> {
                stopServer()
                _state.update {
                    it.copy(
                        phase = EsploraPhase.WAITING_NODE,
                        url = "",
                        port = 0,
                        detail = "Waiting for the wallet session"
                    )
                }
            }
        }
    }

    /**
     * Opens the listener once per session, keeping the port the wallet was told.
     *
     * Called on every state emission from the wallet session - twice a second
     * while the node runs - so a listener that is already open is only republished
     * to the card, and the only bind that can start is one taken while nothing is
     * listening. [ListenerSlot] makes a second concurrent start wait for the
     * first instead of binding a socket of its own, and it is the only place
     * that turns a failed bind into something the card can show: a start that
     * cannot find a free port in the window is an error with the reason, not a
     * server that silently does not exist.
     */
    private suspend fun startServer(tipHeight: Long) {
        openChainWatch()
        val open = listener.open {
            val candidate = EsploraServer(EsploraRouter(runtime)) { count ->
                _state.update { it.copy(clients = count) }
            }
            try {
                candidate.start()
            } catch (error: Exception) {
                Log.w(TAG, "Esplora listener did not start: ${error.message}")
                _state.update {
                    it.copy(
                        phase = EsploraPhase.ERROR,
                        url = "",
                        port = 0,
                        error = "No free port was found for the Esplora server: ${error.message ?: "bind failed"}"
                    )
                }
                return@open null
            }
            candidate
        } ?: return
        _state.update {
            it.copy(
                phase = EsploraPhase.RUNNING,
                url = url(open.port),
                port = open.port,
                clients = open.connectionCount,
                requests = open.requestCount,
                tipHeight = tipHeight,
                detail = null,
                error = null
            )
        }
    }

    private suspend fun stopServer() {
        listener.close()
        saveChainWatch()
    }

    /** Loads what was learned about this network's outputs, once per network. */
    private fun openChainWatch(): Unit = synchronized(chainWatch) {
        val network = NodeController.settings.state.value.network
        if (watchNetwork == network) return
        saveChainWatch()
        val saved = watchStore?.load(network)
        if (saved == null || !chainWatch.importState(saved)) chainWatch.clear()
        watchNetwork = network
        savedWatchRevision = chainWatch.revision()
    }

    private fun saveChainWatch(): Unit = synchronized(chainWatch) {
        val network = watchNetwork ?: return
        val revision = chainWatch.revision()
        if (revision == savedWatchRevision) return
        if (watchStore?.save(network, chainWatch.exportState()) == true) savedWatchRevision = revision
    }

    private fun url(port: Int): String = "http://${EsploraServer.LOOPBACK}:$port"

    /**
     * Keeps the card's counters moving while the server listens.
     *
     * A request count that never changes is the first thing a user checks when
     * wondering whether their wallet reached this node, and reading it from the
     * listener twice a second costs nothing.
     */
    private suspend fun statusLoop() {
        var ticks = 0
        while (scope.isActive) {
            delay(STATUS_INTERVAL_MS)
            val listener = server ?: continue
            if (++ticks % SAVE_EVERY_TICKS == 0) saveChainWatch()
            val electrum = ElectrumController.state.value
            _state.update {
                if (it.phase != EsploraPhase.RUNNING && it.phase != EsploraPhase.SCANNING) {
                    it
                } else {
                    it.copy(
                        requests = listener.requestCount,
                        clients = listener.connectionCount,
                        tipHeight = electrum.tipHeight
                    )
                }
            }
        }
    }
}
