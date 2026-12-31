"""Generate the 2026-12-31 real-server POS folder download charts with Pillow."""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
CHARTS = ROOT / "report" / "charts"

COLORS = {
    "powerftp": "#2563EB",
    "filemanager": "#F59E0B",
    "text": "#111827",
    "muted": "#6B7280",
    "grid": "#E5E7EB",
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


def width_of(draw: ImageDraw.ImageDraw, text: str, font_obj) -> float:
    return draw.textlength(text, font=font_obj)


def render_time_chart():
    width, height = 1700, 800
    image = Image.new("RGB", (width, height), COLORS["bg"])
    draw = ImageDraw.Draw(image)
    title_font = font("bold", 46)
    subtitle_font = font("regular", 24)
    label_font = font("semibold", 28)
    value_font = font("bold", 34)
    callout_font = font("bold", 30)
    note_font = font("regular", 21)

    draw.text((90, 42), "POS folder download time — lower is better", fill=COLORS["text"], font=title_font)
    draw.text(
        (90, 108),
        "HONOR X7 (JMS-L09) · Android 15 / API 35 · easy2ticket.com FTP · 16,088 files / 1,521,575,936 bytes",
        fill=COLORS["muted"],
        font=subtitle_font,
    )

    rows = [
        ("PowerFTP Kotlin 1.35", 1218.007, "20m 18.0s", COLORS["powerftp"]),
        ("File Manager+ 3.8.5", 2290.636, "38m 10.6s", COLORS["filemanager"]),
    ]
    maximum = max(seconds for _, seconds, _, _ in rows)
    left, right = 430, width - 330
    first_y, row_gap, bar_height = 220, 135, 70
    for index, (label, seconds, value_text, color) in enumerate(rows):
        y = first_y + index * row_gap
        draw.text((90, y + 12), label, fill=COLORS["text"], font=label_font)
        draw.rounded_rectangle((left, y, right, y + bar_height), radius=14, fill=COLORS["panel"])
        bar_width = (right - left) * seconds / maximum
        draw.rounded_rectangle((left, y, left + bar_width, y + bar_height), radius=14, fill=color)
        draw.text((left + bar_width + 16, y + 8), value_text, fill=COLORS["text"], font=value_font)

    draw.text(
        (90, height - 160),
        "PowerFTP Kotlin is 17m 52.6s (46.8%) faster · 1.88× throughput",
        fill=COLORS["powerftp"],
        font=callout_font,
    )
    draw.text(
        (90, height - 100),
        "Single sequential runs · same device, network and server · both include folder enumeration/counting",
        fill=COLORS["muted"],
        font=note_font,
    )
    draw.text(
        (90, height - 55),
        "Source: /domains/cnn-distribution.com/public_html/pos",
        fill=COLORS["muted"],
        font=note_font,
    )
    target = CHARTS / "pos-download-time.png"
    image.save(target, "PNG")
    return target


def draw_rate_panel(draw, panel_left, panel_right, panel_title, values, y_max, tick_step, value_format):
    plot_left, plot_right = panel_left + 60, panel_right
    plot_top, plot_bottom = 320, 850
    title_font = font("semibold", 28)
    tick_font = font("regular", 20)
    value_font = font("bold", 30)

    draw.text((panel_left, 245), panel_title, fill=COLORS["text"], font=title_font)
    draw.rounded_rectangle(
        (plot_left - 14, plot_top - 18, plot_right + 14, plot_bottom + 14),
        radius=18,
        fill=COLORS["panel"],
    )
    tick = 0.0
    while tick <= y_max + 1e-9:
        y = plot_bottom - tick / y_max * (plot_bottom - plot_top)
        draw.line((plot_left, y, plot_right, y), fill=COLORS["grid"], width=2)
        label = f"{tick:.2f}".rstrip("0").rstrip(".") if tick_step < 1 else f"{tick:.0f}"
        draw.text(
            (plot_left - 22 - width_of(draw, label, tick_font), y - 12),
            label,
            fill=COLORS["muted"],
            font=tick_font,
        )
        tick += tick_step

    bar_width, gap = 130, 30
    pair_width = bar_width * 2 + gap
    available = plot_right - plot_left
    first_x = plot_left + (available - pair_width) / 2
    for index, (value, color) in enumerate(values):
        x = first_x + index * (bar_width + gap)
        y = plot_bottom - value / y_max * (plot_bottom - plot_top)
        draw.rounded_rectangle((x, y, x + bar_width, plot_bottom), radius=12, fill=color)
        label = value_format % value
        draw.text((x + (bar_width - width_of(draw, label, value_font)) / 2, y - 42), label, fill=COLORS["text"], font=value_font)


def render_rate_chart():
    width, height = 1700, 1000
    image = Image.new("RGB", (width, height), COLORS["bg"])
    draw = ImageDraw.Draw(image)
    title_font = font("bold", 46)
    subtitle_font = font("regular", 24)
    legend_font = font("semibold", 24)
    callout_font = font("bold", 28)
    note_font = font("regular", 21)

    draw.text((90, 42), "POS download rate — higher is better", fill=COLORS["text"], font=title_font)
    draw.text(
        (90, 108),
        "HONOR X7 (JMS-L09) · Android 15 / API 35 · easy2ticket.com FTP · same 16,088 files / 1,451.0 MiB in each run",
        fill=COLORS["muted"],
        font=subtitle_font,
    )

    legend = [("PowerFTP Kotlin 1.35", COLORS["powerftp"]), ("File Manager+ 3.8.5", COLORS["filemanager"])]
    legend_x, legend_y = 980, 160
    for index, (label, color) in enumerate(legend):
        x = legend_x + index * 320
        draw.rounded_rectangle((x, legend_y, x + 26, legend_y + 26), radius=6, fill=color)
        draw.text((x + 36, legend_y - 1), label, fill=COLORS["text"], font=legend_font)

    draw_rate_panel(
        draw, 90, 810, "Throughput (MiB/s)",
        [(1.191, COLORS["powerftp"]), (0.633, COLORS["filemanager"])],
        y_max=1.4, tick_step=0.35, value_format="%.3f",
    )
    draw_rate_panel(
        draw, 900, 1620, "Files per second",
        [(13.21, COLORS["powerftp"]), (7.02, COLORS["filemanager"])],
        y_max=16, tick_step=4, value_format="%.2f",
    )

    draw.text(
        (90, height - 100),
        "PowerFTP Kotlin 1.35: 1.88× throughput · 46.8% less total time · 17m 52.6s saved",
        fill=COLORS["powerftp"],
        font=callout_font,
    )
    draw.text(
        (90, height - 50),
        "Single sequential runs · same device, network and server · both include folder enumeration/counting",
        fill=COLORS["muted"],
        font=note_font,
    )
    target = CHARTS / "pos-download-rate.png"
    image.save(target, "PNG")
    return target


def main():
    CHARTS.mkdir(parents=True, exist_ok=True)
    print(render_time_chart())
    print(render_rate_chart())


if __name__ == "__main__":
    main()
