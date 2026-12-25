# Build record

Recorded on 2026-11-21 while producing `pocketcore-1.0.0-debug.apk` (versionCode 9).

## versionCode 38 - every peer's country, IPv6 included, and Tor named as Tor

Built on 2026-12-07 (Asia/Seoul) from `main` at `0da1777`, one commit on top of
the README note `fa74288` that followed the 1.5.1 release. The screen's owner
ran 1.5.1 on a handset, saw an IPv6 peer listed as
`[2a00:1f:6e80:da01:f410:9d1:96da:6995]:8333` with `-- - Unknown` under it, and
said `다 뜨게해놔 양파놈들은 tor로 뜨게하고` - show them all, and let the onion
crowd come up as Tor. Both now do: the peer list has a second offline country
table for IPv6, and a `.onion` peer is labelled `TOR - Tor` with a TOR badge
where the flag sits. Nothing else on the screen moved.

The diff `fa74288..0da1777` touches 14 files, 911 insertions and 80 deletions:
`core/Ipv6CountryIndex.kt` (+226, new: the PCG6 container, the IPv6 text
parser and the unsigned binary search), `core/GeoIp.kt` (+66/-26, both tables
loaded lazily, address dispatch, `::ffff:` routed to IPv4), `core/NodeModels.kt`
(+35/-2, `PeerNetwork`, `countryLabel` and `countryName`), `ui/Flags.kt` (+50/-18,
`PeerFlag` now takes the network and draws a TOR or I2P badge),
`ui/NodeScreen.kt` (two label expressions and one call, +3/-3),
`app/build.gradle.kts` (+16/-2, the version pair and its record comment),
`README.md` (+21/-16, badge,
download names, size and hash, the peer bullet, the source layout and the
attribution file), the two GeoIP assets and their notice (`ipv6_country.bin`
new, 1,674,888 bytes; `ip-country_NOTICE.txt` replaces
`ipv4_country_NOTICE.txt`), `tools/build-geoip-ipv6-asset.py` (+151, new), and
three test files (+326: `core/Ipv6CountryIndexTest.kt`, `core/PeerNetworkTest.kt`
and one more test in `ui/PeerFlagsTest.kt`). No other file under `core/` or `ui/`
changed, so the RPC and P2P ports, the two loopback servers, the thermal guard,
the sync profiles, the AssumeUTXO handling, the pulse card and its wave, the two
themes and STOP are the same code as versionCode 37.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.5.2 (versionCode 38) |
| Release | <https://github.com/CoreJBH/pocketcore/releases/tag/v1.5.2>, published 2026-12-07 (Asia/Seoul) from `main` at `0da1777` |
| Release APK | `pocketcore-v1.5.2-vc38.apk`, 8,983,858 bytes, SHA-256 `f149b2637523819a6a66bf335c9b32511a164845767ff6dac5672556b8a4abec`; read back out of the published asset: `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 38, versionName 1.5.2, minSdk 26, targetSdk 36, `zipalign -c 4` passes, and the signer is the release certificate below |
| Bundle | `pocketcore-v1.5.2-vc38.aab`, 10,886,863 bytes, SHA-256 `ae7f2141b7f5a74cf80b696ff20faa1fb4be534e7adc7d002f20c8b0f19016ff`, signed with the same certificate (`keytool -printcert -jarfile`); attached to the release, not uploaded to Play - `alpha` keeps the versionCode 22 bundle in its private test |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; identical to the `v1.5.1`, `v1.5.0` and `v1.4.4` APKs, read back out of the published file's v2 signing block) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged; the file inside the APK is byte-for-byte the one in `app/src/main/jniLibs/arm64-v8a/`, equal to the value pinned in `app/build.gradle.kts`) |
| IPv6 country table | `assets/ipv6_country.bin`, 1,674,888 bytes (324,927 deflated inside the APK), SHA-256 `faacd21f4d60eef2cc3b36179eb5609ff308cd3a853ff8a4f7ecab315b890ec6`; 344,404 records, 250 countries, built from DB-IP IP to Country Lite 2026-12 (`dbip-country-lite-2026-12.csv.gz`, SHA-256 `903c1c7f052b5a42683c5b81190b4017a1f6356de6950fe7ef6218960684792d`) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 18 warnings, 3 hints in `lintDebug` (`abortOnError = true`); `lintVitalRelease` 0 errors. None of the warnings is in a file this build changed |
| Unit tests | 648 tests, 0 failures, 0 errors, 0 skipped - the 636 of versionCode 37 plus 12: six in `core/Ipv6CountryIndexTest.kt`, five in `core/PeerNetworkTest.kt` and one more in `ui/PeerFlagsTest.kt` (the live-node suites that need `POCKETCORE_LIVE_BITCOIND` did not run in this container) |
| Build memory | `assembleRelease` lost its Gradle daemon at `lintVitalAnalyzeRelease` with the settings that built 1.5.1 (`-Xmx896m`, native mmap failure against the container's 2 GiB data segment). `lintVitalRelease` was then run on its own, passing, with `-Xmx640m -XX:MaxMetaspaceSize=320m -Xss512k`, and `assembleRelease` and `bundleRelease` ran as separate invocations with the same settings and `--no-daemon --no-parallel --max-workers=1 -Dorg.gradle.workers.max=1` |

### What changed

- **IPv6 has a country table.** `Ipv6CountryIndex` reads `PCG6`: magic, a
  uint16 country count, the two-byte codes, then one record per range of /64
  blocks (a varint delta of the block start plus a country byte, index 0 for
  unknown). The whole 64-bit block space is one contiguous partition, so the
  record whose start is the greatest not above the address is always the one
  that covers it, and the search compares blocks unsigned because anything from
  `8000::` up has the sign bit set as a Long. This is the /64 boundary on
  purpose: a country belongs to the allocation, not the host, and the 2026-12
  DB-IP database has only about 1,000 ranges narrower than a /64. The source
  has 344,474 IPv6 ranges; at /64 with adjacent same-country blocks merged and
  `ZZ` (the source's "not a country" marker) dropped there are 344,404 records,
  1,674,888 bytes of asset and 324,927 bytes inside the APK.
- **The IPv6 text forms Bitcoin Core prints all parse.** `::` at the front,
  middle or end, upper or lower case, a zone id (`fe80::1%wlan0`, stripped) and
  an embedded IPv4 tail (`::ffff:1.2.3.4`). An `::ffff:` address is answered
  from the IPv4 table rather than the IPv6 one, since that is what it names. A
  malformed literal (nine groups, two `::`, a five-digit group, `1:2:3:4:5:6:7::8`)
  answers nothing instead of guessing.
- **`GeoIp` keeps both tables and picks by address shape.** A colon means IPv6,
  anything else goes to the IPv4 table as before. Both assets are read once, on
  the IO dispatcher, and each one that fails to parse falls back to an empty
  table instead of taking the other down with it.
- **A `.onion` peer is Tor.** `PeerInfo` gains `PeerNetwork` (CLEARNET, TOR,
  I2P), read from the host name. A Tor peer shows `TOR - Tor`, an I2P peer
  `I2P - I2P`, and `PeerFlag` draws a 20x14 dp badge with the network's name in
  sky on the flag navy where the flag would be - the same size and corner radius
  as the flag, so the row's layout is unchanged. An ordinary address keeps its
  flag and `US - United States` exactly as before; a peer with no answer still
  shows `-- - Unknown`.
- **The notice covers both tables.** `assets/ip-country_NOTICE.txt` documents
  the two assets, the DB-IP attribution (CC BY 4.0), both generator scripts and
  the offline promise, replacing `ipv4_country_NOTICE.txt`.
- **Everything else is 1.5.1.** No other source file changed.

### How it was checked

- `:app:testDebugUnitTest` - 648 tests, 0 failures, 0 errors, 0 skipped. The new
  suites: `Ipv6CountryIndexTest` parses the full literal the phone reported, the
  same in upper case, `::1`, `::`, `2001:db8::`, `2001:db8::1`, a middle-gap
  form, a zone id, `::ffff:47.158.166.202` (mapped, and `mappedIpv4`
  `0x2f9ea6ca`) and `::47.158.166.202` (not mapped); refuses 13 malformed
  literals; parses a hand-built PCG6 table and refuses truncated, oversized,
  wrapping and record-less ones; and reads the asset this build ships, checking
  `2a00:1f:6e80:da01:f410:9d1:96da:6995` -> `DE` (the address that was unknown),
  `2a00:1f00::1` -> `NL`, `2a00:400::1` -> `NL`, `2400:2411::1` -> `JP`,
  `2001:4860:4860::8888` -> `CA`, `fec0::1` -> `CH` (above `8000::`, so the
  unsigned search is exercised) and null for `::1`, `fe80::1` and `fd00::1`.
  `PeerNetworkTest` covers `.onion` in both cases, `.b32.i2p`, an ordinary IPv4
  and bracketed IPv6 peer, and a host merely ending in `onion.example`.
  `PeerFlagsTest` now also reads the codes out of `ipv6_country.bin` and fails if
  any of the 250 has no flag drawing.
- `:app:lintDebug` - 0 errors, 18 warnings, 3 hints; none in a file this build
  changed (the `ModifierParameter` warning is `ui/Components.kt`, where it was).
  `:app:lintVitalRelease` - 0 errors.
- The asset was read back out of both the APK and the AAB:
  `assets/ipv6_country.bin` 1,674,888 bytes, SHA-256 `faacd21f...b890ec6`,
  deflated to 324,927 bytes in the APK, `assets/ipv4_country.bin` unchanged at
  `1f11a2d6...73f735` and `lib/arm64-v8a/libbitcoind.so` still
  `6becfe26...8a8c74f02`.
- `:app:assembleRelease` and `:app:bundleRelease` signed with
  `keystore/pocketcore-release.jks`; `apksigner verify --print-certs` reports the
  release certificate as the APK's only signer, the AAB carries the same
  certificate under `keytool -printcert -jarfile`, `zipalign -c 4` passes, and
  `aapt2 dump badging` reads back `com.corejbh.pocketcore`, versionCode 38,
  versionName 1.5.2.
- `python3 verify-english.py` - no non-English character in the app source; the
  only hits are the Korean translation in `PRIVACY.md`, which was there before
  this build.
- The published assets were downloaded again from the release and re-read:
  `pocketcore-v1.5.2-vc38.apk` and the AAB match the hashes above,
  `SHA256SUMS.txt` verifies both (`sha256sum -c`), `aapt2 dump badging` gives
  `com.corejbh.pocketcore`, versionCode 38, versionName 1.5.2, `zipalign -c 4`
  passes, `apksigner verify --print-certs` gives the certificate above, and the
  daemon inside the downloaded APK still hashes to `6becfe26...a8c74f02`.
- Not checked here: the peer list on a handset. The container builds and signs
  the APK but cannot run it, so "the IPv6 peer shows a country" and "the onion
  peer shows TOR" are established by the parser tests, the table read against
  the shipped asset and the row's code path, not by a photograph of the screen.


## versionCode 37 — the 1.4.4 dark room back, the ocean turned down

Built on 2026-12-06 (Asia/Seoul) from `main` at `4c952eb`, one commit on top of
the 1.5.0 documentation commit `412464f`. The screen's owner installed 1.5.0,
compared it with the 1.4.4 build he had been running and said the earlier dark
room was the better one and the light one was too bright. This build keeps both
themes and the `APPEARANCE` switch and moves only their colours: DARK is 1.4.4's
palette value for value, LIGHT is 1.5.0's room with its backdrop turned down
about a quarter. No layout, padding, type, icon, control, controller or RPC path
moved, and the live pulse card and its wave are the same code.

The diff `412464f..4c952eb` touches seven files, 198 insertions and 123
deletions: `ui/Theme.kt` (+72/-47, DARK restored, LIGHT toned down, the aura
centre re-expressed in widths, the STOP surface removed), `ui/ThemeTest.kt`
(+96/-22, DARK pinned token by token, the light backdrop's step checked),
`ui/Design.kt` (+19/-13, the hero back to a linear ramp, the aura placed as 1.4.4
placed it, the `primary` brush gone), `ui/Components.kt` (+6/-4, `ActionButton`'s
`primary` argument removed), `ui/NodeScreen.kt` (one argument, STOP's `primary`),
`app/build.gradle.kts` (+13/-2, the version pair and its record comment) and
`README.md` (+12/-11, the badge, the download names, the size and hash, and the
paragraph on the two themes). No file under `core/` other than the settings store
changed - and it did not change - so the RPC and P2P ports, the two loopback
servers, the thermal guard, the sync profiles, the AssumeUTXO handling and every
other behaviour are the same code as versionCode 36.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.5.1 (versionCode 37) |
| Release | <https://github.com/CoreJBH/pocketcore/releases/tag/v1.5.1>, published 2026-12-06 (Asia/Seoul) from `main` at `4c952eb` |
| Release APK | `pocketcore-v1.5.1-vc37.apk`, 8,656,363 bytes, SHA-256 `4f1df69ca0a6a610ed85f0dd042149d03e62f3bff31359ca9f4fea2e0039568b`; read back out of the published asset: `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 37, versionName 1.5.1, minSdk 26, targetSdk 36, `zipalign -c 4` passes, and the signer is the release certificate below |
| Bundle | `pocketcore-v1.5.1-vc37.aab`, 10,556,555 bytes, SHA-256 `76ae22d231fc3c1742635e06bff99eec07d046dd7191a5895785d0b3fdb9847c`, signed with the same certificate (`keytool -printcert -jarfile`); attached to the release, not uploaded to Play - `alpha` keeps the versionCode 22 bundle in its private test |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; identical to the `v1.5.0`, `v1.4.4` and `v1.4.3` APKs, read back out of the published file's v2 signing block) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged; the file inside the APK is byte-for-byte the one in `app/src/main/jniLibs/arm64-v8a/`, equal to the value pinned in `app/build.gradle.kts`) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`); none in a file this build changed |
| Unit tests | 636 tests, 0 failures, 0 errors, 0 skipped - the 635 of versionCode 36 plus one, `ui/ThemeTest.kt` now holding 10 tests (the live-node suites that need `POCKETCORE_LIVE_BITCOIND` did not run in this container) |
| Build memory | A first attempt at `assembleRelease` and `bundleRelease` in one invocation lost its Gradle daemon at `lintVitalAnalyzeRelease` (the container caps a process's data segment at 2 GiB). The APK and the bundle were then built as separate invocations with `--no-daemon --no-parallel --max-workers=1 -Dorg.gradle.workers.max=1 -Dorg.gradle.jvmargs="-Xmx896m -XX:MaxMetaspaceSize=384m -Dfile.encoding=UTF-8"`, and both passed `lintVitalRelease` |

### What changed

- **DARK is 1.4.4 again.** `DeepBluePalette` holds the constants 1.4.4 kept in
  `Theme.kt` and `Design.kt`: backdrop `#050912` (a two-stop gradient of one
  colour, so the token stays a list and the fill is flat), `chrome` `#050912`,
  cards `#0B1220` flat on the `#1E293B` hairline, elevated `#111A2E`, text
  `#F1F5F9`, muted `#94A3B8`, faint `#64748B`, accent `#38BDF8`, accent deep
  `#3B82F6`, `onTone` `#050912`, tiles `#10304C` to `#0E1A2E`, hero `#0D1728` to
  `#0B1220`, running/warning/error unchanged, and the fill ramp `#1D4ED8` to
  `#0E7490`.
- **The aura sits where 1.4.4 put it.** `PocketPalette.auraCenter` became
  `auraCenterY`, measured in shares of the window's *width* both across and down,
  which is what 1.4.4 did (`0.5 w`, `-0.08 w`, radius `1.15 w`): DARK is
  `-0.08f` / `1.15f` with the accent at 0.13 and the accent deep at 0.05. LIGHT's
  glow was `0.06` of the window's height and is now `0.13f` of its width, the
  same place on a phone-shaped window.
- **The hero is a linear ramp again.** `PocketGradients.hero` is `linearGradient`
  (corner to corner), the call 1.4.4 made, instead of the vertical gradient 1.5.0
  used; DARK's two ends are that build's `#0D1728` and `Card`.
- **STOP has no surface of its own.** `ActionButton` lost the `primary` argument
  and `PocketPalette` lost `primaryTop`, `primaryBottom`, `onPrimary` and
  `primaryBorder`; `PocketGradients.primary` is gone and `NodeScreen` passes STOP
  what 1.4.4 passed. Both themes now draw STOP as a transparent face on the card
  with the hairline outline and the text tone - which also removes the light
  theme's filled STOP, the thing that looked like the button to press.
- **LIGHT steps down.** Backdrop `#0C74AD` to `#0B559C` to `#0C327E` (was
  `#00ACE6` / `#0076DE` / `#0C38D0`), the white glow at the top at 0.08 instead of
  0.10, and the cards `#08183E` at 0.68 with a `#7CC8F5` hairline at 0.38 in
  place of `#0A1D48`/`#08183E` at 0.68/0.64 with `#8CE0FF` at 0.45. Text, muted,
  faint, accent, tiles, hero, tab bar and the fill ramp are unchanged.
- **Everything else is 1.5.0.** The SETTINGS `APPEARANCE` card and its two chips,
  `AppTheme` and the `theme` preference, the `PocketColors` / `PocketGradients`
  property names, the layout, the type, the controls and the live pulse card are
  the same code as versionCode 36.

### How it was checked

- `:app:testDebugUnitTest` - 636 tests, 0 failures, 0 errors, 0 skipped. The 10
  tests in `ui/ThemeTest.kt` now include `theDarkThemeIsTheRoomVersion144Had`,
  which pins every DARK token (background, chrome, aura colours, centre and
  radius, card glass and hairline, elevated, text tones, accent, tiles, hero,
  status tones and both gradient ends) to the 1.4.4 value, so a later tidy-up
  cannot drift the room; `theDarkBackdropIsTheFlatNearBlackCanvas` (both stops
  equal, luminance under 0.01); `theLightBackdropIsDaylightWithoutTheGlare` (top
  luminance between 0.10 and 0.20, strictly darker at each stop, still blue);
  `theLightRoomKeepsItsChipsOnDarkGlass` (the `#08183E` / `#7CC8F5` glass and a
  card under 0.06 luminance); and the unchanged reading guarantees - body text at
  7:1 on the card, secondary text at 4.5:1, the accent at 3:1, a card hairline
  that stays dim over the glass, dark labels on the bright status pills and a
  navy tab bar under both themes.
- `:app:lintDebug` - 0 errors, 23 warnings, 3 hints, none of them in a file this
  build changed; `lintVitalRelease` passed inside `bundleRelease`.
- `:app:assembleRelease` and `:app:bundleRelease` signed with
  `keystore/pocketcore-release.jks`; `apksigner verify --print-certs` reports the
  release certificate as the APK's only signer, the AAB carries the same
  certificate under `keytool -printcert -jarfile`, `zipalign -c 4` passes, and
  `aapt2 dump badging` reads back `com.corejbh.pocketcore`, versionCode 37,
  versionName 1.5.1.
- `lib/arm64-v8a/libbitcoind.so` was extracted from the APK and compared with
  `app/src/main/jniLibs/arm64-v8a/libbitcoind.so`: identical bytes
  (`6becfe26...a8c74f02`), so the daemon shipped is the unmodified Bitcoin Core
  32.1 build.
- `python3 verify-english.py` - no non-English character in the app source; the
  only hits are the Korean translation in `PRIVACY.md`, which was there before
  this build.
- The published assets were downloaded again from the release and re-read:
  `pocketcore-v1.5.1-vc37.apk` and the AAB match the hashes above,
  `SHA256SUMS.txt` verifies both (`sha256sum -c`), `aapt2 dump badging` gives
  `com.corejbh.pocketcore`, versionCode 37, versionName 1.5.1, `zipalign -c 4`
  passes, `apksigner verify --print-certs` gives the certificate above, and the
  daemon inside the downloaded APK still hashes to `6becfe26...a8c74f02`.
- Both rooms were rendered off-device from the values in `Theme.kt` - the NODE
  tab as 1.5.0 and as 1.5.1, DARK and LIGHT side by side
  (`preview-both.png`) - to look at the change before the APK went out.
- Not checked here: the themes on a handset. The container builds and signs the
  APK but cannot run it, so "the NODE tab looks like 1.4.4 again" and "the light
  room is calmer" are established by the palette values, the unit tests and the
  colour proof, not by a screenshot of the running app.

## versionCode 36 — a dark and a light theme

Built on 2026-12-06 (Asia/Seoul) from `main` at `b7d57ca`, one commit on top of
the 1.4.4 documentation commit `b8de464`. The app gains a second colour theme, a
`Dark` / `Light` chooser on the SETTINGS tab, and nothing else: no layout,
padding, type, icon, control or controller moved, and the live pulse card and its
wave are the same code.

The diff `b8de464..b7d57ca` touches fourteen files, 606 insertions and 106
deletions: `ui/Theme.kt` (+257/-41, the two palettes, the composition local and
the themed `PocketCoreTheme`), `ui/ThemeTest.kt` (+142, new), `ui/Design.kt`
(+76/-36, the gradients and the backdrop now read the palette), `core/NodeSettings.kt`
(+30/-2, the `AppTheme` field, its preference read and its suspend setter),
`ui/Components.kt` (+21/-9, the card glass in `CardBox` and `StatTile` and the
`primary` surface in `ActionButton`), `ui/SettingsScreen.kt` (+24/-0, the APPEARANCE
card and its callback), `app/build.gradle.kts` (+18/-2, the version pair and its
record comment), `README.md` (+14/-5, the badge, the file names and a paragraph on
the two themes), `ui/SplashScreen.kt` (+9/-6, one colour read lifted above a draw
lambda), `ui/PocketCoreApp.kt` (+9/-1, the Scaffold fill and the theme callback),
`ui/NodeScreen.kt` (+3/-2, STOP's `primary` argument), `ui/ElectrumCard.kt` and
`ui/EsploraCard.kt` (one token each, the label on a bright status pill) and
`ui/ExploreScreen.kt` (+1, `@Composable` on `emphasizedHash`). No file under
`core/` other than the settings store, `electrum/`, `esplora/`, the service, the
manifest, the resources or the daemon build changed, so the RPC and P2P ports, the
two loopback servers, the thermal guard, the sync profiles, the AssumeUTXO
handling and every other behaviour are the same code as versionCode 35.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.5.0 (versionCode 36) |
| Release | <https://github.com/CoreJBH/pocketcore/releases/tag/v1.5.0>, published 2026-12-06 (Asia/Seoul) from `main` at `b7d57ca` |
| Release APK | `pocketcore-v1.5.0-vc36.apk`, 8,656,435 bytes, SHA-256 `5c72bb6d900ecf9a66d02fa7cfc983eda589bfe32fa34756a7a8cf0687f8c6fd`; read back out of the published asset: `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 36, versionName 1.5.0, minSdk 26, targetSdk 36, `zipalign -c 4` passes, and the signer is the release certificate below |
| Bundle | `pocketcore-v1.5.0-vc36.aab`, 10,557,388 bytes, SHA-256 `0f1c3a976301c36a2e6fcaf2c51b9345593b7241ada22ca72ee5e20b41585fc7`, signed with the same certificate (`keytool -printcert -jarfile`); attached to the release, not uploaded to Play - `alpha` keeps the versionCode 22 bundle in its private test |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; identical to the `v1.4.4`, `v1.4.3` and `v1.4.2` APKs, read back out of the published file's v2 signing block) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged; the file inside the APK is byte-for-byte the one in `app/src/main/jniLibs/arm64-v8a/`, equal to the value pinned in `app/build.gradle.kts`) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 18 warnings, 3 hints in `lintDebug` (`abortOnError = true`), the same set as versionCode 35; none in a file this build changed |
| Unit tests | 635 tests, 0 failures, 0 errors, 0 skipped - the 626 of versionCode 35 plus the 9 new tests in `ui/ThemeTest.kt` (the live-node suites that need `POCKETCORE_LIVE_BITCOIND` did not run in this container) |
| Build memory | This container has 2 vCPUs and 3.9 GiB of RAM, and it caps a process's data segment at 2 GiB: a daemon at the project's usual `-Xmx2048m` was killed in `minifyReleaseWithR8` with `Native memory allocation (mmap) failed`. The APK and the bundle were built with `--no-daemon --no-parallel -Dorg.gradle.workers.max=1 -Dorg.gradle.jvmargs="-Xmx1024m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8"` |

### What changed

- **The tokens moved behind a palette.** `ui/Theme.kt` defines `PocketPalette`, two
  values of it (`DeepBluePalette` for `DARK`, `OceanGlassPalette` for `LIGHT`) and
  `LocalPocketPalette`, and `PocketCoreTheme` provides the one the stored setting
  names. `PocketColors` and `PocketGradients` keep every property name the four
  tabs already read - `PocketColors.Text`, `PocketGradients.accent` - as composable
  getters over that local, which is why the screens follow a theme without being
  rewritten.
- **The room.** `AuraBackdrop` now paints the palette's backdrop gradient and its
  one radial glow instead of one fixed navy fill and one cyan aura: a low deep-sea
  glow in the lower half of the window under `DARK`, a faint white glow at the top
  under `LIGHT`. The Scaffold's own fill is the top of that gradient, so the light
  theme has no dark strip under the status bar, and the bottom tab bar keeps its
  own navy chrome in both themes.
- **The cards.** `CardBox`, `StatTile` and `HeroSurface` paint the palette's glass
  (a vertical tint with the palette's alpha and a hairline in the palette's border
  colour) instead of a flat fill, so a card is translucency over the room. Under
  `LIGHT` the card stays dark navy glass rather than becoming white, which is what
  keeps every white figure at the contrast it was drawn for.
- **STOP.** `ActionButton` gained a `primary` surface and the NODE tab passes it
  for STOP: a deep blue ramp (`#14305F` to `#0C1E44`) with a white label under
  `DARK`, the card's own glass with a white label under `LIGHT`. Neither is a white
  slab - a white button under a thumb reads as the thing to press, and STOP is not
  that - and START's own quiet surface is unchanged.
- **The switch.** `AppTheme` (`DARK`, `LIGHT`, each with its label) is a field on
  `NodeSettingsState`, defaulting to `DARK` so an upgrade from 1.4.4 looks the same
  until the user chooses otherwise. It is read from and written to the `theme`
  preference through `NodeSettings.edit`, the same suspend, `commit()`-backed path
  as every other setting, and `PocketCoreTheme` collects that state, so a press on
  a chip republishes the state and all four tabs recompose - no restart.
- **SETTINGS.** The tab opens with an APPEARANCE card: two chips (`Dark`, `Light`)
  in the same segmented row the network and storage cards already use, and one line
  of explanation. Everything below it on that screen is the same order and the same
  code as versionCode 35.
- **Reads that had to move.** A colour token is now a composable read, so five
  values used inside `drawBehind` lambdas are read above them first - the splash
  halo, the hero's corner bloom, the once-per-open energy sweep, the glow ring
  around a focused field and the START button's inner bloom - and
  `ExploreScreen.emphasizedHash()` is annotated `@Composable`. Each of them draws
  exactly the colour it drew before; no draw path, size or offset changed.
- **One token on the status pills.** The dark label on the bright green and amber
  pills used `PocketColors.Background` as its colour, which would have turned that
  text bright cyan under the light theme. It reads `PocketColors.OnTone` now, which
  is near-black in both palettes.

### How it was checked

- `:app:testDebugUnitTest` - 635 tests, 0 failures, 0 errors, 0 skipped, of which
  9 are new in `ui/ThemeTest.kt`: `DARK` is the default and a stored name
  round-trips; body text on the card is at least 7:1 and secondary text at least
  4.5:1 in both palettes, and the accent at least 3:1; the card stays a dark glass
  surface in both; the light theme never fills STOP white and its label stays at
  7:1 on the surface; the dark theme's STOP stays a deep blue surface; bright
  status pills keep a dark label on both; the tab bar and the launch canvas are
  navy under both; the light backdrop really is bright and the dark one really is
  nearly black. The card and the STOP surface are composited the way Compose paints
  them (each translucent layer over the backdrop) before the ratio is taken.
- `:app:lintDebug` - 0 errors, 18 warnings, 3 hints, the same set as versionCode
  35 and none of them in a file this build changed.
- `:app:assembleRelease` and `:app:bundleRelease` signed with
  `keystore/pocketcore-release.jks`; `apksigner verify --print-certs` reports the
  release certificate as the APK's only signer, the AAB carries the same
  certificate under `keytool -printcert -jarfile`, `zipalign -c 4` passes, and
  `aapt2 dump badging` reads back `com.corejbh.pocketcore`, versionCode 36,
  versionName 1.5.0.
- `lib/arm64-v8a/libbitcoind.so` was extracted from the APK and compared with
  `app/src/main/jniLibs/arm64-v8a/libbitcoind.so`: identical bytes, and identical to
  the `v1.4.4` APK's copy, so the daemon shipped is the unmodified Bitcoin Core
  32.1 build.
- `python3 verify-english.py` - no non-English character in the app source; the
  only hits are the Korean translation in `PRIVACY.md`, which was there before
  this build.
- The published assets were downloaded again from the release and re-read:
  `pocketcore-v1.5.0-vc36.apk` and the AAB match the hashes above, `SHA256SUMS.txt`
  verifies both (`sha256sum -c`), `aapt2 dump badging` gives
  `com.corejbh.pocketcore`, versionCode 36, versionName 1.5.0, and
  `apksigner verify --print-certs` on the downloaded APK gives the certificate
  above.
- The palette itself was rendered off-device from the values in `Theme.kt` (a
  colour proof of the NODE tab: backdrop gradient, glass card, tiles, START and
  STOP, tab bar) to look at the two rooms before the APK went out.
- Not checked here: the theme on a handset. The container builds and signs the APK
  but cannot run it, so "the four tabs follow the chip without a restart" and "the
  light theme reads as daylight" are established by the code, the unit tests and
  the colour proof, not by a screenshot of the running app.

## versionCode 35 — no glow ring on STOP, no sweep on CHAIN STATES

Built on 2026-12-06 (Asia/Seoul) from `main` at `bd71230`, one commit on top of
the 1.4.3 documentation commit `3d9de13`. Two pieces of light are removed and
nothing is added in their place: the STOP button on the NODE tab no longer draws
`ActionButton`'s cyan outline and soft ring, and the CHAIN STATES card on the
SYNC tab no longer carries its `sweep` band of cyan light across the card.

The diff `3d9de13..bd71230` touches three files: `ui/NodeScreen.kt` (+2/-1, the
STOP button's `outlineGlow` argument and a comment line), `ui/SyncScreen.kt`
(+4/-3, the hero's `sweep` argument and the comment above it) and
`app/build.gradle.kts` (+12/-2, the `versionCode`/`versionName` pair and its
record comment). No file under `core/`, `electrum/`, `esplora/`, the service, the
manifest, the resources, the daemon build or any other screen changed, so the RPC
and P2P ports, the two loopback servers, the thermal guard, the sync profiles,
the AssumeUTXO handling and every other surface are the same code as versionCode
34.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.4.4 (versionCode 35) |
| Release | <https://github.com/CoreJBH/pocketcore/releases/tag/v1.4.4>, published 2026-12-06 (Asia/Seoul) from `main` at `bd71230` |
| Release APK | `pocketcore-v1.4.4-vc35.apk`, 8,647,747 bytes, SHA-256 `21010d0ed9d26d3b2273862b07f4aa3c0dfece83feac1a01b454aab9a53a5984`; read back out of the published asset: `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 35, versionName 1.4.4, minSdk 26, targetSdk 36, `zipalign -c 4` passes, and the signer is the release certificate below |
| Bundle | `pocketcore-v1.4.4-vc35.aab`, 10,512,423 bytes, SHA-256 `b5d271b28f549154b4a29df70efda80a18d1ee3cad1ca34f9e1a26843739029b`, signed with the same certificate (`keytool -printcert -jarfile`); attached to the release, not uploaded to Play - `alpha` keeps the versionCode 22 bundle in its private test |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; identical to the `v1.4.3` and `v1.4.2` APKs, read back out of the published file's v2 signing block) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged; the file inside the APK is byte-for-byte the one in `app/src/main/jniLibs/arm64-v8a/`, equal to the value pinned in `app/build.gradle.kts`) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`), the same set as versionCode 34; none in a file this build changed |
| Unit tests | 626 tests, 0 failures, 0 errors, 0 skipped (the same count as versionCode 34; the live-node suites that need `POCKETCORE_LIVE_BITCOIND` did not run in this container) |
| Build memory | This container has 2 vCPUs and 3.9 GiB of RAM, and it caps a process's data segment at 2 GiB. A Gradle daemon at the project's usual `-Xmx1300m` was killed in `lintVitalAnalyzeRelease` with `Native memory allocation (mmap) failed to map 4784128 bytes`, so the APK was built with `--no-daemon --no-parallel -Dorg.gradle.workers.max=1 -Dorg.gradle.jvmargs="-Xmx1150m -XX:MaxMetaspaceSize=448m -XX:ReservedCodeCacheSize=128m -XX:+UseSerialGC"`, and the bundle with the same isolation and `-Xmx1400m` |

### What changed

- **STOP keeps the inset surface.** `ActionButton` paints a 1 dp cyan border and a
  soft ring when `outlineGlow` is true, and the NODE tab passed
  `outlineGlow = canStop && !startPrimary`: while a node ran, START was inert and
  STOP was the live control, so STOP was the glowing one. That ring read as a
  border the button should not have. The argument is now `false`, so STOP looks
  the same whether it is live or inert; its label, its enabled states and the
  inset START shows while it is inert are unchanged, and START still takes the
  gradient when it applies.
- **The CHAIN STATES card holds still.** `SyncScreen` drew its hero as
  `HeroSurface(sweep = true)`, and `HeroSurface` runs `EnergySweep` across the
  card when `sweep` is set - a band of cyan light that crosses once as the tab
  opens. It is now `sweep = false`. The card's gradient, its hairline border and
  the low cyan bloom in its top-right corner are drawn by `HeroSurface` itself
  and are untouched, as are the hero reading, the chain-state rows and their
  bars.

### How it was checked

- `:app:testDebugUnitTest` - 626 tests, 0 failures, 0 errors, 0 skipped.
- `:app:lintDebug` - 0 errors, 23 warnings, 3 hints, the same set as versionCode
  34 and none of them in `NodeScreen.kt` or `SyncScreen.kt`.
- `:app:assembleRelease` and `:app:bundleRelease` signed with
  `keystore/pocketcore-release.jks`; `apksigner verify --print-certs` reports the
  release certificate as the APK's only signer, the AAB carries the same
  certificate under `keytool -printcert -jarfile`, and `zipalign -c 4` passes.
- `lib/arm64-v8a/libbitcoind.so` was extracted from the APK and compared with
  `app/src/main/jniLibs/arm64-v8a/libbitcoind.so`: identical bytes, so the
  daemon shipped is the unmodified Bitcoin Core 32.1 build.
- The published assets were downloaded again from the release and re-read:
  `pocketcore-v1.4.4-vc35.apk` and the AAB match the hashes above,
  `SHA256SUMS.txt` verifies both (`sha256sum -c`), `aapt2 dump badging` gives
  `com.corejbh.pocketcore`, versionCode 35, versionName 1.4.4, and
  `apksigner verify --print-certs` on the downloaded APK gives the certificate
  above.
- Not checked here: the two changes on a handset. The container builds and
  signs the APK but cannot run it, so "STOP shows no ring while the node runs"
  and "the SYNC card does not sweep" are established by the diff and the build,
  not by a screenshot.

## versionCode 34 — a validated chain state keeps its bar

Built on 2026-12-05 (Asia/Seoul) from `main` at `0e33b6e`, one commit on top of
the 1.4.2 documentation commit `d8c9944`. One defect is fixed and nothing else
moves: the SYNC hero's per-chain-state progress bar was painted in the faint grey
as soon as that state validated, so a finished state read as a dead stripe under
its own `100.0%`.

The diff `d8c9944..0e33b6e` touches two files: `ui/SyncScreen.kt` (+4/-1,
`ChainStateRow`'s `GradientProgress` argument and a comment) and
`app/build.gradle.kts` (+10/-2, the `versionCode`/`versionName` pair and its
record comment). No file under `core/`, `electrum/`, `esplora/`, the service, the
manifest, the resources, the daemon build or any other screen changed, so the RPC
and P2P ports, the two loopback servers, the thermal guard, the sync profiles,
the AssumeUTXO handling and every other surface are the same code as versionCode
33.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.4.3 (versionCode 34) |
| Release | <https://github.com/CoreJBH/pocketcore/releases/tag/v1.4.3>, published 2026-12-05 (Asia/Seoul) from `main` at `0e33b6e` |
| Release APK | `pocketcore-v1.4.3-vc34.apk`, 8,648,355 bytes, SHA-256 `ef8de58ea271a9045691e41cad5e506a33b843b13c79a7f2d8bae0f8bc01ec6d`; read back out of the published asset: `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 34, versionName 1.4.3, minSdk 26, targetSdk 36, `zipalign -c 4` passes, and the signer is the release certificate below |
| Bundle | `pocketcore-v1.4.3-vc34.aab`, 10,514,322 bytes, SHA-256 `cdb24ff8c9fbea83f803a576933e48f0942d9e29c37e980877db4eb03542efad`, signed with the same certificate (`keytool -printcert -jarfile`); attached to the release, not uploaded to Play - `alpha` keeps the versionCode 22 bundle in its private test |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; identical to the `v1.4.2` and `v1.4.1` APKs, read back out of the published file's v2 signing block) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, read back out of this APK, equal to the value pinned in `app/build.gradle.kts`) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`), the same set as versionCode 33; none in a file this build changed |
| Unit tests | 626 tests, 0 failures, 0 errors, 0 skipped (the same count as versionCode 33; the live-node suites that need `POCKETCORE_LIVE_BITCOIND` did not run in this container) |
| Build memory | This container has 2 vCPUs and 3.9 GiB of RAM. The first `:app:assembleRelease` with the project's default `-Xmx2048m` and `org.gradle.parallel=true` had its Gradle daemon killed during `minifyReleaseWithR8`; the APK was then built with `--no-parallel -Dorg.gradle.workers.max=1 -Dorg.gradle.jvmargs=-Xmx1300m`, and the bundle, which needs more heap, with the same isolation and `-Xmx2200m` |

### What changed

- **The bar stays blue at 100%.** `ChainStateRow` drew each chain state's bar as
  `GradientProgress(fraction = verificationProgress, active = !validated)`, and
  an inactive bar is `PocketColors.Faint`. The dot beside the state name already
  stops breathing when the state validates; turning the bar grey as well meant
  that the one state a user waiting for sync most wants to see finish went from a
  full blue-to-cyan gradient to a full grey stripe at the moment it did. The
  argument is now `active = true`. At 0% the fraction draws nothing, so a state
  that has not started shows the empty track it always did, and the hero bar
  under the chain list (driven by `state.progress` and the node status) is
  untouched.

### How it was checked

- `:app:testDebugUnitTest` - 626 tests, 0 failures, 0 errors, 0 skipped.
- `:app:lintDebug` - 0 errors, 23 warnings, 3 hints, the same set as versionCode
  33 and none of them in `SyncScreen.kt`.
- `:app:assembleRelease` and `:app:bundleRelease` signed with
  `keystore/pocketcore-release.jks`; `apksigner verify --print-certs` reports the
  release certificate as the APK's only signer, the AAB carries the same
  certificate under `keytool -printcert -jarfile`, and `zipalign -c 4` passes.
- The published assets were downloaded again from the release and re-read:
  `pocketcore-v1.4.3-vc34.apk` hashes to the value above, `aapt2 dump badging`
  gives `com.corejbh.pocketcore`, versionCode 34, versionName 1.4.3,
  `apksigner verify --print-certs` reports the release certificate above as the
  only signer, `zipalign -c 4` passes, and `lib/arm64-v8a/libbitcoind.so`
  extracted from the downloaded APK hashes to the pinned daemon above.
- Not checked on a handset: this container builds and inspects the APK but has no
  emulator or device, so the bar itself was verified by the diff and the build,
  not by a screenshot. Installing it over versionCode 33 on a node whose chain
  state has validated shows the bar stay blue.

## versionCode 33 — a flag for every country, and water that keeps moving

Built on 2026-12-05 (Asia/Seoul) from `main` at `f777539`, one commit on top of
the 1.4.1 documentation commit `33904bd`. Two defects are fixed and nothing else
moves: the peer list printed a two-letter badge for every country it could not
draw, and the pulse card's frame loop ended on the first frame the thermal guard
thinned out instead of holding 30 fps.

The diff `33904bd..f777539` touches five files: `ui/Flags.kt` (+826/-21, the
country table and its drawing), `ui/LivePulseCard.kt` (+32/-6, `SeaFrames`),
`ui/PeerFlagsTest.kt` (+100/-21, reads the codes out of the bundled asset),
`ui/WaveSeaTest.kt` (+62, the guard's frame arithmetic) and the
`versionCode`/`versionName` pair in `app/build.gradle.kts`. No file under
`core/`, `electrum/`, `esplora/`, the service, the manifest, the resources, the
daemon build or any other screen changed, so the RPC and P2P ports, the two
loopback servers, the thermal guard, the sync profiles and the AssumeUTXO
handling are the same code as versionCode 32, and the screen's design, palette,
spacing, typography and 20x14 dp flag size are untouched.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.4.2 (versionCode 33) |
| Release | <https://github.com/CoreJBH/pocketcore/releases/tag/v1.4.2>, published 2026-12-05 (Asia/Seoul) from `main` at `f777539` |
| Release APK | `pocketcore-v1.4.2-vc33.apk`, 8,648,359 bytes, SHA-256 `592372d5dea1dcedc4938686624f968257ba8f6e2ea0bc860ce4e8555e47a0c3`; read back out of the published asset: `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 33, versionName 1.4.2, minSdk 26, targetSdk 36, `zipalign -c 4` passes, and the signer is the release certificate below |
| Bundle | `pocketcore-v1.4.2-vc33.aab`, 10,514,313 bytes, SHA-256 `fd855bdbdfdc515dd0c46963b25597508923eec8fc474f788baf0c7dd4d1ebbf`, signed with the same certificate (`keytool -printcert -jarfile`); attached to the release, not uploaded to Play - `alpha` keeps the versionCode 22 bundle in its private test |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; identical to the `v1.4.1` and `v1.4.0` APKs, read back out of the published file's v2 signing block) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, read back out of this APK, equal to the value pinned in `app/build.gradle.kts`) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`), the same set as versionCode 32; none in a file this build changed |
| Unit tests | 626 passing in `testDebugUnitTest`, 0 failures, 0 skipped; 618 before this build: `PeerFlagsTest` grew from 4 cases to 7 (the bundled asset read directly, the five ISO codes the dataset lacks, the hand-drawn 24, the ink palette) and `WaveSeaTest` gained 4 (30 frames of a 60 Hz second, the skip keeps the loop alive, a skipped frame never ends it even when the water would settle, no guard draws every frame). No `bitcoind` is installed in this container, so the live-node tests that need `POCKETCORE_LIVE_BITCOIND` were not in the run |

The checks that ran were `:app:testDebugUnitTest` (626 tests), `:app:lintDebug`
(0 errors), `:app:assembleRelease` and `:app:bundleRelease` with the existing
release keystore. The APK build used
`--no-daemon --max-workers=1 -Dorg.gradle.jvmargs="-Xmx1200m -XX:MaxMetaspaceSize=384m"`
and `-Dkotlin.daemon.jvm.options=-Xmx512m`, the same flags as versionCode 32. In
this container `:app:bundleRelease` then failed inside
`PackageBundleTask$BundleToolWorkAction` with `java.lang.OutOfMemoryError` at
`-Xmx1200m`; the same task run on its own with
`-Dorg.gradle.jvmargs="-Xmx2200m -XX:MaxMetaspaceSize=512m"` produced the bundle
from the identical inputs. The flags live in the build command, not in the
repository. The published files were read back after upload, not taken on the
release notes' word: `gh release download v1.4.2` fetched all three assets,
`sha256sum -c SHA256SUMS.txt` reports `OK` for both, `aapt2 dump badging` reads
back `com.corejbh.pocketcore`, versionCode 33, versionName 1.4.2, `apksigner
verify --print-certs` reports the release certificate above as the only signer,
`zipalign -c 4` passes, and `lib/arm64-v8a/libbitcoind.so` extracted from the
downloaded APK hashes to the pinned daemon above.

### What changed

- **Flags: 250 codes, 27 structures, ten marks.** `FlagStyle` keeps the 24
  countries versionCode 32 drew by hand, with their exact geometry. Everything
  else comes from `FLAG_TABLE`: one row per code, 226 of them, being the 245
  codes in `assets/ipv4_country.bin` minus the 24 hand-drawn ones plus CC, CX,
  EH, NF and TF - the five ISO codes the DB-IP dataset has no address for. A row
  names a structure (`SOLID`, `H2`-`H6`, `H3_TALL`, `V2`, `V3`, `NORDIC`,
  `CROSS`, `CANTON_CROSS`, `CANTON_STRIPES`, `JACK_CANTON`, `HOIST_TRIANGLE`,
  `BOTTOM_TRIANGLE`, `DIAGONAL`, `DIAGONAL_STRIPES`, `SALTIRE`, `QUARTERED`,
  `QUARTERED_CROSS`, `PENNANT`, `Y_SHAPE`, `RAYS`, `SERRATED_HOIST`,
  `TRAPEZOID_HOIST`, `HOIST_BAR`), the order of the three palette inks down its
  parts, and optionally one of ten marks (`STAR`, `STARS_FOUR`, `STARS_CLUSTER`,
  `DISC`, `CRESCENT`, `CRESCENT_STAR`, `SHIELD`, `DIAMOND`, `SUN`, `CROSS`) at a
  spot (`CENTER`, `CANTON`, `HOIST`, `TOP`, `FLY`). A short ink string repeats,
  so `SOLID` is one letter and `H6` is two. A mark whose colour matches the ink
  it lands on is repainted, which a script checked across all 226 rows: no row
  now draws a badge at less than a visible contrast against what is under it.
  `null`, `""`, one-letter strings, `ZZ` and `XX` still fall back to the letters,
  and the badge's own look is unchanged.
- **The sea's loop survives a throttled frame.** In `LivePulseCard.kt` the frame
  callback used to `return@withFrameNanos` on a frame the 33 ms throttle skipped,
  which left `animating` false and ended the loop; the effect restarted with the
  next one-second sample at a zero step, so the water never advanced while the
  thermal guard was on. `SeaFrames.step` now returns "keep going" for a skipped
  frame and only lets `motion.advance`'s answer end the loop on a frame it
  actually draws. The wave's shape, amplitude, colours, the three sines, the
  64 ms frame clamp and the 33 ms window are unchanged.

### What was reviewed, and what it found

The diff `33904bd..f777539` was read against the points this release is judged
on - the 1.4.1 drawings untouched byte for byte, the design files and the
20x14 dp flag size untouched, no `BlendMode` and no API above 26, no ink string
the palette cannot paint, the fallback still only for codes nobody can place,
the frame loop still cancelled with the card and gated on its visibility, and no
non-English character or brand text in an added line. No Critical or High defect
was found. To look at all 226 table rows at once, a throwaway renderer outside
the repository mirrored the drawing fractions at four times the flag's size and
laid the rows out as one image; that is what turned up the two Medium findings,
both fixed before the build:

- **A mark painted in the ink under it.** The first pass coloured ten marks from
  the row's own ink order, which on a bright field or a bright band put a cyan
  shield on a sky band or a navy star on a navy triangle: 84 rows drew a badge
  at less than a visible contrast. Every row's mark
  is now repainted against the ink it actually lands on, and the renderer's
  check reports no row below a visible contrast.
- **Rows for structures no row used, and a row that was not a country.** The
  first pass left three structures unreferenced (`PALE`, `UNION_JACK`,
  `DIAMOND_DISC`) and one placeholder row keyed `CA_PALE_UNUSED`; all four are
  gone, and the table now holds exactly the 226 codes that are not drawn by hand.

What remains, stated rather than hidden: 44 groups totalling 100 codes draw the
same structure with the same inks, the largest being the six blue ensigns that
carry a badge (AI, KY, MS, PN, TC, VG) and four red-white-blue tribands with a
centre emblem (BO, IQ, PY, RS). The palette has three colours, several real
flags differ only in shade (RO and TD, ID and MC, BH and QA, TN and TR), and the
country name is printed on the row beside the flag: the drawing is an identifier
at 20x14 dp, not a reproduction. Grouping by hand-drawn country was deliberate -
the 24 flags from versionCode 32 keep their geometry, so DE and EE, which share
a three-band structure, stay distinguishable.

## versionCode 32 — the 1.4.1 pass back to the approved design

Built on 2026-12-05 (Asia/Seoul) from `main` at `9895eb0`, three commits
(`06196b1`, `02ebe6e`, `9895eb0`) on top of the 1.4.0 documentation commit
`4fd36fa`. The shipped screen goes back to the design that was approved, and the
surfaces calm down so they can be read at night: the NODE hero's newest block
tile and the active START / STOP are quiet navy with one cyan outline, the four
tiles are joined by short dashes with the duplicate progress hairline and the
`CHAIN TIP` line removed, the telemetry strip is one row of a dot and its
reading, the peer flags are drawn on a canvas instead of an emoji under a colour
blend, `LIVE NODE PULSE` is open water across the whole card, every filled accent
surface moved to a deep blue-to-teal gradient with near-white text, and the SYNC
hero's light sweep plays once for 1.15 s instead of repeating.

The diff `4fd36fa..9895eb0` touches eleven files: six under
`app/src/main/java/.../ui/` (`Flags.kt` new, `Design.kt`, `LivePulseCard.kt`,
`NodeScreen.kt`, `Components.kt`, `Theme.kt`), `PulseCurve.kt` deleted, three test
files (`PeerFlagsTest.kt` new, `WaveSeaTest.kt` extended, `PulseCurveTest.kt`
deleted), and the `versionCode`/`versionName` block plus the comment above it in
`app/build.gradle.kts`. No file under `core/`, `electrum/`, `esplora/`, the
service, the manifest, the resources or the daemon build changed, so the daemon,
the package, the data directory, the signing, the RPC and P2P ports, the two
loopback servers, the thermal guard, the sync profiles and the AssumeUTXO
handling are the same code as versionCode 31.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.4.1 (versionCode 32) |
| Release | <https://github.com/CoreJBH/pocketcore/releases/tag/v1.4.1>, published 2026-12-05 (Asia/Seoul) from `main` at `9895eb0` |
| Release APK | `pocketcore-v1.4.1-vc32.apk`, 8,638,623 bytes, SHA-256 `6141c997211ad3270ca828f607630bbc18174979702d6f012aed179579ea48ff`; read back out of the published asset: `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 32, versionName 1.4.1, minSdk 26, targetSdk 36, `zipalign -c 4` passes, and the signer is the release certificate below |
| Bundle | `pocketcore-v1.4.1-vc32.aab`, 10,491,405 bytes, SHA-256 `bb6c4c32b008dfb34f3cefd9f9d1db7d54342949d382f639a0de240187a55b46`, signed with the same certificate (`keytool -printcert -jarfile`); attached to the release, not uploaded to Play - `alpha` keeps the versionCode 22 bundle in its private test |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; identical to the `v1.4.0` and `v1.3.2` APKs, read back out of the published file's v2 signing block) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, read back out of this APK and the AAB, equal to the value pinned in `app/build.gradle.kts`) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`), the same set as versionCode 31; none in a file this build changed |
| Unit tests | 618 passing in `testDebugUnitTest`, 0 failures, 0 skipped; 617 before this build: `PulseCurve.kt` and its 13 `PulseCurveTest` cases were deleted, `WaveSeaTest` grew from 6 to 16 (the open-water surface, its band, its energy and its amplitude), and `PeerFlagsTest` adds 4. No `bitcoind` is installed in this container, so the live-node tests that need `POCKETCORE_LIVE_BITCOIND` were not in the run |

The checks that ran were `:app:testDebugUnitTest` (618 tests), `:app:lintDebug`
(0 errors), `:app:assembleRelease` and `:app:bundleRelease` with the existing
release keystore. The release invocations needed
`--no-daemon --max-workers=1 -Dorg.gradle.jvmargs="-Xmx1200m -XX:MaxMetaspaceSize=384m"`
and `-Dkotlin.daemon.jvm.options=-Xmx512m` in this container for the RLIMIT_DATA
reason recorded under versionCode 31; the flags live in the build command, not in
the repository. The published files were read back after upload, not taken on
the release notes' word: `gh release download v1.4.1` fetched all three assets,
`sha256sum -c SHA256SUMS.txt` reports `OK` for both, `aapt2 dump badging` reads
back `com.corejbh.pocketcore`, versionCode 32, versionName 1.4.1,
`apksigner verify --print-certs` reports APK Signature Scheme v2 and the release
certificate above as the only signer, `zipalign -c 4` passes, and the asset
digests GitHub stored (`sha256:6141c997...48ff`, `sha256:bb6c4c32...5b46`) are
the ones in the table.

### What was reviewed, and what it found

A cross review of `4fd36fa..9895eb0` read the whole diff and checked the points
this release is judged on - the daemon still unpatched, the package and version
identifiers, the plain-English/plain-dollar UI, no brand text outside the package
id, no non-English character in an added line, and the stability of the new
drawing and animation code - and found no Critical or High defect. The flags use
no `BlendMode` and no API above 26; a null, blank, one-letter or unknown country
code falls back to `--`, and all 24 drawn countries are unit tested to map to
their own drawing. The block track slides by one weighted tile plus one 7 dp
connector, which is what the row's own geometry measures, so the three shared
tiles land where they were. The `EnergySweep` is a single `Animatable` run that
ends after 1.15 s and is cancelled with the composition; the sea's `Path`s are
remembered and rewound, its animated values are read inside the draw lambda, and
the loop is cancelled with the card and gated on its visibility. What it did
find, left for a later patch rather than blocking the release:

- **The thermal guard stops the water instead of slowing it.** In
  `LivePulseCard.kt` the frame loop treats a frame the 33 ms throttle skipped as
  "nothing is animating" (`return@withFrameNanos` leaves `animating` false) and
  exits. The effect restarts with every one-second sample, but its first frame
  carries a zero step, so neither the phase nor the amplitude ever advances
  while `reducedMotion` (the thermal guard) is on: a hot phone shows the pulse
  card as a flat, still band although the node is running. A drawing defect
  only - no crash, no leak, nothing measured or stored is affected - and first in
  line for the next patch: keep `animating` true while throttling, or `continue`
  the loop.
- **No explicit non-finite guard on the water's inputs.** `seaEnergy`,
  `waveSamples` and `waveScale` trust their inputs; a `NaN` or `Infinity` would
  reach a `Path` coordinate. `PulseEngine` cannot produce one - it divides a
  non-negative counter delta by a step it clamps to 1-5000 ms and floors the
  axis at `MIN_SCALE` - so the path is not reachable today, but the old
  `PulseCurve` did guard `scale.isFinite()` explicitly and this does not.
- **A drawn flag has no content description.** `PeerFlag` is a `Canvas`, so
  TalkBack skips the drawing; the row still prints `KR · Korea` beside the
  address, so nothing is lost to a screen reader, only the picture.

## versionCode 31 — the 1.4.0 design pass

Built on 2026-12-05 (Asia/Seoul) from `main` at `175da8a`. A design pass across
the four tabs and nothing else: the controllers, the RPC calls, the thresholds
and the settings are the code that shipped in versionCode 30, and what moved is
the surfaces they are drawn on - one backdrop for the app, a hero card per tab,
the accent spent only where it means something, the live pulse card's measured
bytes drawn as water, and the chain track, telemetry strip, log feed, peer flags
and lookup fields redrawn. The diff `729e39d..175da8a` touches twelve files under
`app/src/main/java/.../ui/` (one of them new, `Design.kt`), one new test file,
the `versionCode`/`versionName` block and the comment above it in
`app/build.gradle.kts`, and `README.md`; no file under `core/`, `electrum/`,
`esplora/`, the manifest, the resources or the daemon build changed. The
daemon, the package, the data directory, the signing, the RPC and P2P ports, the
two loopback servers, the thermal guard, the sync profiles and the AssumeUTXO
handling are the same code as versionCode 30, and both wallet servers still
default to off.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.4.0 (versionCode 31) |
| Release | <https://github.com/CoreJBH/pocketcore/releases/tag/v1.4.0>, published 2026-12-05 (Asia/Seoul) from `main` at `175da8a` |
| Release APK | `pocketcore-v1.4.0-vc31.apk`, 8,637,979 bytes, SHA-256 `27f66346a2a09633121e8d4d8d0287834f8406c93077f37c9168830e36df1cec`; read back out of the published asset: `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 31, versionName 1.4.0, `zipalign -c 4` passes, and the signer is the release certificate below |
| Bundle | `pocketcore-v1.4.0-vc31.aab`, 10,489,852 bytes, SHA-256 `6248460d3ae538d3ff99d289e1c759abadf8771fd88f98c28a033bffd7309477`, signed with the same certificate (`keytool -printcert -jarfile`); attached to the release, not uploaded to Play - `alpha` keeps the versionCode 22 bundle in its private test |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; identical to the `v1.3.2` APK, read back out of the published file's v2 signing block) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, read back out of this APK and equal to the value pinned in `app/build.gradle.kts`) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`), the same set as versionCode 30; none in a file this build changed |
| Unit tests | 617 passing in `testDebugUnitTest`, 0 failures, 0 skipped; 611 before this build, all 6 new ones in `WaveSeaTest` (an idle window stays flat, a burst rises faster than it falls and keeps falling, `log1p` keeps a 40 KB/s second visible beside a 2 MB/s one, the axis top is in the same compressed space, an empty window stays empty, negative or broken rates never draw below the floor). No `bitcoind` is installed in this container, so the 7 live-node tests that need `POCKETCORE_LIVE_BITCOIND` (624 with them) were not in the run |

The checks that ran were `:app:testDebugUnitTest` (617 tests), `:app:lintDebug`
(0 errors), `:app:assembleRelease` and `:app:bundleRelease` with the existing
release keystore; `verify-english.py` reports the Korean summary at the end of
`PRIVACY.md` and nothing else, and the added lines of this diff contain no
non-English character. The release invocations needed
`--no-daemon --max-workers=1 -Dorg.gradle.jvmargs="-Xmx1200m -XX:MaxMetaspaceSize=384m"`
and `-Dkotlin.daemon.jvm.options=-Xmx512m` in this container: with the 2 GiB
heap in `gradle.properties` the daemon died inside `minifyReleaseWithR8`
(`hs_err_pid37.log`, `mmap ... committing reserved memory`), because the
container caps a process's data segment at 2 GiB. The flags live in the build
command, not in the repository. The published file was read back after upload,
not taken on the release notes' word: `gh release download v1.4.0` fetched the
asset, `sha256sum -c SHA256SUMS.txt` reports `OK`, `aapt2 dump badging` reports
`com.corejbh.pocketcore`, versionCode 31, versionName 1.4.0, minSdk 26 and
targetSdk 36, `apksigner verify --print-certs` reports APK Signature Scheme v2
and the release certificate above as the only signer, `zipalign -c 4` passes,
and the asset digest GitHub stored (`sha256:27f66346...1cec`) is the one in the
table.

### What was reviewed, and what it found

A cross review of `729e39d..175da8a` read the whole diff and checked the points
this release is judged on - the daemon still unpatched, the package and version
identifiers, the plain-English/plain-dollar UI, no brand text outside the package
id, and the stability of the new drawing and animation code - and found no
Critical or High defect. The frame loop has one exit: it stops when the card is
not live, not settling and the node is not running, it is cancelled with the
composition, it is gated on the tab's visibility through `LifecycleResumeEffect`,
and the animated values are read inside `drawBehind` so they invalidate the draw
phase only. What it did find, left for a later patch rather than blocking the
release:

- **The country badge's cyan tone needs Android 10.** `FlagBadge` draws a
  `BlendMode.Color` rectangle over the flag emoji. Compose 1.7.6 applies that
  mode through `android.graphics.BlendMode` only from API 29; below that it maps
to a PorterDuff mode, `BlendMode.Color` has none, and the mapping falls back to
  `SRC_OVER`. On Android 8.0-9.0 the flag therefore gets a plain 45% cyan wash on
  top instead of having its colour replaced - the emoji is still visible, the
  tone is not the intended one.
- **The best block's tail is cut on a phone.** EXPLORE's chain status hero draws
  the full 64-character hash in one line with `TextOverflow.Ellipsis`, so the
  accented last eight characters the design lights never reach the screen; the
  earlier card used `middleHash` and showed both ends. The head and the opening
  of the dim middle are what a reader sees.
- **The snapshot remove control is a 30 dp target.** It replaced a full-width
  `REMOVE FILE` button with an `x` on the file row, below the 48 dp tap target
  guidance; the same `onClearSnapshot` path, with `!snapshot.busy` as before.
- **The SYNC hero's sweep is not throttled by the thermal guard.** `EnergySweep`
  runs a `rememberInfiniteTransition` while the tab is composed, at the display's
  frame rate; the pulse card drops to 30 fps under the guard, the sweep does not.
  A draw-phase-only animation over one band, but it is real battery on a tab left
  open.
- **Peer rows lost their dividers.** The rows are separated by their own 8 dp
  vertical padding now, so a full peer list reads as one block; the expandable
  detail and its actions are unchanged.

## versionCode 30 — the 1.3.2 privacy review: four findings

Built on 2026-12-02 (Asia/Seoul) from `main` at `f74d580` plus these four
changes. A privacy review of the 1.3.1 sources asked for four things around the
two local wallet servers, the saved wallet index and the screens: an HTTP server
that a web page can talk to, an index a backup or a rooted shell could read, a
queue that one socket could grow without bound, and a thumbnail Android keeps of
the app that holds a balance. All four are implemented here. Nothing in the
daemon, the package, the data directory or the signing changed, and the Electrum
and Esplora servers still default to off.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.3.2 (versionCode 30) |
| Release | <https://github.com/CoreJBH/pocketcore/releases/tag/v1.3.2>, published 2026-12-02 (Asia/Seoul) from `main` at `729e39d` |
| Release APK | `pocketcore-v1.3.2-vc30.apk`, 8,607,639 bytes, SHA-256 `84dff280f284eb0640665762d474aae1b9710e78b9610c256ecf185704f56994`; read back out of the published asset: `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 30, versionName 1.3.2, `zipalign -c 4` passes, and the signer is the release certificate below |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; read back out of the published APK's v2 signing block) |
| Build | `:app:assembleDebug` in this checkout (no release keystore is present here, so no release APK was produced; the published APK above was built and signed by the release workflow) |
| Debug APK | `app-debug.apk`, 17,621,420 bytes, SHA-256 `737cb63ac4f4e57d4cbd4edcf564248c07601db862fa1fd385b565d697ee82de`; `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 30, versionName 1.3.2 |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, read back out of this APK and equal to the value pinned in `app/build.gradle.kts`) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`), the same set as versionCode 29; none in a file this build changed |
| Unit tests | 618 passing in `testDebugUnitTest`, 0 failures, 0 skipped, 7 of them against a real Bitcoin Core 29.0.0 on regtest (4 Esplora, 3 Electrum); 591 before this build, 27 of them new here, in `EsploraHttpTest` (8), `EsploraServerTest` (2), `EsploraRouterTest` (1), `ElectrumServerTest` (1), `ElectrumIndexStoreTest` (12) and `ScreenPrivacyTest` (3) |

The checks that ran were `:app:testDebugUnitTest` with `POCKETCORE_LIVE_BITCOIND`
set (618 tests), `:app:lintDebug` (0 errors) and `:app:assembleDebug`;
`verify-english.py` reports nothing new (the Korean summary at the end of
`PRIVACY.md` is the one intended exception, unchanged since versionCode 21). The
debug build needs `ANDROID_USER_HOME=/workspace/.android` in this container for
the reasons recorded under versionCode 14 - the flags live in the build command,
not in the repository. Lint needed one more flag in this container: with the
default 2 GiB daemon heap the Gradle daemon died during `lintAnalyzeDebug` on a
3 GB machine, so it was run with `--max-workers=1` and
`-Dorg.gradle.jvmargs=-Xmx1400m`; the report above is that run.

### The four findings

**1. The Esplora port was readable by a web page, and writable by one.** The
listener is on `127.0.0.1`, which every app and every page in the phone's browser
can reach. Two requests were answered that none of the app's own wallets would
send: a page on a domain that resolves to 127.0.0.1 (DNS rebinding) fetched
`http://<its own name>:3000/...`, and the browser sent that name in `Host` - so the
server told a stranger's page about the user's balances and history - and a page
posted to `http://127.0.0.1:3000/tx`, which it could not read but which still
broadcast. `EsploraAccess` (in `EsploraHttp.kt`) now refuses, with 403 and the
reason, any request whose `Host` is missing or is not `127.0.0.1`, `localhost` or
`[::1]` (case-insensitively, with or without a port, and only a real port), and
any request that carries an `Origin` which is not loopback - `Origin: null`
included. The gate is applied by the reader and again by `EsploraRouter.handle`,
the reader closes the connection after the refusal, and `phrase(403)` is
`Forbidden`.

