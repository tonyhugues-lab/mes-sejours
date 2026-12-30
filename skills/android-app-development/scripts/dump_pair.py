"""Appaire un libellé de bouton à une card dans un dump uiautomator (RecyclerView).

Usage: python dump_pair.py <dump.xml> <prefixe-du-titre-de-card> <texte-du-bouton> [center]

Imprime le centre "x y" du premier nœud portant <texte-du-bouton> qui suit, dans
l'ordre du document, le nœud dont le texte commence par <prefixe-du-titre-de-card>
(les libellés de boutons étant répétés une fois par card, la première correspondance
brute n'est pas la bonne). Avec le 4e argument `center`, imprime à la place le
centre du nœud titre lui-même — utile au loop de centrage viewport avant de taper
un bouton proche du bord inférieur (zone FAB).
"""
import re
import sys
import xml.etree.ElementTree as ET


def centre(n):
    m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', n.get('bounds') or '')
    if not m:
        return None
    x1, y1, x2, y2 = map(int, m.groups())
    return f'{(x1 + x2) // 2} {(y1 + y2) // 2}'


path, prefix, button = sys.argv[1], sys.argv[2], sys.argv[3]
mode = sys.argv[4] if len(sys.argv) > 4 else 'button'
root = ET.parse(path).getroot()
vu = False
for n in root.iter('node'):
    t = (n.get('text') or '').strip()
    if t.startswith(prefix):
        if mode == 'center':
            c = centre(n)
            if c:
                print(c)
                break
            continue
        vu = True
        continue
    if vu and mode != 'center' and t == button:
        c = centre(n)
        if c:
            print(c)
            break
