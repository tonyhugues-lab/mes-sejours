"""Generate simple launcher icon PNGs (all densities) for an Android project.

Run with a Python that has PIL, e.g.:
    D:\IA\ComfyUI\venv\Scripts\python.exe gen_launcher_icons.py <res_dir> [RRGGBB]

<res_dir> is the app's res/ folder. Draws a centered paw print on a round
background; edit draw_motif() for another motif. Writes ic_launcher.png and
ic_launcher_round.png into mipmap-<density>/ for mdpi..xxxhdpi.
"""
import os
import sys

from PIL import Image, ImageDraw


def draw_motif(d, cx, cy, s, fill):
    # bouilleur + 4 orteils (paw print)
    d.ellipse([cx - 14 * s, cy - 4 * s, cx + 14 * s, cy + 17 * s], fill=fill)
    d.ellipse([cx - 22.5 * s, cy - 20 * s, cx - 9.5 * s, cy - 4 * s], fill=fill)
    d.ellipse([cx - 12.5 * s, cy - 27 * s, cx + 1.5 * s, cy - 10 * s], fill=fill)
    d.ellipse([cx + 1.5 * s, cy - 27 * s, cx + 15.5 * s, cy - 10 * s], fill=fill)
    d.ellipse([cx + 12.5 * s, cy - 20 * s, cx + 25.5 * s, cy - 4 * s], fill=fill)


def main():
    if len(sys.argv) < 2:
        sys.exit("usage: gen_launcher_icons.py <res_dir> [RRGGBB]")
    res = sys.argv[1]
    bg = (26, 26, 26)
    if len(sys.argv) > 2:
        h = sys.argv[2].lstrip("#")
        bg = tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for dens, px in sizes.items():
        img = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        d.ellipse([0, 0, px - 1, px - 1], fill=bg + (255,))
        draw_motif(d, px / 2, px / 2 + px * 0.06, px / 108 * 1.9, (255, 255, 255, 255))
        out = os.path.join(res, "mipmap-%s" % dens)
        os.makedirs(out, exist_ok=True)
        img.save(os.path.join(out, "ic_launcher.png"))
        img.save(os.path.join(out, "ic_launcher_round.png"))
        print("ok", dens, px)


if __name__ == "__main__":
    main()
