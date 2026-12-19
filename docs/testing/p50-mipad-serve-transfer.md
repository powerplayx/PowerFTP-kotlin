# P50 Pro ↔ Xiaomi Pad 5 two-way Serve transfer test

**Date:** 2026-12-19  
**App:** PowerFTP Kotlin 1.13, build 63, version code 64 on both devices  
**Devices:** Huawei P50 Pro (`JAD-LX9`, HarmonyOS 4.2.0 / Android 12, Wi-Fi IP
`192.168.1.136`) and Xiaomi Pad 5 (`21051182G`, Android 13 / HyperOS 1.0.6.0, Wi-Fi IP
`192.168.1.114`), same `/24` LAN  
**Server mode:** built-in **Serve** over explicit FTPS (self-signed certificate, trusted by
the client), passive mode, port `2121`  
**Client sites:** created through the normal **Sites → New site** form on each device

Both directions transferred one 64 MiB binary file through the normal Upload control. The
file was a deterministic 64 KiB-block test file; the receiving device ran Serve with its
receive folder set to that direction's inbox.

## Results

| Direction | Receiver / Serve host | Receiver folder | Duration | Effective rate | SHA-256 |
| --- | --- | --- | ---: | ---: | --- |
| P50 Pro → Mi Pad 5 | Mi Pad 5 | `/storage/emulated/0/PFT-link/mipad-inbox` | 3.925 s | **16.30 MiB/s** | `c740094bab9633b6b8395fa13156a4e180a5578b8902445859eee09aceffe7f2` |
| Mi Pad 5 → P50 Pro | P50 Pro | `/storage/emulated/0/PFT-link/p50-inbox` | 4.355 s | **14.69 MiB/s** | `a2c370dc2d117ac8aab707501b00ef500a6b7b85668328b714040fffea97f8b6` |

Both files were 67,108,864 bytes (64 MiB). The source and destination SHA-256 values matched in
both directions:

```text
p50-to-mipad.bin  c740094bab9633b6b8395fa13156a4e180a5578b8902445859eee09aceffe7f2
mipad-to-p50.bin  a2c370dc2d117ac8aab707501b00ef500a6b7b85668328b714040fffea97f8b6
```

## Method

1. For **P50 Pro → Mi Pad 5**, Serve was started on the Mi Pad 5 with receive folder
   `/storage/emulated/0/PFT-link/mipad-inbox`. On the P50 Pro a normal FTPS site named
   `MiPad Serve` was created for `192.168.1.114:2121`, with local start folder
   `/storage/emulated/0/PFT-link/p50-outbox`, passive mode, and trust-invalid-certificate
   enabled. The P50 connected, selected `p50-to-mipad.bin`, and tapped **Upload**.
2. For **Mi Pad 5 → P50 Pro**, Serve was started on the P50 Pro with receive folder
   `/storage/emulated/0/PFT-link/p50-inbox`. The Mi Pad 5 created an FTPS site named
   `P50 Serve` for `192.168.1.136:2121`, with local start folder
   `/storage/emulated/0/PFT-link/mipad-outbox`; it then uploaded `mipad-to-p50.bin`.
3. Timing started at the Upload button tap and stopped when the receiving device's inbox file
   reached 67,108,864 bytes, checked over ADB every 0.5s. The destination then reached the
   expected size; source and destination hashes were compared afterward.
4. The transfer UI uses the normal Sites/transfer workflow. No benchmark page or auto-run
   hook was used.

## Screenshots

| P50 Pro as FTPS client (to Mi Pad 5) | Mi Pad 5 as FTPS client (to P50 Pro) |
| --- | --- |
| ![P50 Pro client connected](../screenshots/p50-mipad-serve-transfer/p50-client-connected.png) | ![Mi Pad 5 client connected](../screenshots/p50-mipad-serve-transfer/tablet-client-connected.png) |

| Mi Pad 5 after receiving the P50 file | P50 Pro Serve active while receiving |
| --- | --- |
| ![Mi Pad 5 after upload](../screenshots/p50-mipad-serve-transfer/tablet-after-upload.png) | ![P50 Pro Serve active](../screenshots/p50-mipad-serve-transfer/p50-serve-active.png) |

## Notes and cleanup

- These are single-run effective rates for a direct device-to-device transfer over the local
  Wi-Fi network; they are not averages. The 64 MiB file is larger than the client-side UI
  overhead, but per-file overhead was not separately measured.
- Both servers were stopped after the test, the temporary client sites were removed, the test
  files and receive folders were deleted, and the P50 Pro Serve settings were restored to a
  valid default receive folder with blank test credentials. The P50 Pro's existing
  `P50 Normal` and `Receiver` sites were left intact.
- Raw run records: [p50-mipad-serve-transfer-runs.json](p50-mipad-serve-transfer-runs.json).
