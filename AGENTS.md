# Agent instructions — PowerFTP Kotlin

PowerFTP Kotlin is the Android port of sibling `C:\Works\PowerFTP\PowerFTP-lazarus`.
The two apps are expected to receive matching user-visible updates. The separate
PowerFTP-lazarus agent writes parity handoffs here. Read the pending section before feature
work or a release, and process every applicable item.

## Parity workflow

- After implementing a pending item, remove it from the pending list below and add a short
  completion note here with the Kotlin version/build and the verification performed.
- If Kotlin has a user-visible change that Lazarus lacks, add a pending entry to
  `C:\Works\PowerFTP\PowerFTP-lazarus\AGENTS.md` and tell the user.
- In your final reply, state which parity items remain pending.
- Include device checks when the change affects Android UI behavior; the Xiaomi Pad 5
  (`c5e9a38d`) is the usual tablet check target.

## Pending handoff from PowerFTP-lazarus — 2026-12-20 (Lazarus 1.15, build 22)

None pending. All four items from the 2026-12-20 Lazarus 1.15 handoff were completed in
Kotlin 1.28 (build 78).

## Pending handoff from PowerFTP-lazarus — 2026-12-21 (Lazarus 1.16, build 23)

None pending. The Windows MSI Start Menu packaging change is desktop-only and has no Android
equivalent.

## Pending handoff from PowerFTP-lazarus — 2026-12-21 (Lazarus 1.17, build 24)

None pending. Kotlin's pane overflow menu already includes New folder, Rename, and Delete;
remote rename already uses the entered name for remote folders and files; the rename dialog
pre-fill was fixed in 1.30.

## Pending handoff from PowerFTP-lazarus — 2026-12-24 (Lazarus 1.26, build 33)

1. **Local pane double-click opens files with the associated application**
   - Lazarus now opens a local-pane file with the system-associated application on double-click
     in every pane layout (Both, Local, Remote). Previously only Local mode opened the file; in
     Both/Remote layouts a local file double-click started an upload. Folders still navigate,
     and uploading remains available from the explicit Upload action.
   - Android-relevant behavior: `AppViewModel.primaryLocalAction` currently starts an upload for
     local files when `paneMode != PANE_MODE_LOCAL` and calls `openLocalFile` only in Local mode.
     Match Lazarus by opening local files through the system-associated app in every pane layout,
     keeping uploads on the Upload action. Verify double-tap/touch and external-mouse behavior
     on a device.
   - Lazarus implementation:
     [PowerFTP.MainForm.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.MainForm.pas)
     (`LocalActivate`, `OpenLocalFile`); documented in
     [README.md](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/README.md).

## Pending handoff from PowerFTP-lazarus — 2026-12-24 (Lazarus 1.27, build 34)

1. **Grid column resizing and startup auto-fit**
   - Lazarus now auto-fits grid column widths to the header captions and the contents of the
     first loaded folder at startup (and for the remote pane on its first listing). After that,
     any column divider can be dragged to resize it, including the Name column; hovering a
     divider shows the horizontal resize cursor. Manual widths last for the session, and the
     existing horizontal scrollbar handles overflow.
   - Android-relevant behavior: `PaneCard.kt` already has draggable, persisted column widths and
     stretches Name to the available width, but its defaults are fixed. Decide whether an
     Android equivalent of content-based startup auto-fit is wanted (for example measuring
     headers and visible rows on first load while keeping manual widths persisted). If adopted,
     check the `AppViewModel.resetColumnWidths` reset path and the pane overflow menu, and
     verify touch drag and external-mouse behavior on a device.
   - Lazarus implementation:
     [PowerFTP.FileListView.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.FileListView.pas)
     (`AutoFitColumns`, `ColumnDividerAt`, `MouseDown`, `MouseMove`, `Paint`); documented in
     [README.md](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/README.md).

## Pending handoff from PowerFTP-lazarus — 2026-12-24 (Lazarus 1.28, build 35)

