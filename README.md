# Mes Séjours

Application Android (en français) pour préparer et raconter des voyages : séjours, journées, étapes, documents (billets, hôtels, visites…) et cartes avec les trajets réels entre les points. Les données restent chez vous : tout est stocké en local (SQLite + fichiers) et s'exporte/importe dans un JSON autonome.

## Fonctionnalités

- **Séjours** : nom, dates, pays, carte recentrée, image de couverture (photo ou recherche en ligne).
- **Journées** : une journée par date, avec son propre titre, sa propre image de couverture et le tracé de la journée (points réels, pas de trait à vol d'oiseau).
- **Étapes** : heure (et heure de fin), lieu, description, géolocalisation, ordre personnalisé ; une étape peut être liée à un document. Distance à pied mémorisée depuis l'étape précédente (affichée sur sa carte, jamais quand un trajet relie les deux points ni quand la précédente est l'hôtel ; calculée à l'ouverture de la journée et exportée en JSON).
- **Documents** : billets d'avion, hôtels, spectacles, transports, restaurants, visites, autres — avec fichier joint (image, PDF…), notes et GPS. Clic sur le document d'une étape → menu **Voir** / **Modifier** ; les images s'ouvrent dans une visionneuse zoomable (pincement, double-tap).
- **Trajets** : liaison réelle entre deux points (transports en commun via MOTIS, repli OSRM à pied/voiture), heure de départ choisie, géométrie tracée sur la carte, billets enrichis et legs japonais traduits en français (MyMemory, avec cache disque). Aucun trait n'est tracé si aucun trajet n'est défini.
- **Cartes** : osmdroid, marqueurs au-dessus des tracés, sélecteur de point sur carte.
- **Import / export JSON** : un seul fichier contient tout — séjours, journées, étapes, liens, tracés, images de couverture et fichiers joints (en base64).
- **Mise à jour automatique** : au lancement, l'app compare sa version à la dernière release GitHub et propose l'installation de l'APK.
- **Thème** clair / sombre / système, journal de debug consultable dans le menu.

## Format du JSON

```json
{
  "type": "mes-sejours",
  "version": 1,
  "sejour_cible": "Japon (facultatif : fusionne dans ce séjour existant)",
  "sejour": {
    "nom": "Japon",
    "date_debut": "2027-05-07",
    "date_fin": "2027-05-14",
    "pays": "Japon",
    "couverture_b64": "… (facultatif)",
    "documents": [
      {
        "nom": "Hotel Shinjuku",
        "type": "HOTEL",
        "date": "2027-05-07",
        "fichier_nom": "hotel.pdf",
        "fichier_b64": "… (facultatif, déposé dans les fichiers de l'app à l'import)"
      }
    ],
    "journees": [
      {
        "date": "2027-05-11",
        "nom": "Tokyo — arrondis 1 et 6",
        "couverture_b64": "… (facultatif)",
        "trace_json": "… (facultatif : géométrie du tracé de la journée)",
        "etapes": [
          {
            "heure": "10:00",
            "heure_fin": "11:30",
            "lieu": "Roppongi Hills",
            "description": "Visite",
            "lat": 35.66,
            "lon": 139.73,
            "document": "Carte Roppongi Hills",
            "trajet_json": "… (facultatif)",
            "rang": 0.5,
            "ordre": 1,
            "marche_m": 1.2
          }
        ]
      }
    ]
  }
}
```

Types de documents : `AVION`, `HOTEL`, `SPECTACLE`, `TRANSPORT`, `RESTAURANT`, `VISITE`, `AUTRE`.

L'import accepte `journees` dans `sejour` ou à la racine, préserve les données existantes en mode fusion (`sejour_cible`) et écrit les fichiers joints dans le stockage privé de l'app.

## Technique

- Kotlin, minSdk 24, target/compileSdk 34, AGP 8.5.2, Kotlin 1.9.24, Gradle 8.9, JDK 17.
- UI : AppCompat + Material + RecyclerView ; cartes : osmdroid 6.1.20.
- Données : SQLite (`SQLiteOpenHelper`, schéma v13) avec migrations incrémentales — les bases existantes sont préservées ; fichiers joints dans `filesDir/docs/`, couvertures dans `filesDir/couvertures/` (FileProvider).
- Permissions : `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES` (mise à jour auto), `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE` ≤ 32 et `ACCESS_MEDIA_LOCATION` (photos des étapes).
- Trajets : API MOTIS (GTFS japonais) + OSRM ; traduction des libellés via MyMemory avec cache disque.
- Mise à jour auto : lecture de `releases/latest` sur GitHub, comparaison du tag `vN` au `versionCode`, téléchargement et installation via FileProvider.

## Compiler / tester

```bash
# environ (Windows)
export JAVA_HOME=<jdk17> ANDROID_HOME=<sdk> GRADLE_USER_HOME=<dossier-gradle>

./gradlew :app:assembleDebug          # APK debug
./gradlew :app:testDebugUnitTest      # tests unitaires
```

Les tests unitaires (Robolectric) couvrent l'aller-retour export/import JSON : export complet (couvertures, tracés, fichiers joints, liens d'étapes, trajets, rangs), reconstruction à l'import et fusion avec `sejour_cible`.

## Releases

Chaque version livrée est publiée sur [GitHub Releases](https://github.com/tonyhugues-lab/mes-sejours/releases) avec l'APK joint (`sejours-vN.apk`, `N` = `versionCode`). L'app se met à jour toute seule depuis ce flux.