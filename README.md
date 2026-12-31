# PowerFTP Kotlin

**PowerFTP Kotlin** is an Android port in Kotlin of the PowerFTP Lazarus dual-pane
FTP/FTPS client. It keeps the desktop app's local/remote pane model, saved sites, transfer
queue, built-in receiver, and remote permission support.

The same APK runs on phones, tablets, and Android TV. On wide screens the local and remote
panes sit side by side; on narrower screens they stack. **Upload** is in the local pane
header, **Download** is in the remote pane header, and **Serve** and **Compare** are in the
top bar. **Export** is available from the Saved sites page.

![PowerFTP Kotlin main screen](docs/screenshots/main.png)

## Download and install

| File | Purpose |
| --- | --- |
| `dist/PowerFTP-kotlin-1.35.apk` | Release build (R8) for sideloading |
| `dist/PowerFTP-kotlin-1.35-debug.apk` | Debug build for development |
| `dist/SHA256SUMS.txt` | SHA-256 checksums for both APKs |

- Public repository: <https://github.com/powerplayx/PowerFTP-kotlin>
- Package: `com.powerftp.kotlin` — version `1.35` (build 85, version code 86)
- Minimum Android version: Android 6.0 (API 23); compile/target SDK 37

Install over ADB:

```powershell
adb install -r dist\PowerFTP-kotlin-1.35.apk
```

The release APK is minified with R8 and signed with the project's debug keystore so it can
be sideloaded directly. Replace the signing configuration before publishing to Google Play.

Version 1.35 keeps the device screen awake while transfers are queued or running, in addition
to the existing partial CPU wake lock that lets transfers continue in the background.
Version 1.34 retries a dropped passive data handshake (PASV first, then bounded EPSV/PASV
fallback) instead of aborting a folder transfer, and includes the socket error and endpoint in
the transfer error text. Version 1.33 shows the available release's GitHub notes in **Settings → Updates** and
normalizes leading `v` prefixes in version comparisons. Version 1.32 adds in-app updates from GitHub. **Settings → Updates** checks the latest
published GitHub release, shows whether a newer version is available, downloads the release
APK to app storage with a progress indicator, verifies it against the release SHA-256
checksum, and opens Android's package installer. The first install from the app may ask for
the Android "Install unknown apps" permission. Version 1.31 adds resumable interrupted uploads/downloads and recursive folder compare/sync.
Downloads resume from a local `.pftmp` partial; uploads use a hidden fingerprinted remote
`.part`, and the built-in Serve receiver supports `REST STREAM`. The new **Compare** action
scans both current folders, lists local-only, remote-only, newer-either-side, and type
conflict entries, and can sync in either direction through the transfer queue. Extra
destination deletion is opt-in and type conflicts are skipped. Version 1.30 pre-fills the current item name in the local/remote Rename dialog so the old
name can be edited instead of retyped. Version 1.29 keeps the local and remote panes stacked up/down whenever the device is in
portrait orientation, regardless of screen width or UI scale; landscape keeps the
side-by-side layout when wide enough. Version 1.28 recovers a dropped remote browsing connection by reconnecting and retrying the
listing once, refreshes the affected pane about once per second while the transfer queue is
busy (keeping the final idle refresh), and animates target file and folder icons for running
uploads/downloads. Touch selection is unchanged; an external mouse can use Shift+click to
check a range and Ctrl+click to toggle one row. Version 1.27 updated **Serve** mode:
receive-folder and credential/port validation, rejecting device-storage paths in a client
site's Remote folder, a working **Select Folder** receive-folder picker, live client transfer
activity on the Serve page, reliable stopping with clients still connected, and Android 17
local-network permission support. Version 1.14 moved the **Size** column next to **File
Extension** in the remote pane, so the remote order is Name, File Extension, Size, Permission,
Owner, Modified. Version 1.13 added **Properties**, **wildcard name filters**, **local Copy
to/Move to**, and the app version/build in **Settings**.

Device checks:

