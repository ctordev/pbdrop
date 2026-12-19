#!/usr/bin/env python3
"""Generates the tile artwork used by the web library grid.

Three 2:3 tiles matching the cover aspect ratio:
  tile_folder.png  yellow folder tile (folders are easy to tell apart)
  tile_file.png    grey document tile (files without cover art)
  tile_up.png      neutral up tile (navigate to the parent folder)
"""
from pathlib import Path

from PIL import Image, ImageDraw

OUT_DIR = Path(__file__).resolve().parent.parent / "app/src/main/assets"

W, H = 240, 360

FOLDER_BG = (255, 224, 130, 255)   # amber 200
FOLDER_FG = (62, 39, 35, 255)      # brown 900
FILE_BG = (236, 239, 241, 255)     # grey 50
FILE_FG = (84, 110, 122, 255)      # blue grey 600
UP_BG = (255, 248, 225, 255)       # amber 50
UP_FG = (93, 64, 55, 255)          # brown 700


def canvas(bg):
    img = Image.new("RGBA", (W, H), bg)
    return img, ImageDraw.Draw(img)


def folder_tile():
    img, d = canvas(FOLDER_BG)
    # Tab behind the body's top-left.
    d.rounded_rectangle([52, 118, 118, 152], radius=8, fill=FOLDER_FG)
    # Folder body.
    d.rounded_rectangle([52, 140, 188, 252], radius=10, fill=FOLDER_FG)
    # Lighter front flap to suggest an open folder.
    d.rounded_rectangle([64, 168, 176, 240], radius=8, fill=FOLDER_BG)
    img.save(OUT_DIR / "tile_folder.png")


def file_tile():
    img, d = canvas(FILE_BG)
    # Page with a folded top-right corner.
    d.polygon(
        [(72, 108), (146, 108), (168, 130), (168, 252), (72, 252)],
        outline=FILE_FG,
        width=7,
    )
    d.line([(146, 108), (146, 130), (168, 130)], fill=FILE_FG, width=7)
    # Text lines.
    for y in (160, 184, 208):
        d.line([(90, y), (150, y)], fill=FILE_FG, width=6)
    img.save(OUT_DIR / "tile_file.png")


def up_tile():
    img, d = canvas(UP_BG)
    # Arrow head plus stem pointing up.
    d.polygon([(120, 116), (76, 168), (164, 168)], fill=UP_FG)
    d.rounded_rectangle([104, 160, 136, 244], radius=8, fill=UP_FG)
    img.save(OUT_DIR / "tile_up.png")


if __name__ == "__main__":
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    folder_tile()
    file_tile()
    up_tile()
    print("tile artwork written to", OUT_DIR)