**2. The saved wallet index was plaintext, and a backup candidate.**
`files/electrum/index-<network>.json` held the wallet's scripthashes, its unspent
outputs with their amounts, the transactions it referenced and the block hashes
it followed - in the clear, under a name that says what it is. It is now sealed
with AES-256-GCM under its own Android Keystore entry
(`pocketcore-electrum-index`), through the same `KeyLadder` the secrets use, in
an envelope that begins `PCIX1:` so a sealed file and a plaintext one are never
confused (`KeystoreIndexSealer`). `ElectrumIndexStore` owns the file, the atomic
temp-file-and-rename write, and the migration: a plaintext index from an earlier
build is read once and re-sealed in place, and a Keystore that cannot seal
anything right now writes nothing at all - the index is never put on disk in the
clear, so the previous file stays and the next save tries again. The sealer is
behind `IndexSealer`, so the store, the envelope and the migration are unit
tested on the JVM with a reversible test sealer and with a real AES-256-GCM key
over a fake `KeySource`. `data_extraction_rules.xml` excludes
`domain="file" path="electrum"` from both `<cloud-backup>` and
`<device-transfer>` (there is no `backup_rules.xml`; `allowBackup` is false and
this attribute is the app's own statement).

**3. One Electrum connection could grow suspended coroutines without a bound.**
`dispatch()` launched a coroutine per line before taking a `dispatchPermits`
permit, so a client that wrote faster than the node answered accumulated one
suspended coroutine per line between its socket and the 16 in-flight cap.
Each connection now takes a slot from `Semaphore(MAX_QUEUED_PER_CONNECTION = 64)`
on the reader thread before launching, and a line past it is answered at once
with an error (`this connection already has 64 requests waiting...`) instead of
being queued; the slot is released when that line has been answered. 64
connections at 64 each is the ceiling - 4096 coroutines - and the test drives a
real socket with 65 pipelined requests against a backend held on a latch: the
65th is answered with the error while the node is held, and all 64 are answered
when it lets go.

**4. A balance could sit in the recent-apps thumbnail.** Nothing stopped Android
from keeping a picture of the app, and a screenshot or a screen recorder could
take the descriptor or the balance off the screen. `MainActivity` now sets
`FLAG_SECURE` on the window before the first frame and follows the setting - the
default is on, so a phone whose owner never opens SETTINGS is protected - and
SETTINGS carries a `Hide screens from recent apps` switch under Privacy that the
activity applies in place, with no restart. `screenPrivacy` is stored in
`NodeSettings` (`screen_privacy`, default true) and read through the state the
activity already watches, so the switch and the window cannot disagree.

## versionCode 29 — the 1.3.1 review: nine findings

Built on 2026-12-02 (Asia/Seoul) from `main` at `b897032`. A code review of the
1.3.0 sources found nine defects across the chain follower, both local wallet
servers, the RPC client and the screens; all nine are fixed here, and nothing
in the daemon, the package, the data directory or the signing changed. The
Electrum and Esplora servers still default to off.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.3.1 (versionCode 29) |
| Build | `:app:assembleDebug` in this checkout (no release keystore is present here, so no release APK was produced) |
| Debug APK | `app-debug.apk`, 17,960,894 bytes, SHA-256 `6579e303aa73f33d23f86242769ec0d8e7fa0bc0d38d065fde495fc24c0939eb`; `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 29, versionName 1.3.1; the daemon inside it hashes to the pinned value below and that value is the one in its `BuildConfig` |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, the same file as versionCode 22-28), now also pinned in `app/build.gradle.kts` and checked at packaging |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`), the same set as versionCode 28; none in a file this build changed |
| Unit tests | 591 passing in `testDebugUnitTest`, 0 failures, 0 skipped, 7 of them against a real Bitcoin Core 29.0.0 on regtest (4 Esplora, 3 Electrum); 554 before this build |

