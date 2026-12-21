# PowerFTP Kotlin 1.28 parity checks (Lazarus 1.15 handoff)

**Date:** 2026-12-20  
**Kotlin:** 1.28 (build 78, version code 79)  
**Lazarus handoff:** PowerFTP-lazarus 1.15 (build 22)  
**Device:** Xiaomi Pad 5 (`c5e9a38d`, Android 13 / HyperOS), connected to the Mi 10T Pro Serve
receiver at `192.168.1.115:2121` over FTPS.

## Automated checks

`.\gradlew.bat testDebugUnitTest` passed all **63** JVM tests, including:

- `FtpIntegrationTest.reopenRestoresListingAfterControlConnectionDrops`: stops the embedded
  FTP server, confirms the existing listing fails, then reopens the same client and lists again.
- `TransferActivityTest`: upload/download file and folder target matching, nested current
  items, ancestor folder rows, temporary `.powerftp-*.part` download rows, and queued-job
  exclusion.
- `SelectionRangeTest`: forward and reverse Shift-click ranges preserve existing checks.

## 1. Refresh recovers a dropped browsing connection

Pad 5 was connected to the Mi 10T Pro Serve receiver (32 root items). The Serve server was
stopped, `PFT-refresh-test.txt` was added to the Mi 10T Pro receive root, and Serve was started
again on the same port. Tapping **Refresh remote folder** on Pad 5 showed **33 items** (the new
file appeared), the pane remained **Connected**, and no error status was shown. This exercises
the retry after the previous control connection was closed when Serve stopped.

## 2. Completed/new targets appear while the queue is busy

- **Folder upload:** Pad 5 uploaded `PFT-anim28` (4 × 128 MiB) to the Mi 10T Pro. The target
  folder row appeared in the remote pane while the status still reported `Files 0/4 · 4 left ·
  Uploading PFT-anim28/ · file2.bin`, and the queue was still active.
- **Folder download:** Pad 5 downloaded `PFT-dlfolder28` (4 × 128 MiB) from the Mi 10T Pro. The
  target folder row appeared in the local pane while the status still reported `Files 0/4 ·
  4 left · Downloading PFT-dlfolder28/ · file2.bin`.
- The final idle refresh still completed the lists after the queue drained.

## 3. Animated target icons

- Folder upload target (`PFT-anim28`): the remote folder row rendered the pulsing icon with a
  rotating accent ring while uploading; accessibility exposed `Transferring PFT-anim28`.
- Folder download target (`PFT-dlfolder28`): the local folder row rendered the animated icon;
  accessibility exposed `Transferring PFT-dlfolder28`.
- File overwrite upload target (`PFT-animfile28.bin`): the existing remote file row rendered
  the animated icon while uploading; accessibility exposed `Transferring PFT-animfile28.bin`.

Screenshots:

![Folder upload target animation](../screenshots/parity-1.28/folder-upload-target.png)

![Folder download target animation](../screenshots/parity-1.28/folder-download-target.png)

![File upload target animation](../screenshots/parity-1.28/file-upload-target.png)

## 4. Shift+click / Ctrl+click adaptation

Android touch selection remains checkbox-based. For an external mouse, row pointer handling
now checks `PointerEvent` Shift/Ctrl modifiers before the normal row click:

- **Shift+click** adds every visible row from the previous selection anchor to the clicked row,
  preserving existing checks.
- **Ctrl+click** toggles the clicked row, highlights it, and makes it the new anchor.
- Keyboard TV/touch row activation and checkbox tapping were regression-checked on Pad 5.
  A physical external mouse was not available in this run, so the modifier-click gesture itself
  was not physically exercised; the range logic has JVM coverage and the pointer path compiles
  and does not break normal taps.

The Pad 5 was used as the tablet check target; the P50 Pro was not ADB-connected for this run.

## Final 1.28 release check (PAD 5)

The signed R8 **release** artifact `dist/PowerFTP-kotlin-1.28.apk` was installed on the Pad 5
and re-tested against the Mi 10T Pro Serve receiver:

- Connected over FTPS to `receiver@192.168.1.115:2121`.
- Uploaded `PFT-final28` (4 × 128 MiB); the remote folder row appeared while the queue was
  active and showed `Transferring PFT-final28`; all four files arrived on the Mi 10T Pro.
- Stopped and restarted Serve after adding `PFT-final-refresh.txt`; Pad 5 **Refresh remote
  folder** reconnected and showed the new file (`2 of 34 items` with the `PFT-final` filter),
  still Connected and without an error.
- Downloaded `PFT-finaldl` (4 × 64 MiB); the local folder row appeared while `Files 0/4`
  was still active and showed `Transferring PFT-finaldl`; all four files arrived on Pad 5.
- Test files were removed and Serve was stopped after the check.

![Final release folder upload target](../screenshots/parity-1.28/final-release-upload-target.png)

![Final release folder download target](../screenshots/parity-1.28/final-release-download-target.png)