1. **Configurable grid column order in Settings**
   - Lazarus adds a **Column order…** button in Settings. Its dialog lists all six grid columns;
     select a row and use Move up, Move down, Reset order, or Alt+Up/Down to reorder them. One
     order is shared by both panes and persisted as `columnOrder` in `settings.json`. Local
     panes skip the remote-only Permission and Owner columns; unknown or duplicate keys are
     ignored and missing columns are appended in default order.
   - Android-relevant behavior: `PaneCard.kt` currently renders a fixed `PaneColumn` order and
     has no column-order setting. Decide whether to add equivalent reordering to Android
     Settings, persist the order, and apply it to both panes while keeping Permission and Owner
     remote-only. If adopted, verify the order controls and resulting pane layout on a device.
   - Lazarus implementation:
     [PowerFTP.SettingsForm.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.SettingsForm.pas)
     (`TColumnOrderList`, `TColumnOrderForm`);
     [PowerFTP.FileListView.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.FileListView.pas)
     (`SetColumnOrder`, `BuildVisibleColumns`);
     [PowerFTP.Storage.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.Storage.pas);
     [PowerFTP.Types.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.Types.pas)
     (`NormalizeColumnOrder`, `DefaultColumnOrder`).

## Pending handoff from PowerFTP-lazarus — 2026-12-24 (Lazarus 1.29, build 36)

1. **Modified datetime display format**
   - Lazarus now displays modification times in the local and remote file grids, Properties, and
     the Serve **Last received** label as `yyyy-mm-dd hh:nn:ss` (zero-padded 24-hour time)
     instead of `mmm d, hh:nn` or time-only. Unknown times still show an em dash. FTP wire
     timestamps and exported metadata keep their RFC/ISO formats.
   - Android-relevant behavior: `PaneCard.kt` `formatDate` (used by the grid Modified column
     and `PropertiesDialog.kt`) currently uses `MMM dd HH:mm` / `MMM dd  yyyy`; `ServeScreen.kt`
     formats the last-received time as `HH:mm:ss`. Update these display paths to
     `yyyy-MM-dd HH:mm:ss` and keep the FTP protocol date formats unchanged. Verify grid,
     Properties, and Serve displays on a device.
   - Lazarus implementation:
     [PowerFTP.Types.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.Types.pas)
     (`ModTimeText`);
     [PowerFTP.MainForm.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.MainForm.pas)
     (Properties);
     [PowerFTP.ServeForm.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.ServeForm.pas)
     (`UpdateStatus`); covered by `tests/test_core.pas` (`TestDateTimeText`).

## Pending handoff from PowerFTP-lazarus — 2027-01-02 (Lazarus 1.33, build 40)

1. **Passive data connections now verify the completed connect**
   - Lazarus now reads the pending socket error with `SO_ERROR` after Synapse opens a passive
     data connection with a timeout. Synapse's non-blocking connect reports a refused PASV
     connection as successful because the socket becomes writable, which skipped the existing
     EPSV retry and made directory listings and downloads fail later with the server's
     `425 Use PASV or EPSV first.` reply. The fallback now runs as intended.
   - Android-relevant behavior: Kotlin 1.34 already retries failed passive handshakes in
     `FtpClient.preparePassiveEndpoint`. Decide whether Android's connect-error detection needs
     the same check that a non-blocking connect actually completed, so a refused PASV endpoint
     reliably triggers the EPSV/PASV retries. Verify against a server that advertises an
     unreachable PASV address.
   - Lazarus implementation:
     [PowerFTP.FTPClient.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.FTPClient.pas)
     (`VerifyPassiveConnection`, `ConnectPassiveData`, `DataSocket`);
     [test_passive_fallback.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/tests/test_passive_fallback.pas).

