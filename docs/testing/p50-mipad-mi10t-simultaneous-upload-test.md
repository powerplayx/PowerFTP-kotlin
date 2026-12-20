# Two clients uploading to one Serve device at the same time

**Date:** 2026-12-20  
**Build:** working-tree debug build, versionName `1.14`, versionCode `65`  
**Serve device:** Xiaomi Mi 10T Pro (`M2007J3SG`, `192.168.1.115`)  
**Clients:** Huawei P50 Pro (`JAD-LX9`, `192.168.1.136`) and Xiaomi Pad 5
(`21051182G`, `192.168.1.114`)  
**Server mode:** built-in Serve over explicit FTPS, passive mode, port `2121`,
receive folder `/storage/emulated/0/`

## Setup

- Serve on the Mi 10T Pro used receive folder `/storage/emulated/0/` and test
  credentials `receiver` / `PftTest2026`.
- Both clients were connected to `receiver@192.168.1.115:2121` over FTPS.
- Each client had a 64 MiB (67,108,864-byte) all-zero test file in its local root:
  - P50 Pro: `/storage/emulated/0/PFT-simultaneous-p50.bin`
  - Pad 5: `/storage/emulated/0/PFT-simultaneous-mipad.bin`
- Source SHA-256 on both clients:
  `3b6a07d0d404fab4e23b6d34bc6696a6a312dd92821332385e5af7c01c421351`
- Both uploads were started together by confirming the two pending overwrite prompts
  at **0.16 s** and **0.18 s** after the measurement clock started.

## Concurrency evidence

The server's receive folder was polled during the uploads. Two temporary
`.powerftp-upload-<uuid>.part` files appeared together and grew together:

| Elapsed | Partial files | P50 partial size | Pad 5 partial size |
| ---: | ---: | ---: | ---: |
| 0.75 s | 2 | 4,620,288 B | 32,768 B |
| 1.71 s | 2 | 17,760,256 B | 13,615,104 B |
| 2.65 s | 2 | 29,196,288 B | 29,507,584 B |
| 3.60 s | 2 | 42,074,112 B | 45,793,280 B |
| 4.77 s | 2 | 59,965,440 B | 64,110,592 B |
| 4.97 s | 1 | — (finished) | 63,700,992 B |
| 5.18 s | 0 | final present | final present |

Maximum concurrent partial files observed: **2**. Both uploads were in progress
simultaneously for roughly four seconds.

## Final verification

On the Mi 10T Pro:

```text
-rw-rw---- 1 root everybody 67108864 2026-12-20 08:57 /storage/emulated/0/PFT-simultaneous-p50.bin
-rw-rw---- 1 root everybody 67108864 2026-12-20 08:57 /storage/emulated/0/PFT-simultaneous-mipad.bin
3b6a07d0d404fab4e23b6d34bc6696a6a312dd92821332385e5af7c01c421351  /storage/emulated/0/PFT-simultaneous-p50.bin
3b6a07d0d404fab4e23b6d34bc6696a6a312dd92821332385e5af7c01c421351  /storage/emulated/0/PFT-simultaneous-mipad.bin
```

Both destination files have the expected size and SHA-256, and no `.part` or
`.powerftp-old-*` files remained. The Mi 10T Pro Serve screen showed
**2 clients connected** after the transfers completed. Both clients showed
`Transfers finished.` The temporary test files were removed afterward and the
Mi 10T Pro Serve service was stopped.

## Screenshots

| Mi 10T Pro Serve with two clients | P50 Pro upload finished |
| --- | --- |
| ![Mi 10T Pro Serve with two clients](../screenshots/p50-mipad-mi10t-simultaneous-upload-test/mi10t-serve-2-clients.png) | ![P50 Pro upload finished](../screenshots/p50-mipad-mi10t-simultaneous-upload-test/p50-upload-finished.png) |

| Pad 5 upload finished |
| --- |
| ![Pad 5 upload finished](../screenshots/p50-mipad-mi10t-simultaneous-upload-test/tablet-upload-finished.png) |
