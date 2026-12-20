# Honor Magic7 Pro (Android 17) Serve test and local-network permission fix

**Date:** 2026-12-20  
**Device:** Honor Magic7 Pro (`PTP-N49`, Android 17 / API 37, Wi‑Fi `192.168.1.120`)  
**Build:** working-tree debug build, versionName `1.14`, versionCode `65`  
**Host PC:** `192.168.1.135`

## Symptom

On the previous build, Serve started and showed the receiver address, but no other device
could connect. The phone could ping the PC and the PC could ping the phone, while a TCP
connection to the phone's port `2121` timed out. The server was listening on `*:2121`.

## Root cause

Android 17 enforces Local Network Protection for apps targeting API 37 or higher. The app
had `INTERNET` but did not declare or request the runtime
`android.permission.ACCESS_LOCAL_NETWORK` permission (part of the NEARBY_DEVICES group),
so local-network socket access was blocked even though the server socket could bind.

## Fix

- Added `android.permission.ACCESS_LOCAL_NETWORK` to `AndroidManifest.xml`.
- Request the runtime permission on app launch on Android 17+, and again when starting
  Serve if it is still missing.
- Added permission checks in the Serve service and FTP connect/test paths so the user
  gets a clear message when local-network access is denied.

## Verification

After installing the updated build, launching the app showed the Android permission
prompt:

> Allow PowerFTP Kotlin to find, connect to, and determine the relative position of
> nearby devices?

After choosing **Allow**, Serve was started on the Honor at `192.168.1.120:2121` over
FTPS. From the PC, an explicit-FTPS client connected, logged in as `pc` / `6666`,
listed the server's receive root (37 items), and uploaded a small test file,
`PFT-honor-serve-test.txt` (57 bytes). The file appeared on the Honor at
`/storage/emulated/0/PFT-honor-serve-test.txt` with matching content. Serve was then
stopped and the test file removed.

The permission grant for `ACCESS_LOCAL_NETWORK` remains enabled on the Honor device.