- **Keep awake during transfers (2026-12-31, HONOR X7 — Android 15 / API 35):** Kotlin 1.35
  (build 85) held `FLAG_KEEP_SCREEN_ON` and the `PowerFTP:transfer` partial wake lock during an
  active 16,088-file `pos` transfer even with the screen timeout temporarily set to 15 s — the
  device was still awake with `mHoldScreenWindow` = PowerFTP after 28 s. After canceling, the
  flags released and the device slept on the 15 s timeout; the timeout was restored to 5 min.
  83 JVM tests passed. Pad 5 was not re-tested for 1.35.
- **POS download comparison (2026-12-31, HONOR X7 — Android 15 / API 35):** on the real
  easy2ticket.com server, PowerFTP Kotlin 1.35 (build 85) downloaded the full 16,088-file
  `pos` folder (1,521,575,936 bytes) in **20m 18.0s (1.191 MiB/s)** versus **File Manager+
  3.8.5** in **38m 10.6s (0.633 MiB/s)** — 17m 52.6s less time (46.8%), 1.88× throughput.
  All three local trees (original PowerFTP, benchmark PowerFTP, File Manager+) matched on all
  16,088 paths/sizes and 17 SHA-256 samples. Details:
  [real-server-pos-2026-12-31.md](benchmarks/powerftp-kotlin-vs-file-manager-plus/real-server-pos-2026-12-31.md)
  · [PDF](benchmarks/powerftp-kotlin-vs-file-manager-plus/report/pos-real-server-2026-12-31.pdf).
- **Passive handshake retry (2026-12-31, Xiaomi Pad 5 — Android 13 / API 33; Honor X7 —
  Android 15 / API 35):** Kotlin 1.34 (build 84) downloaded the real easy2ticket.com
  `calendar-app` folder (13 files, 475,460 bytes) with every file matching the server
  SHA-256. The full `/pos` folder (16,086 files, 1,489,378,045 bytes) also completed on the
  Pad 5, with every relative path and size matching the desktop copy and 21 sampled SHA-256
  hashes matching. A forced first-PASV timeout (15.03 s) plus refused EPSV recovered
  through the next PASV and completed a 6-file mock folder byte-for-byte; a forced
  all-refused run showed `Could not open a passive data connection: ... ECONNREFUSED
  (Connection refused) (127.0.0.1:2123)` after five bounded attempts. On HONOR X7
  (`JMS-L09`, Android 15 / API 35, build JMS-L09.AS.G.00.15.62-20261124WEUG, tested over
  USB ADB), the real `calendar-app` folder completed 13/13 with all hashes matching, the
  forced unanswered PASV/EPSV run recovered to complete the 6-file mock folder 6/6, and
  the all-refused run showed the socket-detail error after five bounded attempts. 82 JVM
  tests passed. A repeat download of the full `pos` folder on the X7 (16,088 files,
  1,521,575,936 bytes) also completed with no error; all relative paths and sizes matched
  the current server and 19 sampled hashes matched.
- **In-app update checks (2026-12-30, Android TV):** a 1.31 updater test build found the
  published 1.32 release, downloaded and SHA-256-verified the APK, and installed it through
  Android's package installer. A 1.32 test build then showed the 1.33 **What's new** release
  notes and updated to 1.33; the 1.33 release reported "You are using the latest version
  (1.33)". The GitHub API rate-limit fallback to the public releases/latest redirect was also
  exercised. 78 JVM tests passed.
- **Button layout checks (2026-12-29, Honor Magic7 Pro — Android 17, HONOR X7 / JMS-L09 —
  Android 15, and Xiaomi Pad 5 — Android 13):** all devices showed Serve and Compare in the
  top bar, Upload in the local pane header, Download in the remote pane header, and no Export
  on the main screen. Serve opened from the top bar and the Saved sites page still showed
  **Export** on each. On the Magic7 the connected state enabled Upload, Download, and Compare,
  and each transfer button reported its selection prompt. The Pad 5 1.31 release APK was
  checked in portrait with stacked panes and landscape with side-by-side panes.
