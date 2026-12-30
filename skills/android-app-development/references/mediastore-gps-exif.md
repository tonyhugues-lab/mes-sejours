# MediaStore GPS : colonnes vides sur Android 10+ (Mes Séjours)

## Constat vérifié (27-28/12/2026)
- Les colonnes `latitude`/`longitude` de MediaStore (`content://media/external/images/media`) sont **toujours NULL** sur Android 10+, même pour des photos avec GPS EXIF canonique : vérifié sur l'image système de l'émulateur (API 34) ET sur un vrai Pixel 10a (Android 15/16) — 0 ligne non-NULL sur tout le device.
- Conséquence : toute correspondate photo/étape basée sur ces colonnes ne matche jamais sur Android moderne. Le scanner MediaProvider ne les remplit pas.

## Correctif (v85, Galerie.kt)
- Repli : lire le GPS via `ExifInterface(contentResolver.openInputStream(uri))` + `getLatLong(FloatArray(2))`.
- Cache session (v86) : `LinkedHashMap` accessOrder LRU borné à 500 entrées (`removeEldestEntry`), mémoire uniquement. On ne met en cache qu'une lecture EXIF **complète** (pas les erreurs d'ouverture) et seulement si `ACCESS_MEDIA_LOCATION` était accordée au moment de la lecture (évite d'empoisonner le cache d'un null devenu lisible après accord). Journal : « GPS EXIF depuis le cache ».
- Android 10+ **redige le GPS EXIF** des flux MediaStore sans la permission `ACCESS_MEDIA_LOCATION` (déclarée au manifest depuis v85, demandée runtime à l'ouverture d'une journée / grille photos — `Galerie.locationAccordee`, `PERM_LOCATION`).
- Sans la permission : ExifInterface retourne un EXIF sans GPS silencieusement (pas d'exception).

## Debug
- `DebugLog` tag `Galerie` (visible dans ⋮ → Journal de debug, et logcat `SEJOURS/Galerie`) : requête MediaStore (bornes), par photo (colonnes vides → EXIF, GPS lu ou ignoré), par étape (distance m + retenue/hors rayon).
- Émulateur — tester le chemin EXIF : supprimer la ligne MediaStore (`content delete --where "_display_name='x.jpg'"` supprime AUSSI le fichier disque), re-pusher le fichier (EXIF GPS intact), rescanner → nouvelle ligne colonnes NULL.
