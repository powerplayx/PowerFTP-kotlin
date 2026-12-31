# PowerFTP kolin vs File manager + benchmark

This folder archives the six-step benchmark run on a Xiaomi Pad 5 on 2026-12-19:

A separate 2026-12-31 real-server comparison of a single `pos` folder download on an HONOR X7
is in [real-server-pos-2026-12-31.md](real-server-pos-2026-12-31.md) (PowerFTP Kotlin 1.35 vs
File Manager+ 3.8.5). PDF report:
[pos-real-server-2026-12-31.pdf](report/pos-real-server-2026-12-31.pdf).

- **PowerFTP kolin** (PowerFTP Kotlin 0.50, build 0, `com.powerftp.kotlin`)
- **File manager +** (File Manager+ 3.8.5, `com.alphainventor.filemanager`)

> **Archived 0.50 run.** The in-app benchmark page, benchmark engine, and benchmark
> auto-run intent used for these timings shipped only in PowerFTP Kotlin 0.50 and were
> removed in 0.51. The current app uses the normal **Sites → New site** flow and has no
> benchmark page. These files remain as the historical measurement record.

The test transfers the FTP folder `/Documents/www/shop/` (13,460 regular files plus two
symlinks, 633 folders; both apps handled 13,462 files and 1,317,415,942 bytes including
hidden entries) between the tablet and
`ftp://192.168.1.104` (`deck`, FTP, vsftpd 3.0.5), measures five additional folder and
permission operations, and compares the result.

- [Benchmark report](report/README.md)
- [Comparison charts](report/charts/)
- [PowerFTP device report (raw JSON)](results/powerftp-kotlin-0.50-device-report.json)
- [File Manager+ normalized results (JSON)](results/file-manager-plus-3.8.5.json)
- [File Manager+ raw timings (JSON)](results/file-manager-plus-3.8.5-timings.json)
- [Combined results (JSON)](results/combined.json)
- [Per-step CSV](results/combined-steps.csv)
- [Summary CSV](results/combined-summary.csv)
- [Evidence screenshots](results/evidence/)

PowerFTP kolin completed all six steps in **37m 27.7s**. File manager + completed the five
steps it supports in **44m 00.0s** and does not offer a remote permission (`SITE CHMOD`)
action. On the five steps both apps support, PowerFTP kolin was **6m 32.6s (17.5%) faster**.
File manager + downloaded slightly faster (14m 15.3s vs 14m 27.4s), while PowerFTP kolin's
upload was faster by 6m 42.9s.

The report contains the test protocol, timing definitions, per-step table, transfer-rate
comparison, findings, and limitations.
