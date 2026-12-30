#!/usr/bin/env python3
"""Mesure le centrage d'un glyphe dessiné dans le disque de son icône, sur une capture.

Usage: measure_glyph_centering.py <png> <x0> <y0> <x1> <y1> [icon_hex] [glyph_hex]

  png       capture d'écran (screencap) contenant le marqueur/icône
  x0 y0 x1 y1  boîte englobante de la zone du marqueur (pixels de la capture)
  icon_hex  couleur du disque icône sans '#' (défaut 00796B = teal de l'app)
  glyph_hex couleur du glyphe sans '#' (défaut FFFFFF)

Imprime centre/rayon du disque (bbox du masque icône), bbox du glyphe (masque
couleur glyphe à l'intérieur du disque) et l'écart du centre du glyphe par
rapport au centre du disque en pixels (+ = sous/droite). Itérer la constante
de dessin jusqu'à écart 0,0 px : la vision lit mal les petits glyphes, le bbox
des masques de couleur est l'oracle.

Limites : le masque icône peut capter des couleurs de la carte proches de la
couleur icône — resserrer la boîte si le rayon semble trop grand ; la bbox du
disque = diamètre, suffisant pour un centrage.
"""
import sys

import numpy as np
from PIL import Image


def parse_hex(h: str):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def main() -> None:
    if len(sys.argv) < 6:
        print(__doc__)
        sys.exit(1)
    png = sys.argv[1]
    x0, y0, x1, y1 = (int(v) for v in sys.argv[2:6])
    icon = parse_hex(sys.argv[6] if len(sys.argv) > 6 else '00796B')
    glyph = parse_hex(sys.argv[7] if len(sys.argv) > 7 else 'FFFFFF')
    im = np.array(Image.open(png).convert('RGB')).astype(int)
    reg = im[y0:y1, x0:x1]
    tol = 40
    mask_icon = (
        (abs(reg[:, :, 0] - icon[0]) < tol)
        & (abs(reg[:, :, 1] - icon[1]) < tol)
        & (abs(reg[:, :, 2] - icon[2]) < tol)
    )
    ys, xs = np.where(mask_icon)
    if not len(ys):
        print('couleur icône introuvable dans la région — resserrer la boîte / couleur')
        return
    cy, cx = (ys.min() + ys.max()) / 2, (xs.min() + xs.max()) / 2
    r = (ys.max() - ys.min()) / 2
    yy, xx = np.mgrid[0:reg.shape[0], 0:reg.shape[1]]
    inside = ((yy - cy) ** 2 + (xx - cx) ** 2) <= (r - 2) ** 2
    mask_glyph = (
        (abs(reg[:, :, 0] - glyph[0]) < 25)
        & (abs(reg[:, :, 1] - glyph[1]) < 25)
        & (abs(reg[:, :, 2] - glyph[2]) < 25)
        & inside
    )
    ys2, xs2 = np.where(mask_glyph)
    if not len(ys2):
        print('couleur glyphe introuvable à l\'intérieur du disque')
        return
    print('disque c=(%.1f, %.1f) r=%.1f' % (cy, cx, r))
    print('glyphe bbox y %d..%d x %d..%d' % (ys2.min(), ys2.max(), xs2.min(), xs2.max()))
    print('écart y %+.1f px, x %+.1f px' % (
        (ys2.min() + ys2.max()) / 2 - cy, (xs2.min() + xs2.max()) / 2 - cx))


if __name__ == '__main__':
    main()
