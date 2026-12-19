# PowerFTP kolin vs File manager + — six-step transfer, permission and delete benchmark

> **Archived 0.50 benchmark.** The in-app benchmark page and engine that produced the
> PowerFTP timings below shipped only in version 0.50 and were removed in 0.51. The current
> app has no benchmark page and uses the normal **Sites → New site** flow.

**Test date:** 2026-12-19  
**Device:** Xiaomi Pad 5 (`21051182G`, `nabu_global`), HyperOS OS1.0.6.0.TKXMIXM
(Android 13, SDK 33), 1600 × 2560, Wi-Fi 5 GHz (`BUBPHA_5G`, 866 Mbps link, RSSI −43 dBm,
IP 192.168.1.114)  
**FTP server:** vsftpd 3.0.5 at `192.168.1.104:21`, FTP passive, user `deck`  
**Source:** `/Documents/www/shop/` — 13,460 regular files plus two symlinks, 633 folders,
including hidden directories. Both apps transferred 13,462 files and 1,317,415,942 bytes
(1,256.39 MiB) after materializing the two symlinks as regular files.  
**Apps:** PowerFTP kolin 0.50 (PowerFTP Kotlin, `com.powerftp.kotlin`) and File manager +
3.8.5 (`com.alphainventor.filemanager`)

![Per-step comparison, log time axis](charts/step-times-log.png)

![Download and upload rate comparison](charts/transfer-rates.png)

![Like-for-like five-step total](charts/five-step-total.png)

## Result at a glance

PowerFTP kolin ran all six steps. File manager + completed five steps and does not offer a
remote permission editor, so step 5 is not available in that app.

| # | Step | PowerFTP kolin 0.50 | File manager + 3.8.5 | Result |
| --- | --- | ---: | ---: | --- |
| 1 | Create local folder | 5 ms | 311.9 ms | PowerFTP kolin (measurement methods differ; see below) |
| 2 | Download `shop` | 14m 27.4s | 14m 15.3s | File manager +, 12.0s faster |
| 3 | Upload folder | 17m 46.6s | 24m 29.5s | PowerFTP kolin, 6m 42.9s faster |
| 4 | Delete local folder | 4m 01.3s | 3m 32.0s | File manager +, 29.3s faster |
| 5 | Set remote permissions | 0.214 s | Not supported | PowerFTP kolin only |
| 6 | Delete remote folder | 1m 12.1s | 1m 42.8s | PowerFTP kolin, 30.7s faster |
| | **Total, five shared steps** | **37m 27.5s** | **44m 00.0s** | **PowerFTP kolin, 6m 32.6s (17.5%) faster** |
| | **Total, all six steps** | **37m 27.7s** | **Not possible (step 5 unsupported)** | PowerFTP kolin only |

### Transfer rates

Both apps transferred and verified the same 13,462 files and 1,317,415,942 bytes in each
direction. Both included hidden files. The two remote symlinks under `node_modules/.bin/`
were materialized as regular files, which is why the file count is 13,462 rather than the
13,460 regular files on the server.

| Direction | PowerFTP kolin 0.50 | File manager + 3.8.5 | Difference |
| --- | ---: | ---: | --- |
| Download | 1.45 MiB/s (14m 27.4s) | 1.47 MiB/s (14m 15.3s) | File manager + is 0.02 MiB/s faster (12.0s less time) |
| Upload | 1.18 MiB/s (17m 46.6s) | 0.85 MiB/s (24m 29.5s) | PowerFTP kolin is 0.32 MiB/s faster (6m 42.9s less time) |

PowerFTP kolin's six-step total is the sum of the six measured step durations
(2,247,680 ms). File manager +'s five-step total sums its five measured steps
(2,640,043.2 ms). PowerFTP kolin's equivalent five-step total is 2,247,466 ms.

## Findings

1. **PowerFTP kolin is faster overall because of the upload step.** File manager + was
   slightly faster at downloading (12.0s) and deleting the local folder (29.3s). Its
   measured setup step was slower (0.312s vs 0.005s), though the two methods for that step
   are not directly comparable. Its upload took 24m 29.5s instead of 17m 46.6s —
   37.8% longer — which accounts for the 6m 32.6s overall difference on shared steps.
   Excluding the upload step, the two apps are close: File manager + is 10.3s faster on the
   other four shared steps combined.
2. **File manager + cannot perform step 5.** Selecting the remote benchmark folder and
   opening **More** shows only **Properties** and **Settings**; **Properties** displays
   permissions as read-only `Read Write`. There is no octall mode field and no command that
   changes remote permissions. PowerFTP kolin sends `SITE CHMOD 0755` in 214 ms.
   Evidence: [More menu](../results/evidence/file-manager-plus-step5-more-menu.png) and
   [Properties dialog](../results/evidence/file-manager-plus-step5-properties.png).
