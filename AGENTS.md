# AGENTS.md — guide opérationnel « Mes Séjours » (pour tout harnais / agent)

Ce dépôt contient tout ce qu'il faut pour **construire, tester, publier, importer et maintenir** l'application, sans connaissance externe. `README.md` documente l'app pour un utilisateur final ; ce fichier documente le projet pour un agent ou un développeur qui reprend la main (y compris en changeant de harnais).

## 1. Environnement (chemins machine — à adapter)

| Élément | Valeur (cette machine) |
|---|---|
| JDK 17 | `D:\IA\Android\jdk17` (`JAVA_HOME`) |
| Android SDK (platform-tools, build-tools 34) | `D:\IA\Android\sdk` (`ANDROID_HOME`, `ANDROID_SDK_ROOT`) |
| Gradle user home | `D:\IA\Android\.gradle` (`GRADLE_USER_HOME`) |
| ADB | `D:\IA\Android\sdk\platform-tools\adb.exe` |
| Toolchain gradle | Gradle 8.9 (wrapper du dépôt), AGP 8.5.2, Kotlin 1.9.24, compile/target SDK 34 |
| Python 3 (scripts) | stdlib seule ; ici `D:/IA/ComfyUI/venv/Scripts/python.exe` |
| Émulateur AVD `sejours` | `ANDROID_AVD_HOME=D:\IA\Android\.android\avd` (le laisser tourner ; ne l'arrêter que s'il ne répond plus) |

Shell de travail : git-bash sur Windows (`./gradlew`, syntaxe POSIX). Sous cmd : `gradlew.bat`.

## 2. Build et tests

- Build : `./gradlew assembleDebug` depuis la racine du dépôt.
- Tests unitaires (Robolectric, SQLite réel) : **ciblés par défaut** — `./gradlew :app:testDebugUnitTest --tests "com.aurel.sejours.<Classe>"`. La suite complète est réservée à la pré-release et aux refactors transversaux.
- **Aucun réseau réel en test** : les seams d'injection existent (`Trajets.httpGet`, `DistancesPied.recuperateur` / `recuperateurTrame`) — les tests doivent les utiliser.
- Lint : pas de TODO/println laissés ; commentaires en français.

## 3. Release (règle : chaque version = commit + push + release)

1. Bumper `versionCode` dans `app/build.gradle.kts` à N (N incrémental, = versionName).
2. `bash tools/release.sh N` : tests ciblés, build, contrôle aapt du versionCode dans l'APK, commit + push sur `origin` (dépôt PUBLIC → mise à jour automatique in-app via `UpdateChecker`), `gh release create vN` avec `sejours-vN.apk` joint.
3. Vérifier : tag `vN` présent localement et sur origin, APK dans la release.
4. Note : l'APK distribué est aujourd'hui un APK **debug** (signature de test partagée, `debuggable=true`) — limitation connue, voir §8.

## 4. Données, import JSON, ODT