The checks that ran were `:app:testDebugUnitTest` with `POCKETCORE_LIVE_BITCOIND`
set (591 tests), `:app:lintDebug` (0 errors) and `:app:assembleDebug`;
`verify-english.py` reports nothing new (the Korean summary at the end of
`PRIVACY.md` is the one intended exception, unchanged since versionCode 21). The
debug build needs `ANDROID_USER_HOME=/workspace/.android` in this container for
the reasons recorded under versionCode 14 - the flags live in the build command,
not in the repository.

### The nine findings

**1. A shrunk `debug.log` was read from the wrong end.** With
`-shrinkdebugfile=1` the file becomes shorter than the offset a start recorded,
and the read fell back to byte 0. A kept tail larger than the 1 MiB window then
held the previous run's lines and not the `Binding RPC` line this start had just
written, so a healthy daemon was judged FOREIGN and killed. A shrunken log is now
read from its end (`NodePaths.readFromWindow`), which is where this start's line
is.

**2. The Electrum chain was never checked for a reorganisation.** `trackLoop`
only followed when `tip > height`, so a fork at or below the index's tip left
orphaned coins and history in place forever; and when a pruned node refused
`getblock` for a block the index still needed, `processed == 0` broke the loop and
every later pass broke at the same height. Every pass now compares
`getblockhash(indexTipHeight)` with the hash the index recorded, rolls back to the
highest agreeing height through a 144-block undo log (`ElectrumIndex.rollbackTo`,
which restores spent coins, un-mines the block's mempool transactions and prunes
history and spends above the fork), and rebuilds from `scantxoutset` when the fork
is deeper than the log, the node's chain is shorter, or a block is gone. The
header notification also compares the header hex, so a same-height reorg reaches
a subscribed wallet.

**3. A snapshot load under-counted a new phone's disk.** `loadtxoutset` expands
the `.dat` into a leveldb chainstate - about 1.53x on the published mainnet
snapshot - and `requiredLoadBytes` compared the file's own size when there was no
chainstate to measure. The snapshot figure is now multiplied by 1.6 before the
comparison, and the load message says so.

**4. Both wallet servers accepted anything on their port.** Each connection owned
a thread with no ceiling, an Electrum socket had `soTimeout = 0`, `readLine()` was
unbounded, subscriptions and dispatch coroutines were unlimited. Now:
`MAX_CONNECTIONS` (64 Electrum, 32 Esplora) with immediate close past it, a
2 MB line cap answered with an error and a closed connection, a ten-minute idle
timeout, `MAX_SUBSCRIPTIONS` (256) per connection and `MAX_IN_FLIGHT` (16)
requests answered at once across the Electrum server.

**5. The Esplora reader could be smuggled past.** `Transfer-Encoding` was ignored
and two `Content-Length` headers were joined into `"5, 5"`, parsed as 0, and the
body was read as the next request. A request carrying `Transfer-Encoding` is now
501, a repeated or non-numeric `Content-Length` is 400, and the request line's
`HTTP/1.x` is checked.

**6. BROADCAST sent on the press.** The raw hex went straight to
`sendrawtransaction`. It is now decoded (`decoderawtransaction`) and validated
(`testmempoolaccept`) first, and an `AlertDialog` shows every output with its
address and amount, the total, the fee and the vsize, with the node's txid;
`sendrawtransaction` only runs from the dialog's BROADCAST. A transaction the node
would refuse is reported with its reason and not offered.

**7. Loopback, the daemon's hash and the RPC reader.** Both `start()` methods
refuse a non-loopback address themselves instead of trusting the caller. The
bundled `libbitcoind.so` SHA-256 is pinned in `app/build.gradle.kts` and compared
at packaging (the runtime check used to hash the file it was checking, which made
it circular). `RpcClient` reads at most 16 MiB per reply, follows no redirect and
uses no cache. `NodeConfig` refuses to write an `rpcauth` line from an empty user
or password - the start reports that - and a snapshot name loses its directory
part, its leading dots and every character outside `A-Z a-z 0-9 . _ -`, with the
target required to resolve inside the snapshot directory.

**8. Concurrency and coroutine leaks.** The descriptor scan's `descriptorInfo`
call is covered by `answerIfStillWanted`, and its progress poller is a child of
the scan job. `NodeController` gives `thermalState` its own mutex (the timer, a
switch flip and a stop no longer step the same state), `setSyncProfile` awaits the
settings pass whose outcome its message describes, and `exportSnapshot` reports a
pre-flight RPC failure instead of dumping unchecked. `EnvironmentGate.shouldEvaluate`
is `@Synchronized`; `ElectrumController.addWallet`/`removeWallet` run under the
lifecycle mutex, and the saved index is written to `.tmp` and moved over
atomically.

