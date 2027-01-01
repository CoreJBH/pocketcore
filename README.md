<img src="docs/hero-splash.png" width="280" alt="The PocketCore launch card: a cyan isometric tesseract with a glowing core on a deep navy tile, the name PocketCore and the line Your mobile Bitcoin full node">

**A real Bitcoin Core full node in your pocket. Every block checked by SHA-256d and libsecp256k1 on your own phone — no wallet, no accounts, no servers, no fake node.**

<p>
  <a href="https://github.com/CoreJBH/pocketcore/releases/latest"><img alt="Android APK 1.5.2" src="https://img.shields.io/badge/Android-APK%201.5.2-3ddc84?style=flat-square"></a>
  <img alt="Bitcoin Core 32.1" src="https://img.shields.io/badge/Bitcoin%20Core-32.1-f7931a?style=flat-square">
  <img alt="libsecp256k1" src="https://img.shields.io/badge/signatures-libsecp256k1-38bdf8?style=flat-square">
  <img alt="BIP324 v2 transport" src="https://img.shields.io/badge/P2P-BIP324%20v2-38bdf8?style=flat-square">
  <img alt="Kotlin 2.0.21" src="https://img.shields.io/badge/Kotlin-2.0.21-7f52ff?style=flat-square">
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285f4?style=flat-square">
  <img alt="ABI arm64-v8a" src="https://img.shields.io/badge/ABI-arm64--v8a-38bdf8?style=flat-square">
  <img alt="minSdk 26" src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square">
</p>

PocketCore bundles an actual `bitcoind` (Bitcoin Core 32.1) cross-compiled for
Android arm64, runs it from the app's own native library directory, and talks to
it over loopback JSON-RPC. Nothing about the verification is re-implemented in
Kotlin and nothing is delegated to a server: proof-of-work, Merkle roots, script
execution and every ECDSA/Schnorr signature check run inside the unmodified
Bitcoin Core source, built for `aarch64-linux-android`, on the device in your
hand.

