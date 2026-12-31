# PowerFTP Kotlin 1.35 vs File Manager+ 3.8.5 — real-server `pos` folder download

**Date:** 2026-12-31 (Asia/Bangkok)
**Device:** HONOR X7 (`JMS-L09`), Android 15 / API 35, build
`JMS-L09.AS.G.00.15.62-20261124WEUG`
**Server:** `easy2ticket.com:21`, FTP passive (Pure-FTPd); source
`/domains/cnn-distribution.com/public_html/pos`
**Source at test time:** 16,088 files, 1,521,575,936 bytes (1,451.0 MiB)
**Apps:** PowerFTP Kotlin 1.35 (build 85, version code 86,
`com.powerftp.kotlin`) and File Manager+ 3.8.5 (`com.alphainventor.filemanager`)
**PDF:** [pos-real-server-2026-12-31.pdf](report/pos-real-server-2026-12-31.pdf) ·
**Charts:** [download time](report/charts/pos-download-time.png) · [download rate](report/charts/pos-download-rate.png)

## Result

| App | Time (tap → completion) | Throughput | Files/s | Result |
| --- | ---: | ---: | ---: | --- |
| PowerFTP Kotlin 1.35 | **20m 18.0s** | **1.191 MiB/s** | 13.21 | 16,088/16,088 files, 1,521,575,936 bytes |
| File Manager+ 3.8.5 | 38m 10.6s | 0.633 MiB/s | 7.02 | 16,088/16,088 files, 1,521,575,936 bytes |

PowerFTP Kotlin finished **17m 52.6s sooner** (46.8% less time, **1.88× throughput**).

![POS folder download time](report/charts/pos-download-time.png)

![POS download rate](report/charts/pos-download-rate.png)

## Method

- File Manager+ was configured with a new FTP location for `easy2ticket.com` (FTP, port 21,
  the same credentials as the saved PowerFTP profile); **Show hidden files** was enabled. It
  downloaded by selecting the remote `pos` folder, **Copy**, navigating to the local target
  and tapping **Paste**.
- PowerFTP Kotlin used the saved `easy2ticket.com` profile, remote path
  `/domains/cnn-distribution.com/public_html/`, filter `p?s`, selected `pos`, and tapped
  **Download**.
- Start: the Paste tap for File Manager+ (22:17:35.069) and the Download tap for PowerFTP
  (22:57:54.993).
- End: File Manager+ operation notification removed at 22:55:45.705 (logcat
  `NotificationService`); PowerFTP showed `Transfers finished.` at 23:18:13 (last file written
  at 23:18:11).
- Both timings include each app's own remote enumeration/counting phase. Runs were sequential
  on the same device, network and server. The screen timeout was temporarily raised to 2 hours
  for both so device sleep did not affect either run (PowerFTP 1.35's own keep-awake flag was
  not the variable under test).
- Local targets were fresh folders on internal shared storage:
  `/storage/emulated/0/0fm-benchmark/pos` (File Manager+) and
  `/storage/emulated/0/pftp-benchmark/pos` (PowerFTP). The benchmark copies were removed after
  verification; the original `/storage/emulated/0/Download/pos` remains.

## Verification

All three local trees were compared:

- the original PowerFTP copy (`/storage/emulated/0/Download/pos`),
- the new PowerFTP 1.35 benchmark copy, and
- the File Manager+ 3.8.5 copy.

All three contained **16,088 files / 1,521,575,936 bytes**, with **0 missing, 0 extra and
0 size mismatches**. A deterministic 17-file SHA-256 sample matched across all three trees,
including the 268,194,392-byte `export/ok20surat/export_20260711_130415.zip` and the
268,123,267-byte `.git/objects/4a/2748827933c111e0eeb426ff1a52f03e810e6a` object.

The server had 16,088 files at test time (two more than the earlier 16,086-file copy): the
new `export/CNN Warehouse/export_20261231_202744.zip` and
`export/CNN Warehouse/stock_20261231_202743.txt`. File Manager+ preserves source modification
times while PowerFTP writes download-time times, so file mtimes are not used as a timing
measure.

## Limitations

- One run per app, sequential (about 40 minutes apart); server and network load were not
  controlled or averaged.
- Timing resolution is about 1–2 seconds at each endpoint; the ~18-minute gap is far larger
  than that.
- File Manager+ 3.8.5 is the same version used in the earlier 0.50 benchmark. PowerFTP 1.35
  includes the passive-retry fix and has no in-app benchmark engine.
