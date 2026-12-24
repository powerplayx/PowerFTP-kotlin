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

## Pending handoff from PowerFTP-lazarus — 2026-12-24 (Lazarus 1.30, build 37)

1. **Resume interrupted uploads and downloads**
   - Lazarus now keeps partial data and resumes both directions with the FTP `REST` byte offset.
     Downloads retain `<local>.pftmp` after failure/cancel, query `SIZE`, send `REST offset` +
     `RETR`, and continue appending before renaming into place. Uploads use a fingerprinted
     hidden remote `.part` name, `REST offset` + `STOR`, and only then replace the destination;
     servers without `REST` fall back to a full upload. The built-in server now implements
     `REST STREAM` for `RETR` and `STOR`, keeps partial upload files on interruption, and
     advertises `REST STREAM` in `FEAT`. Existing `Retry failed` queue tasks therefore resume.
   - Android-relevant behavior: `FtpClient.uploadFile` currently writes directly with `STOR` and
     `downloadFile` calls `handle.abort()` on failure (discarding partial data);
     `FtpServer.kt` rejects `REST`/`APPE`. Decide and implement the matching Android resume
     flow: keep partial downloads/uploads, query remote size, send `REST offset` before
     `RETR`/`STOR`, and add server-side `REST STREAM` support. The SAF/local provider may not
     allow random-access append, so handle its capabilities explicitly. Add retry tests and
     verify interrupted large upload/download resume on a device.
   - Lazarus implementation:
     [PowerFTP.FTPClient.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.FTPClient.pas)
     (`FTPUploadPartPath`, `LoginSecure`, `DownloadDirect`, `UploadDirect`, `UploadFile`);
     [PowerFTP.Server.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.Server.pas)
     (`HandleRetr`, `HandleStor`, `REST`, `FEAT`);
     [tests/test_server_client.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/tests/test_server_client.pas)
     (`TestResume`).

## Pending handoff from PowerFTP-lazarus — 2026-12-24 (Lazarus 1.31, build 38)

1. **Folder compare and sync**
   - Lazarus adds a **Compare** button in the dual-pane rail. It scans the current local and
     remote folders recursively and shows local-only, remote-only, local newer, remote newer, and
     file/folder type-conflict entries with sizes and timestamps. From the dialog the user can
     make the remote folder match the local folder or the local folder match the remote folder;
     deletion of extra destination items is opt-in. Type conflicts are skipped for manual
     resolution. Sync transfers use the normal transfer queue, and extra-item deletion uses the
     existing local/remote delete workers.
   - Android-relevant behavior: Kotlin currently has no folder compare/sync feature. Decide
     whether to add an Android equivalent (status engine plus a compare screen or pane-menu
     entry), mirror the same status categories and safety rules (delete extras off by default,
     type conflicts skipped), and enqueue actions through `TransferQueue`. Verify scanning
     large/remote trees and the sync flow on a device.
   - Lazarus implementation:
     [PowerFTP.Compare.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.Compare.pas)
     (`TCompareScanner`, `BuildComparePlan`);
     [PowerFTP.CompareForm.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.CompareForm.pas);
     [PowerFTP.MainForm.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/src/PowerFTP.MainForm.pas)
     (`CompareClicked`, `ExecuteComparePlan`);
     [tests/test_compare.pas](https://github.com/powerplayx/PowerFTP-lazarus/blob/main/tests/test_compare.pas).

## Completed handoffs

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
