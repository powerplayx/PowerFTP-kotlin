"""Generates PowerFTP mobile launcher icons and the Android TV banner.

Run from the project root:
    python tools/generate_icons.py
"""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"

TEAL_LIGHT = (45, 212, 191)
TEAL_DARK = (15, 157, 138)
NAVY_TOP = (7, 15, 27)
NAVY_BOTTOM = (12, 24, 42)
WHITE = (255, 255, 255)


def gradient(size, top, bottom):
    image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    pixels = image.load()
    for y in range(size):
        t = y / max(1, size - 1)
        color = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)) + (255,)
        for x in range(size):
            pixels[x, y] = color
    return image


def draw_arrows(draw, size, inset=0.0):
    white = WHITE + (255,)
    left = 0.36 * size
    draw.polygon(
        [
            (left, 0.24 * size),
            (left - 0.115 * size, 0.41 * size),
            (left + 0.115 * size, 0.41 * size),
        ],
        fill=white,
    )
    draw.rectangle(
        [left - 0.043 * size, 0.41 * size, left + 0.043 * size, 0.75 * size],
        fill=white,
    )
    right = 0.64 * size
    draw.rectangle(
        [right - 0.043 * size, 0.25 * size, right + 0.043 * size, 0.59 * size],
        fill=white,
    )
    draw.polygon(
        [
            (right - 0.115 * size, 0.59 * size),
            (right + 0.115 * size, 0.59 * size),
            (right, 0.76 * size),
        ],
        fill=white,
    )


def make_round_icon(size):
    image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    background = gradient(size, TEAL_LIGHT, TEAL_DARK)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, size - 1, size - 1], fill=255)
    image.paste(background, (0, 0), mask)
    draw = ImageDraw.Draw(image)
    draw_arrows(draw, size)
    return image


def make_square_icon(size):
    image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    background = gradient(size, TEAL_LIGHT, TEAL_DARK)
    mask = Image.new("L", (size, size), 0)
    radius = int(size * 0.22)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=255)
    image.paste(background, (0, 0), mask)
    draw = ImageDraw.Draw(image)
    draw_arrows(draw, size)
    return image


def font(name, size):
    candidates = [
        Path(r"C:\Windows\Fonts") / name,
        Path("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"),
        Path("/System/Library/Fonts/Supplemental/Arial Bold.ttf"),
    ]
    for path in candidates:
        if path.is_file():
            return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


def make_banner():
    width, height = 320, 180
    image = gradient(width, NAVY_TOP, NAVY_BOTTOM).resize((width, height))
    # Subtle accent band along the right edge.
    draw = ImageDraw.Draw(image)
    for x in range(width - 14, width):
        alpha = (x - (width - 14)) / 14
        color = tuple(int(NAVY_BOTTOM[i] + (TEAL_DARK[i] - NAVY_BOTTOM[i]) * alpha) for i in range(3)) + (255,)
        draw.line([(x, 0), (x, height)], fill=color)

    logo_size = 84
    logo = make_square_icon(logo_size)
    image.alpha_composite(logo, (34, 48))

    title_font = font("segoeuib.ttf", 34)
    subtitle_font = font("segoeui.ttf", 21)
    draw.text((134, 43), "PowerFTP", font=title_font, fill=WHITE + (255,))
    draw.text((136, 95), "mobile", font=subtitle_font, fill=TEAL_LIGHT + (255,))
    tag_font = font("segoeui.ttf", 13)
    draw.text((136, 126), "FTP & FTPS client · dual panes", font=tag_font, fill=(157, 176, 200, 255))
    image.convert("RGB").save(RES / "drawable-nodpi" / "tv_banner.png")


def main():
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for density, size in sizes.items():
        directory = RES / f"mipmap-{density}"
        directory.mkdir(parents=True, exist_ok=True)
        make_square_icon(size).save(directory / "ic_launcher.png")
        make_round_icon(size).save(directory / "ic_launcher_round.png")
    banner_dir = RES / "drawable-nodpi"
    banner_dir.mkdir(parents=True, exist_ok=True)
    make_banner()
    make_square_icon(432).save(banner_dir / "ic_launcher_preview.png")
    print("Generated launcher icons and TV banner.")


if __name__ == "__main__":
    main()
