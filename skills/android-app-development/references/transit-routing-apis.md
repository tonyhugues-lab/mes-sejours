# Routing sans clé API — à pied + transports en commun

Vérifié sur ce projet (Android, Kotlin, HttpURLConnection). Deux services gratuits, sans clé.

## À pied — OSRM serveur de démo

`GET https://routing.openstreetmap.de/routed-foot/route/v1/foot/{lon1},{lat1};{lon2},{lat2}?overview=false`

- JSON : `routes[0].duration` (secondes), `routes[0].distance` (mètres).
- Mettre un `User-Agent` identifiant l'application ; usage raisonnable uniquement.
- Fonctionne partout dans le monde (contrairement aux feeds transports).
- Serveur de secours : `https://router.project-osrm.org/route/v1/foot/...` (même schéma). Essayer le premier hôte, puis le second en cas d'échec réseau/HTTP — un seul hôte free-tier peut être indisponible d'un appareil/réseau à l'autre.

## Géométrie du tracé réel (carte)

Pour dessiner le trajet (pas de trait à vol d'oiseau) : chaque service renvoie la forme réelle de l'itinéraire.

- **OSRM** : ajouter `&overview=full&geometries=geojson` → `routes[0].geometry.coordinates` = `[[lon,lat],…]` ; échanger en `[lat,lon]` pour osmdroid. Un segment urbain pied ≈ 450 points.
- **MOTIS/Transitous** : chaque `itineraries[i].legs[j]` porte `legGeometry = {"points": <polyline encodée Google>, "precision": 6}` (présent sur tous les modes, WALK compris) — **la réponse `plan` contient déjà la géométrie, aucune requête supplémentaire** : passer le même JSON brut au décodeur.
- **Décodeur polyline Google** : pour chaque caractère `b = code - 63`, accumulator variable-length (`res |= (b & 0x1F) << shift` jusqu'à `b < 0x20`) ; zigzag : `d = (res & 1) ? ~(res >> 1) : res >> 1` ; `lat += dlat`, `lon += dlon` ; valeurs ÷ `10^precision`. Concaténer les legs dans l'ordre (un segment inter-stop typique ≈ 200 points ; déviation max par rapport à la droite de plusieurs degrés → la droite est visiblement fausse).
- **Injection dans la polyligne de la journée** : pour chaque paire de points consécutifs (départ → étapes → arrivée), si la paire correspond aux extrémités du segment calculé (tolérance ≈ 0,0005° dans les deux sens de direction), remplacer le trait droit par les points décodés (inversés si direction inversée, premier point sauté) ; sinon garder la droite. Stocker `geoDe`/`geoArr`/`geoPts` en champs d'activité et reconstruire la polyligne au refresh.

## Bus / train / tram — MOTIS sur Transitous

`GET https://api.transitous.org/api/v6/plan?fromPlace={lat},{lon}&toPlace={lat},{lon}&time={ISO-8601 avec décalage}`

- Exiger : en-tête `User-Agent` (nom/version/contact de l'app) + lien d'attribution visible vers https://transitous.org/sources/ dans l'UI. Politique d'usage : open-source, non commercial, < 720 requêtes/24 h.
- Réponse : `itineraries[]`, chacun avec `startTime` (ISO UTC), `duration` (s), `transfers`, `legs[]`. Par étape : `mode` (WALK/SUBWAY/RAIL/BUS/TRAM/FERRY/CABLE_CAR), `from.name` / `to.name` (arrêts), `routeShortName`, `displayName`. « Lignes disponibles » = `routeShortName`/`displayName` distincts parcourant tous les itinéraires.
- **Métadonnées par leg** (vérifiées sur un leg Tokyo, GTFS jp_Toei-Train) : `agencyName`/`agencyId`/`agencyUrl` (compagnie, ex. 東京都交通局/toei), `routeLongName` (nom complet de la ligne, souvent en japonais), `routeColor` + `routeTextColor` (couleurs officielles), `routeType`, `headsign` (direction du train, ex. 光が丘), `tripFrom`/`tripTo` (gare origine/terminus du service), `from.stopCode`/`to.stopCode` (codes arrêts ex. E-01/E-09), `intermediateStops[]` (arrêts intermédiaires ; nombre d'arrêts parcourus = `length() + 1`), `duration`/`distance`, `wheelchairAccessible`, `bikesAllowed`, `realTime`. Sert à afficher sous un leg « compagnie · N arrêts · codes · direction ».
- **Traduction japonais → français sans clé** : MyMemory `GET https://api.mymemory.translated.net/get?q=<urlencoded>&langpair=JA|FR`, réponse `responseData.translatedText` (HTTP 200). Quota anonyme limité : détecter le japonais par plage Unicode (`[぀-ヿ一-鿿]`) pour ne traduire que les textes concernés, et mettre chaque traduction en cache disque (`files/traductions.json`, HashMap rechargée au démarrage) — une seule requête par texte ; en cas d'échec réseau, cacher la ligne de traduction plutôt que d'afficher un texte vide.
- **Fenêtre d'horaires** : une date hors de la fenêtre GTFS chargée renvoie HTTP **400** avec corps `{"error": "query time … outside of loaded timetable window …"}` (pas HTTP 200 — vérifier au lieu de supposer). Sur Android, `HttpURLConnection.getInputStream()` lève alors `FileNotFoundException` : lire `responseCode` + `errorStream` (voir pitfall réseau dans SKILL.md). Correctif : rattraper l'échec de la première requête, relancer avec la date du jour (`LocalDate.now()`, généralement dans la fenêtre) ; si toujours vide/erreur, retomber sur l'estimation à pied (OSRM) et dire que les transports ne sont pas couverts dans la zone. La fenêtre est glissante (~4 mois devant la date du jour) : un voyage programmé bien au-delà n'aura JAMAIS de résultat MOTIS tant que les feeds GTFS n'auront pas rattrapé la date — présenter cela comme une couverture de données, pas comme un bug de l'app.
- **Même origine et destination** : HTTP 200 mais `itineraries: []` — à traiter comme « pas de données » (repli à pied), pas comme une erreur ; piège courant quand le départ de la journée et le dernier point sélectionné sont le même hôtel.
- **Réponse volumineuse** : le JSON brut `plan` embarque les géométries de tous les itinéraires (plusieurs centaines de Ko selon l'heure demandée) — ne jamais le passer dans un Intent entre activités : voir le pitfall « Intent extras » dans SKILL.md (écrire un fichier `filesDir`, passer le chemin).
- Couverture selon les feeds GTFS importés : la France est bien couverte ; Tokyo partiellement (lignes privatives type Odakyu fonctionnent) ; certaines zones/régions sans données (ex. un quai Keikyū isolé peut renvoyer 0 itinéraire alors qu'une gare voisine du même trajet en renvoie).
- **Diagnostic « aucun résultat » (question utilisateur « pourquoi ? »)** : séparer les deux causes au lieu de supposer. curl en parallèle : (1) la date du voyage → erreur fenêtre (`outside of loaded timetable window`, HTTP 400) ; (2) la date du jour avec les MÊMES deux extrémités → HTTP 200 + `itineraries: []` = zone non couverte par les GTFS chargés ; (3) pour isoler l'extrémité fautive, tester chaque côté contre un segment de référence couvert (même jour/heure : ex. hôtel → gare couverte OK, arrivée → 0). Ne pas traiter `itineraries: []` sous la fenêtre comme une erreur réseau : c'est une couverture de données. Le message in-app doit distinguer les deux cas (spec utilisateur « un message clair selon le cas ») : capturer l'erreur fenêtre (corps `error`), en extraire les bornes par regex `(\d{4}-\d{2}-\d{2}) 00:00\[` et `\[(\d{4}-\d{2}-\d{2})` et annoncer « horaires pas encore chargés jusqu'au <date du voyage> ; GTFS couvrant le <début> au <fin> » ; requête 200 valide + 0 itinéraires = « zone non couverte ». Garder le repli à pied sous le message. Pour un « pourquoi ? » utilisateur, trancher d'abord par curl.

## Langue des tuiles osmdroid

- Les tuiles raster OSM standard cuisent les étiquettes par région (noms locaux) ; pas de langue par requête.
- Étiquettes français : tuiles openstreetmap.fr `https://a.tile.openstreetmap.fr/osmfr/{z}/{x}/{y}.png` (commuter sur `Locale.getDefault().language == "fr"`) ; sinon tuiles standard.
- Avant de choisir un serveur : télécharger une tuile de chaque source pour la même zone et comparer visuellement les étiquettes (vision).