2. **Linux AppImage packaging (desktop-only)**
   - Added
     [build-appimage.sh](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/build-appimage.sh)
     and AppRun/desktop files under
     [packaging/linux](https://github.com/powerplayx/PowerFTP-lazarus/tree/main/packaging/linux).
     The resulting `PowerFTP-1.33-x86_64.AppImage` is attached to the v1.33 release.
   - Android equivalent: not applicable (desktop packaging).

## Completed handoffs

- **2026-12-31 — Kotlin 1.35 (build 85):**
  - **Keep the screen awake while transfers are active:** `MainActivity` now sets
    `FLAG_KEEP_SCREEN_ON` while any queue job is `QUEUED` or `RUNNING` and clears it when the
    queue is idle. This complements the existing `PowerManager.PARTIAL_WAKE_LOCK`
    (`PowerFTP:transfer`) that keeps transfers running if the app is backgrounded. Shared
    `TransferJob.isActive` predicate; added JVM test
    `TransferActivityTest.queuedAndRunningJobsAreTheOnlyActiveOnes`. All **83 JVM tests** passed.
  - **Device check — Kotlin 1.35 (build 85, version code 86), HONOR X7 (`JMS-L09`), Android
    15 / API 35:** with the screen timeout temporarily set to 15 s and stay-awake-while-charging
    off, a full `pos` folder re-download (16,088 files) stayed in `Counting files…` for 28 s
    with `mWakefulness=Awake`, `mHoldScreenWindow` = PowerFTP, window `fl=KEEP_SCREEN_ON`, and
    `PowerFTP:transfer (partial)` held. After cancelling, the flag and wake lock released and
    the device slept on the 15 s timeout; the screen timeout was restored to 5 min. The 1.35
    release APK SHA-256 matched on-device (`540b81c9…a8d7`). Pad 5 was not re-tested for 1.35.
  - **POS download comparison (2026-12-31, HONOR X7):** PowerFTP 1.35 downloaded the full
    16,088-file / 1,521,575,936-byte `pos` folder in 20m18.0s versus File Manager+ 3.8.5 in
    38m10.6s (17m52.6s less time, 1.88× throughput). The original, benchmark PowerFTP, and
    File Manager+ trees matched on all 16,088 paths/sizes and 17 SHA-256 samples. Report:
    `benchmarks/powerftp-kotlin-vs-file-manager-plus/real-server-pos-2026-12-31.md`; PDF:
    `benchmarks/powerftp-kotlin-vs-file-manager-plus/report/pos-real-server-2026-12-31.pdf`.
  - Added a pending Kotlin→Lazarus handoff for the Android keep-awake behavior in
    `C:\Works\PowerFTP\PowerFTP-lazarus\AGENTS.md`.

- **2026-12-31 — Kotlin 1.34 (build 84) — Lazarus 1.33 (build 40):**
  - **Retry dropped passive data handshakes instead of failing the whole folder transfer:**
    `FtpClient.preparePassiveEndpoint` keeps PASV as the first path and, after a failed
    data-socket connect or rejected passive command, runs a bounded retry sequence (two rounds:
    a fresh EPSV using the authenticated control connection's peer address, then PASV). The
    data-connect timeout remains 15 s. Passive connect failures now read
    `Could not open a passive data connection: <socket error> (<host>:<port>)`, so the Queue
    shows the actual socket detail and endpoint instead of only a generic message or the 227
    reply. Partial-file resume and progress are unchanged because the retry happens before
    REST/RETR. Added `PassiveFallbackIntegrationTest` with four JVM tests: folder download after
    dropped handshakes, bounded attempts and error text, rejected PASV falling back to EPSV,
    and partial resume with REST. All **82 JVM tests** passed.
  - **Device check — Kotlin 1.34 (build 84, version code 85), Xiaomi Pad 5 (Android 13 /
    API 33):** the release APK was installed over 1.31 with data preserved. Using the
    `easy2ticket.com` profile, the real folder
    `/domains/cnn-distribution.com/public_html/pos/calendar-app` (13 files, 475,460 bytes)
    downloaded as **Completed 13/13**; all 13 files matched the server SHA-256. The full
    `/pos` folder (16,086 files, 1,489,378,045 bytes) also completed on the Pad 5 as
    **Completed 16,086/16,086 files**. All 16,086 relative paths and sizes matched the
    desktop copy (itself verified against the server), and 21 sampled SHA-256 hashes matched.
    A `Some transfers failed` status seen afterward came from the earlier forced-failure mock
    job still in the Queue, not from `pos`; clearing finished jobs removed the stale failure.
    A deterministic
    mock FTP server reached through `adb reverse` forced an **unanswered first PASV** (advertised
    `10.255.255.1:2122`, timed out after 15.03 s), a refused EPSV, then a successful PASV; the
    6-file folder download finished **Completed 6/6** and matched the expected bytes. A forced
    all-refused run produced this on-device Queue error:
    `Could not open a passive data connection: failed to connect to /127.0.0.1 (port 2123) from
    /127.0.0.1 (port 35812) after 15000ms: isConnected failed: ECONNREFUSED (Connection refused)
    (127.0.0.1:2123)` after exactly five bounded passive attempts (PASV/EPSV/PASV/EPSV/PASV).
    No Android UI layout change was made.
  - **Honor X7 check — Kotlin 1.34 (build 84, version code 85), HONOR X7 (`JMS-L09`),
    Android 15 / API 35, build `JMS-L09.AS.G.00.15.62-20261124WEUG`:** tested over USB ADB
    (the wireless debugging endpoint was unreachable from the PC). With the `easy2ticket.com`
    profile, `/domains/cnn-distribution.com/public_html/pos/calendar-app` (13 files,
    475,460 bytes) downloaded as **Completed 13/13**; all 13 files matched the server SHA-256.
    A forced unanswered first PASV (advertised `10.255.255.1:2122`, timed out after 15.02 s),
    refused EPSV, then successful PASV recovered and the 6-file mock folder finished
    **Completed 6/6** with all 6 hashes matching. Forced all-refused produced this on-device
    Queue error:
    `Could not open a passive data connection: failed to connect to /127.0.0.1 (port 2123) from
    /127.0.0.1 (port 42490) after 15000ms: isConnected failed: ECONNREFUSED (Connection refused)
    (127.0.0.1:2123)` after exactly five bounded passive attempts (PASV/EPSV/PASV/EPSV/PASV).
    A repeat download of the full `/pos` folder (16,088 files, 1,521,575,936 bytes; the server
    had gained `export/CNN Warehouse/export_20261231_202744.zip` and
    `export/CNN Warehouse/stock_20261231_202743.txt` since the earlier copy) finished
    **Completed 16,088/16,088 files** with no error; all 16,088 relative paths and sizes matched
    the current server and 19 sampled SHA-256 hashes matched (including the two 268 MB files).
    The on-device APK SHA-256 matched the release (`95e19a46…52695`).

- **2026-12-30 — Kotlin 1.33 (build 83) — Lazarus 1.32 (build 39):**
  - **In-app GitHub update parity confirmation:** Kotlin already had the Settings → Updates
    check/download/checksum/package-installer flow from 1.32. Added the available release's
    GitHub notes to the Updates card and aligned version-part parsing with the leading-`v`
    normalization used by Lazarus; numeric dotted-version comparison and suffix handling match
    the Lazarus implementation. Verified the update card, release notes, checksum-verified
    download, and package-installer replacement on Android TV (1.31 test build → 1.32 release,
    then 1.32 test build → 1.33 release). JVM `UpdateCheckerTest` covers parsing, version
    comparison, checksum verification, redirects, and the API rate-limit fallback. Details:
    `UpdateChecker.kt`, `UpdateCheckerTest.kt`, `SettingsScreen.kt`.

- **2026-12-24 — Kotlin 1.31 (build 81) — Lazarus 1.30 (build 37), 1.31 (build 38):**
  - **Resume interrupted uploads and downloads:** `FtpClient` now negotiates `REST`, resumes
    downloads through a local `.pftmp` partial, and uploads through a hidden fingerprinted
    `.powerftp-<size>-<modified>.part` before replacing the destination. `FileLocalFs`
    supports in-place append; SAF downloads deliberately fall back to the atomic full-file
    path because append support is provider-dependent. `FtpServer` advertises
    `REST STREAM`, implements offset `RETR`/`STOR`, and keeps interrupted upload data.
    `TransferQueue.retryFailed` retries these partial transfers. JVM tests cover direct
    interruption/resume, queue retry with a server restart, and the server protocol.
    Honor Magic7 Pro (`PTP-N49`, Android 17) device checks interrupted 768 MiB upload and
    download transfers by stopping Serve, confirmed the retained `.part`/`.pftmp` data,
    retried from Queue, and verified matching SHA-256 after completion. Pad 5 was not
    connected for this run.
  - **Folder compare and sync:** added the recursive `FolderCompareScanner`/plan engine,
    a **Compare** entry in both the dual-pane rail and compact transfer bar, and a
    Compose compare screen showing local-only, remote-only, newer-either-side, and type
    conflict entries with size/time details. Sync enqueues file copies through
    `TransferQueue`; extra destination deletion is off by default, explicitly confirmed,
    and uses the existing local/remote delete workers. Type conflicts are reported and
    skipped. JVM tests cover all status categories and both mirror plans. The same Honor
    Magic7 Pro run exercised scan results, upload-direction sync, a mirror download with
    opt-in deletion, conflict preservation, and the final compare layout. Pad 5 was not
    connected. Details: `docs/testing/parity-1.31.md`.

- **2026-12-21 — Kotlin 1.30 (build 80) — Lazarus 1.16 (build 23), 1.17 (build 24):**
  - **Lazarus 1.16 Windows MSI packaging:** not applicable to Android; no Kotlin change.
  - **Lazarus 1.17 remote rename:** `remoteRename` already sent the entered `newName` for
    remote folders/files. Added `FtpIntegrationTest.remoteRenameUsesEnteredNameForFoldersAndFiles`
    covering a folder with contents and a file.
  - **Rename dialog:** pressing Rename on a local or remote item left the edit box empty. It now
    pre-fills the current item name, matching Lazarus. On Mi 10T Pro the dialog showed the
    old name and editing it renamed the file; Honor Magic7 Pro also showed the pre-filled old
    name. Remote rename already used the entered name and is covered by the new JVM test.
  - **Pane popup-menu file actions:** Kotlin's pane overflow menu in `MainScreen.kt` already
    includes New folder, Rename, and Delete; no code change was needed. Verified by inspecting
    the local and remote pane menu option lists.

- **2026-12-20 — Kotlin 1.28 (build 78) — Lazarus 1.15 (build 22):**
  - **Refresh recovery:** `reloadRemote` now reconnects and retries the listing once after a
    failure, still guarded by generation/client/request-sequence checks. Silent background
    refreshes suppress errors. JVM test `reopenRestoresListingAfterControlConnectionDrops`;
    Pad 5 refresh after stopping/restarting the Mi 10T Pro Serve receiver showed 33 items
    with no error.
  - **Active queue refresh:** the affected pane refreshes at most once per second while jobs
    are queued/running, with the final idle refresh retained and active-transfer refresh
    errors kept quiet. Pad 5 showed newly created folder targets during both a 4-file upload
    and a 4-file download while the queue was still busy.
  - **Animated target icons:** `core/TransferActivity.kt` matches running upload/download
    targets, ancestor folder rows and temporary local `.powerftp-*.part` download names;
    `FileRowIcon` draws the pulsing icon with a rotating accent ring. Pad 5 screenshots show
    animated folder upload/download targets and an overwritten file target, with
    accessibility `Transferring …`. `TransferActivityTest` covers the path matching.
  - **Shift/Ctrl+click:** Android touch remains checkbox-based; an external mouse now supports
    Shift+click range checking and Ctrl+click row toggling. `SelectionRangeTest` covers range
    selection. Normal touch row/checkbox interactions were regression-checked on Pad 5; a
    physical external mouse was unavailable, so the modifier-click gesture itself was not
    physically exercised. The final R8 **1.28 release APK** was also installed and
    re-tested on Pad 5 for FTPS connection, reconnect-after-Serve-restart, and animated
    upload/download folder targets. Details: `docs/testing/parity-1.28.md`.
