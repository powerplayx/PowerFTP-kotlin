# P50 Pro ↔ Xiaomi Pad 5 Serve root-folder test

**Date:** 2026-12-20  
**Build:** working-tree debug build, versionName `1.14`, versionCode `65`  
**Devices:** Huawei P50 Pro (`JAD-LX9`, `192.168.1.136`) and Xiaomi Pad 5 (`21051182G`,
`192.168.1.114`), same `/24` Wi-Fi network  
**Server mode:** built-in Serve over explicit FTPS with a self-signed certificate, passive
mode, port `2121`

The test verifies the fix for entering the server's local receive path in a client site's
**Remote folder** field. The receive folder is served by the built-in server as FTP root
`/`, so the client site's Remote folder must be `/` (or a folder inside it), not
`/storage/emulated/0/`.

## Results

1. **Invalid Remote folder is rejected on the tablet.** With Remote folder set to
   `/storage/emulated/0/`, Test connection shows:
   > Remote folder "/storage/emulated/0/" is a path on this device, not on the FTP server.
   > The server's root is "/"; for PowerFTP Serve the receive folder is the server root.
   > Set Remote folder to "/" (or a folder inside it), or scan the receiver QR code to
   > create the site automatically.

2. **P50 Pro as receiver, Xiaomi Pad 5 as client.** P50 Serve used receive folder
   `/storage/emulated/0/`. After changing the tablet site's Remote folder to `/`,
   Test connection reported `Connection OK: 34 item(s) in /.` The tablet connected over
   FTPS to `receiver@192.168.1.136:2121`, saw 34 remote items, and uploaded
   `PFT-test-mipad.txt` (73 bytes) into the P50 Pro root. The file appeared at
   `/storage/emulated/0/PFT-test-mipad.txt` on the P50 Pro with matching content.

3. **Xiaomi Pad 5 as receiver, P50 Pro as client.** Pad 5 Serve used receive folder
   `/storage/emulated/0`. The P50 Pro client site had Remote folder `/`, reported
   `Connection OK: 145 item(s) in /.`, connected over FTPS to `pc@192.168.1.114:2121`,
   and uploaded `PFT-test-p50.txt` (71 bytes) into the Pad 5 root. The file appeared at
   `/storage/emulated/0/PFT-test-p50.txt` on the Pad 5 with matching content.

The temporary test files were removed from both devices after verification. The temporary
test sites (`P50ServeRoot` on the Pad 5, `TabletServeRoot` on the P50 Pro) remain saved.

## Issue found and fixed during the test

Stopping Serve while the other device was still connected froze the app's main thread and
triggered an ANR on both devices. `FtpSession.close()` closed the `BufferedReader` before
closing its socket; the session thread could be blocked in `readLine()` while holding the
reader's lock, so the main thread waited for the 10-minute socket timeout. The socket is now
closed first, which unblocks the session immediately. A unit test
(`stoppingServerWithIdleClientReturnsPromptly`) covers both FTP and FTPS. After the fix,
stopping the Pad 5 server with an idle host FTPS client connected returned promptly and the
UI stayed responsive.

## Screenshots

| Invalid Remote folder on tablet | Connection OK with `/` on tablet |
| --- | --- |
| ![Invalid Remote folder](../screenshots/p50-mipad-serve-root-test/tablet-invalid-remote-folder.png) | ![Connection OK](../screenshots/p50-mipad-serve-root-test/tablet-connection-ok.png) |

| Tablet connected to P50 Serve root | P50 Pro connected to Pad 5 Serve root |
| --- | --- |
| ![Tablet connected to P50](../screenshots/p50-mipad-serve-root-test/tablet-connected-p50.png) | ![P50 connected to tablet](../screenshots/p50-mipad-serve-root-test/p50-connected-tablet.png) |