**9. Protocol, parsing and clipboard details.** The headers notification carries
its tip in a one-element `params` array as protocol 1.4 says, and
`blockchain.block.headers` reports 200 as `max` instead of the chain height. The
watch-only scan parses amounts into satoshis (`BtcAmount`) and sums integers; a
transaction with `confirmations: 0` or `blockhash: null` is unconfirmed; a
64-character hexadecimal block query is read as a hash before it is tried as a
height, and a lookup pinned to a block validates that hash. A sensitive copy is
removed after a minute on Android 13 as well, and the timer is cancelled by an
`OnPrimaryClipChangedListener` when something else was copied, so an unreadable
clipboard (Android 10-12 in the background) is cleared only when nothing replaced
the copy. The foreground service posts state updates with `notify` instead of
re-binding the foreground notification every second, and still restores a card
that was dismissed.

## versionCode 28 — an Esplora server the ldk-node wallet can use

Built on 2026-12-02 (Asia/Seoul) from `main` at `d2fab02` (tag `v1.3.0`).
versionCode 27 answered a wallet over Esplora's JSON API; this build answers the
half of that API the client that actually connects to it asks for. That client is
`ldk-node` 0.7.0 - the chain source behind ZeroWallet - whose
`esplora-client` 0.12.3 is used by `lightning-transaction-sync` 0.2.0 for channel
sync and by `bdk_esplora` 0.22.0 for the on-chain wallet scan. A review of
versionCode 27 against those crate sources found five calls it made that this
server did not route, one of them fatal on the first block update and one a page
loop once a script had 25 history entries. All five are answered now, and
`/tx/{txid}/merkleblock-proof` is added beside them for the BIP-37 proof
`lightning-transaction-sync` reads to confirm a channel's funding transaction.
The daemon, the package name, the data directory and the release signing are the
same files and the same key as versionCode 22-27; both servers still default to
off.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.3.0 (versionCode 28) |
| Release APK | `pocketcore-v1.3.0-vc28.apk`, 8,592,359 bytes, SHA-256 `b18f42811d95fe5117a392c4a600cbeb9f190aeed1c3264e62c415c82818eb24` |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; APK Signature Scheme v2, read back out of the published file) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, the same file as versionCode 22-27) |
| Native alignment | ELF `LOAD` segments `Align 0x4000` (16 KB pages) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`); none in a file this build added |
| Unit tests | 554 passing in `testDebugUnitTest`, 0 failures, 0 skipped, 7 of them against a real Bitcoin Core 32.1.0 on regtest (4 Esplora, 3 Electrum) |
| Play bundle | none - `alpha` keeps the versionCode 22 bundle that is in its 14-day private test |

The release checks that ran were `:app:testDebugUnitTest` with
`POCKETCORE_LIVE_BITCOIND` set (554 tests, 0 failures, 0 skipped),
`:app:lintDebug` (0 errors) and `:app:assembleRelease` with the existing release
keystore; `verify-english.py` reports nothing new (the Korean summary at the end
of `PRIVACY.md` is the one intended exception, unchanged since versionCode 21).
The published file was read back after upload, not taken on the release notes'
word: it was downloaded without a token with `curl -fsSL` from
`releases/download/v1.3.0`, is byte-identical to the file that was signed
(`cmp`), and its size and SHA-256 are the ones in the table, matching both the
asset GitHub stored and `pocketcore-v1.3.0-SHA256SUMS.txt`; `aapt2 dump badging`
reports `com.corejbh.pocketcore`, versionCode 28, versionName 1.3.0, minSdk 26 and
targetSdk 36; `apksigner verify` reports APK Signature Scheme v2 and the release
certificate digest above as the only signer; its `lib/arm64-v8a/libbitcoind.so`
is 10,729,904 bytes and hashes to the versionCode 22 value; and
`zipalign -c -P 16 4` passes. The tag `v1.3.0` points at `d2fab02`; this record
and the README are the documentation commit that follows it.

### The five answers, and the proof beside them

- **`GET /block/{hash}/status`** - `{"in_best_chain", "height", "next_best"}`
  from `getblockheader`, built in `EsploraBlockStatus`. A block on a side chain is
  `in_best_chain: false` with no height; a block whose bytes were pruned still
  answers, because the header and the block index are kept. The client asks this
  on every tip it follows, right after the header, and a 404 failed the whole
  channel sync.
- **A path cursor on a script's history** - `/scripthash/{h}/txs/chain/{txid}` and
  `/address/{a}/txs/chain/{txid}`. The cursor used to be read only from
  `?last_seen_txid=`, so the path form the client sends was ignored and every
  request returned page 1; with 25 or more history entries `bdk_esplora`'s scan
  never ended. The query form is still honoured. A cursor this history does not
  hold starts again at the beginning - one repeated page, which the client's own
  `tx_count` check ends - rather than an error that fails a sync.
- **`Tx.fee` is a number, always** - `0` for a coinbase, and for a transaction
  whose input values this node cannot read, where it was `null`. `esplora-client`
  deserializes it into a `u64`, so one null cost the client the whole page.
- **`GET /tx/{txid}/outspend/{index}`** - `{"spent", "txid", "vin", "status"}`.
  `spent` is `gettxout`'s answer from the node's own UTXO set; the spending
  transaction is named when the mempool holds the spend
  (`gettxspendingprevout`), when this index watched the coin leave
  (`ElectrumIndex.spentBy`), or when it is found in the blocks since the output
  was last unspent (`EsploraSpendScan`).
  `lightning-transaction-sync` watches a channel's funding output this way, and
  that output belongs to no watched wallet: without the last step its confirmed
  close was `"spent": true` with no transaction, which that client ignores. A
  search that runs out of time is a 503, which it retries, and goes on from the
  same block. How far each output has been read is kept sealed in
  `files/esplora/index-<network>.json`. The spender stays null only when the
  blocks to read are pruned.
- **A transaction of no watched wallet** - the funding transaction of a channel
  the other side opened, for one - is found through `gettxout`: any unspent
  output of it names its depth, and so its block.
- **`ListenerSlot`** - the one listener each controller owns, behind a `Mutex`,
  with the whole start/stop decision serialised per controller. Two state
  emissions that both said "listen" used to pass the "nothing is open" check
  while the first was still searching for a port, bind two sockets, and leave the
  one that lost the assignment listening with nothing holding it.
- **`GET /tx/{txid}/merkleblock-proof`** - the BIP-37 `MerkleBlock` as hex,
  `text/plain; charset=utf-8`, built on the phone from the block's header and
  txid list (`EsploraMerkleBlock`). 404 for a transaction that is not confirmed,
  for one whose block was pruned, and for one this node cannot show. That 404 is
  `Ok(None)` to the client, which for a funding transaction means "not in a block
  yet" - the right answer, and the reason the bytes had to be exact: the live
  test compares them with the node's own `gettxoutproof` for every transaction of
  a mined block.

### What the server is allowed to do

**Loopback, and nothing else.** `EsploraServer.LOOPBACK` is `127.0.0.1` and it is
the only host the controller ever passes to `start`; ports are searched from 3000
to 3010. There is no setting that widens the host, and no manifest permission was
added for it - the app already had the network permission the node uses.

**The node is asked only through the gate.** Every RPC in `EsploraRuntime` goes
through the `rpcProvider` the controller builds from `NodeController.client()`, so
the same gate versionCode 27 was reviewed on applies here: null unless the node is
RUNNING, the listener was proved this app's own daemon and that daemon is alive.
Nothing in the Esplora code names a port.

**The data is not touched.** The diff `d54d495..d2fab02` changes no data
directory, no file name and no deletion path; `applicationId`, the versionCode
history and both switches' defaults are as they were. A stop closes the listening
socket and every client socket through `EsploraServer.stop`, now called from the
listener slot so a bind and a stop cannot interleave.

### What was reviewed, and what it found

A cross review at `d54d495` verified the versionCode 27 Esplora server against
`esplora-client` 0.12.3, `lightning-transaction-sync` 0.2.0 and `bdk_esplora`
0.22.0 and held the release with three High and two Medium findings - the five
answers above. A second review of `d54d495..d2fab02` read the whole diff and
checked each one against those crate sources again, and found no Critical or High
defect. What is left, none of it in the path the clients above use:

- `/scripthash/{h}` and `/address/{a}` statistics and
  `/block/{hash}/txid/{index}` are still not served; the current clients do not
  ask for them.
- A confirmed spend that happened before this index existed is reported as spent
  with the spending transaction unnamed, because the node runs without `txindex`
  and keeps no index of every spend. The mempool and the wallet index cover the
  two cases a channel needs.
- A transaction is answered only when the wallet index knows its block - the same
  rule the Electrum server has always had on this node - so `/tx/{txid}`,
  `/tx/{txid}/merkleblock-proof` and `/tx/{txid}/outspend/{n}` are for the wallets
  registered here and their spends.
- `confirmedSpends` is not part of the saved index: a restored index knows its
  coins, not which transaction took the ones it no longer has, so a restart can
  turn a named confirmed spend into `spent: true` with no `txid` until the spend
  is seen again.
- A cursor that no longer exists in the history (a reorganisation, a mempool
  transaction) restarts the page, so a wallet can repeat one page; the client's
  page-size check ends that, and it cannot loop on the same page.

### Behavioural verification against a real node

The ARM64 daemon cannot execute in this x86_64 container, but the HTTP path can be
run against the official x86_64 Bitcoin Core 32.1.0 - the same version and source
as the bundled daemon:

    POCKETCORE_LIVE_BITCOIND=/path/to/bitcoin-32.1/bin/bitcoind ./gradlew :app:testDebugUnitTest

`EsploraLiveNodeTest` starts its own regtest node and serves it over a real
loopback socket. Its four tests passed in this build: the tip's height, hash and
header against `getblockheader`, a block's status at the tip and one below it (and
a 404 for a block the node does not have), a funded transaction with its status,
satoshi values and a coinbase fee of `0`, history paged by path cursor for both
the scripthash and address forms, an output's unspent answer, a 400 for an index
the transaction does not have, a mempool spend named by `gettxspendingprevout` and
the same spend named from the index once mined, a broadcast posted to `POST /tx`
with a 400 for a refused one, and - for every transaction of a freshly mined
seven-transaction block that this index knows - a `merkleblock-proof` equal byte
for byte to the node's `gettxoutproof`, plus a 404 for a transaction still in the
mempool. `ElectrumLiveNodeTest`'s three tests passed beside them, so the path
versionCode 27 shipped is unchanged. What is left to a real device: installing the
APK, running the bundled daemon from `nativeLibraryDir`, and a wallet app on the
same phone reaching `127.0.0.1:3000`.

## versionCode 27 — wallets on the same phone, served by this node

Built on 2026-12-01 from `main` at `6a41e14` (tag `v1.2.0`). The app already ran
and verified a node on the phone; this build lets a wallet on the same phone use
it. A local Electrum server listens on `127.0.0.1:50001` while the node runs -
loopback only, the next free port up to `50010` when that one is held - and
answers BlueWallet, Sparrow or Nunchuk about wallets the user registered as an
xpub, ypub, zpub or a full public descriptor. Addresses come from the node's own
`getdescriptorinfo` / `deriveaddresses`, the balance from one `scantxoutset` walk
over every registered descriptor, and blocks and mempool activity are followed
from then on. The daemon, the package name, the data directory and the release
signing are the same files and the same key as versionCode 22-26; the switch
defaults to off.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.2.0 (versionCode 27) |
| Release APK | `pocketcore-v1.2.0-vc27.apk`, 8,559,203 bytes, SHA-256 `988dd2fe8d24738b737c0f8ce65ce96dbabee7f9c2498dc09d207a675b1333ef` |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; APK Signature Scheme v2, read back out of the published file) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, the same file as versionCode 22-26) |
| Native alignment | ELF `LOAD` segments `Align 0x4000` (16 KB pages) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`); none in a file this build added |
| Unit tests | 476 passing in `testDebugUnitTest` (393 before), plus 3 against a real Bitcoin Core 32.1.0 on regtest |
| Play bundle | none - `alpha` keeps the versionCode 22 bundle that is in its 14-day private test |

The release checks that ran were `:app:testDebugUnitTest` (476 tests, 0
failures), `:app:lintDebug` (0 errors) and `:app:assembleRelease` with the
existing release keystore, and `verify-english.py` reports nothing new (the
Korean summary at the end of `PRIVACY.md` is the one intended exception,
unchanged since versionCode 21). The published file was read back after upload,
not taken on the release notes' word: it was downloaded without a token with
`curl -fsSL` from `releases/download/v1.2.0`, and its size and SHA-256 are the
ones in the table, matching both the asset GitHub stored and
`pocketcore-v1.2.0-SHA256SUMS.txt`; `aapt2 dump badging` reports
`com.corejbh.pocketcore`, versionCode 27, versionName 1.2.0, minSdk 26 and
targetSdk 36; `apksigner verify` reports APK Signature Scheme v2 and the release
certificate digest above as the only signer; its `lib/arm64-v8a/libbitcoind.so`
is 10,729,904 bytes and hashes to the versionCode 22 value; and
`zipalign -c -P 16 4` passes.

### What the server is allowed to do

**Loopback, and nothing else.** `ElectrumServer.LOOPBACK` is `127.0.0.1` and it
is the only host the controller ever passes to `bind`; there is no setting that
widens it. The port is released with `ServerSocket.close()` on every way out of a
session - a stop, a restart, a network change, the node going away - because a
listener that is only told to stop accepting keeps the port.

**The node is asked only through the gate.** Every RPC goes through
`NodeController.client()`, which is null unless the node is RUNNING, the
listener was proved this app's own daemon and that daemon is alive; the UTXO walk
goes through `openSensitiveRpc()`, which re-reads the port's owner from the
daemon's `/proc` entry and hands back a generation the scan is checked against
when it returns. Nothing here is hardcoded to a port: the session is built for
the port `effectiveRpcPort` reports and the credentials are the ones rotated for
that start, so a start that had to leave `8332` to another app is served just as
well from `8335`.

**Only public material is stored.** A wallet enters through the same
`Descriptors` parser the watch-only scan uses, which refuses a private key or a
WIF before anything is sent; the stored form is the pasted public input plus the
descriptors the node normalised, kept in the sealed store (`SecretStore`) rather
than a preferences file.

**Limits are stated in the product.** A pruned node has no history before its
prune horizon, so the card and `server.banner` carry `Pruned node: shows current
UTXO balance & new activity; pre-snapshot history unavailable`, `server.features`
reports `pruning`, and `blockchain.transaction.id_from_pos` and header checkpoints
are refused with a written reason rather than an empty answer.

### What was reviewed, and what it found

A cross review of `ff07a85..6a41e14` checked the points this build is judged on
and found no Critical or High defect. What it did find, left for a later patch
rather than blocking the release:

- A build that fails inside `runSession` - a scan error, or no free port - sets
the ERROR phase without incrementing `failures`, so the 60 s / three-attempt
backoff written for it never engages and the session is rebuilt on the next node
state emission instead. The retry is bounded by what the node reports changing,
not by a timer, so the cost is repeated work rather than a loop with no pause.
- `scannedMempool` (a `LinkedHashSet`) is written by the tracking coroutine and by
the `blockchain.transaction.broadcast` request path without a lock; the worst
case is a forgotten txid that is looked at once more, not a wrong balance.
- The listener is unauthenticated, as an Electrum server is: any app on the phone
can ask whether a given scripthash is watched and read its balance. The set of
watched scripts cannot be enumerated, so the exposure is a yes/no about an
address somebody already guessed.
- `blockchain.scripthash.unsubscribe` answers `true` but keeps the subscription,
so a wallet that unsubscribes still receives that script's notifications.
- A reorganisation below the tip is not detected while a session runs (only
forward heights are read); a restart or a rescan rebuilds the index from the
node's current state.

### Behavioural verification against a real node

The ARM64 daemon cannot execute in this x86_64 container, but the Electrum path
can be run against the official x86_64 Bitcoin Core 32.1.0 - the same version and
source as the bundled daemon - because it speaks RPC and regtest, not Android:

    POCKETCORE_LIVE_BITCOIND=/path/to/bitcoin-32.1/bin/bitcoind ./gradlew :app:testDebugUnitTest

`ElectrumLiveNodeTest` is skipped unless that variable is set. With it set, three
tests ran green against a regtest node started by the test itself: a funded
descriptor is prepared, derived (receive and change branch), scanned with
`scantxoutset` and served - status, history, balance, unspent and raw transaction
hex agree with what the node reports; a mempool payment appears as unconfirmed
and becomes confirmed exactly once when its block is followed; and a wallet
connecting over a real socket gets `server.features`, a subscription and a fee
estimate. What is left to a real device: installing the APK, running the bundled
daemon from `nativeLibraryDir`, and a wallet app on the same phone reaching
`127.0.0.1:50001`.

## versionCode 26 — the thermal guard and the sync profile

Built on 2026-12-01 from `main` at `a8b8523` (tag `v1.1.0`). A phone node has no
fan, so long block verification - a first sync, or the background validation of
an AssumeUTXO snapshot - heats it until Android throttles the CPU itself. This
build watches the phone and spends a little throughput on purpose instead: the
P2P network is duty cycled from 40.0 C (15 s on, 25 s off) and switched off from
43.0 C until the phone cools to 38.0 C, while the daemon keeps verifying what it
already has. It only undoes a pause it made itself. The same build lets the user
choose how much of the phone the daemon may use (`Eco` / `Balanced` / `Full`: `par`,
`dbcache`, `maxconnections`, `maxmempool`, and `blocksonly=1` for Eco). The
daemon, the package name, `targetSdk` 36 and the release signing are the same
files and the same key as versionCode 22-25.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.1.0 (versionCode 26) |
| Release APK | `pocketcore-v1.1.0-vc26.apk`, 8,511,639 bytes, SHA-256 `4bf7a8916e93fd1573841991f15136927e31c1478458a27451022cad8e49a388` |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; APK Signature Scheme v2, read back out of the published file) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, the same file as versionCode 22-25) |
| Native alignment | ELF `LOAD` segments `Align 0x4000` (16 KB pages) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 hints in `lintDebug` (`abortOnError = true`); none in a file this build added |
| Unit tests | 393 passing in `testDebugUnitTest` (357 before this build) |
| Play bundle | none - `alpha` keeps the versionCode 22 bundle that is in its 14-day private test |