**Download.** Grab `pocketcore-v1.5.2-vc38.apk` from
[Releases](https://github.com/CoreJBH/pocketcore/releases/latest) and install it
(allow "install unknown apps" for the app you open it with). It is the
release-signed build, `com.corejbh.pocketcore` - the same app ID and the same
release key as the Google Play build, so the two update each other in place.
Update in place rather than uninstalling, because removing the app deletes its
node data (headers, blocks, settings) with it.

**Coming from the older debug builds.** The builds up to versionCode 21 were
debug-signed as `com.jbitmstr.pocketcore`; that package is no longer distributed,
and neither app can install over the other. The synced chain is not lost: in the
old app press **SYNC -> EXPORT SNAPSHOT** (it dumps at the newest official
checkpoint, 965,000 on mainnet), copy the `.dat` somewhere safe, uninstall the
old app, install this one and press **LOAD SNAPSHOT**.

---

## Cryptography

Bitcoin is checked at four layers, and the phone does all four itself.

| Primitive | What runs on the phone | What it decides |
| --- | --- | --- |
| **SHA-256d** | double SHA-256 over the 80-byte header, transaction ids/wtxids, and every Merkle node (`src/hash.h`, `src/crypto/sha256.cpp`) | the block hash, the txid and the Merkle root are what the daemon computed, not what a peer claimed |
| **Proof of work** | the block hash compared against the target decoded from `nBits`, and the chainwork accumulated per header | a header is only accepted if enough work stands behind it; the best chain is the one with the most work, never the one a peer prefers |
| **libsecp256k1** | ECDSA over secp256k1 (DER) and BIP340 Schnorr (64-byte signatures, x-only public keys) for taproot, plus BIP32 child-key derivation for descriptors | a spend is valid only if every signature in its script actually verifies |
| **Script interpreter** | P2PKH, P2SH, P2WPKH, P2WSH, P2TR; BIP143 and BIP341 sighash; `OP_CLTV`, `OP_CSV`, multisig and the rest | the UTXO being spent is locked to this exact script and this exact transaction |
| **BIP324 v2 transport** | BIP324's ElligatorSwift x-only ECDH handshake and ChaCha20-Poly1305 AEAD session per peer | traffic to peers is encrypted and authenticated, so a passive observer no longer reads every block and transaction you relay |

`libsecp256k1` is Bitcoin Core's own vendored subtree, compiled statically into
`libbitcoind.so`. There is no JNI signature code, no Pure-Java elliptic curve
and no remote verifier anywhere in the APK: if the curve code were wrong, the
node would reject valid blocks and stall, which is the one failure mode a node
operator notices immediately.

**Watch-only means no keys.** PocketCore derives addresses from a public
descriptor (`wpkh`, `tr`, `sh(wpkh)`, `pkh`, or a bare xpub/zpub/ypub) and asks
the node's UTXO set for matches with `scantxoutset`. A `scantxoutset` result is
not a balance from an API — it is the daemon scanning its own validated UTXO set
for the `scriptPubKey`s those derived keys produce. Private keys, WIF strings and
seed phrases are refused before they reach the node, and the daemon is compiled
with `ENABLE_WALLET=OFF`, so there is no key store to fill even if someone tried.

**A snapshot is a shortcut, and it is paid back.** An AssumeUTXO `.dat` file
carries the hash of the UTXO set at a height compiled into Core, so loading it
reaches the tip in minutes without rebuilding the set. The assumption is written
down rather than hidden: Core starts a second chainstate and validates the chain
from genesis in the background, block by block, until the snapshot it started
from has been re-derived from proof of work. The SYNC tab shows both states while
that runs, so "validated" and "assumed" are never the same word on screen.

**Nothing leaves the phone.** The daemon's only network traffic is its own P2P
connections; RPC binds to `127.0.0.1` with a generated user and password and is
never exposed to the LAN. The Electrum server follows the same rule: it binds
`127.0.0.1` and nothing else, and its switch is off until the user turns it on.
`network_security_config.xml` allows cleartext HTTP to
`127.0.0.1` and `localhost` only; every other destination is HTTPS-only, and the
app makes no requests of its own.

## Screens

Every figure on these screens is an RPC answer from the phone's own node.

<table>
  <tr>
    <td align="center" width="25%"><img src="docs/preview.png" width="180" alt="NODE tab as captured on versionCode 8, before the versionCode 9 screen: block height 602,526 of 976,838 headers, 31.79% verifying blocks"></td>
    <td align="center" width="25%"><img src="docs/screen-sync.png" width="180" alt="SYNC tab: validated chainstate at 31.76%, AssumeUTXO snapshot picker and pruned storage figures"></td>
    <td align="center" width="25%"><img src="docs/screen-explore.png" width="180" alt="EXPLORE tab: chain status with the best block, block lookup and transaction lookup against this phone's own node"></td>
    <td align="center" width="25%"><img src="docs/screen-settings.png" width="180" alt="SETTINGS tab: network selector, watch-only descriptor field, prune size and data directory paths"></td>
  </tr>
  <tr>
    <td align="center"><sub><b>NODE</b></sub></td>
    <td align="center"><sub><b>SYNC</b></sub></td>
    <td align="center"><sub><b>EXPLORE</b></sub></td>
    <td align="center"><sub><b>SETTINGS</b></sub></td>
  </tr>
  <tr>
    <td align="center" colspan="4"><img src="docs/screen-notification.png" width="620" alt="PocketCore status card in the notification shade: 31.64% - Block #601,537 Syncing, with a progress bar"></td>
  </tr>
  <tr>
    <td align="center" colspan="4"><sub>The colorized foreground-service status card while the chain downloads</sub></td>
  </tr>
</table>

**Two themes, one screen.** SETTINGS opens with an `APPEARANCE` row that switches
between **Dark** and **Light**, and the choice is saved beside the other settings
and applied to all four tabs at once. `Dark` is the room version 1.4.4 had, colour
for colour: midnight navy `#050912` with one soft cyan aura, `#0B1220` cards on
`#1E293B` hairlines, and a STOP button with no face of its own. `Light` is a
daylight ocean, `#0C74AD` at the top down to `#0C327E` at the bottom, with the same
dark navy glass cards on it - white figures on both, and the tab bar stays navy in
both. Nothing but colour changes: the layout, the type, the controls and the live
pulse card's wave are the same code under either theme.

## What it does

- **Real daemon, real chain.** The APK ships `libbitcoind.so`, an unmodified
  Bitcoin Core 32.1 `bitcoind` built for `aarch64-linux-android` with the Android
  NDK. It is extracted into `nativeLibraryDir` at install time and executed as a
  child process of a foreground service.
- **Signature checks in your pocket.** Every block the phone accepts has had its
  proof of work checked, its Merkle root rebuilt, its scripts executed and its
  ECDSA or Schnorr signatures verified by `libsecp256k1` — on the phone's own
  CPU, while the app shows the height climbing.
- **Wallet-free by design.** Built with `ENABLE_WALLET=OFF`; the node validates,
  stores and serves the chain, and leaves keys to the wallet you already use -
  including, since versionCode 27, a wallet app on the same phone, through the
  local Electrum server below.
- **Local Electrum server, off until asked for.** SETTINGS carries one
  `Electrum server` switch. While the node runs, the server binds
  `127.0.0.1:50001` - loopback only, never `0.0.0.0` - and moves to the next
  free port up to `50010` when another app holds that one, with the port it
  actually opened shown on the card and copyable. A stop, a restart, a network
  change or the node going away closes the listening socket and every client
  socket, so the port is free for the next start. BlueWallet, Sparrow and
  Nunchuk can then read the chain this phone already verified instead of asking
  an outside server.
- **Wallets are public descriptors.** Paste an `xpub`, `ypub`, `zpub` or a full
  descriptor (`wpkh(...)`, `tr(...)`, `sh(wsh(...))`, ...). The same
  `Descriptors` gate the watch-only scan uses runs first, so anything carrying a
  private key or a WIF is refused before a byte reaches the node. Up to 12
  wallets, each watched on its receive and change branch, 1000 addresses per
  branch, kept in the sealed store rather than a preferences file.
- **Addresses and balances come from this node.** `getdescriptorinfo`
  normalises the descriptor and splits it into branches, `deriveaddresses`
  expands it - the same engine `scantxoutset` uses to decide what belongs to a
  descriptor, so the scripts the server watches and the outputs the scan finds
  cannot disagree. The balance is one `scantxoutset` walk over every registered
  descriptor at once. From then on each new block is read as raw hex and parsed
  on the phone, a spend of a watched coin is found in the mempool through
  `gettxspendingprevout`, and a payment waiting there is found by a budgeted scan
  (above 20,000 mempool transactions the server follows spends only, and says
  so). A broadcast from the wallet goes to this node, and its change output is in
  the balance a moment later. The index the server builds is saved, so a start
  that ends on the node's own block at that height skips the UTXO walk; adding or
  removing a wallet invalidates it and rescans.
- **Protocol 1.4 as wallets expect it.** `server.version`, `server.banner`,
  `server.features` (with `pruning`), `blockchain.headers.subscribe` and
  `block.header(s)`, `blockchain.scripthash.subscribe` / `unsubscribe` /
  `get_history` / `get_balance` / `listunspent` / `get_mempool`,
  `blockchain.transaction.get`, `blockchain.transaction.broadcast`,
  `blockchain.transaction.get_merkle`, `blockchain.estimatefee`,
  `blockchain.relayfee` and `mempool.get_fee_histogram`. Status notifications are
  sent only when the status really changed, and a wallet that opens a
  subscription and stops reading cannot block another.
- **Its limits are stated, not hidden.** A pruned node has no history before its
  prune horizon, so the card and `server.banner` say `Pruned node: shows current
  UTXO balance & new activity; pre-snapshot history unavailable`; header
  checkpoints and `transaction.id_from_pos` are refused with a written reason
  instead of an empty answer.
- **An Esplora server for the wallets that speak HTTP.** A second `Esplora server`
  switch in SETTINGS binds `http://127.0.0.1:3000` (3000-3010, loopback only) and
  answers the same wallet session over Esplora's JSON API: tip height and hash,
  blocks, headers and a block's `status` (in the best chain, its height, its
  child), transactions with their status, Merkle proofs in both shapes the
  clients ask for - Esplora's JSON branch, and the BIP-37 `MerkleBlock` hex that
  `ldk-node`'s `lightning-transaction-sync` reads to confirm a channel's funding
  transaction - and the spend status of each output, address and scripthash
  UTXOs and history - paged the way `esplora-client` asks for it, with the
  cursor as a path segment (`/txs/chain/{last_seen_txid}`) - fee estimates, and
  `POST /tx` broadcast, plus a plain-text index at `/` that lists them. One
  `scantxoutset` walk fills the
  index both local servers answer from, so a wallet on either protocol sees the
  same coins; each listener closes its socket when its switch goes off or the
  node stops. A pruned node says what it cannot answer: a pruned block is
  described by its header, and a transaction whose block was pruned is a 404 with
  the reason rather than an empty answer. A Lightning wallet needs this node to
  come online before the blocks since its last visit are pruned: a channel close
  in a block that is already gone cannot be named.
