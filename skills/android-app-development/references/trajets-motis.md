# Trajets bus/train : MOTIS Transitous et zones non couvertes

- API : `https://api.transitous.org/api/v6/plan?fromPlace=lat,lon&toPlace=lat,lon&time=AAAA-MM-JJTHH:mm:00±ZZ:ZZ`. Zone non couverte par les GTFS chargés = HTTP 200 avec `itineraries: []` (PAS d'erreur) ; fenêtre GTFS dépassée = message « outside of loaded timetable window » dans l'erreur.
- Diagnostic couverture : tester chaque point séparément (A↔centre, B↔centre) pour identifier le point non desservi ; comparer avec une ville couverte (téoin).
- V90 : quand 0 itinéraire et pas d'erreur de fenêtre, `Trajets.proposerCouverture` construit : 1) pied complet OSRM (polyline encodée Google, précision 6, dans `legGeometry`) ; 2) hybrides : anneau de 8 points sondés à 600 puis 1200 m autour de l'arrivée, requête MOTIS vers chaque point sondé, dernier leg WALK remplacé par OSRM depuis le début de sa géométrie (l'arrêt desservi), horaires décalés en ISO locaux.
- Le JSON synthétique suit le format MOTIS (legs mode/from/to/duration/startTime/endTime/legGeometry) → la fenêtre de sélection et l'enregistrement d'étape le traitent sans modification ; `legsGeo` lit `legGeometry` par leg.
- osmdroid : voir references/osmdroid-mapview.md (enfants du MapView, centre synchrone, bouton plein écran ⛶ et layout détail « carte en bas + contenu défilant »).
