#!/usr/bin/env python3
"""Liste, pour chaque ODT d'un dossier de carnet de voyage, les dates et
marqueurs de jour présents dans content.xml — pour répondre à « est-ce que
tel ODT porte une date ? » et repérer les résidus de gabarit.

Usage: python scan_odt_dates.py <dossier> [filtre-sous-chaine-nom-fichier]
Sortie par fichier : dates JJ/MM/AAAA (ancres possibles), dates en toutes
lettres (résidus de gabarit : à NE PAS utiliser comme ancre), marqueurs
« Jour n »/« JOUR n ».
"""
import html
import pathlib
import re
import sys
import zipfile

MOIS = r"(janvier|f[eé]vrier|mars|avril|mai|juin|juillet|ao[uû]t|septembre|octobre|novembre|d[eé]cembre)"


def texte_odt(path):
    with zipfile.ZipFile(path) as z:
        xml = z.read("content.xml").decode("utf-8", "replace")
    return html.unescape(re.sub(r"<[^>]+>", " ", xml))


def main():
    dossier = pathlib.Path(sys.argv[1])
    filtre = sys.argv[2].lower() if len(sys.argv) > 2 else ""
    for p in sorted(dossier.glob("*.odt")):
        if filtre and filtre not in p.name.lower():
            continue
        t = texte_odt(p)
        nums = sorted(set(re.findall(r"\d{1,2}[/.]\d{1,2}[/.]\d{2,4}", t)))
        lettres = sorted(set(re.findall(rf"\d{{1,2}}\s+{MOIS}\s+\d{{4}}", t, re.I)))
        jours = sorted(set(re.findall(r"[Jj]our\s*\d+", t)))
        print(f"{p.name}:")
        print(f"  dates JJ/MM/AAAA (ancres possibles) : {nums or '-'}")
        print(f"  dates en toutes lettres (gabarit ?) : {lettres or '-'}")
        print(f"  marqueurs Jour n : {jours or '-'}")


if __name__ == "__main__":
    main()
