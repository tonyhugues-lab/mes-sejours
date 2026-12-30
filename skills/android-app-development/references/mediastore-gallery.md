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

## Test

- Logique pure testable sans Android : bornes de journée (durée = 86400000−1 ms), haversine (1° lat ≈ 111,19 km ; paires connue/loin par rapport au rayon), filtre rayon + étape sans GPS. Couvrir par tests unitaires JUnit simples.
- E2E émulateur : l'image MediaProvider de l'émulateur extrait `datetaken` de l'EXIF au scan mais NE STOCKE JAMAIS le GPS (même EXIF canonique + localisation activée) ; pour E2E-tester le matching GPS sur émulateur, écrire latitude/longitude dans la DB du MediaProvider (procédure chirurgie + triggers dans `references/emulator-ui-testing.md`). Sur téléphone réel, le scanner stocke le GPS EXIF.

## Compteur vide sur téléphone réel alors que l'émulateur matche

Défiler cet ordre avant de toucher au code :
1. **Version installée** ≥ version ayant introduit la fonctionnalité (le updater in-app ne monte qu'après un lancement + acceptation du dialogue « Mise à jour disponible » ; sinon installation manuelle du APK).
2. **Permission photos** : « Sélectionner les photos » sans la photo dans la sélection, ou refusée → compteurs masqués entièrement ; seul « Autoriser tout le temps » donne la bibliothèque complète.
3. **Ligne MediaStore SUR ce device** : `content query --uri content://media/external/images/media --projection _id:datetaken:latitude:longitude` — `datetaken` dans le jour local de la journée ET latitude/longitude non nulles à ≤ rayon des coordonnées de l'étape.
4. **Coordonnées des étapes dans le JSON importé** : un ancien JSON antérieur aux champs GPS donne des lat/lon NULL sur toutes les étapes → rien ne matche jamais ; vérifier que le séjour du téléphone provient du dernier JSON exporté.