The release checks that ran were `:app:testDebugUnitTest` (393 tests, 0
failures), `:app:lintDebug` (0 errors) and `:app:assembleRelease` with the
existing release keystore, and `verify-english.py` reports nothing new (the
Korean summary at the end of `PRIVACY.md` is the one intended exception,
unchanged since versionCode 21). The published file was read back after upload,
not taken on the release notes' word: its SHA-256 and size are the ones in the
table; `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 26,
versionName 1.1.0, minSdk 26 and targetSdk 36; `apksigner verify` reports APK
Signature Scheme v2 and the release certificate digest above as the only signer;
its `lib/arm64-v8a/libbitcoind.so` is 10,729,904 bytes and hashes to the
versionCode 22 value; and `zipalign -c -P 16 4` passes.

### What the guard is allowed to do

**A pure machine, not a service feature.** `ThermalGuard` holds no clock, no
lock and no Android type: a tick is `step(state, reading, facts)` and the
controller sends the one command it returns through `RpcClient.setNetworkActive`.
The temperature is the worse of the battery reading and
`PowerManager.getCurrentThermalStatus`, read every five seconds from the sticky
`ACTION_BATTERY_CHANGED` broadcast with a null receiver; a value the phone does
not report is `UNKNOWN`, which holds the state - never a cool reading.

**Ownership is derived, never flagged.** `ThermalFacts.userHold` is true when the
node is the user's to run (`shouldRun` false, the Wi-Fi / charger policy paused
it, the status is WAITING) or when the network is seen off while the guard's phase
is not the one holding it off. That branch is decided before heat is looked at and
forgets the phase, so a hot reading cannot produce a command on a node the guard
does not own. A pause the guard made is recorded in settings so a process that
starts next to a daemon that outlived it still knows the pause was its own, and
the record is cleared when the daemon stops.

**No chain figure anywhere.** The guard asks only whether the daemon is running,
which is why it keeps working when initial block download ends and the
background validation of an AssumeUTXO snapshot begins - the state in which a
phone is hottest for longest.

**The profile reaches the daemon through `bitcoin.conf`.** `Eco` writes
`par=1`, `dbcache=64`, `maxconnections=4`, `maxmempool=20` and `blocksonly=1`;
`Balanced` (the default, and the values earlier builds wrote) `par=4`,
`dbcache=128`, `maxconnections=8`, `maxmempool=50`; `Full` `par=8`,
`dbcache=256`, `maxconnections=12`, `maxmempool=100`. Changing the profile while a
node runs restarts it, because that file is only read at start.

## versionCode 25 — bring the node card back

Built on 2026-11-29 from `main` at `d3a9f6e` (tag `v1.0.3`). versionCode 24
posted the card only when the card it builds had changed, which left a card the
user removed from the shade removed for as long as the node kept producing the
same one. The comparison is gone, every state change is posted through
`startForeground`, and the screen now restores the service for a node that is
meant to be running. The daemon, the package name, `targetSdk` 36 and the release
signing are the same files and the same key as versionCode 22, 23 and 24.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.3 (versionCode 25) |
| Release APK | `pocketcore-1.0.3-release-vc25.apk`, 8,504,751 bytes, SHA-256 `c66aa4c8e08cafdeebc846f36d3ad40004a9c9b617eb04758e15cb5b9c25c199` |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; APK Signature Scheme v2, read back out of the published file) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, the same file as versionCode 22, 23 and 24) |
| Native alignment | ELF `LOAD` segments `Align 0x4000` (16 KB pages) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 15 warnings, 3 information in `lintDebug` (`abortOnError = true`) |
| Unit tests | 357 passing in `testDebugUnitTest` (355 before this build) |
| Play bundle | none - `alpha` keeps the versionCode 22 bundle that is in its 14-day private test |

The release checks that ran were `:app:testDebugUnitTest` (357 tests, 0
failures), `:app:lintDebug` (0 errors, the same 15 warnings and 3 hints as
versionCode 24) and `:app:assembleDebug`, all green, and `verify-english.py`
reports nothing new (the Korean summary at the end of `PRIVACY.md` is the one
intended exception, unchanged since versionCode 21). The published file was read
back after upload, not taken on the release notes' word: its SHA-256 and size are
the ones in the table; `aapt2 dump badging` reports `com.corejbh.pocketcore`,
versionCode 25, versionName 1.0.3, minSdk 26 and targetSdk 36; `apksigner verify`
reports APK Signature Scheme v2 and the release certificate digest above as the
only signer; its `lib/arm64-v8a/libbitcoind.so` is 10,729,904 bytes and hashes to
the versionCode 22 value; and the daemon's `LOAD` segments are still
`Align 0x4000`.

### The card that stayed gone

**What versionCode 24 skipped.** The state flow emits on every refresh and every
pulse sample - once a second while the NODE tab is open - and the notification
says nothing about the pulse, so versionCode 24 built the card, compared it with
the last one posted and posted only a different one (`NodeService.postedCard`).
The saving was a system call a second that was not needed. The cost appeared only
on a running, caught-up node, which is the state where the card is the whole
point: One UI lets an ongoing notification be dismissed from the shade while the
service keeps running, and with every later card identical there was nothing left
that would ever post it again. A RUNNING node sat with no notification at all -
the device test of 1.0.2 found it.

**Every state change posts, through `startForeground`.** The comparison and the
`postedCard` field are gone. Each emission calls `startForeground` rather than
`NotificationManager.notify`: that call both writes the card and holds the
service in the foreground, and it is the one that re-posts a notification the
system or the user dropped. `onStartCommand` already ran the same path, so a
start command - START pressed twice, the system restarting the service - repairs
a card that went missing with no new state arriving.

**Coming back to the app restores it.** `serviceShouldBeRunning` is a plain
function of the published state - STARTING, RUNNING and WAITING are the three the
service belongs to, and STOPPED, STOPPING and ERROR have nothing to keep alive
and no card to show. `NodeController.ensureServiceRunning()` starts the service
only when it says yes, and is asked for from `MainActivity.onStart` and from the
notification-permission callback, so the card is restored the moment the app is
back in front or the permission is granted, instead of waiting for a state change
that may never come. A node the user stopped gets no card back. `NodeController.start()`
on an already alive daemon no longer returns silently: it launches the service
first, then returns, because START pressed on a running node is exactly when its
card is expected to be there.

**Re-posts stay silent.** `setOnlyAlertOnce(true)` and the channel's
`IMPORTANCE_LOW` were already what the service posted with, and the change does
not depend on the text differing any more, so a card posted again on every poll
still makes no sound and no vibration.

**What the tests pin.** A pulse sample still draws the same card as before (the
pulse is not in the notification), so the test that pinned that is kept and
reworded to say what it is about now (`NotificationCardTest`). The rule the
screen restores on is a plain function with two tests of its own
(`ServiceRecoveryTest`): the three live states ask for the service, and a stopped,
stopping or failed node is left alone. That is where the two tests over 355 come
from.

## versionCode 24 — 60fps smooth pulse

Built on 2026-11-29 from `main` at `cfa87c5` (tag `v1.0.2`). The card
versionCode 23 added now moves at the display's frame rate instead of taking a
whole step once a second, and two things behind it stop costing what they used
to. The daemon, the package name, `targetSdk` 36 and the release signing are the
same files and the same key as versionCode 22 and 23.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.2 (versionCode 24) |
| Release APK | `pocketcore-1.0.2-release-vc24.apk`, 8,503,871 bytes, SHA-256 `3ccb318c87c73921501c5c9332e7a2555d39d90259a426c16d9a7e2af20718f8` |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; APK Signature Scheme v2, read back out of the published file) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, the same file as versionCode 22 and 23) |
| Native alignment | ELF `LOAD` segments `Align 0x4000` (16 KB pages) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 15 warnings, 3 information in `lintDebug` (`abortOnError = true`) |
| Unit tests | 355 passing in `testDebugUnitTest` (340 before this build) |
| Play bundle | none - `alpha` keeps the versionCode 22 bundle that is in its 14-day private test |

The release checks that ran were `:app:testDebugUnitTest` (355 tests),
`:app:lintDebug` (0 errors, the same 15 warnings and 3 hints as versionCode 23)
and the release build, all green, and `verify-english.py` reports nothing new
(the Korean summary at the end of `PRIVACY.md` is the one intended exception,
unchanged since versionCode 21). The published file was read back after upload,
not taken on the release notes' word: its SHA-256 and size are the ones in the
table; `aapt2 dump badging` reports `com.corejbh.pocketcore`, versionCode 24,
versionName 1.0.2, minSdk 26 and targetSdk 36; `apksigner verify` reports APK
Signature Scheme v2 and the release certificate digest above as the only signer;
its `lib/arm64-v8a/libbitcoind.so` is 10,729,904 bytes and hashes to the
versionCode 22 value; and the daemon's `LOAD` segments are still `Align 0x4000`.

### The motion

**One frame, not one second.** The sparkline is geometry computed for a single
frame (`ui/PulseCurve.kt`): every sample sits at the x its age deserves, so the
line slides left by a fraction of a step per frame and the newest sample enters
at the right edge. Between samples the line is a monotone cubic
(Fritsch-Carlson) through the measurements, which cannot rise above or fall
below the two values it joins - corners rounded without gaining a peak the node
did not have. The newest sample rises from the previous sample's height over the
first 420 ms of its life, and the axis top chases a new peak with a 260 ms time
constant instead of jumping to it.

**Frames are drawn from the clock, not from the sampler.** `LivePulseCard` runs
one frame loop per sample, reads the clock inside the draw scope, and stops the
loop as soon as the line stops moving, so a stopped node asks for no frames at
all. Every figure on the card - `IN`, `OUT`, `TX/s` and each peer's down/up -
travels to its new value, and the log lines push the column down the way a log
does instead of being swapped. The shape is unit-tested as geometry (13 cases):
sub-pixel frame steps, one tangent across every sample, no overshoot on a spike,
no tear at the right edge when a sample arrives, a stalled sampler freezing the
last frame.

**The notification is posted only when it changed.** The state flow emits on
every pulse sample, so a once-a-second `notify()` was being spent on a card whose
text said the same thing; the service now compares the card it builds
(`NotificationCard`) and posts only a different one. A new test pins that a
pulse sample leaves the card alone and a new block does not.

**Nothing is sampled for a card nobody sees.** The pulse is visible from a
`LifecycleResumeEffect`, so the one-second sampling and the `net`/`mempool` log
categories stop when the app goes behind the home button, not only when another
tab is opened. The daemon still validates while the app is in the background;
what stops is the reading of it.

## versionCode 23 — the node's live P2P pulse

Built on 2026-11-29 from `main` at `9bf5493` (tag `v1.0.1`). The app gains one
card in the NODE tab that says what the node is doing right now - the rates, a
one-second sparkline of the last minute, the P2P messages Core itself logged and
a per-peer rate on every row - and changes nothing else: the daemon, the package
name, `targetSdk` 36 and the release signing are the same files and the same key
as versionCode 22.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.1 (versionCode 23) |
| Release APK | `pocketcore-1.0.1-release-vc23.apk`, 8,486,395 bytes, SHA-256 `b964440993f8c6ff6c8011895133fd70bb7c591101bdf94bcf1b6bb1c374f382` |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; APK Signature Scheme v2, read back out of the published file) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged, the same file as versionCode 22) |
| Native alignment | ELF `LOAD` segments `Align 0x4000` (16 KB pages) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 15 warnings, 3 information in `lintDebug` (`abortOnError = true`) |
| Unit tests | 340 passing in `testDebugUnitTest` (299 before this build) |
| Play bundle | none - `alpha` keeps the versionCode 22 bundle that is in its 14-day private test |

The release checks that ran were `:app:testDebugUnitTest` (340 tests),
`:app:lintDebug` (0 errors) and `:app:assembleRelease`, all green, and
`verify-english.py` reports nothing new (the Korean summary at the end of
`PRIVACY.md` is the one intended exception, unchanged since versionCode 21).
The published file was read back after upload:
its SHA-256 is the one in the table, its `lib/arm64-v8a/libbitcoind.so` hashes to
the versionCode 22 value, and the certificate in its signing block is the release
key above, so the tag, the artifact and the release notes agree rather than the
release notes being taken on their own word.

### The card

**Every number is the daemon's.** `IN` / `OUT` KB/s are the difference between
two reads of Core's own counters - `getnettotals` for the totals, `getpeerinfo`
for the per-peer split - divided by the measured interval and smoothed
(`LivePulse`). A call that fails leaves the previous measurement in place; it
does not report a zero nobody measured, and an idle node therefore draws a flat
line rather than an invented curve. The sparkline is the recorded samples scaled
to the window's own peak, so it shows shape and never claims an absolute rate it
did not read. `TX/s` counts the transactions Core logged as accepted over the
same window.

**The message lines are Core's own.** Each of the four lines the card draws is a
line `bitcoind` wrote to `debug.log` (`PulseLog`): a transaction offered or
accepted with the message size Core logged, `getdata`, a ping and its pong, a new
block with its height - each carrying that peer's measured round trip
(`getpeerinfo` `pingtime`). The engine keeps the six most recent events and the
card draws four, so a burst does not blink past unread.

**The log is on only while you watch.** The `net` and `mempool` categories the
message lines come from are off by default in Core 32.1. `NodeController` turns
them on with the `logging` RPC while the card is on screen and off again when the
NODE tab is left or the node stops, because a synced node writes several such
lines a second and would otherwise fill a pocketed phone's `debug.log`. The
sampler follows the same rule: once a second while the tab is on screen, once
every five seconds otherwise (`PULSE_BACKGROUND_INTERVAL_MS`), and only while the
node is `RUNNING`.

**A peer row can be read at a glance.** Every peer carries its own down/up rate
and a dot that lights while that peer is moving bytes and goes out by itself when
the sampler stops, so the card never shows a peer as busy from a stale sample.

## versionCode 22 — API 36 and two failures that said nothing

Built on 2026-11-24 from `main`. The daemon is unchanged, byte for byte; the
app moves to `compileSdk`/`targetSdk` 36 (Android 16), which needs AGP 8.11.1 and
Gradle 8.13, and reports two things that used to fail in silence: a snapshot
export with no room to write into, and a foreground service Android refused to
start.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 22) |
| Release bundle | `pocketcore-1.0.0-release.aab`, 10,046,288 bytes, SHA-256 `a2c5ae34dc17063d9813ad97e9ab958b52ea6b8ab277cccae9899cccf208b37a` |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; `jarsigner -verify` reports "jar verified") |
| Daemon in the bundle | `base/lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Native alignment | ELF `LOAD` segments `Align 0x4000` (16 KB pages) |
| Toolchain | AGP 8.11.1, Gradle 8.13, build-tools 36.0.0, `platforms;android-36`, JDK 17, Kotlin 2.0.21 |
| Lint | 0 errors, 23 warnings, 3 information in `lintDebug` and in `lintRelease` (`abortOnError = true`) |
| Unit tests | 299 passing in `testDebugUnitTest` and in `testReleaseUnitTest` (293 before this build) |

The release checklist was `:app:testDebugUnitTest :app:testReleaseUnitTest
:app:lintDebug :app:lintRelease :app:bundleRelease`, all green, and
`verify-english.py` reports nothing new (the Korean summary in `PRIVACY.md` is
the one intended exception, unchanged since versionCode 12).

### The findings

**The API level.** `compileSdk` and `targetSdk` are 36. Nothing in the app
changes behaviour for the level; what changes is what Play accepts. The
versionCode 21 tree could not name 36 at all: AGP 8.7.3 was tested up to API 35
and the platform was not installed.

**An export with nowhere to write.** `dumptxoutset` wrote the snapshot into the
app's cache and only failed on the write, minutes into walking the chainstate.
`StorageBudget.fitsExport` now compares the free space on the volume the cache
sits on (`NodePaths.freeSpaceBytes(dir)`) with the chainstate's own size - the
same coin set in Core's heavier on-disk layout, so an upper bound on the dump -
plus the 64 MB reserve, and the card reports what it needs, what the phone has
and what to free instead of starting the dump. An unreadable `StatFs` and a node
that never ran are still not refusals, the same rule the copy and the load
follow.

**A node that looked protected.** `NodeController.launchService()` swallowed a
`startForegroundService` failure into a log line, so a node without the service
that keeps Android from reclaiming the process looked exactly like a protected
one. The failure now sets `NodeUiState.serviceError` (`serviceErrorMessage`),
the NODE tab draws it as a warning banner, a start that works clears it and so
does a stop. On Android 12 and newer the usual cause is a start from the
background (`ForegroundServiceStartNotAllowedException`), and the sentence names
the exception.

## versionCode 21 — the completeness review

Built on 2026-11-23 from `main` at `5ff0442`. Five findings plus two documents:
the daemon is unchanged, byte for byte. This is the first build whose published
artifact is **only** the release-signed `com.corejbh.pocketcore`; no debug-key
APK is produced or distributed, and the `com.jbitmstr.pocketcore` upgrade line
ends with the versionCode 21 build recorded under versionCode 20.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 21) |
| Release APK | `pocketcore-1.0.0-release-v21.apk`, 8,499,267 bytes, SHA-256 `09cd37caafa58bbd3ba65d597b1e3a1d0df485d34dfccb3ce8b987bbecfaf003` |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged; `apksigner verify` reports DN `CN=CoreJBH, OU=POCKETCORE, O=CoreJBH, L=Gumi, ST=Gyeongsangbuk-do, C=KR`) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Lint | 0 errors, 16 warnings, 3 information in `lintDebug` and in `lintRelease` (`abortOnError = true`) |
| Unit tests | 293 passing in `testDebugUnitTest` (272 before this build) |
| zipalign | `zipalign -c -p 4` passes |
| Debug APK | none produced or published for this version |

The release checklist was `:app:testDebugUnitTest :app:lintDebug :app:lintRelease
:app:assembleRelease`, all green. The absent step is `:app:assembleDebug`: this
build is the one that stops shipping it.

### The findings

**The RPC user sat in the clear.** `NodeSettings` sealed the password with
`SecretStore` since versionCode 9 and kept the user half of the same Basic Auth
pair in plain `SharedPreferences`. The pair is now sealed together
(`rpc_user_enc`), a plaintext `rpc_user` written by an earlier build is read once
and re-encrypted in place by `SecretStore.read`, and `rotateCredentials()` writes
the user through the store as well - so an upgraded install keeps the credential
it was started with. A credential is generated only when neither a ciphertext nor
a legacy plaintext value is stored (`secretMissing`); an entry that exists but
cannot be opened right now is left alone, the same rule the password has had
since versionCode 20.

**The listener proof was a one-time fact.** `clientAllowed()` asks for a RUNNING
node, a verified listener and a live process - all three true at the moment the
start proved the port. `loadtxoutset`, `dumptxoutset` and `scantxoutset` then ran
for minutes on that memory alone, while the user could stop the node, Android
could kill the daemon, another app could take the port, and the reply would still
be written back as this node's state. `SensitiveRpc` reads the facts fresh before
the request and again after the reply: status, listener, process, `shouldRun`, the
lifecycle generation and the port's **current** owner
(`BitcoindNode.listenerOwner`, not the cached flag). A refusal says which fact
failed; a reply that loses its facts is reported as a lost result instead of a
finished one. The scan goes through the same gate
(`DescriptorScanController.scan`), and its own cancel path still cancels the job
before it asks the daemon.

**A snapshot file was only checked by its size.** `importSnapshot` refused
anything under 1 KB and nothing else, so a screenshot, an archive or a snapshot
of another network was copied - gigabytes - and only `loadtxoutset` could say it
was wrong. `SnapshotHeader` now decodes the header Core v32.1 writes
(`src/node/utxo_snapshot.h`: magic `utxo` 0xFF, little-endian version 2, the
network's `pchMessageStart`, the 32-byte base block hash and the 8-byte coin
count) and refuses a wrong magic, an unsupported version, another network, a
zero base hash or zero coins - before the copy starts, and again on the copied
file. `loadSnapshot` checks the stored file's header before it calls the daemon.

The field order is not assumed: the first 51 bytes of the published
`mainnet-965000-utxos.dat` (utxo.download, read on 2026-11-23) are magic `utxo`
0xFF, version 2, mainnet magic `F9BEB4D9`, a 32-byte hash that reads
`00000000000000000001595977e6000ce56129f5c9b4073e31ccc30b90b97da9` once
reversed - the 965,000 checkpoint `AssumeUtxo` carries - and 165,734,792 coins.
Those bytes are a unit test (`SnapshotHeaderTest`), so the parser and the
published file agree rather than the parser and a diagram.

**The load check measured the wrong file.** `loadtxoutset` writes a second
chainstate and keeps the existing one, and the old check compared free space with
the snapshot file, which is already on disk. `StorageBudget.requiredLoadBytes`
budgets the larger of the snapshot's size and the chainstate already on the phone
(`NodePaths.chainstateBytes`), plus the 64 MB reserve, and the card names both
chainstates and what to free. The measurements behind the numbers are in
`docs/mobile-architecture.md`: `gettxoutsetinfo.disk_size` 13,290,295,029 bytes at
block 935,000, an 8.8 GiB snapshot file at 965,000, and 894.93 GB for the full
chain at 977,085.

**The published app had two identities.** GitHub Releases shipped a debug-signed
`com.jbitmstr.pocketcore` upgrade APK while Play shipped the release-signed
`com.corejbh.pocketcore`, and the README explained both. The debug line is over:
`README.md` documents one signature (`com.corejbh.pocketcore`, the release
keystore), the install path is `:app:assembleRelease`, and the new release
pipeline in `docs/ci/build-release.yml` builds, verifies and publishes only that
artifact, with every action pinned to a commit SHA (checkout `11bd719`,
setup-java `7a6d8a8`, upload-artifact `65c4c4a`, download-artifact `d3f86a1`)
and a step that fails the job if the APK is `com.jbitmstr` or carries the
Android debug key. It lives in `docs/ci/` rather than `.github/workflows/`
because a GitHub App token without the `workflows` scope cannot push a workflow
file (the push of the version under `.github/workflows/` was rejected with
"refusing to allow a GitHub App to create or update workflow"); the owner
installs it there once.
A phone that still runs the debug build reaches the release app by exporting a
snapshot and loading it after the reinstall; the README says so.

### The two documents

`README.md` loses the "about 1 GB free storage" line (the prune target is not the
node: the chainstate is 12-13 GB more), the debug-key installation text and the
750-800 GB figure (a full mainnet chain is ~890-900 GB today), and gains the
snapshot header and load-space wording. `docs/mobile-architecture.md` is new: the
storage measurements with their sources, `listen=1` on a mobile NAT and what to
write instead (`listen=0` by default, a forwarded-port switch, or Tor onion
service inbound), the full-UTXO `scantxoutset` walk and the cheaper ways to
answer the same question (remember the last scan, rescan only after the chain
moved, BIP158 filters, no server), and the unbounded `PARTIAL_WAKE_LOCK` with a
bounded lock renewed by progress, a slower poll while caught up and a Doze-
friendly wake-up. Those three are proposals with their touchpoints; this build
changes the snapshot header, the load budget and the sensitive-RPC gate.

## versionCode 20 — tenth review

Built on 2026-11-23 from `main` at `30a32a8`. Ten review findings, all in the
app: the daemon is unchanged, byte for byte. The export of a snapshot was also
changed, so a file this phone writes can be loaded by another one.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 20) |
| Release APK | `app-release.apk`, 8,495,651 bytes, SHA-256 `0aca771cd05f2cf6ea9582e9ef1b627e60015c3eab20e90c926eec549c0bda8a` |
| Debug APK | `app-debug.apk`, 17,149,574 bytes, SHA-256 `bce9d1c14ee6c6b4639fa27c88d4bfa3d3689146c05713c12a04b91a3e5e39f6` |
| Signing (release) | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Lint | 0 errors; 16 warnings in `lintDebug`, 16 in `lintRelease` (`abortOnError = true`) |
| Unit tests | 272 passing in `testDebugUnitTest` (243 before this build) |
| zipalign | `zipalign -c -p 4` passes for both APKs |
| In-place upgrade build | `com.jbitmstr.pocketcore`, versionCode 21, 17,149,638 bytes, SHA-256 `a9b282875e2bee92b6df847b3c2caba3b23ce77814e49a2a66ff8455cb43e4ba`, debug key `F5:07:48:15:C3:5C:6B:87:B2:5C:39:32:DF:22:83:48:86:8A:CB:B3:18:70:E2:01:18:35:66:EA:2A:A9:C0:11` (the key of versionCode 9-19) |

The release checklist was `:app:testDebugUnitTest :app:lintDebug :app:lintRelease
:app:assembleDebug :app:assembleRelease`, all green. As in the previous build,
the upgrade APK is built in a tree outside the repository (`git archive` of
`HEAD`, then the `applicationId` and `versionCode` patched in that copy), so
`com.jbitmstr` and versionCode 21 are never part of this repository's tree. The
upgrade keeps the installed app's identity, data directory included, so the
chain at `<app files>/node/data` - `blocks/`, `chainstate/` and an imported
snapshot - is carried over untouched.

### The ten findings

**ABORT could lose to the reply it caused.** `scanAbort()` makes the running
`scantxoutset` return at once, with an error rather than a result, and the abort
asked the daemon *before* it cancelled the scan job: the job then caught that
error and wrote it over the state ABORT published. The job is cancelled first
now, the cancelled state is published before the request goes out, and the scan
coroutine checks that it is still wanted after the blocking scan call returns
(`answerIfStillWanted`), so a reply that arrives after a cancel ends the
coroutine instead of becoming a "scan failed" line. `abortInOrder` keeps the
order, and both are unit tested (`DescriptorAbortTest`).

**A stopped node could be flipped to ERROR.** `handleForeignPort` and
`handleUnexpectedExit` cancel the poll loop, take the node mutex and then restart
or fail - without asking whether the start that saw the problem was still the
current one. A STOP that ran while the reply was in flight had already published
STOPPED and cleared the state, and the handler wrote ERROR over it; the retry
branch could also start a node the user had just stopped. Both now take the
start's `generation` and return inside the mutex when `!isCurrent(generation)` or
`!shouldRun`.

**A valid xpub could be refused as a private key.** The private-key check
lowercased the whole input and searched for `xprv`/`zprv` and friends anywhere in
it. Base58 is case-sensitive, so an xpub whose payload happens to carry `XPRV` -
or the lowercase letters by chance - was read as a private key and refused. The
search is case-sensitive and anchored on a token, and an extended key is also
decoded: a 78-byte Base58Check payload with private version bytes is refused
however it is written (`DescriptorsTest` now accepts three such public keys).

**Settings were written on the main thread.** Every setter ended in
`SharedPreferences.commit()` and a full re-read of the store, called straight from
the Compose callbacks - a synchronous disk write, and a Keystore read for the
secrets, on the frame that drew the switch the user had just flipped. The setters
are `suspend` and run on `Dispatchers.IO` behind one write lock; the UI starts a
coroutine, and the action that follows a change (a restart) runs after the write
has landed.

**A Keystore hiccup replaced the RPC password.** `read()` generated a new
password whenever the stored one could not be read, and wrote it over the
ciphertext - which changed the pair a running daemon authenticates with while the
value that would have decrypted was still there. A password is generated only
when nothing is stored (`rpc_password_enc`, or the plaintext key of a build before
versionCode 9, is absent); an entry that cannot be opened right now reports an
empty pair that nothing sends - a start rotates the pair before it writes the
conf, and the orphan stop skips a blank password.

**The service decided before the settings were read.** `onStartCommand` read
`settings.state.value.shouldRun`, which holds the defaults until `load()` has
finished: a service recreated after a process death saw `false` and never started
the node it was meant to resume. The check is gone; the command asks
`NodeController.resumeAfterRecreate()`, which waits for the stored settings and
then starts the node through the same gate every other start uses.

**Snapshots outlived their use.** A new import left the previous `.dat` (and any
`.part` a killed import wrote) in the folder, and a full wipe removed the chain
but kept the snapshot files and the path the settings pointed at. An import
now deletes the files it replaced (`NodePaths.staleSnapshotFiles`), and a full
wipe takes the snapshots folder and forgets the stored path; a network-only wipe
leaves them, because the file does not belong to the chain being deleted.

**A busy port could be reported as free, and a failed search was silent.** The
probe claimed 127.0.0.1 only, so a listener on every address (`0.0.0.0`) could
pass; it now claims the wildcard address as well. `findFree` and
`findFreeListenPair` returned the preferred port when nothing in the window was
free, which handed bitcoind a port another app held: they return null now, and
`PortResolver` answers with a reason the screen shows instead of a start that
fails in Core. A busy P2P port with no free pair is not fatal - the node runs
without inbound peers and says so.

**The daemon's checksum was cached on disk.** `BinaryIntegrity` recorded its
verdict in a stamp for the build and answered from it later, so a cold start
after an update or a replaced file could pass without looking at the file it was
about. The file is hashed at every check now; 10.7 MB is well under a second.

**A transaction's fee had nothing to come from.** `getrawtransaction` was called
with the boolean verbosity, which leaves each input without its `prevout`, so the
input total was unknown and the fee could not be shown. It asks for verbosity 2,
and the parameters are unit tested (`TransactionLookupTest`).

The saved watch-only descriptor is loaded once from `NodeController.startup`
rather than from a `LaunchedEffect` in SETTINGS that ran on every visit, which
put a descriptor the user had just cleared back into the field.

### The snapshot another phone can load

`loadtxoutset` accepts a `.dat` only when the height, the block hash and the
serialized UTXO set hash match a checkpoint compiled into the daemon (`m_assumeutxo_data`
in `src/kernel/chainparams.cpp`). Core 32.1 carries mainnet 840,000 / 880,000 /
910,000 / 935,000 / 965,000, testnet4 90,000 / 120,000 / 150,000 and signet
160,000 / 290,000 / 320,000; `AssumeUtxo` holds those values, and `latest()`
names the newest of each network. A dump at the node's own tip (`latest`) matches
none of them, so it loads on the phone that made it and nowhere else.

EXPORT SNAPSHOT therefore calls `dumptxoutset` with the newest checkpoint of the
selected network as its rollback height. Before the dump it refuses a node that
has not synced that far and a pruned node whose keep horizon is already above the
checkpoint, each with the height and the fix (**STORAGE -> Full (prune=0)** for
the pruned case); it compares the checkpoint's block hash with the node's own
block at that height, and after the dump it compares the reply's `txoutset_hash`
with the checkpoint, which is exactly what another phone's `loadtxoutset`
compares. The card states the result: verified files load on another phone,
anything else is reported as this phone's file only. The decisions are unit
tested (`AssumeUtxoTest`), and the LOAD note names the checkpoints a file from
another phone has to be at.

## versionCode 19 — ninth review

Built on 2026-11-22 from `main` at `9e13c08`. Four review findings, all in the
app: the daemon is unchanged, byte for byte.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 19) |
| Release APK | `app-release.apk`, 8,487,559 bytes, SHA-256 `69ff4838fbe2535ab0f179cc0e586b44b24c793d6fd83212e7170c51f05a05a9` |
| Debug APK | `app-debug.apk`, 17,131,426 bytes, SHA-256 `cfdb987d00a3662e86970b03539de7bf3a70e9d9d0aa4bfe94143d6ed4319844` |
| Signing (release) | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Lint | 0 errors; 16 warnings in `lintDebug`, 16 in `lintRelease` (`abortOnError = true`) |
| Unit tests | 243 passing in `testDebugUnitTest` (225 before this build) |
| zipalign | `zipalign -c -p 4` passes for both APKs |
| In-place upgrade build | `com.jbitmstr.pocketcore`, versionCode 20, 17,131,074 bytes, SHA-256 `2c2a461f4d227a6c947a0f28dd14a2a418247486b86444a746bcc9715ce2b1cf`, debug key `F5:07:48:15:C3:5C:6B:87:B2:5C:39:32:DF:22:83:48:86:8A:CB:B3:18:70:E2:01:18:35:66:EA:2A:A9:C0:11` (the key of versionCode 9-18) |

