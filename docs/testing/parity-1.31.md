# PowerFTP Kotlin 1.31 parity checks (Lazarus 1.30 and 1.31)

**Date:** 2026-12-24  
**Kotlin:** 1.31 (build 81, version code 82)  
**Lazarus handoffs:** 1.30 (build 37) interrupted-transfer resume and 1.31 (build 38)
folder compare/sync  
**Device:** Honor Magic7 Pro (`PTP-N49`, Android 17 / API 37). The Xiaomi Pad 5 was not
connected for this run, so the Honor phone was used for the UI and device checks.

The detailed UI flows below were exercised on the 1.31 debug build. The final R8 release
artifact was then installed for a separate smoke check, described at the end of each section.

## Automated checks

`build-apk.cmd` ran `:app:testDebugUnitTest` and passed all **74 JVM tests** (15 suites)
before producing the 1.31 release and debug APKs. New coverage includes:

- `ResumeIntegrationTest`: interrupts an upload after its first transferred chunk, verifies
  the hidden fingerprinted part and untouched destination, retries and confirms the resumed
  offset and final bytes; interrupts a download, keeps and resumes its `.pftmp`; exercises
  `TransferQueue.retryFailed` across a server stop/restart; verifies resumable offset
  matching and `REST STREAM` in `FEAT`.
- `FolderCompareTest`: all six status categories, ignored temporary names, same-file
  suppression, upload/download plans, newer files on either side, opt-in mirror deletes,
  descendant pruning, type-conflict skipping, remote-to-local name sanitization, and
  cancellation before a network connection.
- Existing FTP/FTPS round-trip, queue, folder transfer, and activity tests continue to pass.

## 1. Resume interrupted uploads and downloads

The device ran the in-app Serve receiver over FTPS on `192.168.1.120:2121`; PowerFTP
Kotlin connected to it as a client. A **768 MiB** zero-filled file was used for each
direction and interrupted by stopping the Serve service during the data transfer.

### Upload

- The interrupted upload left
  `/sdcard/Download/PFTCompareRemote/.resume-large.bin.powerftp-0000000030000000-000001a2a882fa53.part`
  (191,184,896 bytes). The final destination was not created.
- Queue showed the job as **Failed** with `Connection reset`.
- After restarting Serve, **Retry failed** re-queued the same job. It showed
  **Finished · 768.0 MB / Completed**, the hidden part was gone, and the destination had
  805,306,368 bytes.
- SHA-256 of the source and remote destination matched:
  `d8492a624b5ded59e8a2185b0755f195a58642456e8387ba2817e46f1e05b358`.

### Download

- After removing the local source copy, the download was interrupted and left
  `/sdcard/Download/PFTCompareLocal/resume-large.bin.pftmp` (175,538,176 bytes). The final
  target was absent.
- Queue showed the download as **Failed**. Restarting Serve and tapping **Retry failed**
  produced **Completed**; `.pftmp` was removed and the final target had 805,306,368 bytes.
- Its SHA-256 matched the serve-side file:
  `d8492a624b5ded59e8a2185b0755f195a58642456e8387ba2817e46f1e05b358`.

The client resumes FileLocalFs downloads in place. SAF document trees deliberately use the
atomic full-download fallback because providers do not uniformly support append mode.
Uploads from either local provider resume through the fingerprinted remote part.

## 2. Folder compare and sync

A fixture was created under `Download/PFTCompareLocal` and the Serve root
`Download/PFTCompareRemote`. It contained a matching file, local-only and remote-only files
and folders, files newer on each side, an empty local folder, a type conflict (local folder
versus remote file), and download/upload temporary names to be ignored.

### Scan results

- First scan: **11 compared, 1 same, 10 differences** — 4 local-only, 3 remote-only,
  2 newer, and 1 type conflict. The conflict row showed a local folder versus an 11-byte
  remote file. Local/remote sizes and modification times were displayed for each row.
- Tapping **Upload local → remote** with extra deletion off queued 4 file transfers and
  created 2 remote folders. It overwrote both newer files in the local-win direction, left
  the remote-only items intact, and did not touch the conflict.
- A rescan then reported **3 same / 8 differences** because the server-side uploads now had
  newer timestamps. Adding `extra-local-dir/child.txt` and `extra-local-to-delete.txt`
  raised the scan to **11 differences**, including 3 local-only entries.
- With **Delete extra items at destination** enabled, **Download remote → local** showed a
  destructive confirmation for 2 extra local items. After confirming, both
  `extra-local-dir` (including its child) and `extra-local-to-delete.txt` were removed, the
  newer files and remote-only items were downloaded, and the `conflict` folder/remote file
  pair was still present. The queue reported **Transfers finished.**
- After reinstalling the final R8 artifact, a smaller fixture was scanned through the same
  Compare screen: **3 compared / 1 same / 2 differences** (1 local-only file and 1 type
  conflict). **Upload local → remote** completed with **Transfers finished.**, copied
  `local-only.txt`, and left the remote `conflict` file as a file while the local conflict
  folder was untouched.

![Release compare screen](../screenshots/parity-1.31/compare-release.png)

## Artifacts

- `dist/PowerFTP-kotlin-1.31.apk` — SHA-256
  `80f56da799f42b394c1fa3a05b0617f58a52b7336948fe6b3fb409311b606116`
- `dist/PowerFTP-kotlin-1.31-debug.apk` — SHA-256
  `6668037898a31576b73e7d85aff346671318a4630416022d6cd2fcb683a4eac6`
