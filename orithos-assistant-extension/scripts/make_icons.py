"""Generate the Orithos ring toolbar icons from the brand mark."""

from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "extension" / "icons"
ORANGE = (240, 90, 23, 255)


def make_icon(size: int) -> Image.Image:
    scale = 6
    big = size * scale
    image = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    margin = max(1.2 * scale, size * scale * 0.09)
    stroke = max(2.0 * scale, size * scale * 0.145)
    draw.ellipse(
        (margin, margin, big - margin, big - margin),
        outline=ORANGE,
        width=round(stroke),
    )
    return image.resize((size, size), Image.Resampling.LANCZOS)


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for size in (16, 32, 48, 128):
        make_icon(size).save(OUT / f"icon{size}.png", "PNG", optimize=True)
    print(f"Wrote icons to {OUT}")


if __name__ == "__main__":
    main()