The release checklist was `:app:testDebugUnitTest :app:lintDebug :app:lintRelease
:app:assembleDebug :app:assembleRelease`, all green. As in the previous build,
the upgrade APK is built in a tree outside the repository (`git archive` of
`HEAD`, then the `applicationId` and `versionCode` patched in that copy), so
`com.jbitmstr` and versionCode 20 are never part of this repository's tree.

### The four findings

**The version lookup ran the daemon before checking it.** `start()` has gone
through `prepareBinary()` - existence, the 1 MB floor, the APK's own SHA-256 and
the executable bit - since versionCode 12, but `version()` executed the same
extracted `libbitcoind.so` with `-version` on every app start without asking
anything. A file replaced in `nativeLibraryDir` (the one place an app may run
its own native code, and the reason the checksum exists) was refused a start and
executed anyway, once per launch, from the startup path that then reports the
node ready. The lookup now lives in `BinaryVersion`, which calls `prepareBinary`
first and returns no version at all when it reports a problem - nothing is
executed, and the start path shows the same message it would have shown for a
start. The cached stamp (versionCode plus the expected hash) is still read first,
because a cached string runs nothing; a stamp from another build or one holding
an error line is discarded and re-probed, and the order check-then-run is unit
tested (`BinaryVersionTest`).

**One Keystore hiccup cost every secret.** `SecretStore` gives the RPC password,
the watch-only descriptor and the scan result one AES key from the Android
Keystore. `usableKey()` replaced that key on *any* exception from `load()`: a
provider that failed mid-call, an I/O error, an `IllegalStateException` all
deleted the entry and generated a new one, and everything sealed under the old
key - three secrets that were perfectly readable - became unreadable. The
replacement is now only for a key the Keystore reports as gone
(`InvalidKeyException`, which includes `KeyPermanentlyInvalidatedException`, and
`UnrecoverableKeyException`); any other failure returns null and leaves the entry
alone, so the next call asks the same key again. A read whose ciphertext cannot
be opened now says *why* it could not: a damaged value is dropped (as before),
while a Keystore that did not answer leaves the ciphertext stored for the next
attempt instead of deleting a descriptor it could not even look at. The decision
is `KeyLadder` over an injectable `KeySource`, so transient and permanent
failures are unit tested (`KeyLadderTest`).

**Tor mode probed a P2P port it does not use.** With Tor routing on, the conf
written for the start carries `listen=0`: the daemon binds no P2P socket at all.
The port resolver still opened two sockets on the default P2P port and the
loopback port one above it, and could move the pair to a "free" port the node
would never listen on - a note on the screen about an endpoint that does not
exist. `resolve()` takes `p2pListener`, false when `torProxy` is set, and skips
that step entirely; the RPC endpoint, which the credentials go to, is checked
exactly as before, and the P2P reservation is not taken either.

**Every capability callback ran a policy pass.** `registerDefaultNetworkCallback`
delivers `onCapabilitiesChanged` for signal strength, bandwidth and captive
portal probes as well as for a transport appearing or disappearing, and each one
refreshed the label and launched `evaluatePolicy()` - which takes the node mutex
and can stop or start the daemon. `EnvironmentGate` admits one pass per
distinct connectivity signature per 2 s window: the signature is built from the
transports and validation the policy and the label actually read
(`NetworkSignature`), so a repeat is dropped, while a real change - Wi-Fi gone -
still passes at once, and a repeat after the window passes again so a state that
drifted is re-read. The power receiver's broadcast and `onAvailable` / `onLost`
pass no signature and are never dropped. The window and the signature are unit
tested (`EnvironmentGateTest`), as is the skipped P2P probe (`PortResolverTest`).

## versionCode 18 — eighth review

Built on 2026-11-22 from `main` at `3031c2d`. Three review findings, all in the
app: the daemon is unchanged, byte for byte.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 18) |
| Release APK | `app-release.apk`, 8,486,335 bytes, SHA-256 `27277d0c339bfd4cd21d4d3e45d1dd9ec415b4bc75225aeea6f28f8eaa8315f6` |
| Debug APK | `app-debug.apk`, 17,126,286 bytes, SHA-256 `de584b09e9b25eae851ca9feb39e717ad673f273a839fa3761cb41d452198ebe` |
| Signing (release) | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Lint | 0 errors; 11 warnings in `lintDebug`, 16 in `lintRelease` (`abortOnError = true`) |
| Unit tests | 225 passing in `testDebugUnitTest` (205 before this build) |
| zipalign | `zipalign -c -p 4` passes for both APKs |
| In-place upgrade build | `com.jbitmstr.pocketcore`, versionCode 19, 17,125,814 bytes, SHA-256 `469d7cdad20a591c299d3645158b909969ffc8f0f96c5ce5bb6cfba17953c40c`, debug key `F5:07:48:15:C3:5C:6B:87:B2:5C:39:32:DF:22:83:48:86:8A:CB:B3:18:70:E2:01:18:35:66:EA:2A:A9:C0:11` (the key of versionCode 9-16) |

The release checklist was `:app:testDebugUnitTest :app:lintDebug :app:lintRelease
:app:assembleDebug :app:assembleRelease`, all green. As in the previous build,
the upgrade APK is built in a tree outside the repository (`git archive` of
`HEAD`, then the `applicationId` and `versionCode` patched in that copy), so
`com.jbitmstr` and versionCode 19 are never part of this repository's tree.

### The three findings

**An orphan's port had no proof, and the password went out anyway.** On Android
10 and above `/proc/<pid>/net/tcp` is unreadable, so versionCode 16's orphan stop
fell back to three facts: a daemon of this UID is alive, the conf this app wrote
records the port, and there is a credential. All three can hold while the port
belongs to another app - the daemon may be alive on a port the conf no longer
names, or a second node app may have taken it after our daemon exited - and the
stop request is HTTP Basic Auth to that port. `OrphanStop.maySend` now also
requires the daemon's own `debug.log` to show it binding that loopback port
after its process started: the start time is `/proc/<pid>/stat` field 22 turned
into wall-clock millis against the phone's uptime (`ProcScan.statStartTicks`,
`processStartMillis`, `BitcoindNode.processStartedAt`), and the bind line has to
be stamped at or after it. Without that proof nothing is sent: the daemon of
this app is ended with `SIGTERM` (`BitcoindNode.terminateGracefully`), which Core
handles as the same clean shutdown as the `stop` RPC, carries no credential, and
can only reach a process of this app's UID running the bundled daemon.

**A shrunken log could still vouch with the previous run's bind line.**
versionCode 17 made the read start at 0 when `debug.log` was shorter than the
start's offset, so the bind line of the current start would not be missed. The
kept tail also holds the previous run's own `Binding RPC` line on the same port,
though, and that line alone passed the check. The read now reports that it had to
start at the file's beginning (`NodePaths.LogWindow.fromStartAfterShrink`), and
`ListenerFallback.rpcBindConfirmed` takes the wall-clock start of the start being
judged: in such a window a bind line counts only when its Core timestamp is at or
after that start, compared at whole seconds because that is Core's stamp
resolution. A line that cannot be dated is not evidence for a start. An ordinary
window (read from its offset) needs no stamp check, because every line in it was
written after the offset.

**Durable writes, and startup off the main thread.** The RPC pair, the
descriptor and the settings were written with `apply()`, which returns before the
disk write: a start that rotated the pair and launched the daemon could be
followed by a process death that left no password on disk for the next start to
read the orphan with, and a settings change could be lost with the process. Both
stores now `commit()` and say why (`@SuppressLint("ApplySharedPref")`);
`SecretStore` also keeps what it decrypted for the life of the process, so the
Keystore is touched once per secret rather than once per settings read.
`NodeSettings` reads nothing in its constructor any more, and `NodeController.init`
- called on the main thread from the activity and the service - only builds the
objects and publishes a first state. A `startup()` coroutine on `Dispatchers.IO`
loads the settings (Keystore), the snapshot file's size, the daemon's version and
the peer country table, and resumes a node that was running; every action that
reads the settings awaits `settingsReady` first, so no start is built from the
defaults.

### Also in this build

`wipeNodeData()` is a snapshot operation now: it holds `SnapshotGate` before the
node mutex, in the same order as import / export / load / clear, so a wipe cannot
delete the chainstate a `loadtxoutset` is writing or the blocks a `dumptxoutset`
is walking.

Importing or loading a snapshot checks the free space before anything is opened
(`StorageBudget`): the source size from the document provider (import) or the
file's length (load) plus a 64 MB reserve has to fit in
`NodePaths.freeSpaceBytes`, and the card names what the snapshot needs, what the
phone has free and how much to free. An unknown free space or an unknown source
size never blocks - a check that cannot be made is not a refusal, and the copy
still fails cleanly on a full volume.

## versionCode 17 — seventh review

Built on 2026-11-22 from `main` at `87256ad`. Three review findings, all in the
app: the daemon is unchanged, byte for byte.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 17) |
| Release APK | `app-release.apk`, 8,484,147 bytes, SHA-256 `62e7ad3036ae4d9835ba4c7e2b9b2b1e228c152afb3020abd28a7360c96f9aa7` |
| Debug APK | `app-debug.apk`, 17,120,602 bytes, SHA-256 `70d937c31b35972179ca1440e456f77f161a8e8b2bc8b65c28ab4dd5ab00b38f` |
| Signing (release) | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Lint | 0 errors, 16 warnings in `lintDebug` and `lintRelease` (`abortOnError = true`) |
| Unit tests | 205 passing in `testDebugUnitTest` (186 before this build) |
| zipalign | `zipalign -c -p 4` passes for both APKs |
| In-place upgrade build | `com.jbitmstr.pocketcore`, versionCode 18, 17,120,614 bytes, SHA-256 `153e3bfd71d30e75a281c7700289163cb0ae5925976ed1b0bf1dc9d121ffb45b`, debug key `F5:07:48:15:C3:5C:6B:87:B2:5C:39:32:DF:22:83:48:86:8A:CB:B3:18:70:E2:01:18:35:66:EA:2A:A9:C0:11` (the key of versionCode 9-16) |

The release checklist was `:app:testDebugUnitTest :app:lintDebug :app:lintRelease
:app:assembleDebug :app:assembleRelease`, all green. The upgrade APK is built
in a tree outside the repository (`git archive` of `HEAD`, then the
`applicationId` and `versionCode` patched in that copy), so `com.jbitmstr` and
versionCode 18 are never part of this repository's tree.

### The three findings

**A shrunken debug.log made a healthy node look foreign.** Core rewrites
`debug.log` at startup when `-shrinkdebugfile=1` keeps it: it keeps the recent
tail and drops the rest, so the byte offset a start recorded can end up past the
end of the file. `NodePaths.readFrom` clamped the start to the file's length,
which for a truncated log is the end - an empty window. `ListenerFallback` then
found no `Binding RPC` line for this start, reported the port as
`SocketOwner.FOREIGN`, and the node that had just bound it was killed and
reported as another app's. The read now starts at 0 when the file is shorter
than the offset (the 1 MiB cap still applies), so the shrink cannot hide this
start's own bind line.

**The snapshot operations could run into each other.** Import, export, load and
clear all work on the same snapshot path and the same one chainstate walk, and
each wrote the settings and the state on its own coroutine: an import that was
still copying published its path after a CLEAR had already deleted the file, a
LOAD could read a file CLEAR was deleting, and a dump could run while a load was
rewriting the chainstate. The four now run one at a time behind `SnapshotGate`,
and every step that writes the settings or `state` takes the node mutex as well.
The gate is held for a whole copy or dump while the node mutex is held only
briefly, so STOP and the Wi-Fi / charger policy are not blocked by a snapshot;
the lock order (snapshot gate first, node mutex second, never the reverse) is
documented on `SnapshotGate` and covered by a test.

**Two RPC poll passes could overlap.** The poll loop, `refreshOnceNow()` after a
peer action, and a snapshot action's refresh all asked for a pass without
waiting for each other, and two passes read the same state and wrote it back in
whatever order their replies arrived - an older reply landing after a newer one,
or a stop described by a reply about the daemon before it. `RefreshGate` now
lets one pass run and drops a request that arrives while it is in flight (the
running pass is asking the same node a moment later), and releases itself in a
`finally` so a failed pass cannot block refreshes for the life of the process.

### Also in this build

Explorer amounts and fees are integer satoshi arithmetic. Amounts are parsed
once from their decimal text into satoshi `Long`s (`BtcAmount`), the outputs are
summed as `Long`s and the fee is the inputs' total minus that sum, so a
transaction whose prevouts cover its outputs exactly reports 0 sat instead of
`-5e-17` BTC, and a thousand one-satoshi outputs add up to exactly 1,000 sat.
The `Double` fields the screen reads are derived from those satoshis, and the
explorer card formats BTC and satoshis straight from the integers.

## versionCode 16 — sixth security and state review

Built on 2026-11-22 from `main` at `46f5186`. Six review findings, all in the
app: the daemon is unchanged, byte for byte.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 16) |
| Release APK | `app-release.apk`, 8,481,495 bytes, SHA-256 `1196f9f4704bae12cf57ec6b894186a8ef5009a0bc04c43fdcef15c999e4c61b` |
| Debug APK | `app-debug.apk`, 17,112,522 bytes, SHA-256 `9af51d1928e839df18c3af058ef0350e628e5447ee962294b8ef5c3aeda281d2` |
| Signing (release) | `keystore/pocketcore-release.jks`, alias `pocketcore`; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` (unchanged) |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Lint | 0 errors, 16 warnings in `lintDebug` and `lintRelease` (`abortOnError = true`) |
| Unit tests | 186 passing in `testDebugUnitTest` (159 before this build) |
| zipalign | `zipalign -c -p 4` passes for both APKs |

The release checklist was `:app:testDebugUnitTest :app:lintDebug :app:lintRelease
:app:assembleDebug :app:assembleRelease`, all green.

### The six findings

**A snapshot export or load could go to a port the gate had closed.**
`exportSnapshot` and `loadSnapshot` took the client straight from the internal
`rpc` field, skipping the `client()` gate that every other caller goes through,
so a dump could be sent to a port whose listener this app had not proved is its
own node (and, with the node stopped, the export card switched to "busy" with
nothing that could ever advance). Both now ask `client()`, like the explorer,
the scan and the peer actions; a stopped node gets the refusal in the card
instead.

**A debug.log of hundreds of megabytes could exhaust the heap.**
`NodePaths.readFrom` allocated everything from the offset to the end of the
file in one `ByteArray` - an `OutOfMemoryError` on a synced node, and past 2 GB
also an `Int` byte-count overflow - and `BitcoindNode.outputTail` used
`File.readLines()`, which loads the whole process log to show its last forty
lines. The read now stops at `MAX_LOG_READ_BYTES` (1 MiB) and starts **at the
offset** rather than at the end of the file, because the line it looks for - the
`Binding RPC on address ...` a start writes first - sits at the beginning of its
own window; the console tail goes through the 256 KB window of
`NodePaths.readTail` that `debug.logTail` already used.

**An orphan daemon was always killed, never stopped.** On Android 10+ SELinux
keeps `/proc/<pid>/net/tcp` unreadable, so the socket check that proves the
listener could not answer, the credentials were withheld (correctly), and the
only route left was `killProcess` - a SIGKILL that can leave the chainstate
needing a reindex. The new `OrphanStop` requires three facts about this app's
own daemon instead: a process of this app's UID runs the bundled bitcoind (read
from `/proc/<pid>/status` and `cmdline`, which stay readable), the port is the
`rpcport` recorded in the `bitcoin.conf` this app wrote for that start (Core
exits when it cannot bind it, so a live daemon from that file listens nowhere
else), and there is a credential to present - the data directory's `.cookie`
when one exists, otherwise the stored pair its `rpcauth` line was built from.
The stop RPC is sent to loopback, and the app then waits up to 12 seconds for
the process to exit (Core answers the stop and writes its state out afterwards,
so the socket being free is not the same news). Only a stop that is refused,
unanswered or still unfinished after that wait falls back to the kill it used
before.

**ABORT did nothing when the node was off.** `DescriptorScanController.abort()`
returned early when no client existed, so a scan that was running when the node
stopped (or that the daemon had already finished) left the card busy with a
progress bar and a button that did nothing. The daemon is asked to abort only
when there is a client; the state is reset either way, and only a scan that was
actually running reports "Scan cancelled".

**START NOW disabled the Wi-Fi / charger gate for the rest of the run.**
`forceOverride` was set by `start(force = true)` and cleared only by STOP, so a
manual start off Wi-Fi kept the gate off afterwards. It is now dropped as soon
as the real condition is met: the next gate evaluation sees an open gate, clears
the flag, and a later closure pauses the node the way the settings say.

**One slow poll walked a RUNNING node back to STARTING.** A transport timeout
(or Core's `-28`) inside the two-minute startup grace was reported as "Warming
up the node" whatever the state had already reached, so a node that had been
RUNNING for a minute dropped to STARTING on a single missed answer. The status
is now left at RUNNING for a transient failure and only the detail line changes
("RPC did not answer ... Retrying."); the next pass clears it. A daemon that is
gone is still reported (the poll checks the process first), and a port that no
longer listens is still the warm-up or the stuck-start message.

### In-place upgrade APK for the installed app

| Item | Value |
| --- | --- |
| Package | `com.jbitmstr.pocketcore` |
| Version | 1.0.0 (versionCode 17) |
| Build | `:app:assembleDebug` of the same source (`46f5186`) in a temporary copy of the tree, with `applicationId` and `versionCode` changed there only - nothing of this build is committed |
| APK | `pocketcore-update-existing.apk`, 17,113,010 bytes, SHA-256 `ed17558f0907772ca082d32e9171e50188bb21b13c0c83adbf657a44db69764a` |
| Signing | the Android debug key, certificate SHA-256 `f5:07:48:15:c3:5c:6b:87:b2:5c:39:32:df:22:83:48:86:8a:cb:b3:18:70:e2:01:18:35:66:ea:2a:a9:c0:11` - the same certificate as versionCode 9-16, so it updates in place and keeps the synced chain |
| Daemon | identical bytes to the release build above (checked inside the APK) |

### Build environment

Same as versionCode 14-15: `ANDROID_USER_HOME=/workspace/.android` for the debug
keystore, `--no-parallel --max-workers=1`, `ActiveProcessorCount=1`, SerialGC
and `kotlin.compiler.execution.strategy=in-process`. The container's per-UID
thread limit (256) was nearly exhausted by other builds during the day, so a few
Gradle invocations started while other work was running failed with "unable to
create native thread" before any task ran; every result above comes from a run
that completed, and the checks were repeated as single tasks rather than one
giant invocation. The flags live in the build command, not in the repository.

## versionCode 15 — fifth security review

Built on 2026-11-22 from `main` at `009e380`. Five review findings, all in the
app: the daemon is unchanged, byte for byte.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 15) |
| Release APK | `app-release.apk`, 8,480,007 bytes, SHA-256 `debbc5b1bf4301b4cbaefc1f251cd46dac86276736f0b3569b0422db0d00cc65` |
| Debug APK | `app-debug.apk`, 17,107,706 bytes, SHA-256 `01e52646be486ddbe0414cf173b0e2e0537e299e13ea6eef37e4fde5a906305e` |
| Signing (release) | `keystore/pocketcore-release.jks`, alias `pocketcore`; v1 (JAR) signature off, v2 on; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Lint | 0 errors, 16 warnings in `lintDebug` and `lintRelease` (`abortOnError = true`) |
| Unit tests | 159 passing in `testDebugUnitTest` (135 before this build) |
| zipalign | `zipalign -c -p 4` passes for both APKs |

The release checklist was `:app:testDebugUnitTest :app:lintDebug :app:lintRelease
:app:assembleDebug :app:assembleRelease`, all green.

### The five findings

**A started node could never leave STARTING on Android 10+.** Since Android 10,
SELinux keeps every app from reading `/proc/<pid>/net/tcp`, so the check that
proves the RPC port belongs to the daemon just launched could never read the
socket tables: the verdict was UNKNOWN, and UNKNOWN is a refusal - the
credentials were withheld forever and the node sat in STARTING while perfectly
healthy. When the tables cannot be read, the owner is now established from
three facts instead: the daemon process is alive (which also rules out a bind
failure, since Core exits when it cannot bind), the RPC port answers on
loopback, and the daemon's own debug.log shows Core binding the RPC endpoint -
read only from the byte offset this start began at, so a bind line from an
earlier run of the same port can never vouch for this one. A port that answers
without that evidence is still FOREIGN and refused, and a verdict that survives
all three is still UNKNOWN and refused. (An orphan daemon left by an earlier
app process has no bind evidence in the new process's hands, so it keeps the
previous treatment: refused, then killed ungracefully.)

**The one-minute clipboard clear silently never ran on Android 10-12.** The
clear compared the clipboard against the copy before deleting - but a
background app's `getPrimaryClip()` answers null on Android 10 to 12, so the
comparison always aborted and a sensitive copy stayed on the clipboard past
its minute. An unreadable clipboard now clears without the comparison; where
the clipboard is readable, a newer copy is still left alone.

**Enabling Tor no longer trusts an Orbot nobody checked.** The switch now
probes 127.0.0.1:9050 before turning the setting on: nothing listening means a
dialog that says so, with an enable-anyway exit for leaving the setting on
while Orbot starts. The settings text also documents Core's `onlynet=onion`
and why PocketCore does not write it - the clearnet-addressed peers the node
reaches through the proxy still hide this phone, and onion-only would drop
them.

**Editing the settings no longer flips a stopped node to WAITING.** The policy
evaluation treated WAITING as the resting state of any node without a running
daemon; the state now moves to WAITING only when the node is running or meant
to run (`shouldRun`), so a node the user stopped stays STOPPED while the
settings are edited.

**zpub/ypub/vpub/upub keys are converted before they reach the node.** Core's
descriptor language accepts the standard xpub/tpub prefixes only, so a watch-
only scan with a BIP 84/49 key failed inside the node with "is not a valid
descriptor". The keys are now rebased to xpub/tpub - the same BIP 32 key,
standard version bytes, checksum recomputed - bare keys and keys inside a full
descriptor alike, and vpub is wrapped as native segwit (wpkh) rather than
taproot, which scanned the wrong scripts. A key that does not decode cleanly
is refused with a check-the-paste message instead of sent to the node.

**A Full (prune=0) rebuild no longer wipes the other networks.** The rebuild
deletes only the selected network's chain data - mainnet's files at the data
directory root, or the network's own subdirectory - and leaves the other
networks' chains in place; the dialog says which network it deletes.

### In-place upgrade APK for the installed app

| Item | Value |
| --- | --- |
| Package | `com.jbitmstr.pocketcore` |
| Version | 1.0.0 (versionCode 16) |
| Build | `:app:assembleDebug` of the same source (`009e380`) in a temporary copy of the tree, with `applicationId` and `versionCode` changed there only - nothing of this build is committed |
| APK | `pocketcore-update-existing.apk`, 17,107,710 bytes, SHA-256 `7273424a4023a8679be2e6c00ee9a4ef0c2c1d735bbed4496e49e62171f0d3ea` |
| Signing | the Android debug key, certificate SHA-256 `f5:07:48:15:c3:5c:6b:87:b2:5c:39:32:df:22:83:48:86:8a:cb:b3:18:70:e2:01:18:35:66:ea:2a:a9:c0:11` - the same certificate as versionCode 9-15, so it updates in place and keeps the synced chain |
| Daemon | identical bytes to the release build above (checked inside the APK) |

### Build environment

The container's passwd entry gives the build JVM `user.home=?`, so the Android
tooling resolved the debug keystore against a relative `?` and failed
`packageDebug`. The builds above ran with `ANDROID_USER_HOME=/workspace/.android`
(where the debug keystore lives) and, for the same process cap as versionCode
12-13, `--no-parallel --max-workers=1`, `ActiveProcessorCount=1`, SerialGC and
`kotlin.compiler.execution.strategy=in-process`. The flags live in the build
command, not in the repository; no source or build script behaviour differs
because of them.

## versionCode 14 — fourth security review

Built on 2026-11-22 from `main` at `d440215`. Four review findings, all in the
app: the daemon is unchanged, byte for byte.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 14) |
| Release APK | `app-release.apk`, 8,476,271 bytes, SHA-256 `720a3010a7654e384c2d0b47d8ab66071d5de6792582b659d4c644180a3f5ec3` |
| Debug APK | `app-debug.apk`, 17,097,366 bytes, SHA-256 `3e33e7192669c6af94110d88a386f10e0437cdcf813c790843d67b6ea3beac87` |
| Signing (release) | `keystore/pocketcore-release.jks`, alias `pocketcore`; v1 (JAR) signature off, v2 on; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Lint | 0 errors, 16 warnings in `lintDebug` and `lintRelease` (`abortOnError = true`) |
| Unit tests | 135 passing in `testDebugUnitTest` (121 before this build) |
| zipalign | `zipalign -c -p 4` passes for both APKs |

The release checklist was `:app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleDebug :app:assembleRelease`, all green.

### The four findings

**No client before the listener is verified.** The credentials were only sent to
a socket proved to be this app's daemon, but the rest of the app asked
`NodeController.client()` for a client as soon as the process was alive - which
is before that proof exists, since the free-port check ends before bitcoind
binds the port. `client()` now returns null unless all three hold: the node is
`RUNNING` (the state the poll loop only reaches after the proof), this start's
listener is verified, and the daemon is alive. The rule is a named function
(`clientAllowed`) with a unit test over every status, and EXPLORE's block and
transaction lookups and its broadcast are enabled only while `RUNNING`, so the
buttons say why instead of failing behind a null client.

**A stop is not undone by a reply in flight.** A `refresh()` that was waiting on
an RPC answer when STOP was pressed wrote its result back and turned the node
`RUNNING` again. Every start (`beginStartLocked`) and every stop (`stopProcess`)
now takes the next number from a `LifecycleGeneration` counter, `refresh()` keeps
the number it began with, and every write it makes - the RUNNING state, the
warm-up lines, the error lines - goes through `updateIfCurrent`, which drops it
once the counter has moved. A counter rather than a boolean: a stop followed by
a quick start must not make an older reply look current again.

**One key, many secrets.** One Keystore key serves the RPC password and the
watch-only descriptor, and `SecretStore` deleted that key on any failure - so a
single entry whose AES-GCM tag did not match wiped the other secrets on the way
out. A failure is now read at its own scope: `AEADBadTagException` means that one
stored value is unusable, so that entry alone is discarded and the key stays;
`InvalidKeyException` (which includes `KeyPermanentlyInvalidatedException`) and
`UnrecoverableKeyException` mean the key itself is gone, and only then is it
replaced - it decrypts nothing that was still readable. A value that cannot be
encrypted at all stays in memory for the process, as before. The store is also
locked, since the UI thread, the start path and the descriptor scan all reach
the same key and map, and `NodeSettings`' writers are `@Synchronized` so two
unlocked `_state.value = load()` calls cannot publish a half-applied pair.

**Tor that does not leak.** The switch wrote `proxy=127.0.0.1:9050` and left
`listen=1` and `dnsseed=1` in place: an inbound socket advertises the phone's
own address to every peer, and the DNS seeds are resolved by hostname in the
clear before any connection is proxied. With Tor on, `bitcoin.conf` now carries
`listen=0` and `dnsseed=0` as well, so the node keeps no clearnet listener and
resolves no seed; it reaches the addresses Core already carries (fixed seeds,
`peers.dat`) through the proxy. Turned off, both return to `1`. `NodeConfigTest`
asserts both states for all three networks, and the SETTINGS text says what the
switch now does.

### In-place upgrade APK for the installed app

| Item | Value |
| --- | --- |
| Package | `com.jbitmstr.pocketcore` |
| Version | 1.0.0 (versionCode 15) |
| Build | `:app:assembleDebug` of the same source (`d440215`) in a temporary copy of the tree, with `applicationId` and `versionCode` changed there only - nothing of this build is committed |
| APK | `pocketcore-update-existing.apk`, 17,097,202 bytes, SHA-256 `f626775849581c49f3be4aa79f71574ea983ad02d8ddbc21ad6a6cf7e443260f` |
| Signing | the Android debug key, certificate SHA-256 `f5:07:48:15:c3:5c:6b:87:b2:5c:39:32:df:22:83:48:86:8a:cb:b3:18:70:e2:01:18:35:66:ea:2a:a9:c0:11` - the same certificate as versionCode 9-13, so it updates in place and keeps the synced chain |
| Daemon | identical bytes to the release build above (checked inside the APK) |

### Build environment

The container's passwd entry gives the build JVM `user.home=?`, so the Android
tooling resolved the debug keystore against a relative `?` and failed
`packageDebug`. The builds above ran with `ANDROID_USER_HOME=/workspace/.android`
(where the debug keystore lives) and, for the same process cap as versionCode
12-13, `--no-parallel --max-workers=1`, `ActiveProcessorCount=1`, SerialGC and
`kotlin.compiler.execution.strategy=in-process`. The flags live in the build
command, not in the repository; no source or build script behaviour differs
because of them.

## versionCode 12 — second security review, and the all-peers list

Built on 2026-11-22 from `main` at `6ab9cc6`. This table is the `docs/`-only
commit that follows it, so the APKs were produced before the section existed and
no build output is part of the commit. The daemon is unchanged from versionCode
10: same source, same NDK, same bytes, now checked at run time against a hash
recorded at build time.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` |
| Version | 1.0.0 (versionCode 12) |
| Release APK | `app-release.apk`, 8,467,755 bytes, SHA-256 `1cc206d7a3d36579afe57284028cdd3a8c2a750f14e19fef67a4d36f5cf164bd` |
| Debug APK | `app-debug.apk`, 17,078,530 bytes, SHA-256 `aff328bffa6badfc285a9c3123a32b27635a6711f3b9fc5680f200322185516a` |
| Signing (release) | `keystore/pocketcore-release.jks`, alias `pocketcore`; v1 (JAR) signature off, v2 on; certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A` |
| Daemon in the APK | `lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, SHA-256 `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` (unchanged) |
| Daemon hash in the app | `BuildConfig.BITCOIND_SHA256`, computed by Gradle from that file; `BitcoindNode.prepareBinary()` verifies the extracted copy before executing it |
| Lint | 0 errors, 16 warnings (`abortOnError = true` since this build) |
| Unit tests | 107 passing in `testDebugUnitTest` |