- **1.31 parity checks (Honor Magic7 Pro, Android 17; Pad 5 not connected):** interrupted
  768 MiB FTPS upload and download transfers retained their `.part`/`.pftmp` data, resumed
  through **Retry failed**, and produced matching SHA-256 hashes. The compare screen
  reported all difference categories, upload sync enqueued files/folder creation, and a
  mirror download deleted only confirmed extra local items while preserving a type conflict.
  The final R8 release completed a release-build compare scan and upload sync. See the
  [1.31 parity test report](docs/testing/parity-1.31.md).
- **1.28 parity checks (Xiaomi Pad 5, Android 13):** after stopping and restarting the Mi 10T
  Pro Serve receiver, a remote refresh reconnected and showed the new file (33 items, no
  error); an active folder upload and folder download both showed the target folder row while
  the queue was still busy, with the animated target ring; an overwrite upload showed the
  animated file row. External mouse Shift/Ctrl+click support was added, while touch rows and
  checkboxes were regression-checked; no physical mouse was available for a modifier-click
  check. See the [1.28 parity test report](docs/testing/parity-1.28.md).
- **Android 17 / API 37 (Honor Magic7 Pro):** Serve required the runtime
  `ACCESS_LOCAL_NETWORK` permission on Android 17; after adding the permission request, FTPS
  login, listing, and upload from the PC worked — see
  [Honor Magic7 Serve test](docs/testing/honor-magic7-serve-test.md).
- **Serve page / concurrent uploads (1.27 development build):** the Serve page shows live
  client transfer activity, accepts two simultaneous uploads with two temporary partial files,
  and can select a receive folder with **Select Folder** — see
  [transfer-activity test](docs/testing/serve-transfer-activity-test.md) and
  [concurrent-upload test](docs/testing/p50-mipad-mi10t-simultaneous-upload-test.md).
- **PC PowerFTP-lazarus receiver:** P50 Pro uploaded to the Windows PowerFTP-lazarus 1.22
  Serve receiver over plain FTP with matching SHA-256 — see
  [PC receiver test](docs/testing/pc-powerftp-lazarus-receiver-test.md).
- **1.14 remote-pane check (Xiaomi Pad 5):** installed 1.14; the remote pane headers and rows
  show Name → File Extension → Size → Permission → Owner → Modified, while the local pane
  order is unchanged — see [remote header screenshot](docs/screenshots/1.14-remote-columns.png).
- **1.13 feature checks (Android 17 / API 37 emulator and Xiaomi Pad 5):** wildcard filters,
  Properties for local folders/files and a remote folder, local Copy to and Move to with
  overwrite confirmation, and the Settings version card were exercised through the normal
  UI on both. The JVM suite (48 tests) passed — see
  [1.13 feature checks](docs/testing/1.13-features.md).
- **P50 Pro ↔ Xiaomi Pad 5 (1.13):** direct device-to-device transfers through the built-in
  **Serve** mode over FTPS in both directions — 64 MiB each way, SHA-256 matched, at
  16.30 MiB/s and 14.69 MiB/s. See the
  [P50 Pro ↔ Mi Pad 5 Serve transfer test](docs/testing/p50-mipad-serve-transfer.md).
- **PC ↔ P50 Pro / Xiaomi Pad 5 (PowerFTP-lazarus 1.22, Windows):** both Android devices
  sent 64 MiB files to the Windows **Serve** receiver and received them back through the
  Windows client — four transfers, all SHA-256 matched. Completed runs used plain FTP; an
  initial FTPS receive issue is documented in the
  [PC transfer test](docs/testing/pc-p50-mipad-transfer.md).
