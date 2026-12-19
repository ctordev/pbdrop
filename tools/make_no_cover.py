#!/usr/bin/env python3
"""Generates the placeholder cover art served for books without a cover.

The e-reader library shows default cover art for books that carry none;
PB Drop does the same via assets/no_cover.png so listing pages render
uniformly without JavaScript.
"""
from pathlib import Path

from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/no_cover.png"

W, H = 240, 360
BG = (236, 239, 241, 255)     # grey 50
CARD = (176, 190, 197, 255)   # grey 400, card outline
GLYPH = (120, 144, 156, 255)  # grey 600, book drawing

img = Image.new("RGBA", (W, H), BG)
draw = ImageDraw.Draw(img)
draw.rounded_rectangle([8, 8, W - 9, H - 9], radius=16, outline=CARD, width=4)

# A simple closed book: cover outline plus a spine line.
bx0, by0, bx1, by1 = 70, 110, 170, 250
draw.rounded_rectangle([bx0, by0, bx1, by1], radius=6, outline=GLYPH, width=6)
draw.line([bx0 + 16, by0 + 8, bx0 + 16, by1 - 8], fill=GLYPH, width=6)

OUT.parent.mkdir(parents=True, exist_ok=True)
img.save(OUT)
print(f"placeholder cover written to {OUT}")