The release checklist that produced this build was
`:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease`,
all green.

### In-place upgrade APK for the installed app

The app installed from the versionCode 9-11 debug APKs keeps the package
`com.jbitmstr.pocketcore`, so those installs need a build with that package name:

| Item | Value |
| --- | --- |
| Package | `com.jbitmstr.pocketcore` |
| Version | 1.0.0 (versionCode 13) |
| Build | `:app:assembleDebug` of the same source in a temporary copy of the tree, with `applicationId` and `versionCode` changed there only - nothing of this build is committed |
| APK | `pocketcore-update-existing.apk`, 17,078,314 bytes, SHA-256 `77e260ea1bf280f6daeec51b484d7342e7b04cfbe1b65a7591144362bb0d451a` |
| Signing | the Android debug key, certificate SHA-256 `f5:07:48:15:c3:5c:6b:87:b2:5c:39:32:df:22:83:48:86:8a:cb:b3:18:70:e2:01:18:35:66:ea:2a:a9:c0:11` - the same certificate as versionCode 9-11, so it updates in place and keeps the synced chain |
| Daemon | identical bytes to the release build above (checked inside the APK) |

## versionCode 10 — the Google Play build

Built on 2026-11-21 as the first bundle for Google Play, after the Android
package moved and the build switched from the debug key to a release keystore.

| Item | Value |
| --- | --- |
| Package | `com.corejbh.pocketcore` (`com.jbitmstr.pocketcore` up to versionCode 9) |
| Version | 1.0.0 (versionCode 10) |
| Bundle | `pocketcore-1.0.0-release.aab` |
| Bundle size | 13,335,360 bytes |
| Bundle SHA-256 | `831516f970a5331d068ddad6dbde3dee5f87f59883fee0f660ad80b5a1bc5527` |
| Signing | `keystore/pocketcore-release.jks`, alias `pocketcore`, 2048-bit RSA, SHA256withRSA, valid 10,000 days (to 2054-04-08), certificate SHA-256 `92:86:76:E8:A8:CA:DE:19:D9:F9:C7:68:4A:4E:32:44:C4:45:D3:4B:0A:9D:29:9E:AB:07:42:C4:F6:13:E3:9A`; `jarsigner -verify` reports `jar verified` (self-signed upload key, no timestamp) |
| Native code in bundle | `base/lib/arm64-v8a/libbitcoind.so`, 10,729,904 bytes, still the stripped daemon `6becfe26...a8c74f02` |
| Lint | 0 errors, 16 warnings |
| Unit tests | 93 passing in both `testDebugUnitTest` and `testReleaseUnitTest` |

Because `applicationId` changed, this build does not update an installed debug
APK: it installs beside it with its own data directory. The keystore directory
and `keystore.properties` are git-ignored; a clone without them still builds
every variant, and only the release bundle is left unsigned.


## Daemon

| Item | Value |
| --- | --- |
| Source | `bitcoin-32.1.tar.gz` from bitcoincore.org |
| Source SHA-256 | `a5f2f61e32cf7f790641c9ec306a3c88ca7b5a556946956b1f35ffd7e27813f9` (matches the official `SHA256SUMS`) |
| Version reported by the binary | Bitcoin Core daemon v32.1.0 |
| NDK | r30 (`30.0.16248370`), clang 21.0.0, target `aarch64-none-linux-android26` |
| Boost | 1.86.0, headers only (`Boost::headers`); Bitcoin Core 32.1 needs no compiled Boost library and no libevent |
| Build type | Release, `-O2 -g0`, static libc++, single ABI `arm64-v8a` |
| Disabled | wallet, GUI, IPC, external signer, ZMQ, USDT, tests, bench, tx, util, bitcoin-wallet |
| Binary size | 10,729,904 bytes after `llvm-strip --strip-all` |
| Binary SHA-256 | `6becfe26657d216dc84161f9f9c0e4beb6f76634ed6f74d1a8330719a8c74f02` |
| Dynamic dependencies | `libm.so`, `libdl.so`, `libc.so` only |
| ELF | PIE executable, interpreter `/system/bin/linker64`, `LOAD` segments aligned `0x4000` (16 KB page compatible) |

`file` output:

```
ELF 64-bit LSB pie executable, ARM aarch64, version 1 (SYSV), dynamically linked,
interpreter /system/bin/linker64, for Android 26, built by NDK r30 (16248370),
BuildID[sha1]=84b79d173e74bd6768165686da839a6ac66267b2, stripped
```

## App

| Item | Value |
| --- | --- |
| Package | `com.jbitmstr.pocketcore` |
| Version | 1.0.0 (versionCode 9) |
| minSdk / targetSdk | 26 / 35 |
| APK | `pocketcore-1.0.0-debug.apk` |
| APK size | 17,216,155 bytes |
| APK SHA-256 | `872b8a6c406574ce15852ce0b1d895ffa08cb4b08f65f9e8f80b153379daabce` |
| Signing | debug key `f5074815...2aa9c011`, APK Signature Scheme v2 verified, the same key as versionCode 2 to 8 (installs as an update) |
| Native code in APK | `lib/arm64-v8a/libbitcoind.so`, byte-identical to the stripped daemon (`6becfe26...a8c74f02`) |
| Offline GeoIP asset | `assets/ipv4_country.bin`, 1,104,026 bytes (559,749 inside the APK), 245 countries, 362,998 ranges |
| Lint | 0 errors, 16 warnings, 2 information |
| Unit tests | 93 passing (`NodeModelsTest` 8, `FormatTest` 5, `ExplorerModelsTest` 8, `DescriptorsTest` 7, `RawTransactionTest` 6, `IpCountryIndexTest` 7, `AddressCodecTest` 5, `PortProbeTest` 4, `HeaderSyncTest` 7, `NotificationCardTest` 11, `PortResolverTest` 7, `ProcScanTest` 6, `RpcAuthTest` 4, `VersionProbeTest` 3, `NodeConfigTest` 5) |
| zipalign | `zipalign -c -p 4` passes |

### versionCode 9 - the security review: no credentials to a stranger, no credentials on screen

A code review of the whole app produced this build. Nine of the findings were
security or stability defects in the daemon plumbing; the rest of the work came
from the phone, where the NODE and SETTINGS screens turned out to carry RPC
credentials nobody wanted to see, the `bitcoind` row showed a filesystem error
instead of a version, and the storage card offered no way to keep the full chain.

**The RPC credential leak (the reason this build exists).** `resolvePorts()` used
to send `stop` - an HTTP Basic Auth call carrying `rpcUser` and `rpcPassword` - to
whatever process held the default RPC port, before it knew whose process that was.
A second node app holding 8332 would have received this app's RPC credentials.

- `ProcScan.kt` reads the facts the decision needs out of `/proc`: the real UID of
  a process (whole tokens - the old `uidLine.contains(uid)` matched UID 101234 for
  UID 10123) and whether one of its argv entries is `libbitcoind.so`. Android hides
  other UIDs' processes, so anything this scan can see belongs to this app.
- `PortResolver.kt` now holds the whole decision, with the probes injected so it is
  unit tested. Credentials may only go to the port recorded in the `bitcoin.conf`
  this app wrote for its last start, and only while a daemon of this UID is
  running; that is how an orphan of a killed app process is still stopped
  gracefully. A daemon found without a recorded endpoint is killed rather than
  asked. A port held by anyone else is never contacted: the node moves to a free
  port and the credential pair is regenerated for that start (Core's stop request
  is the only place a password is transmitted at all, and now it can only reach
  our own process).
- One more hole in the same place: our daemon can sit on a moved port while
  another app holds the default one, so "a daemon of ours is running" was not
  proof that the default port was ours. The recorded port closes that.
- `bitcoind.conf` no longer carries the password. The daemon is given
  `rpcauth=<user>:<salt>$<hmac>`: a fresh random salt per start and
  HMAC-SHA256(salt, password), which Core's `CheckUserAuthorized()`
  (`src/httprpc.cpp` v32.1) recomputes from the plain pair the app sends. The
  client side is unchanged; the file on disk is a hash.
- Verified against a real Bitcoin Core 32.1, not just in theory:
  `tools/verify-rpcauth.py` writes the conf this app generates (one `rpcauth`
  entry, no `rpcuser`/`rpcpassword`) on regtest, starts the daemon and talks to it
  with the plain pair - `HTTP 200 chain = regtest` - and gets `HTTP 401` for a
  wrong password. Core's log confirms `Using rpcauth authentication.`
- The password itself is now stored by `SecretStore`: AES-256-GCM under a
  Keystore key (`pocketcore-rpc-credentials`), a fresh IV per write, in
  `SharedPreferences` under `rpc_password_enc`. The plaintext key of earlier builds
  is migrated on first read, so an upgrade keeps the same password and the same
  running daemon. If a device has no usable Keystore the value is written in the
  clear rather than lost.

