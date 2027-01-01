# Recherche de photos dans la galerie (MediaStore) par date + GPS

Recette pour appairer des photos de la galerie à des points d'un plan (étapes d'une journée, POI) : requête MediaStore filtrée par jour, filtre de proximité en Kotlin, visionneuse par URI. Validé sur l'app sejours (compteur « 📷 N photo(s) » par étape, grille, visionneuse zoomable).

## Permissions

- API ≥ 33 : `READ_MEDIA_IMAGES` ; API ≤ 32 : `READ_EXTERNAL_STORAGE` avec `android:maxSdkVersion="32"` dans le manifeste. Choisir la permission à l'exécution (`Build.VERSION.SDK_INT >= 33`) et la demander via `registerForActivityResult(RequestPermission())` à l'ouverture de l'écran ; si refusée, masquer silencieusement les compteurs plutôt que bloquer l'écran.
- Vérifier l'état avec `ContextCompat.checkSelfPermission` avant chaque requête ; une requête MediaStore sans permission renvoie un curseur vide (pas d'exception) — le test unitaire de la logique pure contourne le provider.

## Requête MediaStore

- Sélection : `DATE_TAKEN` entre les bornes du jour local ET (`DATE_TAKEN IS NULL` ET `DATE_MODIFIED` entre les bornes) ET `LATITUDE IS NOT NULL AND LONGITUDE IS NOT NULL`. Le repli sur `DATE_MODIFIED` couvre les photos sans EXIF date ; parenthéser chaque branche OR (la précédence AND/OR du SQL piége vite).
- Bornes du jour : `Calendar` clear() + set(y, m-1, d, 0, 0, 0), puis `+1 jour - 1 ms` — heures locale, jamais UTC.
- Projection : `_ID`, `DISPLAY_NAME`, `LATITUDE`, `LONGITUDE` ; URI par photo = `Uri.withAppendedPath(EXTERNAL_CONTENT_URI, id)` → passer des URI `content://` (pas de chemin fichier : l'accès direct échoue sur API 33+).
- Tri `DATE_TAKEN ASC` pour un ordre chronologique stable.

## Proximité

- Filtrer côté Kotlin après la requête (haversine en mètres, `2·R·asin(√a)`) ; un rayon constant nommé (ex. 1000 m). Le SQL MediaStore ne fait pas de distance : ne pas multiplier les requêtes par point, faire UNE requête jour puis filtrer par étape.
- Étape sans GPS → aucune photo (retour vide), jamais de repli « toutes les photos ».

## Intégration UI

- Compteur sur la carte : texte « 📷 N photo(s) » avec pluriel CALCULÉ (règle utilisateur : pas de « (s) »), visibilité GONE si 0 ; clic → activité de liste (grille de vignettes carrées `onMeasure(widthSpec, widthSpec)` + `CENTER_CROP`, vignettes décodées via `openFileDescriptor` + `inSampleSize` 4).
- Vignette → visionneuse plein écran : la visionneuse doit accepter les URI `content://` (`contentResolver.openFileDescriptor(uri, "r")` + `BitmapFactory.decodeFileDescriptor`) en plus des chemins fichier.
- Ne JAMAIS stocker ces photos dans la base ni les exporter dans le JSON d'un séjour (contrainte utilisateur sejours) : lecture à la volée uniquement.

## Galerie journée et visionneuse — spec validée (sejours)

- Deux entrées : puce « 📷 N photo(s) » par carte d'étape (visible seulement si N > 0) → `PhotosEtapeActivity` ; bouton photo du menu FAB de la journée (visible seulement si au moins une étape a des photos, `PhotosJourUi.boutonPhotosVisible`) → `PhotosJourneeActivity`.
- `PhotosJourneeActivity` : slider horizontal en haut (UNE carte photo ~3:4 par étape ayant des photos, nom de l'étape en overlay blanc sur dégradé sombre, peek de la carte suivante ; clic → défile la vue verticale jusqu'au début du groupe de photos de l'étape) ; grille en dessous = TOUTES les photos du jour ; la grille ne défile jamais seule (tout l'écran défile dans un NestedScrollView ; hauteur explicite = rangées × cellule carrée via `PhotosJourUi.hauteurGrille`, car GridLayoutManager ne se mesure pas en wrap_content dans un conteneur scrollable) ; seul bouton = chevron retour de la barre teal.
- Planche (`PhotosJourUi.planche`) : ordre des étapes puis ordre des photos dans chaque étape ; une photo retenue par deux étapes n'apparaît qu'une fois (celle de la première étape qui la retient) ; les photos du jour prises hors rayon ferment la planche dans leur ordre d'origine (la grille montre la journée entière, pas seulement les photos rattachées).
- Pinch de la grille : facteur cumulé ≥ 1.3 → une colonne de moins, ≤ 0.75 → une de plus ; bornes 2–3 (`SPAN_MIN`/`SPAN_MAX`), défaut 3 ; le multi-touch à deux doigts est consommé (`requestDisallowInterceptTouchEvent`) pour ne pas le confondre avec le scroll, un doigt laisse passer scroll et clics.
- Vignettes et décodage partagés entre les DEUX galeries via `util/Vignettes` (`nouvelleVignette`/`decoderVignette` ; décodage hors fil UI avec tag URI anti-vue-recyclée-pour-autre-position) — pas de copier-coller entre les activités ; logique pure (regroupement par étape, planche, clamp du span, hauteur, visibilité du bouton) centralisée dans `util/PhotosJourUi`, sans référence Android d'exécution.
- Permissions : flow partagé `DemandeurPhotosGalerie` (lecture des images puis `ACCESS_MEDIA_LOCATION` sur API ≥ 29, launchers enregistrés en init de champ) ; un refus ne déclenche rien : galerie vide + journal tracé.
- Visionneuse ouverte depuis les deux galeries : `ImageViewerActivity` reçoit l'URI `content://` de la photo (décodage documenté plus haut) ; les chemins fichier passent par un échantillonnage ≤ 2048 px ; pas de balayage entre photos (une image à la fois). Gestes (pinch ×8, pan borné au cadre, double-tap ×2.5, ✕) : recette complète dans `references/android-image-viewer.md`.

## Test

- Logique pure testable sans Android : bornes de journée (durée = 86400000−1 ms), haversine (1° lat ≈ 111,19 km ; paires connue/loin par rapport au rayon), filtre rayon + étape sans GPS. Couvrir par tests unitaires JUnit simples.
- E2E émulateur : l'image MediaProvider de l'émulateur extrait `datetaken` de l'EXIF au scan mais NE STOCKE JAMAIS le GPS (même EXIF canonique + localisation activée) ; pour E2E-tester le matching GPS sur émulateur, écrire latitude/longitude dans la DB du MediaProvider (procédure chirurgie + triggers dans `references/emulator-ui-testing.md`). Sur téléphone réel, le scanner stocke le GPS EXIF.

## E2E avec des photos fournies par l'utilisateur + identités d'écrans scriptables

- Photos réelles apportées par l'utilisateur pour tester la galerie : lire d'abord leur EXIF côté hôte (piexif, venv ComfyUI). Si `DateTimeOriginal` tombe déjà dans la fenêtre d'une journée du séjour, GARDER cette date (ne pas la réécrire) — ne chirurgiener que le GPS (l'émulateur ne le stocke jamais). Attribuer à chaque photo les coordonnées de l'étape à laquelle elle doit matcher : des coordonnées identiques = plusieurs photos sur une même étape (teste le pluriel calculé du compteur) ; vérifier via `content query` (datetaken + lat/lon) avant de juger l'UI.
- Identités d'écrans pour scripter la chaîne : `PhotosEtapeActivity` (titre « 📷 N photo(s) — <lieu> », GridView ; chaque vignette est un ImageView dont le content-desc = nom du fichier → wait_for sur le nom de fichier donne directement la coordonnée du tap) ; `ImageViewerActivity` (nœud ✕) ; `PhotosJourneeActivity` (cartes du slider = nœuds `tvNomEtape` portant le nom de l'étape en overlay, vignettes de la grille = content-desc = nom du fichier ; identité = fragment unique d'un nom d'étape ; entrée = FAB dépliant de la journée, libellé « Galerie photo de la journée »). `JourneeActivity` s'ouvre en direct par `am start -n <pkg>/.JourneeActivity --el journee_id <id> --el sejour_id <id>` (format ESPACE ; build debug atteint les activités non exportées) — évite la chaîne UI liste→journée→étape.

