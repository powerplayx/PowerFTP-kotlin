# P50 Pro / Mi Pad 5 ↔ PowerFTP-lazarus 1.22 (Windows) transfer test

**Date:** 2026-12-19  
**Windows PC:** Windows 10.0.19045, Wi-Fi IP `192.168.1.135`,
**PowerFTP-lazarus 1.22** (Win64 `dist\PowerFTP.exe`)  
**Phones:** Huawei P50 Pro (`JAD-LX9`, HarmonyOS 4.2.0 / Android 12, IP `192.168.1.136`)
and Xiaomi Pad 5 (`21051182G`, Android 13 / HyperOS 1.0.6.0, IP `192.168.1.114`), both
PowerFTP Kotlin 1.13  
**Completed-run protocol:** plain FTP, passive mode, port 2121, receive folder set to each
side's test inbox

Each Android device sent a 64 MiB file to the Windows PowerFTP-lazarus Serve receiver; the
same received files were then sent back from the Windows PowerFTP-lazarus client to Serve
receivers on the respective phones.

## Results

| Direction | Sender | Receiver | File | Time | Effective rate | SHA-256 |
| --- | --- | --- | --- | ---: | ---: | --- |
| P50 Pro → PC | P50 Pro client | Windows Serve | `p50-to-pc.bin` | 4.51 s | 14.19 MiB/s | Matched |
| Mi Pad 5 → PC | Mi Pad 5 client | Windows Serve | `mipad-to-pc.bin` | 5.01 s | 12.77 MiB/s | Matched |
| PC → P50 Pro | Windows client | P50 Serve | `p50-to-pc.bin` | 4.48 s | 14.29 MiB/s | Matched |
| PC → Mi Pad 5 | Windows client | Mi Pad 5 Serve | `mipad-to-pc.bin` | 4.35 s | 14.71 MiB/s | Matched |

Both files were 67,108,864 bytes (64 MiB). Source and destination SHA-256 matched in all
four runs:

```text
p50-to-pc.bin    c740094bab9633b6b8395fa13156a4e180a5578b8902445859eee09aceffe7f2
mipad-to-pc.bin  a2c370dc2d117ac8aab707501b00ef500a6b7b85668328b714040fffea97f8b6
```

## Method

1. **P50 Pro → PC:** Windows PowerFTP-lazarus was started in Serve mode with receive folder
   `C:\Works\PowerFTP\PowerFTP-kotlin\_work\pclink\pc-inbox`. The P50 Pro created an FTP site
   through **Sites → New site** for `192.168.1.135:2121`, local start folder
   `/storage/emulated/0/PFT-pc-link/p50-outbox`, selected `p50-to-pc.bin`, and uploaded it.
2. **Mi Pad 5 → PC:** the same Windows Serve receiver was used; the Mi Pad 5 uploaded
   `mipad-to-pc.bin` from `/storage/emulated/0/PFT-pc-link/mipad-outbox` through its own
   normal site and Upload button.
3. **PC → P50 Pro:** P50 Serve was started with receive folder
   `/storage/emulated/0/PFT-pc-link/p50-inbox`; the Windows PowerFTP-lazarus client was
   connected with site `P50 Serve` (`192.168.1.136:2121`, local start folder `pc-inbox`) and
   uploaded `p50-to-pc.bin`.
4. **PC → Mi Pad 5:** Mi Pad 5 Serve was started with receive folder
   `/storage/emulated/0/PFT-pc-link/mipad-inbox`; Windows site `MiPad Serve` connected to
   `192.168.1.114:2121` and uploaded `mipad-to-pc.bin`.
5. Timing started on the Upload click and stopped when the destination file reached
   67,108,864 bytes (ADB polling for Android destinations, local file polling for the PC
   destination). Source and destination SHA-256 hashes were then compared.
6. The Android sites were created through the normal site form. The Windows client sites
   were created with **Add a site → New site**; both used the normal Upload button.

## FTPS note from initial setup

An initial test of the Windows Serve **FTPS (TLS)** receive path (self-signed certificate,
trust-invalid enabled) truncated two P50 → PC uploads. The client had reported **Transfers
finished**, and the Windows Serve log recorded the file as received, but the files on disk
were 65,536,000 and 66,895,872 bytes instead of 67,108,864; their SHA-256 hashes did not
match. Those attempts were on the build that was running before the mid-test 1.22
replacement. The four successful runs above were then done over plain FTP on 1.22. The
FTPS receive path was **not** re-tested on the 1.22 rebuild.

## Screenshots

| Windows Serve (FTP) | Windows client → P50 Serve |
| --- | --- |
| ![Windows Serve FTP](../screenshots/pc-p50-mipad-transfer/windows-serve-ftp.png) | ![Windows client connected to P50 Serve](../screenshots/pc-p50-mipad-transfer/windows-client-to-p50.png) |

| Windows client → Mi Pad 5 Serve | P50 client → Windows Serve |
| --- | --- |
| ![Windows client after upload to Mi Pad 5](../screenshots/pc-p50-mipad-transfer/windows-client-to-mipad.png) | ![P50 client to Windows Serve](../screenshots/pc-p50-mipad-transfer/p50-client-to-windows.png) |

| Mi Pad 5 client → Windows Serve |
| --- |
| ![Mi Pad 5 client to Windows Serve](../screenshots/pc-p50-mipad-transfer/mipad-client-to-windows.png) |

## Cleanup

Both Serve servers were stopped, the temporary site profiles and test folders were removed,
the tablet's test data was cleared, the P50 Pro's existing `P50 Normal` and `Receiver` sites
were preserved, and the Windows test profile directory was removed. The apps remain
installed.
