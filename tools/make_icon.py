#!/usr/bin/env python3
"""Regenerate PB Drop launcher and notification icons.

Design: an open book radiating Wi-Fi arcs — books served over a local
network. Launcher icons are drawn on a brand-yellow rounded square with a
dark glyph; the notification icon is a plain white silhouette for the
status bar.

Usage (from the repository root):
    python3 tools/make_icon.py
"""
import os

from PIL import Image, ImageDraw

RES_DIR = os.path.join(
    os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res"
)

BG = (255, 196, 0, 255)   # brand yellow (amber A400)
FG = (32, 26, 0, 255)     # near-black brown for contrast on yellow
NOTIFY_FG = (255, 255, 255, 255)  # status-bar silhouette must be light

DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

CANVAS = 1024


def draw_glyph(draw: ImageDraw.ImageDraw, color) -> None:
    """Open book (two pages tilted toward the spine) plus Wi-Fi arcs."""
    draw.polygon([(498, 512), (252, 462), (252, 732), (498, 782)], fill=color)
    draw.polygon([(526, 512), (772, 462), (772, 732), (526, 782)], fill=color)
    cx, cy = 512, 408
    draw.ellipse([cx - 26, cy - 26, cx + 26, cy + 26], fill=color)
    for radius in (100, 172, 244):
        draw.arc(
            [cx - radius, cy - radius, cx + radius, cy + radius],
            start=215,
            end=325,
            fill=color,
            width=36,
        )


def make_launcher() -> Image.Image:
    img = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    draw.rounded_rectangle([0, 0, CANVAS - 1, CANVAS - 1], radius=140, fill=BG)
    draw_glyph(draw, FG)
    return img


def make_notify_icon(size: int = 96) -> Image.Image:
    glyph = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    draw_glyph(ImageDraw.Draw(glyph), NOTIFY_FG)
    cropped = glyph.crop(glyph.getbbox())

    margin = int(size * 0.08)
    inner = size - 2 * margin
    ratio = min(inner / cropped.width, inner / cropped.height)
    new_size = (max(1, int(cropped.width * ratio)), max(1, int(cropped.height * ratio)))
    resized = cropped.resize(new_size, Image.LANCZOS)

    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    offset = ((size - resized.width) // 2, (size - resized.height) // 2)
    img.paste(resized, offset, resized)
    return img


def main() -> None:
    launcher = make_launcher()
    for density, size in DENSITIES.items():
        out_dir = os.path.join(RES_DIR, f"mipmap-{density}")
        os.makedirs(out_dir, exist_ok=True)
        launcher.resize((size, size), Image.LANCZOS).save(
            os.path.join(out_dir, "ic_launcher.png")
        )

    notify_dir = os.path.join(RES_DIR, "drawable-nodpi")
    os.makedirs(notify_dir, exist_ok=True)
    make_notify_icon().save(os.path.join(notify_dir, "ic_stat_notify.png"))

    print(f"icons written to {os.path.normpath(RES_DIR)}")


if __name__ == "__main__":
    main()