- **Live dashboard from RPC.** Block height and header height, sync percentage,
  chain state, peers in/out, mempool transaction count and memory, pruned chain
  size and prune height, uptime, difficulty, subversion, best block hash.
- **Live node pulse.** Between START / STOP and the peer card, `LIVE NODE PULSE`
  shows what the node is doing right now: `IN` / `OUT` KB/s and the transaction
  rate from `getnettotals` and the accepted-transaction lines in `debug.log`, open
  water across the whole card, and the last four P2P messages the daemon actually
  exchanged (`OK TX 9a4f..c812 · 248 B`, `<- INV peer · 12 new
  tx`, `-> GET peer`, `<> PONG peer`). The water is a picture of the measured
  series, not a chart of it: each second is compressed with `log1p` and smoothed
  at 0.55 up and 0.14 down into one energy figure, and that figure alone decides
  how far and how fast three summed sines move - a 3-5% breath while the node
  runs, up to a full window's swell, and a short lift for a block this node
  accepted. A stopped node keeps a frozen ripple and no phase advance at all, and
  the frame loop stops when the tab or the app is gone. Those log lines are
  Core's own, written while the card is on screen: the app turns Core's `net`
  and `mempool` log categories on with the `logging` RPC only while the NODE tab
  shows the card, and off again when it does not, because a synced node writes several
  such lines a second. Each peer row carries its own up/down rates and a dot
  that lights while that peer is moving data. Sampling is one second while the
  tab is on screen and in front, and slower otherwise.
- **Peers with offline country flags, IPv6 included.** Every connected peer is
  listed - all of them, not a first handful - each with its country's flag drawn
  on a canvas in the app's three blues (and a two-letter badge for a country the
  table cannot draw), `ip:port`, subversion, advertised services, ping and
  connection age, and one tap to disconnect or ban it for 24 hours. IPv4 and
  IPv6 addresses both resolve, the IPv6 table at the /64 boundary, and a Tor peer
  (`.onion`) shows `TOR - Tor` with a TOR badge instead of an unknown country;
  an I2P peer shows `I2P - I2P`. Both tables are bundled inside the APK, so no
  address is ever sent to a GeoIP service.
- **Chain explorer.** Look up any block by height or hash (`getblockhash`,
  `getblockheader`, `getblock 2`) with size, weight, merkle root, nonce and its
  transaction list; pruned blocks still show their verified header. Look up a
  transaction by id, or tap one inside a block.
- **Raw transaction broadcast, reviewed first.** Paste (or paste multi-line)
  signed hex: `decoderawtransaction` and `testmempoolaccept` run before anything
  is sent, and a dialog lists every output with its address and amount, the
  total, the fee, the virtual size and the node's txid. `sendrawtransaction`
  runs only from that dialog's BROADCAST, and a transaction the node would
  refuse is reported with its own reason instead of being offered.
- **Watch-only descriptors.** Paste a `wpkh`/`tr`/`sh(wpkh)`/`pkh` descriptor or
  a bare xpub/zpub/ypub and scan the UTXO set with `scantxoutset`: confirmed
  balance, addresses and unspent outputs, with no wallet database and no private
  key. Private keys and WIF are refused before anything reaches the node.
- **Screens kept out of sight, on by default.** The app's window is flagged
  `FLAG_SECURE`, so the descriptor, the balance, the peer list and the wallet
  cards are blank in the recent-apps thumbnail and a screenshot or a screen
  recording of the app comes out black - the picture Android keeps of an app
  outlives the app itself. A SETTINGS switch turns the flag off for the times a
  capture is wanted.
- **Optional Tor routing.** One switch sends every peer connection through
  Orbot's SOCKS5 proxy at `127.0.0.1:9050` (`proxy=` in `bitcoin.conf`), so no
  peer learns the phone's address. The switch also writes `listen=0` and
  `dnsseed=0`: the node then binds no clearnet inbound socket and asks no public
  DNS seed for peers, so neither the phone's address nor its seed lookups leave
  in the clear. The node's own RPC stays on loopback and is never proxied; the
  P2P port is not checked or moved either, because `listen=0` binds no P2P
  socket.
- **Checked before it runs.** The bundled daemon is hashed against the SHA-256
  the APK was built with before the first block is validated, and the build
  script verifies Bitcoin Core's signed `SHA256SUMS.asc` before it trusts any
  checksum. The same check gates the `-version` lookup, so the binary is not
  executed at all - not even to print its version - until it matches this
  build. The node directory and the settings are excluded from cloud backup
  and from device-to-device transfer.
- **Local JSON-RPC, kept out of sight.** The daemon listens on `127.0.0.1` and
  authenticates this app only. The RPC pair is generated on the device, sealed
  with an Android Keystore key and never shown, copied or written in the clear:
  `bitcoin.conf` carries a salted `rpcauth` hash, not the password.
- **Two controls on the node screen.** START and STOP, a block-height card, the
  peer list and one node card - nothing that asks the user to handle a
  credential.
- **Pruned or full mobile storage.** Default `prune=550`, switchable to 2048 MB,
  5120 MB or `Full` (`prune=0`, every block kept: about 890-900 GB on mainnet).
  The prune target is the block set only - the chainstate is on top of it, about
  12-13 GB on mainnet today. A pruned node still validates every block.
