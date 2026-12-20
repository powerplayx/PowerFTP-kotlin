# Serve transfer-activity test

**Date:** 2026-12-20  
**Build:** working-tree debug build, versionName `1.14`, versionCode `65`  
**Serve device:** Huawei P50 Pro (`JAD-LX9`, `192.168.1.136`)  
**Client:** Xiaomi Pad 5 (`21051182G`, `192.168.1.114`)  
**Transfer:** 128 MiB all-zero file over explicit FTPS (passive mode, port `2121`)

While the Pad 5 uploaded `PFT-activity-test.bin`, the P50 Pro Serve page showed a live
**Transfer activity** section inside the running status card:

- `Receiving from 192.168.1.114`
- growing byte count (`35.2 MB received`, then `67.9 MB received`)
- the file name and an active progress bar

After the upload finished, the activity row disappeared and the card showed
`Last received: PFT-activity-test.bin`. The destination file was 134,217,728 bytes with
SHA-256 `254bcc3fc4f27172636df4bf32de9f107f620d559b20d760197e452b97453917`.
The test file was removed and Serve was stopped afterward.

![P50 Pro Serve page during a live client upload](../screenshots/serve-transfer-activity/p50-serve-live-upload.png)
