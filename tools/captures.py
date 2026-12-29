#!/usr/bin/env python3
"""Suite de captures d'écran de régression — Mes Séjours.

Deux modes :
  python tools/captures.py capture   # (re)définit la baseline dans tools/captures/
  python tools/captures.py check     # compare l'état courant à la baseline ;
                                     # code retour 1 si un écran dérive.

Prérequis : émulateur `emulator-5554` lancé (AVD `sejours`) avec l'app installée.

Navigation : les activités internes ne sont pas exportées — `am start` depuis le
shell est refusé (Permission Denial). Chaque écran est donc atteint par taps
depuis l'écran liste (coordonnées connues du 1080×2340), puis l'activité
attendue est vérifiée via le focus courant : une dérive de navigation échoue
aussi le `check`.

Écrans couverts : liste, journée, édition d'étape, détail d'un trajet
enregistré, choix de lieu sur carte, dialogue « Trajet entre deux points »,
journée en plein écran. La fenêtre « choix d'itinéraire » n'est pas couverte :
son contenu dépend d'un appel réseau MOTIS réel (non déterministe).

La barre d'état (horloge) est recadrée avant comparaison ; seuil : 2 % des
pixels different par écran.
"""
import json
import os
import subprocess
import sys
import time

ADB = r"D:\IA\Android\sdk\platform-tools\adb.exe"
PKG = "com.aurel.sejours"
HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.join(HERE, "captures")
CROP_TOP = 100          # barre d'état (horloge, icônes) exclue de la comparaison
SEUIL = 0.02            # fraction de pixels différents tolérée
EMULATOR = "emulator-5554"

# Coordonnées de navigation (émulateur 1080×2340, mises à jour avec l'UI).
T_SEJOUR = (540, 1243)     # carte du séjour, écran liste
T_JOURNEE = (540, 1250)    # première journée du séjour
T_DETAIL_ETAPE = (959, 1737)   # bouton « Détail » de la première étape
T_CARTE_TRAJET = (672, 1900)   # carte « trajet enregistré » de la journée
T_CHOIX_CARTE = (540, 1504)    # « Choisir sur la carte » (édition d'étape)
T_MENU = (1024, 224)      # menu ⋮ de la journée
T_TRAJETS = (786, 246)    # entrée « Trajets entre étapes » du menu
T_PLEIN_ECRAN = (994, 832)     # bouton ⛶ de la pile de la carte journée


def shell(args, text=True, **kw):
    return subprocess.run([ADB, "-s", EMULATOR] + args, capture_output=True, text=text, **kw)


def sh(cmd):
    return shell(["shell"] + cmd).stdout.strip()


def sql(query):
    return sh(["run-as", PKG, "sqlite3", "databases/sejours.db", query])


def focus():
    return sh(["dumpsys", "window", "|", "grep", "mCurrentFocus"])


def attente(actite: str):
    """Vérifie que l'activité attendue est au premier plan."""
    for _ in range(10):
        if actite in focus():
            return True
        time.sleep(0.5)
    return False


def tap(x, y, attente_apres=1.5):
    shell(["shell", "input", "tap", str(x), str(y)])
    time.sleep(attente_apres)


def ouvrir_app():
    """(Re)part de l'écran liste : force-stop puis activité launcher exportée."""
    shell(["shell", "am", "start", "-n", f"{PKG}/.MainActivity"])
    time.sleep(3)


def vers_journee():
    """De l'écran liste : ouvre la journée du séjour de test (Japon), repéré
    par son texte plutôt que par des coordonnées figées."""
    ouvrir_app()
    tap(*(bornes_texte("Japon") or T_SEJOUR), 2)
    # Journée de test du séjour Japon (titre fixe ; repli : première journée).
    tap(*(bornes_texte("Shinagawa") or T_JOURNEE), 2.5)


def screencap_bin():
    return shell(["exec-out", "screencap", "-p"], text=False).stdout


def encode_polyline(points, precision=6):
    """Encodage Google polyline (même algorithme que Trajets.encodePolyline)."""
    factor = 10 ** precision
    out = []
    prev_lat = prev_lon = 0
    for lat, lon in points:
        la, lo = int(round(lat * factor)), int(round(lon * factor))
        for v in (la - prev_lat, lo - prev_lon):
            v = v << 1 if v >= 0 else ((-v) << 1) | 1
            chunks = []
            while v >= 0x20:
                chunks.append((v & 0x1F) | 0x20)
                v >>= 5
            chunks.append(v)
            out.extend(chr(63 + c) for c in chunks)
        prev_lat, prev_lon = la, lo
    return "".join(out)


def ui_texte():
    """Texte visible actuellement (dump uiautomator), vide en cas d'échec.
    Le dump est lu depuis l'appareil : `pull` écrirait un chemin hôte inexistant."""
    sh(["uiautomator", "dump", "/sdcard/window_dump.xml"])
    return sh(["cat", "/sdcard/window_dump.xml"])