- **AssumeUTXO, both ways.** Load a `dumptxoutset` `.dat` file to jump to a recent
  height in minutes; background validation continues from genesis, and both
  chainstates are shown with their own progress. **EXPORT SNAPSHOT** does the
  reverse on the phone itself: the node dumps its own UTXO set with
  `dumptxoutset <path> latest`, and the file is written to wherever the system
  picker points - another device, a USB stick, a cloud folder.
- **Network selector.** Mainnet (default), Signet and Testnet4, each with its own
  data directory and ports.
- **Background policy.** "Wi-Fi only" and "Charging only" pause the node (graceful
  `stop` RPC) and start it again when the condition returns. The network
  callback fires for signal strength and bandwidth as well, so a callback that
  repeats the connectivity state the policy already saw is coalesced instead of
  running another policy pass.
- **Automatic thermal guard, on by default.** A phone node has no fan, so while a
  node runs the app reads the battery temperature (`EXTRA_TEMPERATURE`) and
  Android's own thermal status (`getCurrentThermalStatus`, API 29+) every five
  seconds. From **40.0 °C** (or MODERATE) the P2P network is duty cycled - 15 s
  on, 25 s off - so blocks already downloaded keep being verified while the
  phone makes less heat; from **43.0 °C** (or SEVERE) `setnetworkactive false`
  switches the network off, and it comes back by itself below **38.0 °C** with
  LIGHT status or better. The daemon is never stopped, and a reading the phone
  cannot give is never treated as "cool". It only undoes a pause it made itself:
  a node the user stopped, a Wi-Fi / charger policy pause, and a network found
  off without the guard having switched it off are all left alone, and no
  `setnetworkactive true` is ever sent to them. It keeps working during
  AssumeUTXO background validation because it never reads
  `initialblockdownload`: a daemon that is running is a daemon that heats the
  phone, whether it is syncing, caught up, or validating the chain state behind
  a snapshot. Temperature and guard state are on the NODE tab and in the status
  card, so a node that slowed down says why instead of looking stuck.
- **Sync profile: `Eco` / `Balanced` / `Full`.** The same Bitcoin Core with three
  resource ceilings, written into `bitcoin.conf` on every start: `par`,
  `dbcache`, `maxconnections`, `maxmempool`, and `blocksonly=1` for Eco. Balanced
  is the default and keeps the values earlier builds wrote, except that `par=4`
  is now named instead of left to Core's one-thread-per-core auto-detection;
  Eco is one verification thread, a 64 MB cache, 4 peers and block-only traffic -
  the coolest to hold; Full is eight threads, a 256 MB cache and 12 peers -
  the fastest and the most heat. Changing the profile restarts a running node so
  the daemon picks it up; the chain, the peer cache and the descriptor are
  untouched.
- **Calm launch screen.** A 1.1 s midnight-navy splash: the tesseract mark
  settles once from 95% at full opacity, holds, and fades into the dashboard.
  The cyan halo behind the tile is one radial gradient drawn by the whole
  window and reaches full transparency 150dp out, so no box edge ever clips it.
- **Colorized status card.** The foreground service notification is a colorized
  card in the app's own blues, laid out like the node apps it is compared with:
  one small icon on the left (no large icon, so no second icon on the right), the
  state (`Fully synced`, `Syncing`, `Pre-syncing`, `Waiting for Wi-Fi`, `Paused`)
  in the header row between the app name and the time of the last RPC reply, and
  a single content line. `Synced - Block #<height>` on opaque ocean blue
  (`#0369A1`) once caught up, `<percent> - Block #<height>` on deep cobalt
  (`#1E3A8A`) with a live progress bar while the chain downloads, and dark
  slate-navy (`#0F172A`) while paused. While Core is still downloading headers
  the card shows Core's own header percentage, read from `debug.log`, because RPC
  reports `headers: 0` and `0.00%` until the header chain is committed. The card is
  posted again on every state change, and the screen asks for it once more when the
  app comes forward or the notification permission is granted, so a card removed
  from the shade does not leave a running node looking unannounced.
- **Midnight navy UI.** `#050912` canvas, `#0B1220` cards, `#1E293B` hairlines, a
  cyan-blue `#38BDF8` accent and monospaced tabular figures. Four tabs:
  `NODE`, `SYNC`, `EXPLORE`, `SETTINGS`; the debug log opens from SETTINGS.
