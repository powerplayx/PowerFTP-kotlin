# Huawei P50 Pro test — version 0.51

**Date:** 2026-12-19  
**Device:** Huawei P50 Pro (`JAD-LX9`, product `JAD-L29`), HarmonyOS 4.2.0 /
EMUI 14.2.0, Android 12 (API 31), 1228 × 2700 display  
**APK under test:** `dist/PowerFTP-kotlin-0.51.apk` (R8 release, version 0.51,
version code 2)  
**SHA-256:** `244f4c131bef94a18a9675513a371f4fc5647829eabbaf798de3468f81f96431`

## Changes checked in 0.51

The benchmark page, benchmark engine, header/settings entries, and `--ez run_benchmark`
auto-start intent were removed. The app now uses only the normal **Sites → New site** flow.

## Performed checks

1. **Install:** `adb -s MLV0222111001391 install -r dist\PowerFTP-kotlin-0.51.apk`
   returned `Success`. Android reports `com.powerftp.kotlin` versionName `0.51`,
   versionCode `2`. App data was cleared before the test to exercise first-run setup.
2. **Launch and local storage:** after granting All files access, the release app opened in
   the compact phone layout and the local pane read `/storage/emulated/0` (32 items).
3. **No benchmark page:** the compact header has no benchmark icon, and Settings contains
   only Theme, Hidden files, Interface size and Tip — there is no benchmark entry. No
   benchmark-related text or auto-run intent is present in the 0.51 app.
4. **Normal site creation:** from **Sites → New site**, entered name `P50 Normal`, protocol
   FTP, port 21, host `192.168.1.104`, username `deck`, password and remote folder `/`.
   Pressed **Save site**, then **Connect**.
5. **FTP connection:** the remote pane showed **Connected** with 36 items at `/`, including
   permission and owner columns. **Disconnect** returned the pane to Offline.
6. **Remote permissions UI:** the remote pane **⋮** menu shows **Set permissions**. With a
   remote folder selected, the dialog displayed the target, default Unix mode `755`, the
   explanatory text, and the recursive option. **Cancel** was pressed without applying a
   change, so no remote permissions or files were altered.
7. **Stability:** no crash or FATAL log entry was recorded during the test session.

## Screenshots

| Launch and local storage | Normal New site form |
| --- | --- |
| ![P50 Pro main screen](../screenshots/p50pro/main.png) | ![P50 Pro New site form](../screenshots/p50pro/new-site.png) |

| Connected through the normal site | Settings (no benchmark entry) |
| --- | --- |
| ![P50 Pro connected](../screenshots/p50pro/connected.png) | ![P50 Pro settings](../screenshots/p50pro/settings.png) |

| Remote permissions dialog |
| --- |
| ![P50 Pro permission dialog](../screenshots/p50pro/permissions-dialog.png) |

## Observation

The saved-site selector on the 364 dp-wide compact header truncates long names (`P50 Normal`
appears as `P50 N…`) after connecting. The connection and all listed functions work normally.