## Compteur vide sur téléphone réel alors que l'émulateur matche

Défiler cet ordre avant de toucher au code :
1. **Version installée** ≥ version ayant introduit la fonctionnalité (le updater in-app ne monte qu'après un lancement + acceptation du dialogue « Mise à jour disponible » ; sinon installation manuelle du APK).
2. **Permission photos** : « Sélectionner les photos » sans la photo dans la sélection, ou refusée → compteurs masqués entièrement ; seul « Autoriser tout le temps » donne la bibliothèque complète.
3. **Ligne MediaStore SUR ce device** : `content query --uri content://media/external/images/media --projection _id:datetaken:latitude:longitude` — `datetaken` dans le jour local de la journée ET latitude/longitude non nulles à ≤ rayon des coordonnées de l'étape.
4. **Coordonnées des étapes dans le JSON importé** : un ancien JSON antérieur aux champs GPS donne des lat/lon NULL sur toutes les étapes → rien ne matche jamais ; vérifier que le séjour du téléphone provient du dernier JSON exporté.

## Pièges MediaProvider validés (émulateur API 34, 2027-01-01)

- Broadcast `MEDIA_SCANNER_SCAN_FILE` = no-op sur API 34 (logcat Begin/End immédiat, pas de scan) : l'indexation réelle passe par le watcher FUSE au moment du push (lignes visibles en quelques secondes, broadcast inutile).
- Split-brain du provider après écriture SQL directe dans `files` (fd tenu sur un `external.db-wal` supprimé) : la vue live ne reflète plus la DB (GPS invisibles en content query malgré une DB correcte) → `am force-stop com.google.android.providers.media.module` (redémarrage bref), la vue se réaligne au premier appel.
- EXIF que l'`ExifInterface` du scanner ne sait pas parser (ex. EXIF Olympus) → `datetaken` NULL à chaque scan, même après patch binaire de la chaîne de date en place : poser `datetaken` par SQL ; un rescan (boot, repush) le remet à NULL → reposer par SQL.
- `content query` applique une conversion float32 aux lat/lon (45.919554 → 45.919556, écart ~0,1 m) : négligeable pour le rapprochement d'étapes, ne pas diagnostiquer un faux décalage GPS.
- Duplicatas de photos de test : copie octet pour octet sous nom neuf + push suffit à l'indexation (watcher FUSE), mais l'extraction du `datetaken` par le scanner n'est PAS garantie à chaque push (NULL observés après >3 min de polling sur des duplicatas identiques, puis corrects après un rescan) : vérifier par `content query` après chaque push ; si NULL persiste, force-stop du provider (rescan EXIF) ou poser `datetaken` par SQL dans le même UPDATE que le GPS ; plus fiable qu'un rescan forcé.
- Ne pas empiler des `am start` sur une Activity non exportée pour « tester » un écran : les instances multiples + extras perdus produisent des écrans incohérents (en-tête d'une journée + étapes d'une autre). Repartir d'un force-stop de l'app et naviguer par l'UI.
- Après `am force-stop com.google.android.providers.media.module`, les lectures `content read`/`query` renvoient du vide pendant ~10–15 s (remontage des volumes au démarrage) : attendre et réessayer avant de diagnostiquer une corruption (lu à +5 s = 0 octet, intact à +20 s).
- Sonde d'intégrité par ligne : `content read --uri content://media/external/images/media/<id> | wc -c` vs taille du fichier — isole une ligne défectueuse d'une panne globale. Une lecture brute root (`su 0 wc -c` sur /sdcard ET /data/media/0) peut être normale alors que le provider échoue (`SQLITE_IOERR_SHORT_READ`) : c'est l'état interne du provider (séquelle du split-brain), pas le fichier ni la DB (`PRAGMA quick_check` = ok) → un force-stop du provider résout.
- Repush du même nom de fichier ne réindexe pas une ligne défectueuse (l'événement MODIFY du watcher FUSE ne suffit pas) : passer par un force-stop du provider, pas par un repush.
- Une exception non catchée sur une erreur d'E/S du provider dans un décodage coroutine (fil main) tue TOUT le process de l'app (galeries + activités parentes force-finishées, logcat `FATAL EXCEPTION: main` + SQLiteDiskIOException) : les décodeurs MediaStore (vignettes, visionneuse) doivent envelopper openFileDescriptor/décodage dans un try/catch renvoyant null (cellule vide / écran fermé plutôt que crash) — correctif sejours dans `util/Vignettes.kt` + `ImageViewerActivity`.
