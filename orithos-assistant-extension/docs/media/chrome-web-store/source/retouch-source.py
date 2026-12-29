"""Make the supplied real UI capture safe to use as a public demo screenshot.

This does not redraw or rearrange any UI. It only removes personal, trial and
third-party source identifiers from small text areas, redraws neutral demo
wording at the same positions, and writes an RGB copy. All application chrome,
layout, figures and product rows are the user's original capture.

Usage (from this directory):
    python retouch-source.py \
        "<path-to-owner-supplied-screenshot>.png" \
        _retouched-source.png
"""

from __future__ import annotations

import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont


HERE = Path(__file__).resolve().parent
FONTS = Path(r"C:\Windows\Fonts")


def font(name: str, size: int) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(str(FONTS / name), size)


def make_retouched(source: Path) -> Image.Image:
    rgb = np.asarray(Image.open(source).convert("RGB")).copy()
    h, w = rgb.shape[:2]
    assert (w, h) == (1917, 968), f"Unexpected source dimensions: {w}x{h}"

    # Only the pixels occupied by these identifiers are masked. Rectangles are
    # deliberately tight to the text so no controls, icons or other UI change.
    masks = [
        (1324, 22, 1404, 43),      # header: original store slug
        (1455, 22, 1509, 44),      # header: original account name
        (317, 99, 502, 121),       # main greeting with original account name
        (329, 227, 647, 246),      # trial countdown strip
        (1572, 54, 1658, 71),      # side panel: original store identifier
        (1574, 358, 1696, 374),    # side panel: original third-party data-source label
        (1685, 513, 1768, 529),    # side panel: greeting with original account name
    ]
    mask = np.zeros((h, w), dtype=np.uint8)
    for x0, y0, x1, y1 in masks:
        mask[y0:y1, x0:x1] = 255

    cleaned = cv2.inpaint(rgb, mask, 3, cv2.INPAINT_TELEA)
    img = Image.fromarray(cleaned, "RGB")
    draw = ImageDraw.Draw(img)

    ink = (32, 43, 59, 255)
    cool = (92, 105, 122, 255)

    # Header: store slug and account name.
    draw.text((1327, 23), "demo-store", font=font("seguisb.ttf", 14), fill=ink)
    draw.text((1459, 22), "Alex", font=font("segoeui.ttf", 19), fill=ink)

    # Main "Welcome back" heading: same position, weight and size.
    draw.text(
        (320, 96),
        "Welcome back, Alex",
        font=font("seguisb.ttf", 18),
        fill=ink,
    )

    # Replace the trial countdown with a truthful demo-workspace caption.
    trial_font_bold = font("seguisb.ttf", 14)
    trial_font_regular = font("segoeui.ttf", 14)
    tx, ty = 333, 226
    lead = "Demo workspace"
    draw.text((tx, ty), lead, font=trial_font_bold, fill=(154, 52, 18, 255))
    tx += draw.textlength(lead, font=trial_font_bold)
    draw.text(
        (tx, ty),
        "  ·  sample data, not a live store",
        font=trial_font_regular,
        fill=(94, 106, 122, 255),
    )

    # Side panel store chip and greeting.
    draw.text((1577, 53), "DEMO STORE", font=font("seguisb.ttf", 12), fill=ink)
    draw.text(
        (1577, 358),
        "Source: demo POS",
        font=font("segoeui.ttf", 14),
        fill=(99, 111, 128, 255),
    )

    greet = "Hello, Alex."
    greet_font = font("georgia.ttf", 14)
    greet_w = draw.textlength(greet, font=greet_font)
    greet_center = (1689 + 1764) / 2
    draw.text(
        (greet_center - greet_w / 2, 514),
        greet,
        font=greet_font,
        fill=(98, 107, 122, 255),
    )

    return img


if __name__ == "__main__":
    src = Path(sys.argv[1])
    dst = Path(sys.argv[2])
    if not dst.is_absolute():
        dst = HERE / dst
    output = make_retouched(src)
    output.save(dst, "PNG", optimize=True)
    print(f"{dst} {output.size} {output.mode}")
