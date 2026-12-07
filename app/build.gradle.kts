import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing is read from keystore/keystore.properties (never committed)
// or, for a CI checkout, from the environment. It is deliberately strict: a
// release artifact that cannot be signed fails the build instead of being
// written unsigned, and nothing falls back to the debug key - an APK signed
// with that key would install over nobody's app while looking like a release.
// Code checks (lint, unit tests) still run without any signing material.
val keystorePropertiesFile = rootProject.file("keystore/keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun signingValue(propertyKey: String, environmentKey: String): String? =
    keystoreProperties.getProperty(propertyKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(environmentKey)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "POCKETCORE_KEYSTORE_FILE")
val releaseStorePassword = signingValue("storePassword", "POCKETCORE_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "POCKETCORE_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "POCKETCORE_KEY_PASSWORD")

// A storeFile that is named but not on disk is a broken configuration, not a
// reason to continue without one.
val releaseKeystorePresent = releaseStoreFile?.let { rootProject.file(it).isFile } == true
val missingReleaseSigning = buildList {
    if (releaseStoreFile == null) add("storeFile (POCKETCORE_KEYSTORE_FILE)")
    if (releaseStorePassword == null) add("storePassword (POCKETCORE_KEYSTORE_PASSWORD)")
    if (releaseKeyAlias == null) add("keyAlias (POCKETCORE_KEY_ALIAS)")
    if (releaseKeyPassword == null) add("keyPassword (POCKETCORE_KEY_PASSWORD)")
    val allValuesGiven = releaseStoreFile != null && releaseStorePassword != null &&
        releaseKeyAlias != null && releaseKeyPassword != null
    if (allValuesGiven && !releaseKeystorePresent) {
        add("the keystore file at $releaseStoreFile")
    }
}
val hasReleaseKeystore = missingReleaseSigning.isEmpty()

// Tasks that write a release artifact, and therefore need the signature. Lint
// and unit tests are left out on purpose: they check code and sign nothing.
fun taskNeedsReleaseSignature(request: String): Boolean {
    val task = request.substringAfterLast(':').lowercase()
    val codeCheck = task.startsWith("lint") || task.startsWith("test") ||
        task.startsWith("connected") || task.startsWith("dependencies") ||
        task.startsWith("dependency") || task == "tasks" || task == "help"
    if (codeCheck) return false
    return task.contains("release") || task in setOf(
        "assemble", "bundle", "build", "install", "publish", "package", "sign"
    )
}

// A builder that signs the artifact with its own key - F-Droid builds
// assembleRelease in a checkout that has no keystore and signs the APK it gets
// with the F-Droid key - asks for an unsigned release artifact explicitly:
// -Ppocketcore.unsignedRelease=true. Nothing infers it, the default stays
// strict, and the debug key is still never used.
val unsignedReleaseRequested =
    providers.gradleProperty("pocketcore.unsignedRelease").orNull?.equals("true", ignoreCase = true) == true

if (!hasReleaseKeystore && !unsignedReleaseRequested &&
    gradle.startParameter.taskNames.any { taskNeedsReleaseSignature(it) }
) {
    throw GradleException(
        "Release signing is not configured (missing: ${missingReleaseSigning.joinToString(", ")}). " +
            "Put storeFile, storePassword, keyAlias and keyPassword in " +
            "keystore/keystore.properties, or set POCKETCORE_KEYSTORE_FILE, " +
            "POCKETCORE_KEYSTORE_PASSWORD, POCKETCORE_KEY_ALIAS and POCKETCORE_KEY_PASSWORD. " +
            "A release build is not produced unsigned, and never with the debug key; " +
            "a builder that signs the artifact with its own key passes " +
            "-Ppocketcore.unsignedRelease=true."
    )
}

// The bundled daemon's SHA-256, taken from the file this APK ships.
//
// The app executes the extracted copy from its native library directory, so the
// hash of what was built has to travel with the build: BitcoindNode hashes the
// extracted file against this value before it runs it (versionCode 12). The
// value is read here, from the same bytes the packaging step packs, so it cannot
// disagree with the APK; a packaging build without the daemon fails instead of
// producing an app that refuses to start.
//
// The requirement is on the tasks that package the app, not on every
// configuration: a source builder that deletes the binary and rebuilds it from
// source in a step of its own (F-Droid's rm: and build:) runs `gradle clean`
// before that step writes the file back.
fun taskNeedsBundledDaemon(request: String): Boolean {
    val task = request.substringAfterLast(':').lowercase()
    val codeCheck = task.startsWith("lint") || task.startsWith("test") ||
        task.startsWith("connected") || task.startsWith("dependencies") ||
        task.startsWith("dependency") || task.startsWith("clean") ||
        task == "tasks" || task == "help"
    if (codeCheck) return false
    return task.contains("assemble") || task.contains("bundle") ||
        task.contains("package") || task.contains("install") || task == "build"
}

val bitcoindBinary = file("src/main/jniLibs/arm64-v8a/libbitcoind.so")
if (gradle.startParameter.taskNames.any { taskNeedsBundledDaemon(it) }) {
    require(bitcoindBinary.isFile) {
        "Missing bundled daemon at ${bitcoindBinary.absolutePath}. " +
            "Run scripts/build-bitcoind-android.sh or restore app/src/main/jniLibs/arm64-v8a/libbitcoind.so."
    }
}

// The SHA-256 this repository expects the bundled daemon to have.
//
// Until versionCode 29 the hash was read from whatever file happened to be at
// that path and embedded in the APK, which made the runtime check circular: a
// build whose libbitcoind.so had been replaced hashed the replacement, recorded
// that hash, and shipped an app that happily verified - and executed - the
// replacement. The value below is pinned in the repository, so the two are
// compared instead: a packaging build whose daemon does not match fails here,
// before an APK exists. A builder that compiles the daemon from source (F-Droid)
// updates this line together with the binary it produces.
val pinnedBitcoindSha256 =
    "6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02"

val bitcoindSha256: String = if (bitcoindBinary.isFile) {
    MessageDigest.getInstance("SHA-256").digest(bitcoindBinary.readBytes())
        .joinToString("") { byte -> "%02x".format(byte) }
} else {
    ""
}

if (gradle.startParameter.taskNames.any { taskNeedsBundledDaemon(it) }) {
    require(bitcoindSha256 == pinnedBitcoindSha256) {
        "The bundled daemon at ${bitcoindBinary.absolutePath} has SHA-256 $bitcoindSha256, " +
            "not the pinned $pinnedBitcoindSha256. This build would ship an executable " +
            "nobody in this repository has verified. Restore the pinned libbitcoind.so, or " +
            "- when the daemon is rebuilt from source on purpose - update " +
            "pinnedBitcoindSha256 in app/build.gradle.kts to the new file's hash."
    }
}

android {
    namespace = "com.corejbh.pocketcore"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.corejbh.pocketcore"
        minSdk = 26
        targetSdk = 36
        // versionCode 26: a phone that stays usable while it validates. Two
        // features, both about the same problem - a full node in a sealed body
        // with no fan. The thermal guard watches the battery temperature and
        // Android's thermal status while the node runs (BatteryManager's
        // EXTRA_TEMPERATURE and PowerManager.getCurrentThermalStatus on API 29+),
        // duty cycles `setnetworkactive` from 40.0 C or MODERATE, switches the
        // network off from 43.0 C or SEVERE and brings it back by itself below
        // 38.0 C with LIGHT status or better. It undoes only its own pause: a
        // node the user stopped, a policy pause and a network found off without
        // the guard having switched it off are all left alone (ThermalGuard is a
        // pure state machine, ThermalGuardTest walks every case). The same guard
        // runs while an AssumeUTXO snapshot is validated in the background - it
        // never reads `initialblockdownload`, only whether the daemon is running.
        // The sync profile (Eco / Balanced / Full) writes `par`, `dbcache`,
        // `maxconnections`, `maxmempool` and, for Eco, `blocksonly=1` into
        // bitcoin.conf, so how much of the phone the daemon may use is a
        // setting; Balanced keeps the values earlier builds wrote. The
        // temperature and the guard's state show on the NODE tab and in the
        // foreground card's expanded text. versionName moves to 1.1.0; the
        // daemon, the package, the data directory and the signing are unchanged.
        // versionCode 25: the missing node card. versionCode 24 posted the
        // foreground notification only when the card it draws had changed, which
        // saved a system call a second - and also meant a card removed from the
        // shade stayed removed: the service kept running, no later state drew a
        // different card, and a RUNNING node looked like it had no notification at
        // all. The comparison is gone: every state change is posted through
        // `startForeground`, which also re-posts a card the system or the user
        // dropped. The screen now restores the service as well - on `onStart`, when
        // the notification permission is granted, and when START is pressed on an
        // already running daemon - but only for STARTING, RUNNING or WAITING, so a
        // node that was stopped gets no card back. versionName moves to 1.0.3; the
        // daemon, the package and the signing are unchanged.
        // versionCode 24: the pulse card's motion. The sparkline is no longer a
        // polyline redrawn once a second: the line is a monotone cubic that slides
        // left by the frame instead of by the second, its peak eases to a new
        // scale, and a new sample rises into place instead of landing as a wall.
        // The log lines push the column down rather than being swapped, and the
        // rates - the card's and each peer's - travel to their new values. Two
        // things behind the card are fixed with it: the foreground notification is
        // posted only when the card it draws actually changed (the state emits
        // every second now), and the card's one-second sampling stops when the app
        // goes to the background, not just when another tab is opened. versionName
        // moves to 1.0.2; the daemon, the package and the signing are unchanged.
        // versionCode 23: the node's live P2P pulse. The NODE tab gains a card
        // between START / STOP and PEERS that shows what Core is doing right now:
        // IN / OUT KB/s from getnettotals, TX/s and the last four P2P messages
        // from debug.log, and a one-second sparkline of the last minute; every
        // peer row carries its own down/up rate and a dot that lights while that
        // peer moves bytes. Each rate is the difference between two reads of
        // Core's own counters, smoothed, and a failed call keeps the previous
        // measurement rather than reporting a zero nobody measured. `net` and
        // `mempool` logging is turned on only while the card is on screen, so a
        // week in a pocket writes no verbose log. versionName moves to 1.0.1; the
        // daemon, the package and the signing are unchanged.
        // versionCode 22: API 36 and two silent failures. compileSdk and targetSdk
        // move to 36 (Android 16) with AGP 8.11.1 and Gradle 8.13, which is the
        // level Google Play requires of an app bundle uploaded after 2026-08-31;
        // no runtime behaviour is added by the level itself. Two places that
        // failed without saying so now report: a snapshot export checks the free
        // space on the volume the daemon dumps into before the dump starts, so a
        // phone without room for the UTXO set says which figure it is short of
        // instead of spending minutes on a dump that cannot be saved; and a
        // foreground service that could not be started leaves a visible warning
        // in the NODE tab, because a node the user believes is protected while the
        // screen is off is worse than one that is openly unprotected. The second
        // is what Android 12+ throws when a start comes from the background
        // (ForegroundServiceStartNotAllowedException), which used to be a log line
        // only.
        // versionCode 21: completeness review. The RPC user is sealed in the
        // Keystore store like the password (a plaintext value from an earlier
        // build is migrated on first read, so the stored node settings keep
        // working). The three chainstate requests - loadtxoutset, dumptxoutset
        // and scantxoutset - no longer trust the one-time listener proof: the
        // status, the listener, the daemon process, the user's intent, the
        // lifecycle generation and the port's current owner are read before the
        // request, and read again after it, so a result that arrives after a
        // stop or a restart is reported as lost instead of written back as this
        // node's state. An imported or loaded snapshot must carry Bitcoin Core's
        // own header (magic `utxo` 0xFF, format version 2, the selected
        // network's magic, a base block hash and a coin count) before a byte is
        // copied or the daemon is asked, and the space a load needs is the
        // chainstate it writes beside the existing one, not the file that is
        // already on disk. The README and the new docs/mobile-architecture.md
        // drop the debug-key install path and the 1 GB storage figure, and write
        // down what a phone node really costs (listen=1 on mobile NAT, the
        // repeated scantxoutset walks, the unbounded partial wake lock).
        // versionCode 20: tenth security and state review. Ten findings, all in
        // the app: the daemon is unchanged. ABORT now cancels the scan job before
        // it asks the daemon to abort and checks the job after the scan returns,
        // so a cancelled scan can no longer write its reply over the cancelled
        // state. A foreign port or an unexpected exit is only acted on while the
        // start that saw it is still the current one and the node is meant to
        // run, so neither flips a node the user just stopped to ERROR. The
        // private-key check on a pasted descriptor is case-sensitive and decoded
        // from the version bytes, because lowercasing the input refused valid
        // xpub/zpub keys whose Base58 happened to carry the letters xprv. Settings
        // writes run on Dispatchers.IO (a synchronous commit() no longer runs on
        // the frame that drew the switch), the RPC password is generated only
        // when nothing is stored yet, the saved descriptor is loaded once at
        // startup instead of on every visit to SETTINGS, the service defers the
        // resume to the controller after the settings are read, a new snapshot
        // import deletes the old .dat files and a full wipe takes the snapshots
        // folder with it, a full scan of 0.0.0.0 as well as 127.0.0.1 decides
        // whether a port is free and a failure to find one is reported instead of
        // reused, the bundled daemon is hashed on every cold start rather than
        // answered from a stamp on disk, and transaction lookups ask for
        // verbosity 2 so the fee is there to show.
        // versionCode 19: ninth security and state review. The bundled daemon is
        // no longer executed for its version line before it has been verified:
        // `version()` goes through prepareBinary() (existence, size, the build's
        // SHA-256, the executable bit) exactly as a start does, so an APK whose
        // libbitcoind.so was replaced runs nothing at all and the start path
        // reports the problem instead. A Keystore failure is now read at its own
        // scope: only a key the Keystore reports as gone (an invalidated or
        // unreadable entry) is replaced, a transient provider failure leaves the
        // key and the stored ciphertext in place, and a value that is merely
        // unreadable right now is kept rather than dropped - one provider
        // hiccup no longer costs the RPC password, the descriptor and the saved
        // node settings together. With Tor routing on (`listen=0`) the P2P port
        // and the loopback port above it are not probed, moved or reserved,
        // because the daemon binds no P2P socket. Network callbacks are
        // coalesced: a `onCapabilitiesChanged` that repeats the connectivity
        // state the policy already saw is dropped instead of launching another
        // policy pass that takes the node mutex.
        // versionCode 18: eighth security and state review. On Android 10+ the
        // RPC password is no longer sent to a port just because a daemon of the
        // app is alive and its conf names that port: the daemon's own debug.log
        // must show it binding that loopback port after its process started, or
        // the orphan is ended with SIGTERM instead (Core's clean shutdown, no
        // credential anywhere). Where -shrinkdebugfile=1 makes the log shorter
        // than the offset a start recorded, the read falls back to the file's
        // start, and a `Binding RPC` line then counts only when its timestamp is
        // at or after that start, so a preserved line from the previous run can
        // no longer vouch for a port another app has taken. The RPC pair, the
        // descriptor and the settings are written with commit() instead of
        // apply(), so a write that returned is on disk before the daemon that
        // depends on it starts. Startup no longer reads the Keystore or the disk
        // on the main thread (the settings load on Dispatchers.IO and every
        // action waits for it), a data wipe is serialized with the snapshot
        // operations behind the same gate, and importing or loading a snapshot
        // is refused up front with a clear message when the volume has no room
        // for it.
        // versionCode 17: seventh review. debug.log can shrink under the offset
        // a start recorded (-shrinkdebugfile keeps only the recent tail), so the
        // bind evidence is read from the start of the truncated file instead of
        // from a position past its end - otherwise an empty window called a
        // healthy node FOREIGN and killed it. The snapshot operations (import,
        // export, load, clear) run one at a time behind a gate and write the
        // state under the node mutex, so a clear cannot delete the file an import
        // is publishing while an export dumps the chainstate a load is changing.
        // RPC poll passes no longer overlap. Explorer amounts and fees are exact
        // integer satoshi arithmetic instead of Double sums.
        // versionCode 16: sixth security and state review. The UTXO snapshot
        // export and load go through the same client() gate as every other RPC
        // caller, so a dump is never sent to a port this app has not proved is
        // its own node; the log reads are bounded (debug.log past the read
        // offset is read in at most 1 MiB, the daemon's console tail through the
        // 256 KB window) so a log that grew to hundreds of megabytes can no
        // longer throw OutOfMemoryError; an orphan daemon left by a killed app
        // process is ended with the stop RPC from its own cookie or stored
        // credentials and waited on, instead of being killed outright, which
        // can leave the chainstate needing a reindex; ABORT clears a scan state
        // even when the node is gone; START NOW's bypass is dropped once the
        // Wi-Fi / charger condition is actually met; and a temporary RPC
        // timeout no longer walks a RUNNING node back to STARTING.
        // versionCode 15: fifth security review. On Android 10+ SELinux keeps
        // the app from reading /proc/<pid>/net/tcp, so the owner of the RPC
        // port could not be established and a node that started fine never
        // left STARTING: when the socket tables cannot be read, the owner is
        // now established from three facts instead - the daemon is alive, the
        // RPC port answers on loopback, and the daemon's own debug.log, read
        // from the byte offset this start began at, shows Core binding the RPC
        // listener (FOREIGN and UNKNOWN are still refusals). On Android 10-12 a
        // background app cannot read the clipboard either, so the one-minute
        // clear of a sensitive copy now runs without the "still our copy"
        // comparison when the clipboard cannot be read. Turning Tor on first
        // probes Orbot's listener on 127.0.0.1:9050 and says so before enabling;
        // the settings text documents Core's onlynet=onion. Editing the settings
        // no longer turns a STOPPED node into WAITING, zpub/ypub/vpub/upub keys
        // are rebased to the xpub/tpub form Core's descriptors accept before
        // they reach scantxoutset, and switching to Full (prune=0) rebuilds the
        // selected network's chain data only, leaving the other networks' chains
        // in place.
        // versionCode 14: fourth security review. No RPC request is built before
        // this start's listening socket is proved to be the app's own daemon
        // (client() needs RUNNING, a verified listener and a live process, and
        // EXPLORE's lookups and broadcast are only offered while RUNNING); a
        // reply from a poll pass that began before a stop or a new start is
        // dropped instead of turning a stopped node back into a running one; the
        // Keystore key is shared by every secret and is replaced only when the
        // Keystore reports the key itself gone, so one entry with a bad GCM tag
        // no longer takes the RPC password and the descriptor with it (the store
        // and the settings store are locked too); and Tor routing now also
        // writes listen=0 and dnsseed=0, so the node neither binds a clearnet
        // inbound socket nor resolves the DNS seeds in the clear.
        // versionCode 13: third security review. The RPC credentials are handed
        // only to a listener proved to be this daemon (an unreadable /proc entry
        // is a refusal now, not a guess), the watch-only descriptor is encrypted
        // at rest like the RPC password, a sensitive copy on Android 12 and below
        // is cleared from their clipboard after a minute, a failed HTTP exchange
        // no longer shares RPC_MISC_ERROR's code (and -28 keeps the node in its
        // warm-up state), a block's transactions are no longer labelled MEMPOOL,
        // the storage card measures the selected network only, and a release that
        // cannot be signed fails the build instead of shipping unsigned.
        // versionCode 12: second security and code review. The daemon is hashed
        // against a checksum recorded at build time before it is executed, the
        // build script verifies Bitcoin Core's SHA256SUMS.asc signature, the
        // node's data and settings are excluded from cloud backup and
        // device-to-device transfer, watch-only descriptors and the debug log
        // are copied as sensitive clipboard items, an orphan daemon is only
        // killed when its graceful shutdown failed, the RPC credentials are
        // only sent to a socket the daemon itself holds, and an optional Orbot
        // SOCKS5 proxy can carry the peer traffic. Release signing no longer
        // includes the v1 (JAR) signature, and lint errors now fail the build.
        // versionCode 11: security and stability review. The RPC password is no
        // longer ever written in the clear - a Keystore that cannot encrypt keeps
        // it in memory only - and a key invalidated by a lock screen change is
        // replaced instead of failing every read. The RPC credential pair is
        // regenerated on every start and both endpoints are held from the free
        // port check until the daemon is launched, so a loopback port that
        // changes hands in between never sees a usable password. Coroutine
        // cancellation is no longer swallowed by the scan, explorer and poll
        // loops, the process scan matches this app's UID before reporting a PID,
        // an unresponsive `-version` probe is killed, the foreground notification
        // is private on the lock screen, and release builds are minified.
        // versionCode 10: first Google Play build. The applicationId moved from
        // com.jbitmstr.pocketcore to com.corejbh.pocketcore and the build is now
        // signed with a release keystore instead of the debug key, so it installs
        // as a separate app from the earlier debug APKs.
        // versionCode 9: security and stability review. An RPC port held by
        // another app no longer receives the app's credentials (a stop request
        // is only sent to a daemon of this app, found through /proc), the RPC
        // password is stored with a Keystore key instead of in plain
        // SharedPreferences and bitcoin.conf now carries rpcauth instead of the
        // password, sensitive copies are flagged for Android 13, WIF keys inside
        // descriptor functions are refused, and the policy/wake-lock/
        // explorer/tables paths were tightened.
        // versionCode 8: the launch-screen halo is no longer clipped. The glow
        // is drawn by the full-window layer as one radial gradient that fades
        // to transparent 150dp out, instead of inside the tile's 120dp box,
        // whose layer (the fade's alpha) cut it off in a straight line above and
        // below the tile. The endless size pulse is gone too: the mark settles
        // once from 95% and stays still until the overlay fades out.
        // versionCode 7: launch screen enlarged - the splash tile draws the
        // tesseract at 73% instead of 48.6% and the 96dp box became 120dp, so
        // the mark reads at 88dp on a 360dp phone instead of 47dp. Launcher
        // icons unchanged; docs/hero-splash.png is the README signboard.
        // versionCode 6: launcher, themed-icon, splash and notification art
        // redrawn from pocketcore-icon-tesseract2.png - the isometric tesseract
        // with a glowing core, nothing else inside. The adaptive foreground is
        // now a real alpha layer over the #030B27 field.
        // versionCode 5: notification card rebuilt to the node-app layout of the
        // reference (Mandacaru): single small icon on the left (no large icon),
        // state in the header row, app-style timestamp, ocean blue when caught up,
        // cobalt with a live progress bar while syncing, and header pre-sync
        // progress read from debug.log instead of RPC's 0.00%.
        // versionCode 4: RPC port collision fix (orphan node, busy port, free-port
        // fallback) plus the EXPLORE tab, offline peer country flags, raw
        // transaction broadcast and watch-only descriptor scans.
        // versionCode 3: launch crash fix (splash used the adaptive-icon XML as a
        // bitmap) and launcher art rebuilt inside the 66dp adaptive-icon safe zone.
        // versionCode 2: edge-to-edge insets fix, launch splash, colorized
        // status card, midnight-blue theme and the blue launcher icon.
        // versionCode 27: wallets on the same phone, served by this node. A local
        // Electrum server listens on 127.0.0.1:50001 (the next free port above it
        // when that one is taken) while the node runs, and closes when the node
        // stops. BlueWallet, Sparrow and Nunchuk connect to it as they would to
        // any Electrum server; what they ask about is the public descriptor the
        // user registered - xpub, ypub, zpub or a full one - expanded by the
        // node's own deriveaddresses, so the scripts the server watches are
        // exactly the ones scantxoutset finds coins for.        //
        // The balances and unspent outputs are the current UTXO set, found by one
        // scantxoutset walk over every registered descriptor at once; new blocks
        // (parsed from their raw bytes) and mempool spends (gettxspendingprevout,
        // plus a budgeted scan for payments) are followed from then on. A pruned
        // node has no history before its prune horizon, so the screen and the
        // banner say so: "Pruned node: shows current UTXO balance & new activity;
        // pre-snapshot history unavailable". The index is saved, and a start
        // restores it when the block it ends at is still the node's, which spares
        // the walk the phone would otherwise pay on every launch.
        //
        // The port is released with ServerSocket.close() on every path out of a
        // session - a stop, a restart, a network change, the node going away - so
        // the address the user copied keeps working next time. versionName moves
        // to 1.2.0; the daemon, the package, the data directory and the signing
        // are unchanged.
        // versionCode 28: the same wallets, over HTTP. A local Esplora server
        // listens on 127.0.0.1:3000 (3001-3010 when that is taken) for wallets
        // that speak Esplora instead of Electrum - ldk-node and the lightning
        // wallets built on it - and answers /blocks/tip/*, /block-height/{h},
        // /block/{hash}, /block/{hash}/header|raw|txids, /tx/{txid} and its
        // hex/raw/status/merkle-proof forms, POST /tx, /address/{addr}/txs|utxo,
        // /scripthash/{hash}/txs|utxo and /fee-estimates. It is a second front on
        // the wallet session the Electrum server already runs, so the UTXO scan,
        // the block following and the mempool pass happen once: one ElectrumIndex
        // is shared, and either switch keeps the session alive while its own
        // listener follows its own switch. Amounts are satoshis, bits is a number
        // and a pruned block is answered from its header with size, weight and
        // tx_count null rather than zero; a transaction whose block was pruned is
        // a 404 that says so. Every listener closes its socket and its clients on
        // stop, so the port is free again for the next start.
        //
        // The review of 1.2.0 is folded in with it: a wallet session that fails in
        // the scan or on a port now counts the failure and waits 60 seconds (at
        // most three times in a row) instead of re-walking the UTXO set on every
        // state emission; the mempool bookkeeping a broadcast shares with the
        // tracking loop is synchronized; `blockchain.scripthash.unsubscribe`
        // actually drops the subscription, and the Electrum card's balance counts
        // what the mempool has spent and created. versionName moves to 1.3.0; the
        // daemon, the package, the data directory and the signing are unchanged.
        // versionCode 29: the 1.3.1 review, nine findings. debug.log that Core
        // shrinks is read from its tail, so the bind line of the run that is
        // starting is inside the window instead of the previous run's lines; the
        // Electrum chain is checked against the node at its own tip on every
        // pass and rolled back through a short undo log - or rebuilt from
        // scantxoutset when the fork is deeper than that, or when a block the
        // index still needs was pruned away; a snapshot load plans for the
        // 1.6x leveldb expansion of the file a new phone has no chainstate to
        // measure against; both local servers cap their connections, idle time,
        // line length, subscriptions and in-flight requests and refuse to bind
        // anything but loopback; the Esplora reader refuses Transfer-Encoding and
        // a second Content-Length; the RPC client reads a bounded reply and keeps
        // no cache and follows no redirect; the daemon's hash is pinned in the
        // build instead of read from the file it checks; BROADCAST shows the
        // outputs, fee and vsize and waits for a confirmation; the thermal
        // guard's state has one lock, a sync profile change and the export's
        // pre-flight reads are awaited instead of silently skipped, and the
        // descriptor scan's polling job belongs to the scan it reports on; the
        // headers notification carries its object in an array as protocol 1.4
        // says, block.headers reports the reply cap (200) as `max`, amounts in the
        // watch-only scan are integer satoshis, and a copy of a descriptor is
        // cleared on Android 13 too - by a listener that knows whether the
        // clipboard still holds it. versionName moves to 1.3.1; the daemon, the
        // package, the data directory and the signing are unchanged.
        // versionCode 30: the 1.3.2 privacy review, four findings. The Esplora
        // server now refuses a request whose Host is not one of its loopback
        // names, and any request that carries an Origin from another site, so a
        // page in the phone's browser can neither read a balance through a
        // rebound DNS name nor POST a transaction cross-origin; the saved wallet
        // index is sealed with an Android Keystore key (AES-256-GCM) instead of
        // being plaintext JSON beside the daemon's data, an index written by an
        // earlier build is migrated on the first read, and files/electrum is
        // excluded from cloud backup and device transfer; one Electrum
        // connection may have at most 64 requests waiting for an answer, past
        // which a line is answered with an error instead of growing a suspended
        // coroutine; and every screen is marked FLAG_SECURE by default so the
        // recent-apps thumbnail and screenshots hold nothing, with a SETTINGS
        // switch for the user who wants to capture the app. versionName moves to
        // 1.3.2; the daemon, the package, the data directory and the signing are
        // unchanged.
        // versionCode 31: the 1.4.0 design pass, and nothing else. The four tabs
        // keep every controller, RPC call, threshold and setting they had; what
        // changed is the surfaces they are drawn on. One backdrop for the app
        // (deep space with a cyan aura from the top of the window), the three
        // levels of surface (card, inset) kept apart, and the accent cyan spent
        // only where it means something: a hero card, a focused field, an active
        // button or segment. The NODE hero is a stage: the block height at 34 sp,
        // a gradient progress bar, a four-tile chain track that slides when a
        // block arrives and follows verification progress during IBD, and a
        // THERMAL / ELECTRUM :50001 / ESPLORA :3000 telemetry strip with its own
        // status dots. The live pulse card is water now - the same measured
        // bytes, compressed with log1p and smoothed with an asymmetric EMA, drawn
        // as two layers of fill with a lit crest, breathing 3-5% while the node
        // runs and lifted for two seconds by a block the node actually accepted;
        // its frame loop follows the tab's visibility and drops to 30 fps while
        // the thermal guard is working. The verification log pushes down with a
        // slide and a fade instead of being replaced, the peer rows carry a
        // cyan-toned flag with the country code and name, SYNC opens on a chain
        // states hero with a light sweep and a pulsing state dot, EXPLORE opens on
        // a chain status hero with the hash's ends lit and in-field GO buttons
        // with quick jumps, and SETTINGS' network and sync profile segments share
        // one gradient. versionName moves to 1.4.0; the daemon, the package, the
        // data directory and the signing are unchanged.
        // versionCode 32: the 1.4.1 pass that brings the shipped screen back to
        // the design the user approved, plus the tone-down that came with it. No
        // controller, RPC call, threshold or setting changed. (1) The NODE hero's
        // newest block tile and its active START / STOP button are no longer a
        // filled cyan: both are the same quiet navy surface with one cyan outline,
        // white label, and the four tiles are joined by short dashes with the
        // duplicate progress hairline and CHAIN TIP line under them removed, so
        // the card is block height, tiles, one line of telemetry. (2) The
        // telemetry strip is one row of dot-plus-reading instead of three stacked
        // label/value pairs. (3) The peer list's flags are drawn from the app's
        // three blues at 20x14 dp (bands, Nordic crosses, a crescent, a checkered
        // shield) with a two-letter badge for a country it cannot draw, instead of
        // a system emoji under a colour blend inside a bordered box, and the rows
        // are tighter. (4) The live pulse is open water across the whole card - a
        // continuous sum of three sines whose amplitude and speed follow the
        // log1p/EMA energy of the measured bytes and a block's swell - not a
        // time-series sparkline pinned to the left floor; a running node keeps a
        // 3-5% breath and a stopped one freezes. (5) Every filled accent surface
        // in all four tabs (START/STOP on the other tabs, LOAD SNAPSHOT, EXPORT,
        // selected segments) moved from the #38BDF8/#67E8F9 gradient to a deep
        // #1D4ED8-to-#0E7490 sea gradient with white text, because the bright one
        // was painful to look at on an OLED panel at night. (6) The SYNC hero's
        // light sweep plays once for 1.15 s when the tab opens instead of looping
        // every 4.6 s. versionName moves to 1.4.1; the daemon, the package, the
        // data directory and the signing are unchanged.
        // versionCode 34: the chain state bar at 100%. A validated state turned
        // `active` off, and GradientProgress paints an inactive bar in the
        // faint grey, so a finished chain state read as a dead grey stripe on
        // the SYNC hero. The bar is now always the blue-to-cyan gradient; at 0%
        // the fraction draws nothing, so a state that has not started is
        // unchanged. One argument in SyncScreen.kt, nothing else. versionName
        // moves to 1.4.3; the daemon, the package, the data directory and the
        // signing are unchanged.
        // versionCode 35: no glow ring on STOP. While a node ran, the STOP
        // button was the live one and drew ActionButton's cyan outline and
        // soft ring, which the screen's owner read as a border the button
        // should not have. Its outlineGlow is now false in every state; START
        // keeps its gradient when it applies, and the STOP label and its
        // enabled state are unchanged. The SYNC hero also stops carrying its
        // cyan sweep, so nothing moves across the CHAIN STATES card. Two
        // arguments, one in NodeScreen.kt and one in SyncScreen.kt, nothing
        // else. versionName moves to 1.4.4; the daemon, the package, the data
        // directory and the signing are unchanged.
        // versionCode 36: two themes. DARK (`D3 - Deep Blue Gradient`) is the
        // night room the app already had, its backdrop now a navy-to-deep-water
        // vertical gradient with one low glow in the lower half of the window,
        // its cards a translucent deep blue glass instead of a flat fill. LIGHT
        // (`Ocean Bright Glass`) is the daylight room: the backdrop runs cyan to
        // cobalt, and the cards stay dark navy glass rather than becoming white,
        // so every figure keeps the white label it was drawn for and the tab bar
        // stays navy. The SETTINGS tab gains an APPEARANCE section with a Dark /
        // Light chooser, stored as the `theme` preference beside the others, and
        // PocketCoreTheme reads it, so a change redraws all four tabs at once and
        // survives a restart. The colour tokens moved behind a PocketPalette
        // composition local: the names every screen already used are unchanged.
        // No layout, padding, type, icon, control or controller changed, and the
        // live pulse card, its wave and its motion are untouched. versionName
        // moves to 1.5.0; the daemon, the package, the data directory and the
        // signing are unchanged.
        // versionCode 38: every peer's country, whatever its address looks
        // like. The peer list answered IPv4 only, so an IPv6 peer - the screen's
        // owner noticed `[2a00:1f:6e80:da01:f410:9d1:96da:6995]:8333` showing
        // `-- - Unknown` - and every .onion peer fell through to the same
        // placeholder. A second offline table, `assets/ipv6_country.bin`, holds
        // the DB-IP IPv6 database at the /64 boundary (a country is a property
        // of the allocation, not the host), parsed by Ipv6CountryIndex and
        // looked up by GeoIp next to the IPv4 one; nothing is sent anywhere.
        // `::` compressions, an embedded IPv4 tail and a zone id all parse, and
        // an ::ffff: address is answered from the IPv4 table. A .onion peer is
        // now labelled `TOR - Tor` with a TOR badge instead of the flag, and an
        // I2P peer `I2P - I2P`; an ordinary address keeps the flag and country
        // it had. versionName moves to 1.5.2; the daemon, the package, the data
        // directory and the signing are unchanged.
        // versionCode 37: the 1.4.4 room back, the ocean turned down. DARK is
        // 1.4.4's palette again, value for value - a flat `#050912` canvas, the
        // cyan aura from the top of the window, `#0B1220` cards on `#1E293B`
        // hairlines, and STOP with no face of its own - because the screen's owner
        // compared the two builds and chose the earlier room. LIGHT keeps its
        // dark navy glass cards but its backdrop steps down from
        // `#00ACE6 - #0076DE - #0C38D0` to `#0C74AD - #0B559C - #0C327E`: same
        // ocean, about a quarter less brightness. The APPEARANCE switch, every
        // layout, the live pulse card and its wave are unchanged. versionName
        // moves to 1.5.1; the daemon, the package, the data directory and the
        // signing are unchanged.
        versionCode = 38
        versionName = "1.5.2"

        // The hash of the bundled daemon, embedded for the integrity check in
        // BitcoindNode.prepareBinary(). It is the value pinned above, which the
        // packaging step has already compared with the file (versionCode 29).
        buildConfigField(
            "String",
            "BITCOIND_SHA256",
            "\"${if (bitcoindSha256 == pinnedBitcoindSha256) pinnedBitcoindSha256 else bitcoindSha256}\""
        )

        ndk {
            // The bundled bitcoind is a single aarch64-linux-android executable.
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        // Created only when the four values are there; the check above has
        // already failed a release build that has none, so this config is never
        // quietly missing for an artifact that ships.
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                // v1 (JAR) signing is off: minSdk 26 devices verify APK Signature
                // Scheme v2, and an extra JAR signature only leaves a second,
                // weaker digest over the same files to check.
                enableV1Signing = false
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // No fallback: an unsigned release is only written when the builder
            // asked for it with -Ppocketcore.unsignedRelease=true (see the check
            // at the top of this file).
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            // Shrinking and obfuscation for the build that is published: the
            // app uses no reflection, so no class or member has to be kept by
            // name (see proguard-rules.pro).
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // Keep the bundled bitcoind as a real file that is extracted into
        // nativeLibraryDir at install time, so it can be executed.
        jniLibs {
            useLegacyPackaging = true
            // The daemon is already stripped and must be shipped byte for byte:
            // never let the packaging step rewrite the executable.
            keepDebugSymbols += "**/libbitcoind.so"
        }
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/DEPENDENCIES"
            )
        }
    }

    lint {
        // A lint error is a defect in the build that is about to ship: it fails
        // the build instead of scrolling past.
        abortOnError = true
        // Lint runs as part of a release build too, so a release that is about to
        // be published cannot carry a fresh set of errors silently.
        checkReleaseBuilds = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
