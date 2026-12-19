# PowerFTP Kotlin 0.51 — transfer-rate test on Xiaomi Pad 5

**Test date:** 2026-12-19  
**Device:** Xiaomi Pad 5 (`21051182G`, `nabu_global`), Android 13 / HyperOS 1.0.6.0,
Wi-Fi 5 GHz `BUBPHA_5G` (866 Mbps link, IP 192.168.1.114)  
**App:** PowerFTP Kotlin 0.51 release, build 1, version code 2 (`com.powerftp.kotlin`)  
**FTP server:** vsftpd 3.0.5 at `192.168.1.104:21`, FTP passive, user `deck`  
**UI path:** normal **Sites → New site** and the normal Upload/Download transfer buttons.
The benchmark page removed in 0.51 was not available or used.

![Transfer rate by dataset](charts/transfer-rates.png)

## Datasets

The three datasets were generated deterministically by
[`tools/make_data.py`](../tools/make_data.py). The complete size and SHA-256 manifest is
[`dataset-manifest.json`](../results/dataset-manifest.json).

| Dataset | Shape | Files | Directories | Bytes | Size |
| --- | --- | ---: | ---: | ---: | ---: |
| Large file | one file, repeated deterministic 64 KiB random block | 1 | 0 | 536,870,912 | 512.00 MiB |
| Many tiny files | 1,000 files, 4,096 bytes each | 1,000 | 0 | 4,096,000 | 3.91 MiB |
| Nested tree | 3 directory levels (`nested` → `branch-*` → `leaf-*`) | 67 | 25 | 26,953,603 | 25.70 MiB |

The nested tree structure is:

```text
nested/                         7 items at root: 3 files + 4 branches
├── root-01.bin, root-02.bin, root-03.bin
└── branch-1/ … branch-4/       6 items each: 1 file + 5 leaves
    ├── branch-N.bin
    └── leaf-N-1/ … leaf-N-5/   level 3; 3 files each, random sizes
        ├── leaf-N-M-a.bin
        ├── leaf-N-M-b.bin
        └── leaf-N-M-c.bin
```

The root has 7 items and every second-level branch has 6 items (both more than five), file
sizes are random (generated from seed 3051), and the deepest files are in the third
directory level (`nested/branch-*/leaf-*/file`).

## Method

1. The 0.51 release APK was installed on the tablet. App data was cleared for a fresh state
   and All files access was granted. The tablet was temporarily locked to landscape for the
   test, which also makes both panes visible side by side; the rotation settings were
   restored after testing.
2. Two sites were created through the normal **Sites → New site** form:

   | Site | Remote start folder | Local start folder |
   | --- | --- | --- |
   | `Bench DL` | `/Downloads/PFT-0.51-bench/src/` | `/storage/emulated/0/PFT-0.51-bench/download` |
   | `Bench UL` | `/Downloads/PFT-0.51-bench/updest/` | `/storage/emulated/0/PFT-0.51-bench/upload` |

3. The three datasets were staged on the FTP server (`src/`) for downloads and on the
   tablet (`upload/`) for uploads. Destination folders were empty before the runs. Staging
   transfers (PC to server and ADB to tablet) and site setup were not timed.
4. For each download, the dataset's remote checkbox was selected and the center-pane
   **Download** button was tapped. For each upload, the local checkbox was selected and
   **Upload** was tapped. Timing started just before the button tap.
5. Completion was detected from the destination, not from a progress bar:
   - Large file: destination file size became 536,870,912 bytes, polled every 0.5s.
   - 1,000 tiny files: destination file count reached 1,000 and summed bytes reached
     4,096,000, polled every 1–2s.
   - Nested tree: destination file count and summed bytes reached 67 and 26,953,603, polled
     every 0.5–1s.
   - Download destinations were checked with local `find`/`stat`; upload destinations were
     checked over FTP with recursive `LIST -a`.
6. The destination tree was verified after each run, and the app reported **Transfers
   finished.** The large file's SHA-256 also matched the manifest after both the download
   and the upload (`641ffec61aed1cf273df2745fee55a7ee67503b081438d4b367548584d4c2b9e`).
7. Effective rate = bytes / 1,048,576 / elapsed seconds (MiB/s).

## Results

| Dataset | Direction | Elapsed | Effective rate |
| --- | --- | ---: | ---: |
| Large file (512 MiB) | Download | 20.18 s | **25.37 MiB/s** |
| Large file (512 MiB) | Upload | 44.76 s | **11.44 MiB/s** |
| 1,000 tiny files (3.91 MiB) | Download | 46.96 s | **0.083 MiB/s** |
| 1,000 tiny files (3.91 MiB) | Upload | 14.46 s | **0.270 MiB/s** |
| Nested tree (25.70 MiB) | Download | 5.16 s | **4.98 MiB/s** |
| Nested tree (25.70 MiB) | Upload | 10.22 s | **2.52 MiB/s** |

All six transfers completed and destination counts/bytes matched the datasets. In total each
direction moved 541.61 MiB across the three datasets.

## Findings

- **Dataset shape dominates throughput.** The 512 MiB single file downloads at 25.37 MiB/s,
  while 1,000 tiny files move at 0.083 MiB/s in the same direction — about 300 times slower
  per byte. Per-file FTP control and data-connection overhead dominates the tiny-file case.
- **Large-file download is much faster than upload.** Download took 20.18s versus 44.76s
  for upload (25.37 vs 11.44 MiB/s). The same direction pattern appears for the nested tree
  (4.98 vs 2.52 MiB/s).
- **Tiny-file upload was faster than tiny-file download in this run.** Upload took 14.46s
  (0.270 MiB/s) versus 46.96s (0.083 MiB/s). With 1,000 4 KiB files, app queue/worker and
  server round-trip behavior differ from a single large stream; the exact cause was not
  isolated in this UI-driven test.
- **The nested tree sits between the two extremes** (4.98 MiB/s download, 2.52 MiB/s
  upload): many small files plus directory recursion, but larger average file size than the
  tiny set.
- **The normal site workflow works without the removed benchmark page.** The two sites,
  selection checkboxes, Upload/Download buttons, transfer queue, and completion states all
  worked on 0.51.

## Screenshots

| Normal download site connected | Normal sites created |
| --- | --- |
| ![Bench DL connected](../results/evidence/normal-download-site-connected.png) | ![Sites created normally](../results/evidence/normal-sites-created.png) |

| Normal New site form | Upload site with completed transfers |
| --- | --- |
| ![Normal New site form](../results/evidence/normal-download-site-form.png) | ![Upload site complete](../results/evidence/normal-upload-site-complete.png) |

## Archive

- [Dataset manifest](../results/dataset-manifest.json)
- [Raw runs](../results/runs.json)
- [Summary JSON](../results/summary.json)
- [Summary CSV](../results/summary.csv)
- [Evidence screenshots](../results/evidence/)
- [Dataset generator](../tools/make_data.py)
- [Summary and chart generator](../tools/summarize_results.py)

The generated dataset files and the temporary `Bench DL` / `Bench UL` sites were removed
after the runs. The installed 0.51 app was left with clear app data and All files access
granted.

## Limitations

- One run per dataset and direction; the results are single-run effective rates, not an
  average. The tiny-file numbers in particular can vary with server/filesystem cache and
  per-file timing noise.
- Timing is external UI timing from the button tap to verified destination completion,
  with the polling intervals described above. Progress-bar updates and the save of local
  bookkeeping overhead inside the app are not separately instrumented.
- The test used one FTP server (`vsftpd 3.0.5`), one Wi-Fi association, and the 0.51 release
  build. It was not compared against File manager + or other clients in this run.
