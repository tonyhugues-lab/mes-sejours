# OSM Nominatim — geocoding search in Android apps

Free geocoding (POI, addresses) without API key; used for the place-search box in the `sejours` map picker.

## Request

GET `https://nominatim.openstreetmap.org/search?format=json&limit=6&accept-language=fr&q=<urlencoded>`

- Set a custom `User-Agent` header (e.g. `MesSejoursApp/1.0 (application personnelle)`) — Nominatim policy requires an identifiable client; default JVM/Android UAs get throttled or blocked.
- **User-Agent strictement ASCII** : tout caractère non-ASCII dans l'en-tête UA (tiret cadratin « — », accents) fait échouer la requête en encodage latin-1 des en-têtes — et fait échouer TOUTES les requêtes du script silencieusement (première passe de géocodage import : 0 résultat sur toutes les requêtes jusqu'à UA réécrit en ASCII).
- `accept-language=fr` returns French labels.
- Toujours demander `&addressdetails=1&namedetails=1` en plus de `accept-language=fr` : `namedetails` porte `name:fr` / `name:en` / `name:ja-Latn` (noms localisés ou romanisés) et `address` revient localisé en français.
- Ligne principale = le meilleur nom RÉEL : `name:fr` > `name:en` > `name:ja-Latn` > `name` — jamais `display_name` en ligne principale : c'est la chaîne d'adresse complète, donc une sous-ligne construite depuis l'adresse le répète mot pour mot (doublon observé sur des points japonais sans nom).
- Sous-ligne = type OSM traduit en français + composantes d'adresse (`road`, `neighbourhood`, `suburb`, `city`, `province`, `country`, dédupliquées, jointes « , ») — garder un petit dictionnaire fr des `type` courants et un repli par classe (`highway` → « Voie »).
- Quand le point n'a AUCUN nom réel (route, POI sans nom) : ligne principale = les composantes d'adresse jointes, sous-ligne = le type traduit seul — les deux lignes restent complémentaires au lieu de se dupliquer.

## Reverse geocoding (infos complémentaires d'un point)

GET `…/reverse?format=json&lat=<lat>&lon=<lon>&zoom=18&addressdetails=1&namedetails=1&accept-language=fr` — mêmes règles de lecture que la recherche. Dans l'app : alimente la ligne grise d'infos sous la position GPS du détail d'étape (helper partagé `util/PoiInfos.kt`, utilisé aussi par le picker) — mettre en cache par coordonnées (pas de re-fetch tant que lat/lon identiques), requête sur `Dispatchers.IO` via `lifecycleScope` + `withContext`, masquer la ligne en cas d'échec ou de résultat vide, et protéger la réponse tardive (re-comparer les coords en cache avant d'écrire le TextView).
- Parse with `org.json` (`JSONArray`/`JSONObject`); `lat`/`lon` are doubles.

## Threading

`HttpURLConnection` on the main thread throws `NetworkOnMainThreadException`: run the request in a plain `Thread`, post results with `runOnUiThread { }`. Show a "Recherche…" row first, then replace rows or "Aucun résultat".

## Query formulation

- Foreign POIs (e.g. Japanese places lifted from a travel diary): the full address line from the diary often misses or returns the wrong place — query with POI name + city (`Meiji Jingū, Tokyo`), add the borough when ambiguous (`Meiji Jingu Stadium, Shinjuku, Tokyo`); check `display_name` matches the expected city before trusting the coords.
- Quand une query romaji d'adresse japonaise ne renvoie rien, retenter avec (a) le nom local en kanji (`若松町 新宿区 東京`) ou (b) le code postal du quartier + ville (`162-0056+Shinjuku+Tokyo`) ; le centroïde du district postal est une position acceptable pour un hôtel dont la rue précise reste introuvable.

- Offline geocoding (scripts, JSON export generation): fetch with `curl` in the terminal (`-A 'MesSejours-app/1.0'`, output to an explicit Windows scratch path — MSYS `/tmp` is invisible to native tools); `web_extract` is for human-readable pages, not raw JSON endpoints.

## Rate limit

~1 request/second: fire one request per user tap, never poll or prefetch.

## Verified flow (sejours, MapPickerActivity)

Search row (EditText + button, `imeOptions="actionSearch"`) above the map → dynamic TextView rows in a results `LinearLayout` → row tap: pose marker, `map.controller.animateTo(point)` + `setZoom(15.0)`, hide results, remember the label → Confirmer returns lat/lon + name as intent extras so the caller pre-fills its lieu field.