- **Resilient startup.** Before the daemon starts, the app verifies its RPC and
  P2P ports, stops an orphan node left behind by a killed app process (through
  its own RPC credentials, and with SIGTERM when the endpoint cannot be proved to
  be that daemon's), and moves to a free port when another app holds the default
  one. Bitcoin Core treats a busy RPC port as fatal, so this app never hands the
  daemon an endpoint it has not checked.

## Architecture

```
Compose UI  (NODE · SYNC · EXPLORE · SETTINGS)
      |  StateFlow
NodeController  ——  NodeService  (foreground service, colorized status card)
      |                   |
      |                   +— Wi-Fi only / charging only  ->  stop, start
      +— RpcClient  —— HTTP JSON-RPC on 127.0.0.1, generated user + password
                              |
                              v
                        bitcoind child process
                        (libbitcoind.so executed from nativeLibraryDir)
                              |  BIP324 v2 P2P to the network
                              v
                        <app files>/node/data   pruned chain, debug.log, .lock
```

The app is a thin, honest client: it never parses the P2P wire format or the
block serialization itself. Every figure on screen — height, headers, peers,
mempool, block, transaction, UTXO set — is an RPC answer the daemon gave, and
every control on screen is an RPC call. That separation is deliberate: the UI
cannot claim a block is valid, because the UI has no opinion about validity at
all. `NodeController` owns the state, polling and the Wi-Fi/charging policy;
`NodeService` keeps the process alive and paints the status card; the daemon
itself is untouched Bitcoin Core, and the cryptography in the table above is
Core's own code, compiled for this phone.

## Project layout

```
app/src/main/java/com/corejbh/pocketcore/
  MainActivity.kt              Compose host, notification permission
  core/
    SnapshotModels.kt          dumptxoutset reply and its parameters
    SnapshotHeader.kt          Core's UTXO snapshot header, checked before a copy or a load
    SensitiveRpc.kt            the re-check loadtxoutset/dumptxoutset/scantxoutset run under
    StorageBudget.kt           free-space checks for a snapshot copy and a load
    NodePaths.kt               datadir, conf, logs, snapshot directory
    NodeConfig.kt              bitcoin.conf generation (rpcauth, prune, ports)
    NodeSettings.kt            persisted settings + generated RPC credentials
    SecretStore.kt             Keystore-sealed storage for the RPC pair and descriptor
    RpcAuth.kt                 rpcauth salt + HMAC-SHA256 for bitcoin.conf
    ProcScan.kt                /proc reads: UID and argv of our own processes
    PortResolver.kt            which port a start gets and who may be asked to stop
    VersionProbe.kt            daemon version with a writable HOME
    RpcClient.kt               loopback JSON-RPC client
    NodeModels.kt              getblockchaininfo / getnetworkinfo / ... models
    BitcoindNode.kt            child process lifecycle, stray process cleanup
    NodeController.kt          single source of truth: state, polling, policy
    NodeService.kt             foreground service, notification, receivers
    NotificationCard.kt        status card wording and colours (unit-tested)
    PortProbe.kt               free-port selection before the daemon starts
    SystemState.kt             Wi-Fi and charging checks
    HeaderSync.kt              header pre-sync percentage read from debug.log
    LivePulse.kt               P2P rates, sliding window and the event log model
    PulseLog.kt                debug.log P2P lines -> events; incremental tail
    ExplorerController.kt      block / transaction lookup, broadcast
    ExplorerModels.kt          block, header and transaction models
    RawTransaction.kt          signed hex normalisation before broadcast
    Descriptors.kt             watch-only descriptor validation
    DescriptorScanController.kt  scantxoutset scan, progress, abort
    AddressCodec.kt            scriptPubKey hex -> base58 / bech32 / bech32m
    GeoIp.kt, IpCountryIndex.kt  offline peer country tables (IPv4; IPv6 below)
    Ipv6CountryIndex.kt          offline IPv6 -> country /64 table and parser
  ui/                          Compose screens: Node, Sync, Explore, Settings
  ui/SplashScreen.kt           midnight-navy launch overlay
  ui/Flags.kt                   the peer list's country flags, drawn on a canvas
app/src/main/jniLibs/arm64-v8a/libbitcoind.so   the real Bitcoin Core daemon
app/src/main/assets/ipv4_country.bin            offline IPv4 -> country ranges
app/src/main/assets/ipv6_country.bin            offline IPv6 -> country /64 blocks
tools/                         icon, screenshot, GeoIP asset and RPC verification scripts
verify-english.py              fails if any non-English text enters the repo
```

## Requirements

- Android 8.0 (API 26) or newer, `arm64-v8a` device
- **About 14 GB free storage** for the default pruned mainnet node: the prune
  target (550 MB of blocks) plus the chainstate, which is the UTXO set in Core's
  own database - about 12-13 GB at block 935,000 (`gettxoutsetinfo.disk_size`
  13.29 GB). `Full` (`prune=0`) needs about 890-900 GB. Loading an AssumeUTXO
  snapshot needs room for a **second** chainstate beside the first (~13 GB
  free at that moment). The measurements and their sources are in
  [docs/mobile-architecture.md](docs/mobile-architecture.md).
- A Wi-Fi connection for the initial sync (mobile data is allowed unless
  "Wi-Fi only" is on)

## Install

1. Download `pocketcore-v1.5.2-vc38.apk` from
   [Releases](https://github.com/CoreJBH/pocketcore/releases/latest) and copy it
   to the phone, or build it yourself with `./gradlew :app:assembleRelease`
   (which needs `keystore/keystore.properties`, see below).
2. Allow "install unknown apps" for the app you open it with, then install.
3. Open PocketCore and press **START NODE**. The foreground notification shows
   the current height while the node syncs.

**One signature for every release.** Every published build is signed with the
release key (`keystore/pocketcore-release.jks`, alias `pocketcore`, certificate
SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A`)
as `com.corejbh.pocketcore`. The GitHub release APK and the Google Play bundle
are the same app, signed the same way, so one updates the other - and no APK is
published with the Android debug key any more. A release build that cannot be
signed fails instead of being written unsigned; the debug key is used by
`assembleDebug` only, for local testing, and nothing built that way is
distributed.

Releases are built from
[docs/ci/build-release.yml](docs/ci/build-release.yml): it runs the unit tests
and both lint variants, then `:app:assembleRelease` and `:app:bundleRelease`
with the keystore from repository secrets, checks that the APK is
`com.corejbh.pocketcore` and not debug-signed, and attaches the signed APK and
the `.aab` to the release. Its actions are pinned to commit SHAs, so a moving tag
cannot change what runs. GitHub only lets a token with the `workflows` scope
add a file under `.github/workflows/`, so the repository keeps it in `docs/ci/`
and the owner installs it there once.

The current release APK is `pocketcore-v1.5.2-vc38.apk`, 8,983,858 bytes
with SHA-256
`f149b2637523819a6a66bf335c9b32511a164845767ff6dac5672556b8a4abec`; the full
build record, including the bundled daemon's own hash, is in
[docs/BUILD-RECORD.md](docs/BUILD-RECORD.md) and can be reproduced from the
source with `./gradlew :app:assembleRelease`. The published file is read back
after upload - `aapt2 dump badging`, `apksigner verify` and `zipalign -c` - so
the size, the hash and the signer here are the ones the file has, not the ones a
release note claimed. The Play `alpha` track still runs versionCode 22 in its
14-day private test, so this GitHub APK is sixteen versionCodes ahead of what Play
serves; both are signed with the same key, and the Play build catches up when
the next bundle is uploaded.

## Configuration the app writes

The app owns `<app files>/node/bitcoin.conf` and rewrites it on every start:

```ini
server=1
daemon=0
chain=<main|signet|testnet4>
rpcauth=<generated user>:<salt>$<hmac-sha256>
prune=<550 | 2048 | 5120 | 0>
par=4
dbcache=128
maxconnections=8
maxmempool=50
persistmempool=1
listen=<1 | 0 when Tor routing is on>
discover=0
dnsseed=<1 | 0 when Tor routing is on>
proxy=<127.0.0.1:9050, only when Tor routing is on>
uacomment=POCKETCORE
disablewallet=1
txindex=0
blockfilterindex=0
peerbloomfilters=0
printtoconsole=0

[<network>]
rpcbind=127.0.0.1
rpcallowip=127.0.0.1
rpcport=<network RPC port>
port=<network P2P port>
```

The trailing section matters: Bitcoin Core rejects network-specific options such
as `rpcport`, `rpcbind`, `rpcallowip` and `port` when they appear outside the
section of the active network. `proxy=` is a global option (its per-network form
is a `=network` suffix on the value), which is why the Tor switch writes it above
the section, next to the connection options. The values written here are the ones the app just
verified as free, so the daemon and the app always agree on the endpoint.

The four profile lines above (`par`, `dbcache`, `maxconnections`, `maxmempool`)
are the `Balanced` profile, the default. `par` is written even there, because
Core's own default is one verification thread per core (up to fifteen), which is
not a phone's idea of a good time:

| Option | `Eco` | `Balanced` (default) | `Full` |
| --- | --- | --- | --- |
| `par` (signature-verification threads) | 1 | 4 | 8 |
| `dbcache` (block / UTXO cache) | 64 MB | 128 MB | 256 MB |
| `maxconnections` | 4 | 8 | 12 |
| `maxmempool` | 20 MB | 50 MB | 100 MB |
| `blocksonly` | `1` | - | - |

`blocksonly=1` stops the node relaying other people's unconfirmed transactions. It
still validates every block as it arrives, and a transaction the user broadcasts
through the app's own RPC is still accepted, so nothing the app offers needs the
relay that is dropped. The profile is only read at start, so changing it while a
node runs restarts that node.

Tor routing is not only `proxy=`. An inbound socket would advertise the phone's
address to every peer, and the DNS seeds are resolved by hostname - in the clear
- before any connection is proxied, which names the phone to its resolver. With
the Tor switch on, `listen=0` and `dnsseed=0` are written next to `proxy=`, so
the node keeps no clearnet listener and resolves no seed; it reaches the peers
it already carries (Bitcoin Core's fixed seeds, `peers.dat`) through the proxy
instead. Turned off, both return to `1`.

The RPC password never reaches this file. `rpcauth` is Core's own scheme: a user,
a fresh random salt per start, and `HMAC-SHA256(salt, password)`. The password
itself is stored AES-256-GCM sealed under a key that never leaves the Android
Keystore, and no screen shows or copies it. A
port held by another app is never sent the credentials at all: the app locates
its own daemon through `/proc` and otherwise moves to a free port with a fresh
pair. Before the stop request and before the first request of a start it also
reads that process's own `/proc/<pid>/net/tcp` table and its fd links, so the
credentials go out only while the daemon itself holds the listening socket -
the gap between the free-port check and bitcoind's bind is closed rather than
assumed. The app also hands out no client at all until that proof is in: a
request needs the node `RUNNING`, a verified listener and a live process, and
the EXPLORE screen's lookups and broadcast are only offered while `RUNNING`.

Android 10 and later keep that socket table unreadable to apps, so the one
remaining place a password could go to a port the app has not proved is the
stop request for a daemon left behind by a killed app process. It is sent only
when that daemon's own `debug.log` shows it binding the port after its process
started - the start time comes from `/proc/<pid>/stat`, and the log line has to
be stamped at or after it, so a bind line the run before wrote cannot vouch for
the port this time. Without that evidence the daemon is ended with `SIGTERM`,
which Core handles as the same clean shutdown and which carries no credential at
all.

STOP never kills a daemon that is at work. What a start's `debug.log` showed about
the port is kept for as long as that daemon lives, because the line scrolls out of
the part that is read during a sync. When the port cannot be proved, or the daemon
does not answer, it gets `SIGTERM` as well. It then has up to three minutes to
write its coins: a daemon that is ended before that validates the same blocks again.

Android can also end the app, and the daemon with it. Core writes its coins about once
an hour by itself, so during a sync the app has it write them every ten minutes
(`CoinSaves`), and no more than that much is validated twice. A daemon that was ended
by a signal while the app lives is started again (`RestartPolicy`), three times in a
row at most; one that exits by itself has a reason to show, and is not. While an
AssumeUTXO snapshot is validated in the background, only Core's own schedule applies
to that part.

`prune=0` means the full chain is kept.

`v2transport` is left at Bitcoin Core 32.1's own default (on), so peers that
support BIP324 negotiate the encrypted transport; a peer that does not falls
back to the legacy v1 handshake. Chain data, `debug.log` and the datadir lock
live in `<app files>/node/data`. Cleartext HTTP is permitted only for
`127.0.0.1` and `localhost` by `network_security_config.xml`; every other
destination is HTTPS-only.

## Talking to the node

```bash
curl --user <user>:<password> \
  --data-binary '{"jsonrpc":"1.0","id":"pocketcore","method":"getblockchaininfo","params":[]}' \
  -H 'Content-Type: application/json' \
  http://127.0.0.1:8332/
```

`<user>` and `<password>` are the pair the app generated for itself; the app does
not display or copy them, because nothing on the UI needs them - it is the one
that talks to the daemon. `bitcoin.conf` stores only the salted hash.

RPC binds to loopback only, so it is reachable from the phone itself and never
from the local network. There is no wallet RPC surface to expose: the daemon is
built without wallet support.

### Checking the node's own view

```bash
bitcoin-cli getblockchaininfo      # verified height, chainwork, verificationprogress
bitcoin-cli getblock <hash> 2      # the block the phone stored, with its tx list
bitcoin-cli gettxoutsetinfo        # UTXO set the descriptor scan reads
bitcoin-cli getpeerinfo            # transport per peer (v1 or v2) and services
```

### Loading an AssumeUTXO snapshot

`loadtxoutset` accepts a snapshot only when it matches a checkpoint compiled into
Bitcoin Core - the height, the block hash and the serialized UTXO set hash all
have to agree. Core 32.1 carries these for mainnet (840,000 / 880,000 / 910,000 /
935,000 / **965,000**), signet (160,000 / 290,000 / **320,000**) and testnet4
(90,000 / 120,000 / **150,000**); PocketCore lists the newest of each on the SYNC
screen. A snapshot dumped at a node's own tip therefore loads on the phone that
made it and nowhere else.

1. On a desktop node of the same network, create a snapshot at a checkpoint:
   `bitcoin-cli dumptxoutset /path/utxo-965000.dat "" '{"rollback": 965000}'`
   (mainnet; use the checkpoint height for that network).
2. Copy the `.dat` file to the phone.
3. In PocketCore open **SYNC**, choose the file, then press **LOAD SNAPSHOT**
   while the node is running (the app calls `loadtxoutset`). A mainnet snapshot
   is 8.8 GiB, and loading it makes Core write a whole second chainstate beside
   the existing one (~13 GB on mainnet), so the app checks the free space for
   **that** before the call and says how much has to be freed instead of
   filling the phone half way through. The file's own header is checked first
   (magic `utxo` 0xFF, format version 2, the selected network's magic), so a
   wrong file is refused in the card rather than inside the daemon.
4. The sync screen then shows a snapshot chainstate and the background
   validation chainstate side by side until the snapshot has been fully
   validated.

### Exporting one from the phone

**SYNC -> EXPORT SNAPSHOT** writes a snapshot another phone can load, because it
is dumped at the newest checkpoint of the selected network (mainnet 965,000,
testnet4 150,000, signet 320,000) rather than at this node's tip:

1. Press the button while the node is running. It is enabled only then, and
   while no other snapshot operation is in flight.
2. Choose where the file goes in the system picker; the name it suggests is
   `pocketcore-<network>-<height>-<date>.dat`.
3. The app calls `dumptxoutset <cache file> "" {"rollback": <checkpoint>}`. The
   dump runs inside the daemon - minutes on a phone - and the card shows the
   stage, then the base height, the number of coins written and the UTXO set
   hash Core reported, plus the size of the file that was saved.
4. Before the dump the app compares the checkpoint's block hash with this node's
   own block at that height, and afterwards it compares the dump's UTXO set hash
   with the value in the daemon. Only when both match does the card say the file
   will load on another phone.

The export needs a node that has synced to the checkpoint and, if it is pruned,
still holds that block. A pruned node deletes old blocks, so a checkpoint below
its keep horizon cannot be dumped; the card says so and points at **STORAGE ->
Full (prune=0)**, after which the node syncs to the checkpoint and the export
works. A node that has not reached the checkpoint height is told the height to
sync to instead.

The dump lives in the app's cache only while it is copied to the file you chose;
the cache copy and Core's `<path>.incomplete` are removed afterwards.

## Build the daemon

```bash
# Android NDK r30 and a CMake + Ninja toolchain
export NDK=$ANDROID_HOME/ndk/30.0.16248370

curl -O https://bitcoincore.org/bin/bitcoin-core-32.1/bitcoin-32.1.tar.gz
tar xzf bitcoin-32.1.tar.gz
# Boost headers only (Bitcoin Core links only Boost::headers)
curl -O https://archives.boost.io/release/1.86.0/source/boost_1_86_0.tar.gz
tar xzf boost_1_86_0.tar.gz boost_1_86_0/boost

cmake -S bitcoin-32.1 -B build-arm64 -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DCMAKE_BUILD_TYPE=Release \
  -DBoost_DIR=<dir with BoostConfig.cmake pointing at Boost::headers> \
  -DBUILD_DAEMON=ON -DBUILD_CLI=OFF -DBUILD_BITCOIN_BIN=OFF \
  -DBUILD_TESTS=OFF -DBUILD_BENCH=OFF -DBUILD_TX=OFF -DBUILD_UTIL=OFF \
  -DBUILD_WALLET_TOOL=OFF -DENABLE_WALLET=OFF -DENABLE_IPC=OFF \
  -DENABLE_EXTERNAL_SIGNER=OFF -DWITH_ZMQ=OFF -DWITH_USDT=OFF -DBUILD_GUI=OFF

cmake --build build-arm64 -j2 --target bitcoind

$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-all \
  build-arm64/bin/bitcoind
cp build-arm64/bin/bitcoind app/src/main/jniLibs/arm64-v8a/libbitcoind.so
```

Source archive SHA-256 (official
[SHA256SUMS](https://bitcoincore.org/bin/bitcoin-core-32.1/SHA256SUMS)):
`a5f2f61e32cf7f790641c9ec306a3c88ca7b5a556946956b1f35ffd7e27813f9`

`libsecp256k1` comes from that same archive (`src/secp256k1`), so the curve,
Schnorr and BIP324 handshake code in the APK is the audited upstream subtree at
the version Core 32.1 pins — no separate copy, no patched primitives.

The result is an ARM64 Android executable, not a shared library that pretends to
be one:

```
$ file libbitcoind.so
ELF 64-bit LSB pie executable, ARM aarch64, version 1 (SYSV), dynamically linked,
interpreter /system/bin/linker64, for Android 26, built by NDK r30 (16248370),
BuildID[sha1]=84b79d173e74bd6768165686da839a6ac66267b2, stripped
```

Only bionic base libraries are needed: `libm.so`, `libdl.so`, `libc.so`.

## Build the app

```bash
# A release build needs the keystore (see "One signature for every release")
./gradlew :app:assembleRelease        # -> app/build/outputs/apk/release/app-release.apk
./gradlew :app:bundleRelease          # -> app/build/outputs/bundle/release/app-release.aab
./gradlew :app:testDebugUnitTest      # 648 tests: parsers, formatting, the water, the guard, the profiles, the two tables and the two local servers
./gradlew :app:lintDebug :app:lintRelease
python3 verify-english.py             # fails if any non-English text sneaks in
```

`assembleDebug` still exists and is only for local testing: nothing built with
the debug key is published.

The measured build is written down in [docs/BUILD-RECORD.md](docs/BUILD-RECORD.md).

`packaging { jniLibs { useLegacyPackaging = true } }` and
`android:extractNativeLibs="true"` keep `libbitcoind.so` as a real file in
`nativeLibraryDir`, which is one of the few places Android lets an app execute
its own binary.

## Notes and limits

- arm64 only: the APK contains one ABI on purpose, since it embeds a full daemon.
- **The wake lock is held while the node runs, and that is a design choice with a
  cost.** The foreground service takes an unbounded `PARTIAL_WAKE_LOCK` in
  STARTING and RUNNING, so validation continues with the screen off; a synced
  node that is only waiting for the next block keeps paying for it. A bounded
  lock renewed by progress, a slow poll while caught up and a Doze-friendly
  wake-up are written down, with the code they would touch, in
  [docs/mobile-architecture.md](docs/mobile-architecture.md).
- Mobile networks rarely accept inbound connections, so the node usually runs
  with 8 outbound peers and no inbound ones. The app still writes `listen=1` by
  default, which a carrier NAT almost never makes useful; `listen=0` by default
  (or a switch for the forwarded-port case) is proposed in the same document.
- The watch-only scan is a full walk of the UTXO set (`scantxoutset`, 164 million
  outputs on mainnet today, minutes of CPU), started only by the SCAN button.
  Remembering the last scan, rescanning only after the chain moved, and BIP158
  block filters for incremental scans are the alternatives weighed there.
- STOP stays stopped: every start and every stop takes a new lifecycle number,
  and a status reply that was already on its way when the button was pressed is
  dropped instead of being written back over the new state.
- Full validation from genesis on a phone takes days; AssumeUTXO exists exactly
  for that reason.
- RPC is intentionally loopback-only. Exposing it to a LAN would mean opening a
  password-protected control interface over cleartext HTTP; that is not offered.
- No analytics, no telemetry, no remote endpoints in the app itself. The only
  network traffic is the daemon's own P2P connections.
- Pruning is not a shortcut to trust: a pruned node still validates every block
  and every signature, it only forgets old block bodies. Pruned-history lookups
  therefore show the verified header and say the body is gone, instead of
  fetching the block from a third-party explorer.
- AssumeUTXO does not skip validation permanently: the snapshot chainstate serves
  the wallet and RPC immediately while background validation replays from genesis,
  and the SYNC screen shows both chainstates until it catches up.
- The bundled daemon is built from the official `bitcoin-32.1.tar.gz` whose
  SHA-256 matches the published `SHA256SUMS`; the binary is stripped with
  `llvm-strip`, and its hash is recorded in
  [docs/BUILD-RECORD.md](docs/BUILD-RECORD.md) so it can be reproduced and
  compared. The APK in Releases is release-signed but not reproducible
  byte-for-byte (a build timestamp and the signing block differ): rebuild it
  yourself if you need a binary you fully trust.
- This is a full node, not a wallet: no key material is stored, generated or
  accepted by the app, and the daemon is compiled with `ENABLE_WALLET=OFF`. The
  Electrum server serves public descriptors, not keys, and that is why it can
  exist in an app with no wallet.
- The Esplora server is the same trade on HTTP, on loopback as well: it has no
  authentication, and the only thing standing between another app on the phone
  and this node's chain data is that it must already know the scripthash or txid
  it asks about. A **web page** is not another app, though, and two doors are
  shut for it: the request has to have named this server by one of its own
  loopback hosts (`127.0.0.1`, `localhost`, `[::1]`, with or without a port) in
  `Host` - so a page whose domain resolves to 127.0.0.1 through DNS rebinding
  is refused - and a request that carries an `Origin` which is not loopback is
  refused as well, so a cross-origin `POST /tx` cannot broadcast even though the
  page could never read the answer. Both refusals are a 403 with the reason.
  The Electrum port has no headers to go by, so it ends a connection at the first
  line that is not JSON, which is how every browser request starts.
- The saved wallet index is a description of the user's coins, so it is not
  left in the clear: `files/electrum/index-<network>.json` is sealed with
  AES-256-GCM under a key in the Android Keystore (its own entry, not the one
  the RPC credentials use), an index written by an earlier version is read once
  and re-saved sealed, and the directory is excluded from cloud backup and from
  device-to-device transfer. An index the phone can no longer open is a rescan,
  never a guess.
- The server has no history to give before a pruned node's prune horizon, and it
  says so rather than answering with an empty history. A reorganisation is
  followed: every pass compares the node's block hash at the index tip with the
  one the index recorded and rolls back through a 144-block undo log, restoring
  the coins the removed blocks spent and putting a re-mined transaction back in
  the mempool; a fork deeper than the log, a shorter chain or a pruned block is
  rebuilt from `scantxoutset`, and a pruned block no longer freezes the index
  for the rest of the session.
- The unit tests run on the JVM, but both local servers were also run against a
  real desktop Bitcoin Core on regtest: the Electrum path through the same code
  and a real socket, and the Esplora path through real HTTP requests - tip,
  blocks, a block's status, a transaction with its Merkle proof rebuilt to the
  header's root and a coinbase's fee, the wallet's UTXOs, history paged by path
  cursor, an output's confirmed and mempool spend, and a broadcast posted to
  `POST /tx`. Setting
  `POCKETCORE_LIVE_BITCOIND=/path/to/bitcoind` makes
  `./gradlew :app:testDebugUnitTest` run them beside the 648, and they are skipped
  without that variable. A wallet app reaching `127.0.0.1:50001` or
  `127.0.0.1:3000` on the phone is what a device install still has to show.

## Contributors

- **[@CoreJBH](https://github.com/CoreJBH)** — creator, product direction and
  design
- **Gilbert ([Pickle](https://pickle.com))** — AI co-builder: architecture,
  Kotlin/Compose implementation, NDK cross-build of the daemon, build
  verification and review

Third-party components: [Bitcoin Core](https://github.com/bitcoin/bitcoin) (MIT,
including `libsecp256k1`), Boost headers (Boost Software License),
[DB-IP](https://db-ip.com) IP-to-Country Lite (CC BY 4.0, attribution in
`app/src/main/assets/ip-country_NOTICE.txt`), AndroidX and Jetpack Compose
(Apache-2.0).