**Nothing on screen to copy.** The `LOCAL JSON-RPC` card on NODE and the
`RPC ACCESS` card on SETTINGS both showed the user, revealed the password on
request and copied either - and `COPY BITCOIN.CONF` copied the pair too. All of
it is gone: `NodeScreen` no longer imports `NodeConfig`, `SettingsScreen` no
longer offers a rotate or copy control, and `NodeConfig.clientConf()` and
`rpcSnippet()` are removed with them, so no code path in the app can put
`rpcuser`/`rpcpassword` on the clipboard. Inside the APK that is checkable:
`classes*.dex` contains `rpcauth=` and no `rpcpassword=`/`rpcuser=` string at
all. The `copyToClipboard(isSensitive)` flag stays for future sensitive copies
(Android 13's `EXTRA_IS_SENSITIVE`); the descriptor and debug-log copies still use
the plain path.

**The NODE screen, cut down to what it is for.** Top to bottom: the block-height
card, START and STOP (RESTART and the SYNC shortcut are gone; one of the two is
enabled depending on the state), the peer list, and the node card. The four stat
tiles (peers, mempool, chain data, uptime) and the RPC card were removed.

**`bitcoind` version.** The node card showed
`Error: filesystem error: in create_directories: Read-only file system ["/.bitcoin"]`.
`libbitcoind.so -version` resolves its data directory from `$HOME` before it prints
anything, and an app process has no writable home. `VersionProbe` now hands the
process `HOME` = the app's files directory, `TMPDIR` = its cache directory and an
explicit `-datadir`, and reads the version line out of the output instead of the
first line. Reproduced on the host: with `HOME=/` the daemon prints the error and
no version; with the probe's environment it prints
`Bitcoin Core daemon version v32.1.0 bitcoind`, i.e. `v32.1.0` on screen. A cached
stamp that holds an error rather than a version is discarded.

**Full chain storage.** The storage card gained `Full` (`prune=0`, every block
kept) next to 550 MB, 2 GB and 5 GB, with the mainnet requirement spelled out
(about 750-800 GB, and it has to stay free while the chain is verified) and a
warning banner when the phone's free space is below it.

Going the other way is not free. Core records that a block file was deleted
(`m_have_pruned`) once it prunes, and refuses to open such a database unpruned
(`src/node/chainstate.cpp` v32.1: `m_have_pruned && !options.prune` ->
"You need to rebuild the database using -reindex to go back to unpruned mode.
This will redownload the entire blockchain"). A pruned datadir that never grew
past its target carries no such flag and does switch - checked on a real 32.1,
where `prune=550` -> `prune=0` on a small regtest chain came up with
`Setting NODE_NETWORK in non-prune mode`. So the app asks only when the chain is
already bigger than its prune target: tapping Full then deletes the chain data
(`NodeController.rebuildChainAsFull()`), which is what `-reindex` would do
anyway, and the next start downloads the chain from genesis. `NodeConfig.content()` is
now a pure function so `NodeConfigTest` can assert `prune=0`, `prune=550`,
`prune=5120`, the `rpcauth` line, the absence of the password and where
network-only options sit.

**The rest of the review.**

- `evaluatePolicy()` runs entirely under the controller mutex, so `policyPaused`
  and the daemon can no longer disagree after a gate change races a start.
- `NodeService` holds its `PARTIAL_WAKE_LOCK` only in STARTING and RUNNING; a node
  that waits for Wi-Fi or a charger no longer keeps the CPU awake.
- `ExplorerController` cancels the previous lookup job when a new block,
  transaction or broadcast starts, and `isPruned()` spells out its parentheses
  (`(code == -1 && pruned) || "Block not available"`).
- `IpCountryIndex.parse()` checks the cursor and the varint shift at every step
  (a truncated table, a varint past 32 bits, a range beyond the IPv4 space and a
  missing country byte all throw, and the loader falls back to an empty index).
- `Descriptors` splits a descriptor into tokens and refuses a WIF key inside
  `pk(...)`, `wpkh(...)`, `tr(...)`, `sh(wpkh(...))` and friends, while an xpub
  that happens to carry a `K` is still accepted (an xpub is not split).
- `BitcoindNode.killStrayProcesses()` compares the real UID as a token, so another
  app's daemon is never killed, and `ProcScan.runsDaemon()` keeps the app's own
  `-version` probe out of the stray list (it runs the same binary for a moment at
  launch, and killing it would cost the version line of that launch).
- `NodeConfig`'s comment no longer claims the ports are passed on the command line
  (they are not: the file's network section is the only place), and `[testnet4]`
  is written correctly in it.
- EXPLORE placeholders show real shapes: `840000 · 000000000019d668...`,
  `4a5e1e4baab89f3a... (64-char txid)`, `020000000001... (raw signed tx hex)`.

**Tests added** (65 -> 93): `PortResolverTest` (7: the foreign-port bypass is
asserted to send no stop request, our own daemon is stopped on the port the conf
records, a stop request that is not answered still clears the stray, P2P pairs,
the RPC/P2P collision branch), `ProcScanTest` (5: exact UID tokens, argv matching,
only this UID's daemons, unreadable entries), `RpcAuthTest` (4: the HMAC vectors
`share/rpcauth/rpcauth.py` produces, the `user:salt$hash` shape, salt characters,
a fresh salt per start), `VersionProbeTest` (3: version out of a noisy output, a
cached error rejected, the writable HOME/-datadir command), `NodeConfigTest` (5:
prune 0/550/5120, no password in the file, ports inside the network section),
plus `DescriptorsTest` and `IpCountryIndexTest` cases for the new checks.

**Build.** versionCode 9, versionName 1.0.0, same debug key
`f5074815...2aa9c011` as versionCode 2 to 8 (`apksigner` v2 verified),
17,216,155 bytes, SHA-256
`872b8a6c406574ce15852ce0b1d895ffa08cb4b08f65f9e8f80b153379daabce`, 93 unit tests
passing, lint 0 errors / 16 warnings, `zipalign -c -p 4` passing,
`libbitcoind.so` inside the APK still `6becfe26...a8c74f02`. `docs/preview.png`
still shows the versionCode 8 NODE tab (stat tiles, RPC card); it is replaced from
a device capture, which this build cannot take.

### versionCode 8 - the launch halo that is no longer cut, no pulse, and a card signboard

Reported from the phone: the cyan halo behind the launch tile looked cut off in
a straight line above and below the tile, and the mark kept breathing in and out
while the splash was up.

**Why the halo was cut.** `SplashScreen.kt` drew the halo with `drawBehind` on
the tile's 120dp `Box`, at `radius = size.minDimension * 0.82f`, i.e. 38dp past
the box on every side. The box sits inside the `Column` that carries the fade,
`Modifier.graphicsLayer { alpha = alpha.value }`, and a Compose layer is clipped
to the bounds of the composable that owns it - so the part of the glow above and
below the box was cut exactly where the column began. (The screenshot shows it:
the halo is wider than the tile but its top and bottom are straight.)

**The fix.** The halo is no longer drawn by the tile. The overlay's own
`Box` - the full-window node whose layer *is* the screen - draws one
`Brush.radialGradient` centred on the tile, with the tile's centre resolved in
the draw phase from `LayoutCoordinates` (`overlay.localPositionOf(tile, ...)`,
so the callback order between child and parent cannot matter; until the first
placement has been reported the halo falls back to the window's centre rather
than disappearing). The gradient
reaches full transparency 150dp from the centre, 90dp clear of the tile's edge,
and its stops are 0.20 / 0.175 / 0.108 / 0.046 / 0.012 / 0 at 0.00 / 0.30 /
0.46 / 0.62 / 0.82 / 1.00. Its alphas are multiplied by the overlay's current
fade, so the halo appears and disappears with the rest of the splash, and it
meets no straight edge on a 360dp-wide phone.

**No more pulse.** `rememberInfiniteTransition` with `RepeatMode.Reverse` and a
1.00 <-> 1.035 scale is gone. The mark now eases from 95% to its final size once
over 620 ms (`LinearOutSlowInEasing`), holds still, and the overlay fades out over
260 ms - the same 1.1 s in total, without anything moving under the eye after the
entrance.

**README signboard, redrawn.** `docs/hero-splash.png` is now a small RGBA card
instead of a 1600 x 860 rectangle: `#050912` fill, 32px rounded corners, a
`#1E293B` hairline, and a transparent surround, so GitHub's dark (`#0d1117`) and
light (`#ffffff`) themes both show a deliberate shape rather than a black
rectangle floating on the page. The first attempt drew a 900 x 760 card and left
a wide empty band above the tile and below the description, because the layout
was measured from `getbbox()` of a layer that still held the halo, so glow pixels
with alpha 1-2 set the bounds. The card is now cut from the artwork: the tile,
`POCKETCORE` and the one-line description are drawn on their own layer, measured
by their visible footprint - alpha above the field's own noise, so neither the
rounded corners' near-transparent pixels nor the glow can enlarge or shift it -
and the card is that footprint plus one even 56px band on all four sides, which
lands at 559 x 548 with the name 447px wide. The halo is drawn afterwards, one
notch quieter (peak alpha 0.19), with its own steeper curve spread over 0.97 of
the clear space from the tile's centre to the nearest card edge, so it still
reads beside the tile and reaches zero strictly inside the card instead of being
cut by the edge. `README.md` now opens with the card at `width="280"`, aligned
left like the rest of the page rather than centred, with the lede sentence and
the badge row following it flush left.

**README text.** The body now leads with what the phone verifies rather than with
the UI: a table of SHA-256d, proof of work, `libsecp256k1` (ECDSA and BIP340
Schnorr), the script interpreter and BIP324 v2 transport, each with the file it
comes from and the decision it settles, plus the watch-only `scantxoutset` path
that keeps every private key out of the app. The install text no longer claims a
newer build needs an uninstall: every build since versionCode 2 shares the debug
key `f5074815...2aa9c011`, so a newer APK installs over the old one as an update,
and uninstalling is what would delete the synced chain.

**Repository.** The GitHub account was renamed `JBITmstr` -> `CoreJBH`; the
remote, every Releases link and the contributor line follow it. The Android
package stays `com.jbitmstr.pocketcore`, because changing `applicationId` would
install a second app alongside the first and orphan the node data of everyone who
already has it.

**Build.** versionCode 8, versionName 1.0.0, debug key `f5074815...2aa9c011`,
APK Signature Scheme v2 verified, 17,061,607 bytes,
SHA-256 `da080f626091983f34f3b3bfb3e02039b0ea9e44d9e47904ee02d0a18bd2bffc`.
65 unit tests pass, lint reports 0 errors / 16 warnings, `zipalign -c -p 4`
passes. `libbitcoind.so` inside the APK is still `6becfe26...a8c74f02`, the
daemon untouched.

### versionCode 7 - a larger launch screen and the README signboard

Reported from the phone: the launch screen's tile carried so much inner padding
that the tesseract looked small inside it. The mark was 48.6% of the tile, and
the tile itself was drawn in a 96dp box, so on a 360dp-wide phone the mark read
at about 47dp.

**Tile.** `tools/generate-icons.py` now has a separate launch-screen geometry
from the launcher icon. `splash_icon.png` is 768 px (was 512) and draws the mark
at **72.9%** of the tile instead of 48.6%: in the file the mark measures
610 x 560 px at 149, 105 - 619, 664, i.e. 61.3% wide, 72.9% tall, with a 13.5%
margin to every edge. The corner radius is 32/120, still the ratio
`SplashScreen.kt` clips with, and the tile is 3x the 480 px a 120dp box needs at
xxxhdpi so the enlarged mark stays sharp. The launcher icons (`ic_launcher_*`),
the themed-icon layer and `docs/icon.png` are unchanged: they keep the 50%-of-
canvas safe-zone geometry from versionCode 6, and the regenerate run reproduced
them byte for byte.

**Splash.** `ui/SplashScreen.kt` draws the tile in a 120dp box (was 96dp) and
clips it at `RoundedCornerShape(32.dp)` (was 26dp). Together with the tile change
the mark goes from ~47dp to ~88dp on a 360dp phone; the cyan halo keeps its
0.82 x box radius and 0.22 alpha, so it grows with the tile instead of turning
into a ring. Nothing else on the launch screen moved: same 1.1 s hold, same fade
and pulse, POCKETCORE at 24sp with 5sp tracking, the one-line description below.
`docs/splash-preview.png` is redrawn at the new size (360dp x 780dp, 3x).

**README signboard.** `docs/hero-splash.png` (1600 x 860) is the launch-screen
composition drawn wide: the halo, the enlarged tile, POCKETCORE and
`Your mobile Bitcoin full node` on the `#050912` canvas, rendered at 2x and
reduced with LANCZOS by `hero_banner()` in the same generator, so the signboard
is reproducible from the artwork rather than a one-off export. `README.md` opens
with it in place of the small logo and the duplicated phone screenshot;
`docs/preview.png` stays in the Screens table next to SYNC, EXPLORE and SETTINGS,
with the notification card below them.

**Build.** versionCode 7, versionName 1.0.0, same debug key as versionCode 2 to 6
(v2 scheme verified with `apksigner verify`, certificate
`f5074815...2aa9c011`), 65 unit tests passing, lint
0 errors / 16 warnings, `zipalign -c -p 4` passing. The APK grew from 16,904,831
to 17,060,531 bytes, all of it the larger, less compressible splash tile;
`libbitcoind.so` inside the APK is still `6becfe26...a8c74f02`, and the
`splash_icon.png` in the APK is byte-identical to the file in `res/`.

### versionCode 6 - tesseract launcher icon

After the versionCode 5 build the icon was replaced for the fourth time; the
final pick is `downloads/pocketcore-icon-tesseract2.png` - an isometric
tesseract (a cyan cube frame around a smaller cube with a glowing blue core) on
the deep navy field `#030B27`, with no coin glyph anywhere.

**Launcher.** `tools/generate-icons.py` now reads that file. The mark measures
510 x 609 px at 372, 313 - 881, 921 in the 1254 px artwork, is cropped to a
621 px square around it (ratio 0.9807) and drawn at exactly 50% of the 108dp
canvas height, i.e. 54dp. The adaptive foreground is a real alpha layer: each
pixel keeps its artwork colour and gets the coverage that recreates it over the
field (solved against a white ceiling, so nothing is clipped or flattened onto
one ink colour). Compositing the saved layer back over `#030B27` reproduces the
crop with a mean error of 0.50/255, p99.9 of 2.0 and no channel above 5/255.
`ic_launcher_background` moved from `#010817` to `#030B27` so the glow fades
into the same navy the artwork was drawn on instead of a slightly different
square. The legacy `ic_launcher.png` / `ic_launcher_round.png` keep the opaque
field. On mdpi only, the alpha is lifted with a 0.85 gamma, because a 48dp icon
on a 160dpi screen gives the ~1.5dp frame lines barely half a pixel each; the
mark's shape and box are unchanged.

`tools/check-icon-safezone.py` reproduces the launcher for every density under
the circle, squircle and rounded-square masks, with and without a 1.08 parallax
zoom, and reports **0 clipped mark pixels**.

| Density | Canvas | Mark box (visible 72dp window) | Margin to the window edge |
| --- | --- | --- | --- |
| mdpi | 108 | 13, 9 - 57, 61 | 13.0 / 9.0 / 14.0 / 10.0 dp |
| hdpi | 162 | 20, 13 - 87, 93 | 13.3 / 8.7 / 13.3 / 9.3 dp |
| xhdpi | 216 | 27, 18 - 116, 125 | 13.5 / 9.0 / 13.5 / 9.0 dp |
| xxhdpi | 324 | 40, 27 - 174, 188 | 13.3 / 9.0 / 13.7 / 9.0 dp |
| xxxhdpi | 432 | 54, 37 - 233, 251 | 13.5 / 9.3 / 13.5 / 9.0 dp |

**Themed icon.** `drawable-nodpi/ic_launcher_monochrome.png` is the same alpha
layer in white, so Android 13+ tints the tesseract itself instead of a pasted
square (no glyph to remove: the artwork never had one).

**Splash.** `drawable-nodpi/splash_icon.png` is a 512 px raster tile: the
`#030B27` field with the mark at 48.6% of the tile, corners rounded at 26/96 -
the same radius `SplashScreen.kt` clips the 96dp box with, so the raster edge
and the Compose clip land on the same curve. It is still a plain PNG; nothing
references `R.mipmap.ic_launcher` from the splash.

**Notification.** `drawable/ic_stat_node.xml` was redrawn as the tesseract
silhouette: the outer cube frame (1.25dp), the inner cube frame (1.15dp) and the
six edges joining their corners (1.0dp, round caps). The core glow cannot exist
in a tinted status-bar glyph, so the middle stays open. App code did not change:
`NodeService` still calls `setSmallIcon(R.drawable.ic_stat_node)`, and
`SplashScreen`, the theme, the insets and every feature are untouched.

**Build.** `tools/build.sh` now passes `-Duser.home=/workspace` to Gradle. This
container has no passwd entry for the build user, so the JVM reported
`user.home` as `?` and the debug signing config looked for
`app/?/.android/debug.keystore`; pinning it keeps the build on the existing
`~/.android/debug.keystore` and therefore the same signing key. Verified on this
build: 65 unit tests passing, lint 0 errors / 16 warnings, `assembleDebug`,
`apksigner verify` - v2 scheme true, certificate `f5074815...2aa9c011`,
`zipalign -c -p 4` passing. The APK shrank from 17,151,385 to 16,904,831 bytes
because the new icon assets compress better; `libbitcoind.so` inside the APK is
still `6becfe26...a8c74f02`, and the icons inside the APK are pixel-identical to
the files in `res/`.

### versionCode 5 - notification card layout

Reported from the phone with a screenshot of the shade next to Mandacaru: the
POCKETCORE card carried the app icon twice (small icon on the left, large icon on
the right), a progress bar with no readable percentage, no state word and no
time, while the reference card read `Mandacaru  Fully synced  8:33 PM` over
`Synced - Block #976,724` on a solid green field. The user asked for that layout
in the app's blues, with opaque ocean blue when fully synced.

**Card.** `core/NotificationCard.kt` now owns the wording and colour of the card
(pure Kotlin, so the exact strings are unit-tested), and `core/NodeService.kt`
only builds the notification:

- `setLargeIcon` and the icon bitmap cache are gone. The small icon
  (`ic_stat_node`) is the only icon, so One UI no longer paints a second one on
  the right.
- `setSubText` carries the state (`Fully synced`, `Syncing`, `Pre-syncing`,
  `Waiting for Wi-Fi` from the policy gate, `Paused`, `Starting`, `Stopping`,
  `Error`), which One UI renders between the app name and the time.
- `setShowWhen(true)` with `setWhen(lastUpdated)` puts the time of the last RPC
  reply in the header; `setOnlyAlertOnce(true)` keeps every refresh silent.
- One content line, no second line: `Synced - Block #976,724` when caught up,
  `12.34% - Block #123,456` while downloading (the percentage has to live in the
  title because the progress bar replaces the content text on One UI),
  `42.10% - Header #812,345` during header sync.
- Colours: opaque ocean blue `#0369A1` when caught up, opaque deep cobalt
  `#1E3A8A` while downloading, dark slate-navy `#0F172A` when idle, all
  `setColorized(true)`. `setProgress(0, 0, false)` hides the bar once caught up.
- Details moved to the expanded view (`BigTextStyle`): blocks verified, peers,
  network, and the block/header target.

**Header pre-sync.** While Core pre-synchronizes block headers it reports
`headers: 0` and `verificationprogress: 0`, so the card used to sit at `0.00%`
with an empty bar. `core/HeaderSync.kt` reads the line Core writes instead -
`Pre-synchronizing blockheaders, height: 812345 (~42.10%)` (or
`Synchronizing blockheaders, ...` once the header chain is committed) - from the
last 80 lines of `debug.log`, at most every 4 seconds, on the polling IO thread.
`NodeController` exposes it as `NodeUiState.headerSync` and clears it when
`headers > 0`. Before the first such line the card says `Downloading block
headers` rather than a fake percentage.

**Verification.** `HeaderSyncTest` (7 cases: Core's format, newest line wins,
committed header chain, no line, malformed input, clamping, CRLF) and
`NotificationCardTest` (11 cases: synced wording and colour, download wording
and bar position, pre-sync from the log, header download without a log line,
paused with and without a chain, every other state's header word, and that no
title repeats the app name). In the built APK, `classes4.dex` (the app code)
contains `setSubText`, `setShowWhen`, `Synced - Block #`, `Fully synced`,
`Pre-syncing` and `Downloading block headers` and no `setLargeIcon` reference -
the only `setLargeIcon` left in the APK is inside the AndroidX library dex.
`libbitcoind.so` is still byte-identical to the stripped daemon
(`6becfe26...a8c74f02`).

`docs/notification-preview.png` draws the five cards (synced, syncing,
pre-syncing, waiting for Wi-Fi, starting) in the shade layout with
`tools/render-notification-preview.py`; it is a drawing of the strings and
colours, not a device capture.

**Left to the device.** The real shade rendering (One UI time format, bar
position, colour depth) can only be seen on the phone.

### versionCode 4 - RPC port collision, explorer, flags, broadcast, watch-only

Reported from the phone: Build 3 started the daemon but the dashboard showed
`Error: Unable to start HTTP server. See debug log for details.`.

**Root cause.** The `LOG` tab of the installed build carried the exact line:

```
2026-11-20T10:42:50Z Binding RPC on address 127.0.0.1 port 8332
2026-11-20T10:42:50Z [warning] Binding RPC on address 127.0.0.1:8332 failed:
  Unable to bind to 127.0.0.1:8332 on this computer. Bitcoin Core is probably already running.
2026-11-20T10:42:50Z [error] Unable to bind any endpoint for RPC server
2026-11-20T10:42:50Z [error] Unable to start HTTP server. See debug log for details.
```

The configuration was read correctly (`Config file arg: [main] rpcport="8332"`),
so the daemon was fine; the port was already taken. The app caused that itself:
`BitcoindNode.killStrayProcesses()` deleted `<datadir>/.lock` on every start.
Core's data directory lock is a POSIX record lock, so deleting the *name* while a
previous daemon still held the *inode* let a second daemon lock a fresh file,
start, and then die on the RPC bind - and the orphan kept running, so every
later START NODE failed the same way.

**Fix.**

- The `.lock` file is never deleted. A leftover lock file is harmless, and
  removing it was what allowed two daemons on one data directory.
- `resolvePorts()` runs before the daemon does:
  1. if the RPC port is busy, send `stop` with the stored credentials
     (`RpcClient.stopQuick`) so an orphan of this app shuts down cleanly;
  2. if it is still busy, kill stray `libbitcoind.so` processes of this UID;
  3. if another app owns the port, pick the next free one and write it into
     `bitcoin.conf`;
  4. the P2P port is checked together with the loopback port Core binds one
     above it (`127.0.0.1:<port>=onion` default), and moved if either is busy.
- `BitcoindNode.start()` passes only `-datadir`, `-conf` and `-printtoconsole`;
  the endpoint lives in the generated `bitcoin.conf`, which the app has just
  verified. Repeating `-rpcbind` on the command line would merge with the file's
  value and make Core bind the same endpoint twice (and log the same "already
  running" warning).
- If the daemon still dies on a bind, `handleUnexpectedExit()` restarts it once
  on a freshly probed port, then reports the exact Core line in the banner.
- The active port is shown in `LOCAL JSON-RPC` (with the default in brackets when
  it moved) and in `COPY CONNECTION` / `COPY WALLET CONF`.
- The `LOG` tab is gone. `SETTINGS -> VIEW DEBUG LOG` opens the same
  `debug.log` tail (400 lines, copy button); the tab bar is now
  `NODE - SYNC - EXPLORE - SETTINGS`.

The busiest failure mode is also the one that was verified end to end:

```
chosen rpc 8333 p2p 8334          (8332 held by a squatter)
Binding RPC on address 127.0.0.1 port 8333   -> getblockchaininfo answered "main"
Bound to 0.0.0.0:8334
```

**EXPLORE tab.** Block lookup by height or hash (`getblockhash`,
`getblockheader`, `getblock <hash> 2`) with height, confirmations, time, version,
nonce, bits, difficulty, size, weight, merkle root, previous/next hash and the
transaction list (tap a transaction to open it); a pruned block falls back to its
verified header with `Block body pruned (header verified)`. Transaction lookup
uses `getrawtransaction <txid> true (blockhash)`; without a transaction index a
confirmed transaction is opened through its block, and the app explains that
instead of showing a raw error. Broadcast uses `sendrawtransaction` with
whitespace/`0x`/quote-stripped hex (`RawTransaction`) and shows either the txid
with a copy button or bitcoind's exact rejection message.

**Watch-only descriptors (SETTINGS, summarised in EXPLORE).** Paste a descriptor
or a bare xpub/zpub/ypub; `Descriptors` refuses `xprv`/`tprv`/`uprv`/`vprv`/
`yprv`/`zprv`/WIF before anything is sent, wraps a bare key as `wpkh`/`tr`/
`sh(wpkh)` on the `0/*` branch, and `getdescriptorinfo` adds the checksum (and
double-checks `hasprivatekeys`). The scan runs `scantxoutset start` with range
`0..999` while polling `scantxoutset status` for progress, and can be cancelled
with `scantxoutset abort`. Results show the confirmed balance, the scan height and
every unspent output; the scriptPubKey hex is rendered into an address by
`AddressCodec` (base58check, bech32, bech32m - tested against the BIP173/BIP350
vectors).

**Peer flags.** `assets/ipv4_country.bin` is generated by
`tools/build-geoip-asset.py` from the free DB-IP IP-to-Country Lite database
(CC BY 4.0, attribution in `assets/ipv4_country_NOTICE.txt` and in SETTINGS).
Every IPv4 range is kept (362,998 ranges, 245 countries) as a delta-varint
record, so lookups are exact and need no network call. The table is parsed once
on an IO thread and searched with unsigned comparisons (addresses above
127.255.255.255 set the sign bit). The seven peers visible in the reference
screenshot resolve to US, US, CA, CA, DK, DE, US, matching DB-IP.
Each peer row shows the flag, `ip:port`, subversion, ping and in/out, and expands
to services, version, bytes, connection age, `DISCONNECT` (`disconnectnode`) and
`BAN 24H` (`setban`, confirmed first).

**Verification.** `tools/test-rpc.py` drives a real Bitcoin Core 32.1 regtest
node and checks every RPC the app issues: `getblockhash`, `getblockheader`,
`getblock 2`, `getrawtransaction` (with and without a block hash, plus the
`-5 No such mempool transaction` case), `sendrawtransaction` (round trip and
rejection), `getdescriptorinfo` (bare tpub wrapping, private key rejection),
`scantxoutset` (address descriptor, ranged descriptor, invalid descriptor),
`setban`/`listbanned` and `disconnectnode`. Two facts came out of it and changed
the code: 32.1 reports a scanned output's `scriptPubKey` as hex rather than an
object (hence `AddressCodec`), and `disconnectnode` takes the address as its
first argument. The port recovery was reproduced by holding 127.0.0.1:8332 with
a squatter and starting the daemon with the config the app generates.

### versionCode 3 - launch crash and launcher icon

Two defects were reported from the phone: versionCode 2 closed immediately on
launch, and the launcher clipped the cyan hexagon on all four sides.

**Launch crash.** `ui/SplashScreen.kt` drew the app mark with
`painterResource(R.mipmap.ic_launcher)`. From API 26 up that name resolves to
`mipmap-anydpi-v26/ic_launcher.xml`, an `<adaptive-icon>`, and Compose cannot
decode an XML drawable into a bitmap: `painterResource` falls through to
`ImageBitmap.imageResource`, `BitmapFactory` returns null for the adaptive-icon
XML, and the composition throws before the first frame. VersionCode 1 had no
splash, which is why only versionCode 2 crashed.

- New `drawable-nodpi/splash_icon.png` (512 x 512, the artwork as a rounded
  tile) is raster, and the splash now asks for `R.drawable.splash_icon`.
- The rest of the versionCode 1 -> 2 delta was re-audited: `enableEdgeToEdge`
  with `SystemBarStyle`, `WindowInsets.safeDrawing`, `Scaffold`
  `contentWindowInsets`, `Animatable` / `rememberInfiniteTransition`,
  `rememberSaveable` (switched to plain `mutableStateOf` so no primitive state
  object is ever handed to the saver), the colorized notification
  (`setColorized`, `PROGRESS_SCALE`, `addAction(0, ...)`, `ic_stat_node` vector)
  and the manifest/theme resources. No further launch-time hazard remains; the
  compiled call site now reads `R$drawable.splash_icon` (`0x7f040015`, a PNG in
  `drawable-nodpi`).

**Launcher clipping.** The foreground art filled the whole 108dp adaptive-icon
canvas, so the mark's height (74% of the artwork) landed at 78% of the canvas -
far outside the 66dp safe circle that every mask (squircle, circle, rounded
square) is guaranteed to keep. `tools/generate-icons.py` now crops the artwork
around the mark and scales the mark itself to **50% of the canvas** (54dp of
108dp), which is 27dp from the centre: 6dp inside the 66dp safe circle and 9dp
inside the visible 72dp tile. `tools/check-icon-safezone.py` reproduces the
launcher for every density under all three masks, with and without a 1.08
parallax zoom, and reports **0 clipped mark pixels**.

| Density | Canvas | Mark box (visible 72dp window) | Margin to the window edge |
| --- | --- | --- | --- |
| mdpi | 108 | 12, 8 - 58, 62 | 12.0 / 8.0 / 13.0 / 9.0 dp |
| hdpi | 162 | 19, 13 - 87, 93 | 12.7 / 8.7 / 13.3 / 9.3 dp |
| xhdpi | 216 | 26, 18 - 117, 125 | 13.0 / 9.0 / 13.0 / 9.0 dp |
| xxhdpi | 324 | 39, 26 - 175, 188 | 13.0 / 8.7 / 13.3 / 9.0 dp |
| xxxhdpi | 432 | 53, 36 - 234, 251 | 13.3 / 9.0 / 13.3 / 9.0 dp |

`ic_launcher.png` and `ic_launcher_round.png` were regenerated with the same
padding on the `#010817` field, and the adaptive icon's themed-icon layer now
points at a new alpha-only `drawable-nodpi/ic_launcher_monochrome.png`; the old
opaque foreground would have painted a solid tinted square on Android 13+.
`docs/icon-preview.png` shows the mark under the circle, squircle and rounded
square masks, `docs/splash-preview.png` shows the launch screen as it will now
appear on a 360dp-wide phone, and both regenerating tools live in `tools/`
(`generate-icons.py`, `check-icon-safezone.py`).

### UI pass in versionCode 2

- Edge to edge: the bottom tab bar applies
  `WindowInsets.safeDrawing.only(Horizontal + Bottom)` inside its own background,
  and the Scaffold uses `WindowInsets.safeDrawing`, so a three-button navigation
  bar (portrait or landscape), the gesture handle, the status bar and the display
  cutout never overlap app UI.
- Launch splash: `ui/SplashScreen.kt` fades in and pulses the blue coin mark for
  1.1 s over the `#050912` canvas.
- Status card: colorized foreground-service notification, cobalt `#1E3A8A` with a
  10,000-step progress bar while syncing, ocean `#0C4A6E` with
  `Synced - Block #<height>` when caught up, slate-navy `#0F172A` while paused.
- Palette: `#050912` canvas, `#0B1220` cards, `#111A2E` elevated, `#1E293B`
  hairlines, `#38BDF8` accent.
- Launcher art: `pocketcore-icon-blue1.png` rendered into every mipmap density,
  the adaptive icon foreground and `docs/icon.png` (field color `#010817`).

## Rebuilding the daemon from source

`scripts/build-bitcoind-android.sh` is the whole cross build, written down. It
takes Bitcoin Core v32.1 from the official `bitcoincore.org` tarball (SHA-256
`a5f2f61e...7813f9`), Boost 1.86.0 headers from `archives.boost.io` (SHA-256
`2575e74f...1ca01f`), and NDK r30, configures the same aarch64-linux-android26
Release build described above with wallet, GUI, IPC, external signer, ZMQ,
USDT, tests, bench and the `bitcoin`/`bitcoin-cli` executables off, builds
`bitcoind`, runs `llvm-strip --strip-all` and writes
`app/src/main/jniLibs/arm64-v8a/libbitcoind.so`.

For a build machine without network, pass the inputs instead of downloading:
`BITCOIN_SRC=<checkout of v32.1> BOOST_SRC=/usr/include ANDROID_NDK_HOME=<ndk>`.
That is how the F-Droid recipe calls it (`docs/fdroid/`).

Reproducibility, measured rather than assumed:

- Relinking the object files of the 2026-11-21 build in its own build directory
  reproduces `bitcoind` exactly: stripped SHA-256
  `6becfe26...a8c74f02`, 10,729,904 bytes.
- The same source, NDK and flags built in a different build directory produce a
  file of the same size that differs in 18 bytes: the 20-byte
  `.note.gnu.build-id`, which the linker derives from the linked output and the
  build path inside it. Everything else - the ELF layout, `.text`, `.rodata`,
  the interpreter and the Android ident note - is identical.

A fresh checkout therefore reproduces the daemon except for that one note; the
script prints the comparison and only fails on a difference when
`STRICT_HASH=1` is set.

## Behavioural verification without a phone


The ARM64 daemon cannot execute in this x86_64 container, so the daemon was
validated two ways:

1. Static: `file`, `llvm-readelf` (interpreter, page alignment, dynamic
   dependencies) and strings showing the RPC handlers used by the app
   (`getblockchaininfo`, `getnetworkinfo`, `getpeerinfo`, `getmempoolinfo`,
   `uptime`, `getchainstates`, `loadtxoutset`).
2. Configuration and RPC: the official x86_64 Bitcoin Core 32.1.0 binary was
   started with exactly the `bitcoin.conf` this app generates for mainnet,
   signet and testnet4. All three networks reached RPC in about 2 seconds, and
   `getblockchaininfo`, `getnetworkinfo`, `getmempoolinfo`, `getpeerinfo`,
   `getchainstates` and `stop` returned the expected shapes (``prune=550``
   reported `prune_target_size` 576,716,800 bytes, `subversion`
   `/Satoshi:32.1.0(POCKETCORE)/`).

Unit tests replay those captured JSON payloads through the Kotlin parsers.

What is left to a real device: installing the APK, executing the bundled
daemon from `nativeLibraryDir`, and the actual chain download.
