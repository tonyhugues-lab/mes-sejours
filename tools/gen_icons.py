"""Generate launcher icons for Mes Sejours (suitcase motif).

Run with a Python that has PIL, e.g.:
    D:\\IA\\ComfyUI\\venv\\Scripts\\python.exe gen_icons.py <res_dir>
"""
import os
import sys

from PIL import Image, ImageDraw

BG = (0, 121, 107)  # #00796B teal
FILL = (255, 255, 255, 255)


def draw(d, px, fill):
    s = px / 108.0 * 2.0
    cx, cy = px / 2.0, px / 2.0
    # poignée (barre + 2 montants)
    d.rectangle([cx - 11 * s, cy - 20 * s, cx + 11 * s, cy - 16 * s], fill=fill)
    d.rectangle([cx - 11 * s, cy - 16 * s, cx - 7 * s, cy - 6 * s], fill=fill)
    d.rectangle([cx + 7 * s, cy - 16 * s, cx + 11 * s, cy - 6 * s], fill=fill)
    # corps de la valise
    d.rounded_rectangle([cx - 24 * s, cy - 8 * s, cx + 24 * s, cy + 20 * s], radius=4 * s, fill=fill)
    # sangle (couleur du fond)
    d.rectangle([cx - 24 * s, cy + 2 * s, cx + 24 * s, cy + 6 * s], fill=BG + (255,))


def main():
    if len(sys.argv) < 2:
        sys.exit("usage: gen_icons.py <res_dir>")
    res = sys.argv[1]
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for dens, px in sizes.items():
        img = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        d.ellipse([0, 0, px - 1, px - 1], fill=BG + (255,))
        draw(d, px, FILL)
        out = os.path.join(res, "mipmap-%s" % dens)
        os.makedirs(out, exist_ok=True)
        img.save(os.path.join(out, "ic_launcher.png"))
        img.save(os.path.join(out, "ic_launcher_round.png"))
        print("ok", dens, px)


if __name__ == "__main__":
    main()