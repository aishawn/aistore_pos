"""Export the store artwork as upload-ready, opaque 24-bit RGB PNGs.

Run from this directory after rendering the HTML sources with render.mjs:

    node render.mjs promo-small.html 440 280 _raw-small.png
    node render.mjs promo-marquee.html 1400 560 _raw-marquee.png
    node render.mjs screenshot-01-ask.html 1280 800 _raw-screenshot-01.png
    node render.mjs screenshot-02-reorder.html 1280 800 _raw-screenshot-02.png
    node render.mjs screenshot-03-top-sellers.html 1280 800 _raw-screenshot-03.png
    node render.mjs screenshot-04-keep-pos.html 1280 800 _raw-screenshot-04.png
    python export-assets.py
"""

from pathlib import Path
import struct

from PIL import Image


SOURCE_DIR = Path(__file__).resolve().parent
OUTPUT_DIR = SOURCE_DIR.parent

ASSETS = [
    ("_raw-small.png", "small-promo-tile-440x280.png", (440, 280)),
    ("_raw-marquee.png", "marquee-promo-tile-1400x560.png", (1400, 560)),
    ("_raw-screenshot-01.png", "screenshot-01-ask-1280x800.png", (1280, 800)),
    ("_raw-screenshot-02.png", "screenshot-02-reorder-1280x800.png", (1280, 800)),
    ("_raw-screenshot-03.png", "screenshot-03-top-sellers-1280x800.png", (1280, 800)),
    ("_raw-screenshot-04.png", "screenshot-04-keep-pos-1280x800.png", (1280, 800)),
]


def png_header(path: Path) -> tuple[int, int, int, int]:
    """Return width, height, bit depth and PNG color type from IHDR."""
    with path.open("rb") as handle:
        header = handle.read(26)
    if header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
        raise ValueError(f"{path.name}: not a PNG with an IHDR header")
    width, height = struct.unpack(">II", header[16:24])
    return width, height, header[24], header[25]


def main() -> None:
    for raw_name, final_name, expected_size in ASSETS:
        raw_path = SOURCE_DIR / raw_name
        final_path = OUTPUT_DIR / final_name

        with Image.open(raw_path) as image:
            image.load()
            if image.size != expected_size:
                raise ValueError(
                    f"{raw_name}: expected {expected_size}, got {image.size}"
                )
            if image.mode == "RGBA":
                # All designs paint a fully opaque canvas. Refuse to
                # silently discard real transparency if the design changes.
                if image.getchannel("A").getextrema() != (255, 255):
                    raise ValueError(f"{raw_name}: canvas contains transparency")
            elif image.mode != "RGB":
                raise ValueError(f"{raw_name}: unexpected mode {image.mode}")

            opaque_rgb = image.convert("RGB")
            opaque_rgb.save(final_path, format="PNG", optimize=True)

        width, height, depth, color_type = png_header(final_path)
        if (width, height, depth, color_type) != (*expected_size, 8, 2):
            raise ValueError(
                f"{final_name}: expected 8-bit truecolor PNG (type 2), got "
                f"{width}x{height} depth={depth} type={color_type}"
            )
        with Image.open(final_path) as check:
            if check.mode != "RGB" or "transparency" in check.info:
                raise ValueError(f"{final_name}: alpha channel still present")

        print(
            f"{final_name}: {width}x{height}, 8-bit RGB truecolor, no alpha, "
            f"{final_path.stat().st_size:,} bytes"
        )


if __name__ == "__main__":
    main()