- Le JSON maître des voyages (`japon-journees-2027.json`) est **personnel** : gitignoré, jamais committé.
- Règles d'import **génériques** (pas de dates forcées, pas de documents en dur) :
  - **Datation** : si une date (JJ/MM/AAAA) figure dans l'ODT, elle est l'ancre ; sinon les dates se suivent selon la lecture des ODT (marqueur « Jour n » d'abord).
  - **Documents** : lister le dossier `documents/` du séjour à chaque exécution, lire chaque fichier trouvé, apparier aux documents déjà présents (nom d'entité, nom de document, n° de résa) → greffer le fichier ; créer une entrée seulement si aucune correspondance.
  - Procédure complète : `skills/android-app-development/references/odt-to-sejours-json.md` (§2 datation, §7 documents).
- Outils : `tools/import/README.md` ; exemples trip-spécifiques dans `tools/import/exemples/` (à ne PAS réutiliser tels quels).
- Format du JSON d'import/export : documenté dans `README.md` (section « Format du JSON »).

## 5. Règles de codage (conventions établies)

- Commentaires en **français**, expliquant le *pourquoi* (pas le *quoi*).
- Pluriels **calculés** (1 séjour / 2 séjours, 1 journée / 2 journées…) — jamais de « (s) » collé.
- Cartes osmdroid : **marqueurs ajoutés APRÈS les polylignes** ; bulles = InfoWindow « étiquette » (barre teal, snippet teal) ; boutons +/- custom (pas ceux d'osmdroid) ; centre par défaut = pays du séjour (dérivé via `ListePays`).
- Clustering des points rapprochés : grappe grille maison (`util/Grappes.kt`), bulle teal numérotée ≥ 2 points / cellule pixel, clic grappe = zoom +2.
- Thème clair / sombre / système ; timepickers **24 h** ; teal `#00897B`.
- SQLite : migrations **additives** (`if (oldVersion < N)`), backfills sans perte de données, jamais destructives ; singleton `Db.of` clé par contexte application ; valeurs toujours bindées (`arrayOf`), jamais interpolées.
- UI : ViewBinding partout ; Activity Result API (pas de `startActivityForResult`) ; réseau en coroutines `Dispatchers.IO` + `lifecycleScope`.
- Émulateur = bac à sable exclusif de l'agent ; le téléphone de l'utilisateur ne l'est pas : aucun test destructeur dessus.

## 6. Vérification UI sur émulateur

- Helpers : `tools/emulator/` (`find_coords.py`, `toolbar_btn.py`, `card_title.py`) et `skills/android-app-development/scripts/` (`wait_for.py` attente par événement, `ui_find.py`, `dump_pair.py`, `scan_odt_dates.py`).
- Pattern : `adb exec-out uiautomator dump /sdcard/u.xml` → parse → `adb shell input tap/swipe` ; éviter `uiautomator dump --compressed` (rend 1 seul nœud) ; captures : `adb exec-out screencap -p > x.png`.
- SQL dans l'app : `adb shell "run-as com.aurel.sejours sqlite3 databases/sejours.db" < fichier.sql` (le stdin doit venir du shell LOCAL, pas d'`exec-out`).

## 7. Carte du dépôt

- `app/` : source Kotlin (Activities, `data/` persistance, `util/` logique pure) + tests `app/src/test`.
- `tools/` : `release.sh`, `gen_icons.py`, `captures.py`, `ui_coords.py`, `captures/` (captures README), `emulator/`, `import/`.
- `skills/` : **instantané du skill harnais `android-app-development`** (procédures, 18 références, scripts, templates). La copie canonique vit dans le profil du harnais ; cet instantané garde le savoir dans le dépôt.
- `AGENTS.md` (ce fichier) + `README.md` : les deux portes d'entrée.

## 8. Limitations connues (revue senior du 2026-12-30)

Relevées et **non corrigées** (volontaire : la revue demandait un constat, pas des correctifs) :
1. Releases = APK debug (signature de test, `debuggable=true`) ; maj in-app sans vérification d'intégrité.
2. Chemins de perte de données : annulation d'un déplacement de journée (trajets hôtel supprimés non restaurés), couverture écrasée avant enregistrement, pack hors-ligne supprimé avant téléchargement, import JSON non atomique.
3. Concurrence : caches `HashMap` non thread-safe (`DistancesPied`, `Traduction`), rafales de threads OSRM non bornées, `notifyItemChanged` avec position périmée.
4. Cycle de vie : éditeurs non survécu à la rotation, scopes process capturant des Activities (`OfflineCarte`, `UpdateChecker`, `bullesIw` statique).
5. Schéma : pas de transactions ni de clés étrangères CASCADE ; migrations jamais testées, pas d'`onDowngrade`.
6. Contrats fragiles : clés d'Intent en magic strings avec défaut `0.0` silencieux ; marqueur « trajet » = préfixe « ≈ » dupliqué.
7. I/O sur fil UI (import/export, copies, binds N+1, EXIF) ; `strings.xml` quasi vide ; toolchain datée ; zéro test UI.

Ne pas « corriger » ces points sans demande explicite ; en revanche, toute nouvelle fonctionnalité doit les éviter (pas de nouvel appel réseau sur le fil UI, pas de HashMap partagé entre threads, etc.).