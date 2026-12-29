"""Compose the brand-site concept image from two real extension E2E captures.

The legacy POS shown is the local fixture; the side panel is the real extension
UI captured in demo-safe form (no live store totals or account name).
"""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter


ROOT = Path(__file__).resolve().parent.parent
EVIDENCE = ROOT.parent / "deliverables" / "2026-12-26-legacy-pos-assistant-extension" / "evidence"
OUT = EVIDENCE / "legacy-pos-with-orithos-assistant.png"


def main() -> None:
    base = Image.open(EVIDENCE / "preview-legacy-pos-1440.png").convert("RGBA")
    panel = Image.open(EVIDENCE / "preview-panel-home-420.png").convert("RGBA")
    assert base.size == (1440, 900), base.size
    assert panel.size == (420, 900), panel.size

    # Soft contact shadow to make the 420px assistant panel read as a real side
    # panel sitting beside the legacy POS, not as a pasted screenshot.
    shadow = Image.new("RGBA", (90, base.height), (15, 23, 42, 0))
    draw = ImageDraw.Draw(shadow)
    for x in range(shadow.width):
        alpha = int(0.0032 * x * x)
        draw.line((x, 0, x, base.height), fill=(15, 23, 42, min(alpha, 36)))
    shadow = shadow.filter(ImageFilter.GaussianBlur(9))
    base.alpha_composite(shadow, (1020 - shadow.width + 22, 0))
    base.alpha_composite(panel, (1020, 0))

    OUT.parent.mkdir(parents=True, exist_ok=True)
    base.convert("RGB").save(OUT, "PNG", optimize=True)
    print(f"Wrote {OUT} ({OUT.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
