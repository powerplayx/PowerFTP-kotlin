# PowerFTP Kotlin 0.51 transfer-rate test

This folder records the 2026-12-19 transfer-rate test of **PowerFTP Kotlin 0.51** on the
Xiaomi Pad 5, through the normal **Sites → New site** and transfer UI (no benchmark page).

Datasets:

- **Large file:** one 512 MiB file
- **Many tiny files:** 1,000 files of 4,096 bytes each (3.91 MiB)
- **Nested tree:** 67 files in 25 directories, 25.70 MiB total, three directory levels deep
  (`nested/branch-*/leaf-*`); the root has 7 items, every branch has 6 items, and every leaf
  has 3 files with random sizes.

- [Transfer-rate report](report/README.md)
- [Rate chart](report/charts/transfer-rates.png)
- [Dataset manifest](results/dataset-manifest.json)
- [Raw runs (JSON)](results/runs.json)
- [Summary (JSON)](results/summary.json)
- [Summary (CSV)](results/summary.csv)
- [Evidence screenshots](results/evidence/)

Results at a glance (effective rates):

| Dataset | Download | Upload |
| --- | ---: | ---: |
| 512 MiB large file | 20.18s — 25.37 MiB/s | 44.76s — 11.44 MiB/s |
| 1,000 tiny files | 46.96s — 0.083 MiB/s | 14.46s — 0.270 MiB/s |
| Nested tree | 5.16s — 4.98 MiB/s | 10.22s — 2.52 MiB/s |

The test used the installed 0.51 release (`com.powerftp.kotlin`, build 1, versionCode 2) and
the FTP server at `192.168.1.104` (vsftpd 3.0.5, FTP passive). The datasets are generated
by [`tools/make_data.py`](tools/make_data.py); charts and summary files are produced by
[`tools/summarize_results.py`](tools/summarize_results.py).
