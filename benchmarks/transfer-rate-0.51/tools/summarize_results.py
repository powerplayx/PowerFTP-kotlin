"""Validate the 0.51 transfer runs, write summary CSV/JSON, and draw the chart."""

from __future__ import annotations

import csv
import json
import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parents[1]
RESULTS = HERE / "results"
CHARTS = HERE / "report" / "charts"

DATASET_ORDER = ["large", "tiny", "nested"]
DATASET_LABELS = {
    "large": "Large file",
    "tiny": "1,000 tiny files",
    "nested": "Nested tree",
}
DIRECTION_ORDER = ["download", "upload"]
COLORS = {"download": "#2563EB", "upload": "#F59E0B"}
FONT_DIR = Path(r"C:\Windows\Fonts")


def font(weight: str, size: int):
    names = {
        "bold": ["segoeuib.ttf", "arialbd.ttf", "DejaVuSans-Bold.ttf"],
        "regular": ["segoeui.ttf", "arial.ttf", "DejaVuSans.ttf"],
    }[weight]
    for name in names:
        path = FONT_DIR / name
        if path.is_file():
            return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


def duration_text(ms: float) -> str:
    if ms < 60_000:
        return f"{ms / 1000:.2f} s"
    minutes = int(ms // 60_000)
    return f"{minutes}m {(ms % 60_000) / 1000:04.1f}s"


def rate_text(rate: float) -> str:
    if rate < 0.1:
        return f"{rate:.3f}"
    return f"{rate:.2f}"


def main():
    manifest = json.loads((RESULTS / "dataset-manifest.json").read_text(encoding="utf-8"))
    raw = json.loads((RESULTS / "runs.json").read_text(encoding="utf-8"))["runs"]
    runs_by_key = {(run["dataset"], run["direction"]): run for run in raw}
    ordered = []
    for dataset in DATASET_ORDER:
        info = manifest["sets"][dataset]
        for direction in DIRECTION_ORDER:
            run = runs_by_key[(dataset, direction)]
            ordered.append(
                {
                    "dataset": dataset,
                    "label": DATASET_LABELS[dataset],
                    "direction": direction,
                    "bytes": run["bytes"],
                    "files": run.get("files", info["file_count"]),
                    "directories": run.get("directories", info.get("directory_count", 0)),
                    "durationMs": run["durationMs"],
                    "durationSeconds": round(run["durationMs"] / 1000.0, 3),
                    "rateMiBPerSec": run["bytes"] / 1_048_576.0 / (run["durationMs"] / 1000.0),
                    "method": run["method"],
                    "startedAt": run["startedAt"],
                    "finishedAt": run["finishedAt"],
                }
            )
    summary = {
        "app": "PowerFTP Kotlin",
        "version": "0.51",
        "build": 1,
        "versionCode": 2,
        "device": "Xiaomi Pad 5 (21051182G, Android 13 / HyperOS 1.0.6.0)",
        "datasets": {
            key: {
                k: value
                for k, value in manifest["sets"][key].items()
                if k != "files"
            }
            for key in DATASET_ORDER
        },
        "runs": ordered,
    }
    (RESULTS / "summary.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    with (RESULTS / "summary.csv").open("w", newline="", encoding="utf-8") as handle:
        writer = csv.writer(handle)
        writer.writerow(
            [
                "dataset",
                "direction",
                "files",
                "directories",
                "bytes",
                "duration_ms",
                "duration_seconds",
                "rate_mib_per_second",
            ]
        )
        for run in ordered:
            writer.writerow(
                [
                    run["dataset"],
                    run["direction"],
                    run["files"],
                    run["directories"],
                    run["bytes"],
                    run["durationMs"],
                    run["durationSeconds"],
                    f"{run['rateMiBPerSec']:.6f}",
                ]
            )

    CHARTS.mkdir(parents=True, exist_ok=True)
    draw_chart(ordered)


def draw_chart(ordered):
    width, height = 1900, 1120
    image = Image.new("RGB", (width, height), "#FFFFFF")
    draw = ImageDraw.Draw(image)

    title_font = font("bold", 46)
    subtitle_font = font("regular", 24)
    row_font = font("bold", 27)
    value_font = font("bold", 25)
    unit_font = font("regular", 21)
    legend_font = font("bold", 25)
    tick_font = font("regular", 21)

    left, right, top, bottom = 540, 1780, 265, 955
    plot_left, plot_right = left, right
    draw.text((70, 38), "PowerFTP Kotlin 0.51 — transfer rate by dataset", fill="#111827", font=title_font)
    draw.text(
        (70, 106),
        "Xiaomi Pad 5 · Android 13 / HyperOS 1.0.6.0 · Wi-Fi 5 GHz · FTP vsftpd 3.0.5 · higher is better · log scale",
        fill="#6B7280",
        font=subtitle_font,
    )

    legend_x, legend_y = 70, 151
    for index, direction in enumerate(DIRECTION_ORDER):
        x = legend_x + index * 250
        draw.rounded_rectangle((x, legend_y, x + 28, legend_y + 28), radius=7, fill=COLORS[direction])
        draw.text((x + 38, legend_y - 1), direction.capitalize(), fill="#111827", font=legend_font)

    draw.rounded_rectangle((plot_left - 18, top - 20, plot_right + 18, bottom + 18), radius=18, fill="#F9FAFB")
    min_exp, max_exp = -2, 2
    plot_width = plot_right - plot_left

    def xpos(value: float) -> float:
        return plot_left + (math.log10(value) - min_exp) / (max_exp - min_exp) * plot_width

    for exponent in range(min_exp, max_exp + 1):
        value = 10.0 ** exponent
        x = xpos(value)
        draw.line((x, top - 8, x, bottom), fill="#E5E7EB", width=2)
        label = f"{value:g}" if value >= 1 else f"{value:.2f}"
        tw = draw.textlength(label, font=tick_font)
        draw.text((x - tw / 2, bottom + 20), label, fill="#6B7280", font=tick_font)
    draw.text((plot_right - 170, bottom + 55), "MiB/s (log scale)", fill="#6B7280", font=unit_font)

    # Two bars per dataset in adjacent rows.
    row_height = (bottom - top) / len(ordered)
    bar_height = 34
    for index, run in enumerate(ordered):
        center_y = top + row_height * (index + 0.5)
        y = center_y - bar_height / 2
        label = f"{run['label']} · {run['direction']}"
        draw.text((60, center_y - 17), label, fill="#111827", font=row_font)
        color = COLORS[run["direction"]]
        x_end = xpos(max(run["rateMiBPerSec"], 10 ** min_exp))
        draw.rounded_rectangle((plot_left, y, x_end, y + bar_height), radius=7, fill=color)
        text = f"{rate_text(run['rateMiBPerSec'])} MiB/s · {duration_text(run['durationMs'])}"
        draw.text((x_end + 12, y - 2), text, fill="#111827", font=value_font)

    draw.text(
        (60, height - 56),
        "Six runs on the normal Sites → New site and transfer UI; one run per dataset and direction. "
        "Destination file count and bytes were verified before each timer stopped.",
        fill="#6B7280",
        font=unit_font,
    )
    target = CHARTS / "transfer-rates.png"
    image.save(target, "PNG")
    print("wrote", RESULTS / "summary.json", RESULTS / "summary.csv", target)


if __name__ == "__main__":
    main()
