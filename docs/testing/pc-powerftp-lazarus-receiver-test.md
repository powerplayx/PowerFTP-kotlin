# Android client → PowerFTP-lazarus 1.22 Serve receiver on PC

**Date:** 2026-12-20  
**Android client:** Huawei P50 Pro (`JAD-LX9`, Android 12, PowerFTP Kotlin debug build
`1.14`, versionCode `65`, IP `192.168.1.136`)  
**PC receiver:** Windows 10 (Wi‑Fi IP `192.168.1.135`), PowerFTP-lazarus 1.22
(`dist\PowerFTP.exe`)  
**Protocol:** plain FTP, passive mode, port `2121`  
**PC receive folder:** `C:\Works\PowerFTP\PowerFTP-kotlin\_work\pc-serve-receiver`

## Result

The PC PowerFTP-lazarus Serve receiver was started with the receive folder above and
test credentials `receiver` / `PftTest2026`. The P50 Pro's FTP site was pointed at
`192.168.1.135:2121` with Remote folder `/` and connected successfully:

`Connected to receiver@192.168.1.135:2121 over FTP.`

The P50 Pro then uploaded a 64 MiB all-zero file, `PFT-to-pc-lazarus.bin`. The client
reported `Transfers finished.` and the PC received the file with matching content:

- Size: 67,108,864 bytes
- SHA-256 on both sides:
  `3b6a07d0d404fab4e23b6d34bc6696a6a312dd92821332385e5af7c01c421351`
- The PC Serve window showed `1 client connected` and
  `Last received: PFT-to-pc-lazarus.bin · 09:09:04`.

**Transfer-activity condition:** the PC PowerFTP-lazarus 1.22 Serve window does not have
the live **Transfer activity** section added to the Android Serve page. Its status card
only shows the client count and the last received file, updated by its 500 ms timer. The
Android-side activity display only exists when the Android device itself is the Serve
receiver. Matching the PC Serve window's activity display would require a separate
PowerFTP-lazarus change; the Lazarus/FPC toolchain is not installed in this test
environment, so only the existing PC binary could be tested here.

## Cleanup

The PC Serve server was stopped, the test receive folder/file was removed, the PC Serve
settings were restored, and PowerFTP on the PC was closed. The P50 test file was removed
from the phone; its temporary `TabletServeRoot` site remains pointed at
`192.168.1.135:2121` over plain FTP.

## Screenshot

![PC PowerFTP-lazarus Serve after the Android upload](../screenshots/pc-serve-receiver-test/pc-serve-after-android-upload.png)
