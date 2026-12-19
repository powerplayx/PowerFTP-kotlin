"""Generate the comparison charts from results/combined.json using Pillow."""

from __future__ import annotations

import json
import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RESULTS = ROOT / "results"
CHARTS = ROOT / "report" / "charts"

COLORS = {
    "powerftp": "#2563EB",
    "filemanager": "#F59E0B",
    "text": "#111827",
    "muted": "#6B7280",
    "grid": "#E5E7EB",
    "axis": "#9CA3AF",
    "bg": "#FFFFFF",
    "panel": "#F9FAFB",
}

FONT_DIR = Path(r"C:\Windows\Fonts")


def font(name: str, size: int):
    candidates = {
        "bold": ["segoeuib.ttf", "arialbd.ttf", "DejaVuSans-Bold.ttf"],
        "semibold": ["seguisb.ttf", "segoeuib.ttf", "arialbd.ttf", "DejaVuSans-Bold.ttf"],
        "regular": ["segoeui.ttf", "arial.ttf", "DejaVuSans.ttf"],
    }[name]
    for candidate in candidates:
        path = FONT_DIR / candidate
        if path.is_file():
            return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


def duration_text(ms: float) -> str:
    if ms < 1000:
        return f"{ms:.0f} ms"
    if ms < 60_000:
        return f"{ms / 1000:.2f} s"
    minutes = int(ms // 60_000)
    seconds = (ms % 60_000) / 1000
    return f"{minutes}m {seconds:04.1f}s"


def tick_text(seconds: float) -> str:
    if seconds < 1:
        return f"{seconds * 1000:g} ms"
    if seconds < 1000:
        return f"{seconds:g} s"
    return f"{seconds:,.0f} s"


def text_width(draw: ImageDraw.ImageDraw, text: str, font_obj) -> float:
    return draw.textlength(text, font=font_obj)


def render_step_times(combined: dict):
    steps = combined["steps"]
    runs = combined["runs"]
    left, right, top, bottom = 470, 250, 205, 95
    width, height = 1800, 1180
    image = Image.new("RGB", (width, height), COLORS["bg"])
    draw = ImageDraw.Draw(image)
    title_font = font("bold", 46)
    subtitle_font = font("regular", 24)
    label_font = font("semibold", 28)
    small_font = font("regular", 21)
    value_font = font("semibold", 23)
    legend_font = font("semibold", 25)
    tick_font = font("regular", 20)

    draw.text((left, 42), "PowerFTP kolin vs File manager + — per-step time", fill=COLORS["text"], font=title_font)
    draw.text(
        (left, 148),
        f"{combined['device']['summary']} · lower is better · log time axis",
        fill=COLORS["muted"],
        font=subtitle_font,
    )

    numeric_values = [
        run["stepMs"][str(step["number"])]
        for run in runs
        for step in steps
        if run["stepMs"].get(str(step["number"])) is not None
    ]
    min_exp = -3
    max_seconds = max(numeric_values) / 1000.0
    max_exp = max(min_exp + 1, math.ceil(math.log10(max_seconds)))
    plot_left = left
    plot_right = width - right
    plot_top = top + 65
    plot_bottom = height - bottom
    plot_width = plot_right - plot_left

    def xpos(seconds: float) -> float:
        value = max(seconds, 10 ** min_exp)
        return plot_left + (math.log10(value) - min_exp) / (max_exp - min_exp) * plot_width

    draw.rounded_rectangle(
        (plot_left - 16, plot_top - 20, plot_right + 16, plot_bottom + 14),
        radius=18,
        fill=COLORS["panel"],
    )
    for exponent in range(min_exp, max_exp + 1):
        seconds = 10.0 ** exponent
        x = xpos(seconds)
        draw.line((x, plot_top - 8, x, plot_bottom), fill=COLORS["grid"], width=2)
        label = tick_text(seconds)
        tw = text_width(draw, label, tick_font)
        draw.text((x - tw / 2, plot_bottom + 18), label, fill=COLORS["muted"], font=tick_font)

    # Legend
    legend_x = left
    legend_y = 96
    for index, run in enumerate(runs):
        color = COLORS[run["key"]]
        x = legend_x + index * 205
        draw.rounded_rectangle((x, legend_y, x + 26, legend_y + 26), radius=6, fill=color)
        draw.text((x + 36, legend_y - 1), run["short"], fill=COLORS["text"], font=legend_font)

    row_height = (plot_bottom - plot_top) / len(steps)
    bar_height = 25
    inner_gap = 7
    for row, step in enumerate(steps):
        center_y = plot_top + row_height * (row + 0.5)
        group_height = bar_height * 2 + inner_gap
        first_y = center_y - group_height / 2
        label = f"{step['number']}. {step['name']}"
        label_y = center_y - 17
        draw.text((left - 24 - text_width(draw, label, label_font), label_y), label, fill=COLORS["text"], font=label_font)
        for run_index, run in enumerate(runs):
            value = run["stepMs"].get(str(step["number"]))
            status = run["stepStatus"].get(str(step["number"]), "N/A")
            y = first_y + run_index * (bar_height + inner_gap)
            color = COLORS[run["key"]]
            if value is None:
                note = "not supported" if status == "N/A" else status
                draw.text((plot_left + 14, y - 2), f"{run['short']}: {note}", fill=COLORS["muted"], font=small_font)
                continue
            x1 = xpos(max(value / 1000.0, 0.0001))
            start_x = xpos(10 ** min_exp)
            bar_end = max(x1, start_x + 3)
            draw.rounded_rectangle((start_x, y, bar_end, y + bar_height), radius=6, fill=color)
            value_label = duration_text(value)
            draw.text((bar_end + 10, y - 1), value_label, fill=COLORS["text"], font=value_font)

    draw.text(
        (left, height - 40),
        "PowerFTP times are measured inside the app; File manager + times are measured from the final confirming tap to verified completion.",
        fill=COLORS["muted"],
        font=small_font,
    )
    target = CHARTS / "step-times-log.png"
    image.save(target, "PNG")
    return target


def render_transfer_rates(combined: dict):
    runs = combined["runs"]
    width, height = 1700, 1000
    image = Image.new("RGB", (width, height), COLORS["bg"])
    draw = ImageDraw.Draw(image)
    title_font = font("bold", 46)
    subtitle_font = font("regular", 24)
    label_font = font("semibold", 28)
    value_font = font("bold", 28)
    union_font = font("regular", 22)
    legend_font = font("semibold", 25)
    tick_font = font("regular", 20)
    axis_font = font("regular", 21)

    left, right, top, bottom = 150, 95, 215, 125
    plot_left, plot_right = left, width - right
    plot_top, plot_bottom = top, height - bottom
    draw.text((left, 42), "Transfer rate — download and upload", fill=COLORS["text"], font=title_font)
    draw.text(
        (left, 108),
        f"{combined['device']['summary']} · same {combined['dataset']['mib']:.2f} MiB in each direction · higher is better",
        fill=COLORS["muted"],
        font=subtitle_font,
    )
    legend_x = width - 560
    legend_y = 160
    for index, run in enumerate(runs):
        x = legend_x + index * 240
        draw.rounded_rectangle((x, legend_y, x + 26, legend_y + 26), radius=6, fill=COLORS[run["key"]])
        draw.text((x + 36, legend_y - 1), run["short"], fill=COLORS["text"], font=legend_font)

    groups = [
        ("Download", [run["downloadMiBPerSec"] for run in runs]),
        ("Upload", [run["uploadMiBPerSec"] for run in runs]),
    ]
    max_rate = max(max(values) for _, values in groups)
    tick_step = max(0.25, math.ceil((max_rate * 1.18) / 4 * 4) / 4)
    y_max = tick_step * 4
    if y_max < max_rate * 1.12:
        y_max += tick_step
        tick_step = y_max / 4

    def ypos(value: float) -> float:
        return plot_bottom - value / y_max * (plot_bottom - plot_top)

    draw.rounded_rectangle(
        (plot_left - 14, plot_top - 18, plot_right + 14, plot_bottom + 14),
        radius=18,
        fill=COLORS["panel"],
    )
    tick = 0.0
    while tick <= y_max + 1e-9:
        y = ypos(tick)
        draw.line((plot_left, y, plot_right, y), fill=COLORS["grid"], width=2)
        label = f"{tick:g}" if abs(tick - round(tick)) > 1e-9 else f"{tick:.0f}"
        draw.text((plot_left - 22 - text_width(draw, label, tick_font), y - 12), label, fill=COLORS["muted"], font=tick_font)
        tick += tick_step
    draw.text((plot_left - 100, plot_top - 44), "MiB/s", fill=COLORS["muted"], font=axis_font)

    available = plot_right - plot_left
    group_width = available / len(groups)
    bar_width = 150
    pair_width = bar_width * len(runs) + 34
    for group_index, (group_label, values) in enumerate(groups):
        center = plot_left + group_width * (group_index + 0.5)
        first_x = center - pair_width / 2
        for run_index, value in enumerate(values):
            x = first_x + run_index * (bar_width + 34)
            y = ypos(value)
            draw.rounded_rectangle((x, y, x + bar_width, plot_bottom), radius=12, fill=COLORS[runs[run_index]["key"]])
            label = f"{value:.2f}"
            draw.text((x + (bar_width - text_width(draw, label, value_font)) / 2, y - 43), label, fill=COLORS["text"], font=value_font)
        label = group_label
        draw.text(
            (center - text_width(draw, label, label_font) / 2, plot_bottom + 28),
            label,
            fill=COLORS["text"],
            font=label_font,
        )
    draw.text(
        (left, height - 42),
        f"Dataset: {combined['dataset']['files']:,} files and {combined['dataset']['folders']} folders ({combined['dataset']['mib']:.2f} MiB) transferred in each direction.",
        fill=COLORS["muted"],
        font=union_font,
    )
    target = CHARTS / "transfer-rates.png"
    image.save(target, "PNG")
    return target


def main():
    CHARTS.mkdir(parents=True, exist_ok=True)
    combined = json.loads((RESULTS / "combined.json").read_text(encoding="utf-8"))
    print(render_step_times(combined))
    print(render_transfer_rates(combined))
    print(render_five_step_total(combined))


def render_five_step_total(combined: dict):
    runs = combined["runs"]
    width, height = 1700, 720
    image = Image.new("RGB", (width, height), COLORS["bg"])
    draw = ImageDraw.Draw(image)
    title_font = font("bold", 46)
    subtitle_font = font("regular", 24)
    label_font = font("semibold", 29)
    value_font = font("bold", 34)
    note_font = font("regular", 21)
    callout_font = font("bold", 30)
    draw.text(
        (90, 42),
        "Like-for-like total — five steps both apps support",
        fill=COLORS["text"],
        font=title_font,
    )
    draw.text(
        (90, 108),
        f"{combined['device']['summary']} · excludes step 5 (Set remote permissions)",
        fill=COLORS["muted"],
        font=subtitle_font,
    )
    totals = [(run, run["fiveStepTotalMs"]) for run in runs]
    maximum = max(total for _run, total in totals)
    left, right = 360, width - 290
    first_y, row_gap = 235, 135
    bar_height = 70
    for index, (run, total) in enumerate(totals):
        y = first_y + index * row_gap
        label = run["short"]
        draw.text((90, y + 12), label, fill=COLORS["text"], font=label_font)
        bar_width = (right - left) * total / maximum
        draw.rounded_rectangle((left, y, right, y + bar_height), radius=14, fill=COLORS["panel"])
        draw.rounded_rectangle((left, y, left + bar_width, y + bar_height), radius=14, fill=COLORS[run["key"]])
        value = f"{int(total // 60_000)}m {(total % 60_000) / 1000:04.1f}s"
        draw.text((left + bar_width + 16, y + 8), value, fill=COLORS["text"], font=value_font)
    delta = totals[1][1] - totals[0][1]
    pct = delta / totals[0][1] * 100
    callout = f"PowerFTP kolin is {int(abs(delta) // 60_000)}m {abs(delta) % 60_000 / 1000:04.1f}s ({abs(pct):.1f}%) faster"
    draw.text((90, height - 105), callout, fill=COLORS["powerftp"], font=callout_font)
    draw.text(
        (90, height - 58),
        "Steps included: create folder, download, upload, delete local folder, delete remote folder.",
        fill=COLORS["muted"],
        font=note_font,
    )
    target = CHARTS / "five-step-total.png"
    image.save(target, "PNG")
    return target


if __name__ == "__main__":
    main()
