# Huawei P50 Pro smoke test

**Date:** 2026-12-19  
**Device:** Huawei P50 Pro (`JAD-LX9`, product `JAD-L29`), HarmonyOS 4.2.0 /
EMUI 14.2.0, Android 12 (API 31), 1228 × 2700 display  
**APK under test:** `dist/PowerFTP-kotlin-0.50.apk` (R8 release, version 0.50,
version code 1, SHA-256 `41d684c450cdcb85874123cf87c9e6f3aa06a072113ca614036d395e728c8355`)

## Performed checks

1. **Install:** `adb -s MLV0222111001391 install -r dist\PowerFTP-kotlin-0.50.apk`
   returned `Success`. Android reports `com.powerftp.kotlin` versionName `0.50`,
   versionCode `1`.
2. **Storage access and launch:** after granting All files access, the release app
   opened in the compact phone layout and the local pane read `/storage/emulated/0`
   (31 items). No crash or FATAL log entry was recorded during the test session.
3. **Benchmark screen:** the header benchmark icon opened the six-step benchmark screen
   with the expected default inputs and an enabled **Run benchmark** button. The full
   six-step run was not executed on this device; this was a smoke test.
4. **FTP connection:** created and saved an FTP site named `P50 Test`
   (`deck@192.168.1.104:21`, FTP, passive) and pressed **Connect**. The remote pane showed
   **Connected**, 36 items at `/`, including permission and owner columns. **Disconnect**
   returned the pane to Offline.
5. **Remote permissions UI:** the remote pane **⋮** menu shows **Set permissions**. With
   a remote folder selected, the dialog displayed the target name, the default Unix mode
   `755`, the explanatory text, and the recursive option. **Cancel** was pressed without
   applying a change, so no remote permissions or files were altered.

## Screenshots

| Launch and local storage | Connected to FTP |
| --- | --- |
| ![P50 Pro main screen](../screenshots/p50pro/main.png) | ![P50 Pro connected](../screenshots/p50pro/connected.png) |

| Benchmark screen | Remote permissions dialog |
| --- | --- |
| ![P50 Pro benchmark screen](../screenshots/p50pro/benchmark.png) | ![P50 Pro permission dialog](../screenshots/p50pro/permissions-dialog.png) |

## Observation

On the 364 dp-wide compact header, the saved-site selector truncates its label to `…`
after connecting because the row contains the site selector, Connect, and four header
icons. The connection and all listed functions worked normally; only the selector label
was visually shortened on this narrow layout.
