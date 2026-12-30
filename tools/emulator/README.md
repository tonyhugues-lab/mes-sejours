# tools/emulator — helpers de vérification UI (adb + uiautomator)

Scripts Python (stdlib seule) utilisés pour piloter et vérifier l'app sur l'émulateur
(`sejours`) ou un appareil : recherche de nœuds dans un dump `uiautomator`, tap sur les
boutons de toolbar, titres de cards.

## Usage type

```bash
adb exec-out uiautomator dump /sdcard/u.xml
adb exec-out cat /sdcard/u.xml > ui.xml
python find_coords.py ui.xml "Japon"        # -> "x y" du premier nœud correspondant
python toolbar_btn.py ui.xml                # candidats de boutons toolbar (haut droite)
python card_title.py ui.xml                 # titres des cards de la liste
adb shell input tap <x> <y>
```

- `find_coords.py <dump.xml> <texte>` : première coordinate (x y) dont le text/content-desc
  contient <texte> (sous-chaîne, insensible à la casse).
- `toolbar_btn.py <dump.xml>` : liste les candidats cliquables de la barre (x, y, classe, desc).
- `card_title.py <dump.xml>` : liste les titres de cards (resource-id `card` / text de la card).

## Compléments

- Attente par événement (poll 0,35 s sur regex text/content-desc) :
  `skills/android-app-development/scripts/wait_for.py`.
- Pitfalls connus : `uiautomator dump --compressed` ne rend qu'un seul nœud ; `adb exec-out`
  ne transfère pas le stdin (le SQL passe par `adb shell … < fichier.sql` local) ; un tap vide
  fait lever `IllegalArgumentException` côté adb.
- L'émulateur est un bac à sable : ne jamais y tester de suppression sur le téléphone réel.