3. **Both apps include hidden data.** File Manager+'s hidden-file view setting was enabled.
   Its final upload tree verified as 13,462 files and 1,317,415,942 bytes; its Properties
   dialog for `/Downloads/up-benchmark` reported 636 folders (including `up-benchmark`,
   `File manager +` and `shop`), 13,462 files and 1,317,415,942 bytes.
4. **Deletion is not equally expensive in both directions.** File manager + was 29.3s
   faster at local recursive deletion (3m 32.0s vs 4m 01.3s), while PowerFTP kolin was
   30.7s faster at remote recursive deletion (1m 12.1s vs 1m 42.8s). Both local deletions
   took minutes because 13,462 files were removed through shared storage.
5. **Workflow differs.** PowerFTP kolin ran the whole sequence from one in-app benchmark
   button (or one auto-run intent) and recorded each step internally. File manager +
   required navigating between remote and local folders, copying and pasting, opening and
   confirming dialogs, and manually checking results.

## Test protocol

### The six timed steps

1. Create the local `PowerFTP kolin` folder (PowerFTP) / `File manager +` folder (File
   Manager+) at the top of `/storage/emulated/0`.
2. Download `/Documents/www/shop/` recursively into `{app-name}/shop/`.
3. Upload the local `{app-name}` folder into `/Downloads/up-benchmark/`, creating
   `/Downloads/up-benchmark/{app-name}/shop/…`.
4. Recursively delete the local `{app-name}` folder.
5. Set permissions on `/Downloads/up-benchmark/` with `SITE CHMOD 0755` (folder only;
   the PowerFTP interactive dialog also supports recursive mode).
6. Recursively delete `/Downloads/up-benchmark/`.

If a remote step needed `{up-benchmark}`, the empty `/Downloads/up-benchmark/` folder was
prepared before the timed run. Both apps received a clean local folder and an empty remote
benchmark folder. The FTP source folder was never modified.

### Preconditions and what was not timed

- FTP login/connection setup was not timed. PowerFTP kolin's engine connects before step 1;
  File Manager+ was already connected to `192.168.1.104` before step 1.
- Removing stale benchmark folders and creating the empty `/Downloads/up-benchmark/` were
  preparation, not timed steps.
- For File Manager+, enabling hidden files, copying to its clipboard, navigating between
  folders, and opening the rename/new-folder/delete menus and dialogs were not timed.
  Timing began at the final confirming action for each step.
- PowerFTP kolin used the benchmark engine's default configuration: user `deck`, host
  `192.168.1.104`, port 21, FTP, source `/Documents/www/shop`, app folder `PowerFTP kolin`,
  remote parent `/Downloads`, remote benchmark folder `up-benchmark`, mode `0755`,
  non-recursive permissions.
- File Manager+ had **Use the Recycle Bin by default** disabled. In the step 4 delete
  dialog, **Permanently delete** was left checked. The dialog reported 635 folders, 13,462
  files and 1.3 GB.
- File Manager+ **Show hidden files** was enabled for both local and remote views.

### Timing definitions

| Step | PowerFTP kolin | File manager + |
| --- | --- | --- |
| 1 | Inside `runBenchmark`: `FileLocalFs.createDirectory`, monotonic clock | Tap **OK** in New Folder dialog → directory exists (0.05s shell polling) |
| 2 | `FtpClient.downloadDirectory` call, monotonic clock | Tap **Paste** → local file count and size stable (2s polling, 8s stability window); final data verified via the subsequent remote upload |
| 3 | `FtpClient.uploadDirectory` call, monotonic clock | Tap **Paste** → File Manager+ copy notification becomes inactive (~1.5s polling); remote tree verified over FTP (25s check after completion) |
| 4 | `FileLocalFs.deleteEntry(..., recursive = true)`, monotonic clock | Tap **OK** in the permanent-delete dialog → local folder no longer exists (0.25s polling) |
| 5 | `SITE CHMOD 0755` command, monotonic clock | Not executable; no time recorded |
| 6 | `deleteRemoteDirectoryRecursive`, monotonic clock | Tap **OK** in the remote delete dialog → `/Downloads` listing no longer contains `up-benchmark` (0.5s FTP polling) |

PowerFTP kolin step durations are emitted by the app with a monotonic clock and include
the operation's own setup inside the step (for example, creating `shop` and `File manager +`
folders as part of the download and upload). Its total is the sum of the six step
durations; connection setup, stale-folder cleanup, local tree scans between steps, report
writing and UI time are excluded.

