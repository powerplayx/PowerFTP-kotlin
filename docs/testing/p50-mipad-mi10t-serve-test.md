# P50 Pro ↔ Xiaomi Pad 5 ↔ Mi 10T Pro Serve test

**Date:** 2026-12-20  
**Build:** working-tree debug build, versionName `1.14`, versionCode `65`  
**Devices:** Huawei P50 Pro (`JAD-LX9`, `192.168.1.136`), Xiaomi Pad 5
(`21051182G`, `192.168.1.114`) and Mi 10T Pro (`M2007J3SG`, `192.168.1.115`),
all on the same `/24` Wi‑Fi network  
**Server mode:** built-in Serve over explicit FTPS, passive mode, port `2121`,
receive folder `/storage/emulated/0/`

## Results

### Mi 10T Pro as receiver

Serve was started on the Mi 10T Pro with receive folder `/storage/emulated/0/`, FTPS,
port `2121`, and test credentials `receiver` / `PftTest2026`.

- **Xiaomi Pad 5 as client:** after repointing its existing test site to
  `192.168.1.115`, it connected over FTPS to `receiver@192.168.1.115:2121` (34 remote
  items) and uploaded `PFT-test-mipad-to-mi10t.txt` (96 bytes). The file appeared at
  `/storage/emulated/0/PFT-test-mipad-to-mi10t.txt` on the Mi 10T Pro with matching
  content.
- **P50 Pro as client:** after repointing its existing test site to `192.168.1.115`
  with the same credentials, it connected over FTPS and uploaded
  `PFT-test-p50-to-mi10t.txt` (99 bytes). The file appeared at
  `/storage/emulated/0/PFT-test-p50-to-mi10t.txt` on the Mi 10T Pro with matching
  content.

### Mi 10T Pro as client

P50 Pro ran Serve with receive folder `/storage/emulated/0/`, FTPS, port `2121`.
The Mi 10T Pro created a normal site `Mi10TClient` pointing to
`192.168.1.136:2121`, Remote folder `/`, FTPS, and trust-invalid-certificate enabled.

- Test connection reported `Connection OK: 35 item(s) in /.`
- The Mi 10T Pro connected to `receiver@192.168.1.136:2121` and uploaded
  `PFT-test-mi10t-to-p50.txt` (99 bytes). The file appeared at
  `/storage/emulated/0/PFT-test-mi10t-to-p50.txt` on the P50 Pro with matching content.

The P50 Pro ↔ Pad 5 two-way Serve test was already run on this build on the same day;
this run extends it to the Mi 10T Pro in both receiver and client roles.

## Device notes

MIUI on the Mi 10T Pro blocked `adb install` (`INSTALL_FAILED_USER_RESTRICTED`) and
`input` injection (`INJECT_EVENTS`). The device has no SIM, so the MIUI “Install via USB”
and “USB debugging (Security settings)” toggles could not be enabled. The debug APK was
installed manually through the device’s file manager, and the Mi 10T Pro UI was driven
with accessibility node actions for this test. All temporary test files and APKs were
removed afterward. The temporary test sites remain saved: `P50ServeRoot` on the Pad 5
(now `192.168.1.115`), `TabletServeRoot` on the P50 Pro (now `192.168.1.115`), and
`Mi10TClient` on the Mi 10T Pro (pointing to `192.168.1.136`).

## Screenshots

| Mi 10T Pro client site | P50 Pro uploading to Mi 10T Pro |
| --- | --- |
| ![Mi 10T Pro client site](../screenshots/p50-mipad-mi10t-serve-test/mi10t-client-site.png) | ![P50 Pro upload](../screenshots/p50-mipad-mi10t-serve-test/p50-upload-mi10t.png) |

| Pad 5 connected to Mi 10T Pro | Pad 5 upload finished |
| --- | --- |
| ![Pad 5 connected to Mi 10T Pro](../screenshots/p50-mipad-mi10t-serve-test/tablet-connected-mi10t.png) | ![Pad 5 upload](../screenshots/p50-mipad-mi10t-serve-test/tablet-upload-mi10t.png) |