- **Xiaomi Pad 5 (`21051182G`, Android 13 / HyperOS 1.0.6.0):** 1.14 release installed;
  the 1.13 feature checks above passed on this device. Transfer-rate test on 0.51 through the
  normal **Sites → New site** and Upload/Download UI — see
  [0.51 transfer-rate report](benchmarks/transfer-rate-0.51/report/README.md). The earlier
  0.50 [six-step benchmark comparison](#archived-benchmark-powerftp-kolin-050) is archived.
- **Huawei P50 Pro (`JAD-LX9`, HarmonyOS 4.2.0 / Android 12):** 1.14 release installed. The
  earlier 0.51 smoke test checked normal **Sites → New site** creation, FTP connect/disconnect,
  local storage, and the remote permissions dialog — see
  [P50 Pro smoke test](docs/testing/P50PRO.md).

## Features

- **Dual panes** — local and remote lists with path boxes, Up, Places/Root, Refresh, name
  filters with `*` and `?` wildcards, sortable Name/Extension/Permission/Owner/Size/Modified columns, per-row check
  boxes, Select all, Unselect, Reverse selection, Folder tree, New folder, Rename, and
  recursive Delete on both panes.
- **FTP and FTPS client** — explicit FTPS (`AUTH TLS`, `PBSZ`, `PROT P`), passive and active
  data connections, optional trust of self-signed certificates, MLSD with LIST fallback,
  UTF-8 listings, and Unix/DOS listing parsing.
- **Remote permissions** — a **Set permissions** action in the remote pane menu sends
  `SITE CHMOD` for the checked or highlighted files and folders. Modes accept three or four
  octal digits (`755`, `0755`, `1777`); folders can optionally be changed recursively. The
  remote Permission column is refreshed after the command completes.
- **Properties** — a **Properties** action in either pane menu shows location, full path,
  modified time, recursive size and file/folder totals, and remote permissions/owner for
  checked or highlighted items. Folder totals are scanned in the background and can be
  cancelled.
- **Local Copy to / Move to** — local pane menu actions pick a destination folder from the
  local tree, confirm overwrites, and copy or move files and folders recursively.
- **Transfers** — file and folder upload/download, overwrite confirmation, two concurrent
  file copies, a two-worker FIFO queue, live byte and file counts, cancel current, retry
  failed, and clear finished. Folder transfers enumerate hidden contents as well. Interrupted
  uploads/downloads keep partial data and resume with `REST` when supported; servers without
  `REST` support fall back to a full transfer. SAF downloads use the atomic full-file fallback.
  The local pane header holds **Upload** and the remote pane header holds **Download**.
- **Folder compare and sync** — **Compare** scans the current local and remote folders
  recursively and reports local-only, remote-only, local newer, remote newer, and file/folder
  type conflicts with sizes and timestamps. **Upload local → remote** and **Download remote
  → local** make the chosen side win; extra destination deletion is off by default, explicitly
  confirmed, and uses the normal delete workers. Type conflicts are skipped for manual
  resolution. File copies are enqueued through the normal transfer queue.
- **Saved sites and settings** — encrypted site passwords, normal site editor
  (**Sites → New site**), export/import of the PowerFTP-sites format on the Saved sites page,
  Blue/Dark/Light themes, hidden-file toggle, interface scaling, and an About card with the
  app version, build, and version code.
- **In-app GitHub updates** — **Settings → Updates** checks the latest published GitHub
  release, shows its release notes when a newer version is available, downloads the release
  APK with progress, verifies its SHA-256 checksum, and opens Android's package installer.
- **Serve mode** — a built-in FTP/FTPS server with receiver QR codes, served by a foreground
  service. Works with PowerFTP mobile and PowerFTP Kotlin clients.
- **Android TV** — leanback launcher entry, D-pad focus handling, and a TV-mode preview flag.

## Remote permissions

1. Connect to an FTP/FTPS site created through **Sites → New site**.
2. In the remote pane, check one or more items or highlight one item.
3. Open the remote pane **⋮** menu and choose **Set permissions**.
4. Enter an octal mode (default `755`), optionally enable **Also apply to every item inside
   folders**, and tap **Apply**.

The client sends `SITE CHMOD <mode> <path>`. Recursive runs walk the remote tree, chmod
children before their parent, include hidden entries, continue after individual failures,
and report failures in the status bar. Servers must offer `SITE CHMOD`; the client reports
the server's refusal when they do not.

## Local operations and Properties

- **Wildcard filters:** a plain filter query is a case-insensitive substring match. If the
  query contains `*` or `?`, the whole name is matched as a wildcard pattern (`*` = any run
  of characters, `?` = one character). As in the desktop app, `*.*` matches every name.
- **Properties:** check or highlight items in either pane and choose **Properties** in the
  pane menu. For remote items it also shows remote permissions and owner. Folder totals are
  recursive; a folder scan runs off the main thread and the dialog's **Cancel scan** button
  stops it early.
- **Copy to / Move to:** in the local pane choose **Copy to…** or **Move to…**, pick the
  destination folder, and tap **Copy here** or **Move here**. Existing destination items are
  confirmed before they are replaced. Folders are copied or moved recursively. The current
  folder and folders inside a selected source folder are rejected as destinations.

## Transfer-rate test (PowerFTP Kotlin 0.51)

On 2026-12-19 the 0.51 release was installed on the Xiaomi Pad 5 and exercised through two
normally created sites (`Bench DL` and `Bench UL`) against the same FTP server. Results
(effective rates, one run per direction):

| Dataset | Download | Upload |
| --- | ---: | ---: |
| 512 MiB large file | 20.18 s · 25.37 MiB/s | 44.76 s · 11.44 MiB/s |
| 1,000 tiny files × 4 KiB (3.91 MiB) | 46.96 s · 0.083 MiB/s | 14.46 s · 0.270 MiB/s |
| Nested tree, 3 levels, 67 files, 25.70 MiB | 5.16 s · 4.98 MiB/s | 10.22 s · 2.52 MiB/s |

The nested set has 7 items at its root, 6 items in every branch, and 3 randomly sized files
in every level-3 leaf folder. Destinations were verified by file count, byte count, and for
the large file, matching SHA-256 after both directions.

![PowerFTP Kotlin 0.51 transfer-rate chart](benchmarks/transfer-rate-0.51/report/charts/transfer-rates.png)

Full method, raw runs, generated dataset manifest, scripts, and screenshots:
[0.51 transfer-rate report](benchmarks/transfer-rate-0.51/report/README.md).

## Archived benchmark (PowerFTP kolin 0.50)

The 0.50 build included a six-step benchmark page that was used for a comparison against
**File manager + 3.8.5** on a Xiaomi Pad 5 on 2026-12-19. The benchmark page, its engine,
the header/settings entries, and the auto-run launch intent were removed in **0.51**. FTP
setup and browsing now use only the normal **Sites → New site** flow.

The 0.50 results remain archived:

| | PowerFTP kolin 0.50 | File manager + 3.8.5 |
| --- | ---: | ---: |
| Download (13,462 files, 1,256.39 MiB) | 14m 27.4s (1.45 MiB/s) | 14m 15.3s (1.47 MiB/s) |
| Upload | 17m 46.6s (1.18 MiB/s) | 24m 29.5s (0.85 MiB/s) |
| Delete local folder | 4m 01.3s | 3m 32.0s |
| Set remote permissions | 0.214 s (`SITE CHMOD 0755`) | Not supported |
| Delete remote folder | 1m 12.1s | 1m 42.8s |
| Five shared steps, total | **37m 27.5s** | **44m 00.0s** |
| All six steps | **37m 27.7s** | Not possible (step 5 unsupported) |

PowerFTP kolin 0.50 was 6m 32.6s (17.5%) faster on the five steps both apps support; the
upload step accounts for the difference. File manager + completed steps 1–4 and 6 but
exposes no remote permission editing, so step 5 was not executable in that app.

![Like-for-like five-step benchmark chart](benchmarks/powerftp-kotlin-vs-file-manager-plus/report/charts/five-step-total.png)

Full method, per-step timings, charts, raw reports, and evidence:
[PowerFTP kolin vs File manager + benchmark report](benchmarks/powerftp-kotlin-vs-file-manager-plus/report/README.md).

## Build from source

Requirements:

- JDK 17 or newer (this project was built with Android Studio's JBR 25)
- Android SDK Platform 37 and Build-Tools 36.0.0
- Android SDK location in `local.properties` or `ANDROID_HOME`

### Versioning

The version is derived from the build number:

```text
versionName = 0.5 + build / 100     (build 0 -> 0.50, build 1 -> 0.51, build 62 -> 1.12, build 63 -> 1.13, build 64 -> 1.14, build 77 -> 1.27, build 78 -> 1.28, build 79 -> 1.29, build 80 -> 1.30, build 81 -> 1.31, build 82 -> 1.32, build 83 -> 1.33, build 84 -> 1.34, build 85 -> 1.35)
versionCode = build + 1
```

`build-number.txt` stores the last successful build number. The helper script increments it,
builds and tests, and only advances the file after a successful build:

```powershell
# Build the next version (84 -> 85, producing 1.35)
.\build-apk.cmd

# Rebuild the current version (for example 1.35 at build 85)
.\build-apk.cmd -Current

# Skip the JVM test suite for a faster local build
.\build-apk.cmd -Current -SkipTests
```

The versioned outputs are:

- `dist/PowerFTP-kotlin-<version>.apk`
- `dist/PowerFTP-kotlin-<version>-debug.apk`
- matching `.sha256` files and `dist/SHA256SUMS.txt`

Gradle computes the same version from `build-number.txt` or from `-PbuildNumber=N`:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest -PbuildNumber=63
```

The release variant uses R8 minification and resource shrinking. Both variants use the
project's debug signing configuration.

### Tests

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

The JVM suite covers listing parsing, path handling, wildcard filtering, local copy/move,
storage and encryption, TLS identity, the transfer queue, FTP/FTPS round trips, resumable
transfer partials and queue retry, folder compare plans/scanning, and permission-mode
normalization.

## Project layout

| Path | Purpose |
| --- | --- |
| `app/src/main/java/com/powerftp/kotlin/core/` | Pure Kotlin engine: FTP/FTPS client and server, listing parser, local filesystem, storage, transfer queue, resume, compare, update checker, permission modes |
| `app/src/main/java/com/powerftp/kotlin/app/` | Android integration: ViewModel, SAF local folders, Keystore cipher, Serve foreground service, storage access |
| `app/src/main/java/com/powerftp/kotlin/ui/` | Compose screens: main panes, sites, Serve, queue, folder chooser, settings |
| `app/src/test/java/com/powerftp/kotlin/core/` | JVM unit and integration tests |
| `benchmarks/` | Archived 0.50 benchmark comparison and 0.51 transfer-rate test |
| `docs/screenshots/` | Screenshots used in this README and device test notes |
| `docs/testing/` | Device smoke-test records |
| `dist/` | Built APKs and checksums |
| `build-number.txt` | Last successful build number |
| `build-apk.ps1` | Increment, build, test, and write versioned APKs |

## Known limits and differences

- Implicit FTPS and SFTP are not implemented. Resume needs server support for `REST STREAM`
  (other servers fall back to full transfers); SAF downloads also use the non-resumable
  atomic fallback.
- Remote permission changes require server-side `SITE CHMOD`.
- The built-in Serve server is passive-only and serves a file-backed folder.
- All files access is required for raw shared-storage paths such as `/storage/emulated/0`.
- In-app update checks need access to GitHub; on Android 8+ the first in-app install asks
  for permission to install unknown apps for PowerFTP Kotlin.

## Credits and license

PowerFTP Kotlin is derived from the PowerFTP Lazarus behavior and the Kotlin/Compose Android
codebase of PowerFTP mobile 0.97, with a new application ID and remote `SITE CHMOD` support.
The in-app benchmark page existed only in 0.50 and was removed in 0.51; its archived results
are under `benchmarks/`. The project is released under the MIT License; see
[LICENSE](LICENSE). ZXing (Apache 2.0) provides QR generation and camera scanning.