File Manager+ times were measured externally with ADB UI actions and polling, because the
app has no exportable step timing. Resolution is therefore about 1–2s for the transfer
steps, 0.25s for local deletion and 0.5s for remote deletion. This is below 0.3% of a
14-minute transfer but is noticeable for step 1; treat step 1's absolute values as
interface-specific rather than a fair raw `mkdir` race. No retries were needed in any
timed run. A smoke copy before the benchmark did hit one File Manager+ `A network error has
occurred` dialog; the recorded run did not.

### Builds and environment

- **PowerFTP kolin 0.50:** debug APK, build 0, version code 1. The benchmark run used this
  installed build. The R8 release APK 0.50 was built from the same source and installed and
  smoke-tested on the same tablet; its launch and benchmark screen were checked. The
  benchmark page and engine were removed in 0.51.
- **File manager + 3.8.5:** version code 2403085, installed on the tablet.
- Both runs used the same Xiaomi Pad 5 and the same Wi-Fi association. They were run
  back-to-back on the same day.

## Reproducing the archived PowerFTP kolin run (0.50 only)

The benchmark page and the `run_benchmark` launch intent no longer exist in 0.51. To replay
these exact timings, install the 0.50 APK from the
[v0.50 release](https://github.com/powerplayx/PowerFTP-kotlin/releases/tag/v0.50).

1. Install the APK and grant **All files access**:

   ```powershell
   adb install -r PowerFTP-kotlin-0.50.apk
   adb shell appops set com.powerftp.kotlin MANAGE_EXTERNAL_STORAGE allow
   ```

2. Start the benchmark automatically:

   ```powershell
   adb shell am start -n com.powerftp.kotlin/.MainActivity --ez run_benchmark true
   ```

3. Wait for the on-screen summary. The report is written to
   `/storage/emulated/0/Documents/PowerFTPBenchmark/powerftp-kotlin-benchmark.json`.
   Pull and archive it:

   ```powershell
   adb pull /storage/emulated/0/Documents/PowerFTPBenchmark/powerftp-kotlin-benchmark.json
   ```

The File Manager+ run follows the same six steps through its own UI. The per-step timings,
progress logs, normalized results, charts and screenshots from both runs are in the
archive described below.

## Archive and verification

- [Raw PowerFTP device report](../results/powerftp-kotlin-0.50-device-report.json)
- [PowerFTP benchmark screen after completion](../results/powerftp-kotlin-0.50-benchmark-screen.png)
- [File Manager+ normalized results](../results/file-manager-plus-3.8.5.json)
- [File Manager+ raw timing JSON](../results/file-manager-plus-3.8.5-timings.json)
- [File Manager+ step 2 progress log](../results/file-manager-plus-step2-log.txt)
- [File Manager+ step 3 progress log](../results/file-manager-plus-step3-log.txt)
- [Evidence screenshots](../results/evidence/)
  - [Step 1 folder created](../results/evidence/file-manager-plus-step1-folder-created.png)
  - [Step 2 local copy done](../results/evidence/file-manager-plus-step2-local-copy-done.png)
  - [Step 3 upload done](../results/evidence/file-manager-plus-step3-upload-done.png)
  - [Step 5 More menu (no permission action)](../results/evidence/file-manager-plus-step5-more-menu.png)
  - [Step 5 Properties (read-only permissions)](../results/evidence/file-manager-plus-step5-properties.png)
- [Combined results (JSON)](../results/combined.json)
- [Per-step CSV](../results/combined-steps.csv)
- [Summary CSV](../results/combined-summary.csv)

The charts are generated from `results/combined.json` by
[`tools/make_charts.py`](../tools/make_charts.py). The normalized and combined records are
built by [`tools/combine_results.py`](../tools/combine_results.py).

## Limitations

- One run per app. Small differences — especially the 12.0s download gap, the 29.3s local
  delete gap, and step 1 — should be treated as indicative, not as precise performance
  rankings. The upload gap (6m 42.9s) is the dominant and most robust difference.
- PowerFTP kolin's timings come from its own benchmark instrumentation. File Manager+
  timings are external and stopwatch-like, with the polling resolutions described above.
- The PowerFTP timings were measured with the 0.50 debug build. R8 release timing can
  differ slightly; the release APK was verified separately but was not used for the
  recorded timings.
- The benchmark page, engine, and auto-run hook were removed from the app in 0.51.
- Step 5 is timed non-recursively on the folder itself, matching the literal test step.
  PowerFTP's interactive permission dialog also offers a recursive mode, which would take
  longer. File Manager+ has no equivalent step at all.
- The `shop` dataset includes hidden directories such as `.git` and vendor trees. A
  benchmark that excluded hidden data would move fewer files and produce different
  absolute times, though it would not restore the missing File Manager+ permission
  feature.
