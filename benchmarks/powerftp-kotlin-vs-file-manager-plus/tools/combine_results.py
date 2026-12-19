"""Normalize the two runs and write results/combined.json plus CSV tables."""

from __future__ import annotations

import csv
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RESULTS = ROOT / "results"

STEP_NAMES = [
    "Create local folder",
    "Download shop",
    "Upload folder",
    "Delete local folder",
    "Set remote permissions",
    "Delete remote folder",
]

DEVICE = {
    "model": "Xiaomi Pad 5 (21051182G, nabu_global)",
    "summary": "Xiaomi Pad 5 (21051182G) · Android 13 / HyperOS 1.0.6.0",
    "android": "13",
    "hyperos": "OS1.0.6.0.TKXMIXM",
    "sdk": 33,
    "resolution": "1600x2560",
}
NETWORK = "Wi-Fi 5 GHz (866 Mbps link, BUBPHA_5G, RSSI -43 dBm, 192.168.1.114)"
SERVER = "vsftpd 3.0.5 at 192.168.1.104:21 (FTP, passive)"


def load(path: Path):
    return json.loads(path.read_text(encoding="utf-8"))


def main():
    pftp = load(RESULTS / "powerftp-kotlin-0.50-device-report.json")
    fm_timing = load(RESULTS / "file-manager-plus-3.8.5-timings.json")
    bytes_total = pftp["summary"]["downloadBytes"]
    mib = bytes_total / 1_048_576.0

    fm_steps = []
    methods = {
        1: "Tap OK in the New Folder dialog, then poll the local filesystem every 0.05s until the folder exists.",
        2: "Tap Paste, then poll the local destination (2s interval) until all files are present and both file count and size are stable.",
        3: "Tap Paste, watch the File Manager+ copy notification become inactive, then verify the remote tree over FTP.",
        4: "Tap OK in the permanent-delete dialog, then poll the local filesystem every 0.25s until the folder is gone.",
        5: "Not supported by File Manager+ 3.8.5: no SITE CHMOD or remote permission editor is exposed.",
        6: "Tap OK in the remote delete dialog, then poll the FTP /Downloads listing every 0.5s until up-benchmark is gone.",
    }
    for number, name in enumerate(STEP_NAMES, start=1):
        raw = fm_timing.get(f"step{number}")
        if raw is None:
            fm_steps.append(
                {
                    "number": number,
                    "name": name,
                    "status": "N/A",
                    "durationMs": None,
                    "method": methods[number],
                    "detail": "Step 5 cannot be performed in File Manager+ 3.8.5. Remote selection exposes Copy, Move, Rename, Delete, More; More offers only Properties and Settings. Properties shows Permissions as read-only 'Read Write'. See evidence/file-manager-plus-step5-more-menu.png and evidence/file-manager-plus-step5-properties.png.",
                }
            )
        else:
            detail = raw.get("detail", "")
            if number == 2:
                detail = "Local copy finished with 13,462 files; the subsequent upload of this tree verified 1,317,415,942 bytes."
            elif number == 3:
                detail = "Remote tree verified over FTP: 13,462 files, 633 folders inside shop, 1,317,415,942 bytes."
            fm_steps.append(
                {
                    "number": number,
                    "name": name,
                    "status": raw.get("status", "OK"),
                    "durationMs": raw.get("durationMs"),
                    "startedAt": raw.get("startedAt"),
                    "finishedAt": raw.get("finishedAt"),
                    "method": methods[number],
                    "detail": detail,
                }
            )

    step2 = fm_timing["step2"]
    step3 = fm_timing["step3"]
    fm = {
        "app": "File manager +",
        "package": "com.alphainventor.filemanager",
        "version": "3.8.5",
        "versionCode": 2403085,
        "buildType": "Play Store release",
        "timing": "external ADB taps and polling (filesystem, notification, FTP)",
        "steps": fm_steps,
        "download": {
            "files": step2["files"],
            "bytes": bytes_total,
            "ms": step2["durationMs"],
            "rateMiBPerSec": bytes_total / 1_048_576.0 / (step2["durationMs"] / 1000.0),
            "localKib": step2.get("kib"),
            "detail": "Local destination /storage/emulated/0/File manager +/shop had 13,462 files; the uploaded tree later verified at 1,317,415,942 bytes.",
        },
        "upload": {
            "files": step3["files"],
            "directories": step3["directories"],
            "bytes": step3["bytes"],
            "ms": step3["durationMs"],
            "rateMiBPerSec": step3["bytes"] / 1_048_576.0 / (step3["durationMs"] / 1000.0),
            "detail": "Remote /Downloads/up-benchmark/File manager +/shop verified over FTP; File Manager+ Properties reported 636 folders (including up-benchmark, File manager + and shop), 13,462 files and 1,317,415,942 bytes.",
        },
        "fiveStepTotalMs": round(sum(step["durationMs"] for step in fm_steps if step["durationMs"] is not None), 1),
        "sixStepTotalMs": None,
        "step5": "N/A (no remote chmod)",
        "notes": [
            "Recycle Bin was disabled in File Manager+ settings; the local delete dialog's 'Permanently delete' checkbox was left checked.",
            "Show hidden files was enabled for the remote folders so hidden files in shop (.git, .htaccess, .user.ini, .DS_Store and others) were included.",
            "No retries were needed during the recorded upload/download runs; both transferred 13,462 files and 1,317,415,942 bytes.",
        ],
    }

    pftp_step_by_number = {step["number"]: step for step in pftp["steps"]}
    pftp_steps = []
    for number, name in enumerate(STEP_NAMES, start=1):
        step = pftp_step_by_number[number]
        pftp_steps.append(
            {
                "number": number,
                "name": name,
                "status": step["status"],
                "durationMs": step["durationMs"],
                "startedAt": step["startedAt"],
                "finishedAt": step["finishedAt"],
                "method": "Measured inside the PowerFTP Kotlin benchmark engine with a monotonic clock.",
                "detail": step.get("detail", ""),
            }
        )

    common_steps = [1, 2, 3, 4, 6]
    pftp_run = {
        "key": "powerftp",
        "label": "PowerFTP kolin",
        "short": "PowerFTP kolin",
        "version": "0.50",
        "build": 0,
        "buildType": "debug (benchmark engine), release APK built and smoke-tested separately",
        "package": "com.powerftp.kotlin",
        "timing": "in-app monotonic clock",
        "stepMs": {str(step["number"]): step["durationMs"] for step in pftp_steps},
        "stepStatus": {str(step["number"]): step["status"] for step in pftp_steps},
        "downloadBytes": pftp["summary"]["downloadBytes"],
        "downloadMs": pftp["summary"]["downloadMs"],
        "downloadMiBPerSec": pftp["summary"]["downloadMiBPerSec"],
        "uploadBytes": pftp["summary"]["uploadBytes"],
        "uploadMs": pftp["summary"]["uploadMs"],
        "uploadMiBPerSec": pftp["summary"]["uploadMiBPerSec"],
        "sixStepTotalMs": pftp["summary"]["totalMs"],
        "fiveStepTotalMs": sum(step["durationMs"] for step in pftp_steps if step["number"] in common_steps),
    }
    fm_run = {
        "key": "filemanager",
        "label": "File manager +",
        "short": "File manager +",
        "version": "3.8.5",
        "build": 2403085,
        "buildType": "Play Store release",
        "package": "com.alphainventor.filemanager",
        "timing": "external ADB taps and polling",
        "stepMs": {str(step["number"]): step["durationMs"] for step in fm_steps},
        "stepStatus": {str(step["number"]): step["status"] for step in fm_steps},
        "downloadBytes": fm["download"]["bytes"],
        "downloadMs": fm["download"]["ms"],
        "downloadMiBPerSec": fm["download"]["rateMiBPerSec"],
        "uploadBytes": fm["upload"]["bytes"],
        "uploadMs": fm["upload"]["ms"],
        "uploadMiBPerSec": fm["upload"]["rateMiBPerSec"],
        "sixStepTotalMs": None,
        "fiveStepTotalMs": fm["fiveStepTotalMs"],
    }
    combined = {
        "title": "PowerFTP kolin vs File manager +",
        "date": "2026-12-19",
        "device": DEVICE,
        "network": NETWORK,
        "server": SERVER,
        "dataset": {
            "source": "/Documents/www/shop",
            "files": pftp["summary"]["files"],
            "folders": pftp["summary"]["directories"],
            "bytes": bytes_total,
            "mib": mib,
            "hiddenIncluded": True,
            "note": "13,460 regular files plus two symlinks (node_modules/.bin/tsc and tsserver) downloaded as regular files; hidden entries included.",
        },
        "steps": [{"number": number, "name": name} for number, name in enumerate(STEP_NAMES, start=1)],
        "runs": [pftp_run, fm_run],
    }

    (RESULTS / "file-manager-plus-3.8.5.json").write_text(json.dumps(fm, indent=2) + "\n", encoding="utf-8")
    (RESULTS / "combined.json").write_text(json.dumps(combined, indent=2) + "\n", encoding="utf-8")

    with (RESULTS / "combined-steps.csv").open("w", newline="", encoding="utf-8") as handle:
        writer = csv.writer(handle)
        writer.writerow(["app", "version", "step", "step_name", "status", "duration_ms", "duration_seconds", "detail"])
        for run in combined["runs"]:
            for step in combined["steps"]:
                number = step["number"]
                ms = run["stepMs"].get(str(number))
                writer.writerow(
                    [
                        run["label"],
                        run["version"],
                        number,
                        step["name"],
                        run["stepStatus"][str(number)],
                        "" if ms is None else f"{ms:.1f}",
                        "" if ms is None else f"{ms / 1000:.3f}",
                        next((s["detail"] for s in (pftp_steps if run["key"] == "powerftp" else fm_steps) if s["number"] == number), ""),
                    ]
                )

    with (RESULTS / "combined-summary.csv").open("w", newline="", encoding="utf-8") as handle:
        writer = csv.writer(handle)
        writer.writerow(
            [
                "app",
                "version",
                "download_mib_s",
                "upload_mib_s",
                "create_folder_ms",
                "download_ms",
                "upload_ms",
                "delete_local_ms",
                "set_permissions_ms",
                "delete_remote_ms",
                "five_step_total_ms",
                "six_step_total_ms",
            ]
        )
        for run in combined["runs"]:
            writer.writerow(
                [
                    run["label"],
                    run["version"],
                    f"{run['downloadMiBPerSec']:.3f}",
                    f"{run['uploadMiBPerSec']:.3f}",
                    run["stepMs"]["1"],
                    run["stepMs"]["2"],
                    run["stepMs"]["3"],
                    run["stepMs"]["4"],
                    "" if run["stepMs"]["5"] is None else run["stepMs"]["5"],
                    run["stepMs"]["6"],
                    f"{run['fiveStepTotalMs']:.1f}",
                    "" if run["sixStepTotalMs"] is None else f"{run['sixStepTotalMs']:.1f}",
                ]
            )

    print(f"common-five total: PowerFTP {pftp_run['fiveStepTotalMs']} ms, File manager+ {fm_run['fiveStepTotalMs']} ms")
    print(f"dataset: {bytes_total} bytes / {mib:.2f} MiB")


if __name__ == "__main__":
    main()