def bornes_texte(mot: str):
    """Centroïde du premier nœud uiautomator dont le texte contient `mot`,
    ou None : la navigation ne dépend plus de l'ordre des cartes de la liste
    (un nouveau séjour peut passer devant)."""
    import re
    dump = ui_texte()
    for node in re.finditer(r"<node\b[^>]*>", dump):
        tag = node.group(0)
        tm = re.search(r'text="([^"]*)"', tag)
        bm = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if tm and bm and mot in tm.group(1):
            x1, y1, x2, y2 = (int(bm.group(i)) for i in range(1, 5))
            return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def ecrans():
    """(nom, activité attendue, fonction de navigation depuis l'état initial)."""

    def n_liste():
        ouvrir_app()

    def n_journee():
        vers_journee()

    def n_etape():
        vers_journee()
        tap(*T_DETAIL_ETAPE, 2)

    def n_detail():
        vers_journee()
        tap(*T_CARTE_TRAJET, 2.5)

    def n_choix_lieu():
        vers_journee()
        tap(*T_DETAIL_ETAPE, 2)
        tap(*T_CHOIX_CARTE, 2.5)

    def n_dialogue():
        vers_journee()
        tap(*T_MENU, 1.5)
        tap(*T_TRAJETS, 2)

    def n_plein_ecran():
        vers_journee()
        tap(*T_PLEIN_ECRAN, 2.5)
        # Fiabilisation : si la liste d'étapes est encore visible, le tap sur ⛶
        # a manqué (pile décalée) — on retente une fois.
        if "Détail" in ui_texte():
            tap(*T_PLEIN_ECRAN, 2.5)

    return [
        ("01-liste", ".MainActivity", n_liste),
        ("02-journee", ".JourneeActivity", n_journee),
        ("03-etape", ".EtapeEditActivity", n_etape),
        ("04-detail-trajet", ".TrajetDetailActivity", n_detail),
        ("05-choix-lieu", ".MapPickerActivity", n_choix_lieu),
        ("06-dialogue-trajets", ".JourneeActivity", n_dialogue),
        ("07-journee-plein-ecran", ".JourneeActivity", n_plein_ecran),
    ]


def verifier_donnees():
    """Un trajet enregistré doit exister pour que l'écran 04 soit atteignable."""
    sid = sql("select id from sejours order by id limit 1")
    trajet = sql(
        "select count(*) from etapes where trajet_json is not null"
    )
    return sid, trajet


def capturer(dest):
    os.makedirs(dest, exist_ok=True)
    shell(["shell", "am", "force-stop", "com.google.android.calendar"])
    shell(["shell", "input", "keyevent", "3"])
    _, nb_trajets = verifier_donnees()
    if nb_trajets == "0":
        print("  AVERTISSEMENT : aucun trajet enregistré — l'écran 04 échouera")
    echecs = 0
    for nom, activite, nav in ecrans():
        shell(["shell", "am", "force-stop", PKG])
        time.sleep(1)
        nav()
        if not attente(activite):
            print(f"  ÉCHEC navigation {nom} : {activite} absent du focus ({focus()})")
            echecs += 1
            continue
        path = os.path.join(dest, f"{nom}.png")
        with open(path, "wb") as f:
            f.write(screencap_bin())
        print(f"  capturée : {nom}.png")
    return echecs


def comparer():
    from PIL import Image
    import tempfile
    with tempfile.TemporaryDirectory() as tmp:
        shell(["shell", "am", "force-stop", "com.google.android.calendar"])
        shell(["shell", "input", "keyevent", "3"])
        echecs = capturer(tmp)
        for nom in sorted(os.listdir(BASE)):
            if not nom.endswith(".png"):
                continue
            courant = os.path.join(tmp, nom)
            if not os.path.exists(courant):
                print(f"  MANQUANTE : {nom}")
                echecs += 1
                continue
            a = Image.open(os.path.join(BASE, nom)).convert("RGB")
            b = Image.open(courant).convert("RGB")
            if a.size != b.size:
                print(f"  DÉRIVE (taille) : {nom} {a.size} vs {b.size}")
                echecs += 1
                continue
            a = a.crop((0, CROP_TOP, a.width, a.height))
            b = b.crop((0, CROP_TOP, b.width, b.height))
            pa, pb = a.load(), b.load()
            diff = total = 0
            for y in range(0, a.height, 4):
                for x in range(0, a.width, 4):
                    total += 1
                    ra, ga, ba = pa[x, y]
                    rb, gb, bb = pb[x, y]
                    if max(abs(ra - rb), abs(ga - gb), abs(ba - bb)) > 24:
                        diff += 1
            ratio = diff / total
            if ratio > SEUIL:
                echecs += 1
                b.save(os.path.join(tmp, f"derive-{nom}"))
                print(f"  DÈVE  {nom:28s} divergence {100*ratio:.2f}%")
            else:
                print(f"  OK    {nom:28s} divergence {100*ratio:.2f}%")
        return echecs


def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else "check"
    print(f"mode {mode}")
    if mode == "capture":
        echecs = capturer(BASE)
        print(f"baseline écrite dans {BASE}")
        return 1 if echecs else 0
    echecs = comparer()
    print("RÉGRESSIONS DÉTECTÉES" if echecs else "aucune régression")
    return 1 if echecs else 0


if __name__ == "__main__":
    sys.exit(main())