# Google Maps URLs (sans clé API)

Table de décision — quelle URL employer selon ce qu'on veut montrer :

| Besoin | URL | Résultat |
|---|---|---|
| Carte simple centrée (AUCUN épingle) | `https://www.google.com/maps?q=<lat>,<lon>` (forme CLASSIQUE) | vue carte seule centrée sur le point — interprétée par toutes les versions de Maps |
| Carte simple (forme récente, zoom imposé) | `https://www.google.com/maps/@?api=1&map_action=map&center=<lat>,<lon>&zoom=<z>` | centre + zoom imposés — MAIS non interprétée par les vieilles versions de Maps (signalée « ne fonctionne pas » sur le téléphone de l'utilisateur) |
| Un seul lieu (épingle + fiche) | `https://www.google.com/maps/search/?api=1&query=<lat>,<lon>` (ou texte) | recherche centrée sur le point — forme des LIENS PAR ÉTAPE de l'app (bouton Maps sur chaque card d'étape) : coordonnée formatée `Locale.US` 6 décimales, virgule entre lat et lon ; vérifié émulateur API 34 (l'app Maps s'ouvre sur le point) |
| Plusieurs points | `https://www.google.com/maps/dir/<lat>,<lon>/<lat>,<lon>/…` | mode « trajet » : points A/B/C + tracé + panneau itinéraire |
| Liste de lieux partageable | `…/@?api=1&map_action=shortlist&place_ids=…` | exige des Place IDs Google (Places API) — inutilisable pour des coordonnées arbitraires |
| Navigation lancée | `google.navigation:q=<lat>,<lon>` | app Maps uniquement |

Règles durables :

- **Plusieurs épingles hors mode « trajet » : impossible** avec les URLs publiques de Maps (doc officielle « Maps URLs ») — le multi-point n'existe qu'en directions, le shortlist n'accepte que des Place IDs. Si l'utilisateur veut les points VISIBLES dans Maps, le mode trajet est le seul moyen ; sinon dessiner les épingles dans l'app (osmdroid) ou accepter une vue sans épingles.
- **Compatibilité d'abord : forme classique `https://www.google.com/maps?q=<lat>,<lon>`** pour une carte simple centrée — interprétée par toutes les versions de Maps (app comme navigateur). La forme `@?api=1&map_action=map` (qui ajoute le contrôle du zoom) exige un Maps récent et a été signalée inopérante sur le téléphone de l'utilisateur : ne la livrer qu'en secours, jamais par défaut.
- Le paramètre `api=1` est OBLIGATOIRE pour la forme `@?api=1&map_action=…` ; sans lui les paramètres ne sont pas interprétés comme Maps URLs.
- `ACTION_VIEW` sur un URL https ouvre l'app Maps si installée, sinon le navigateur : entourer `startActivity` d'un try/catch `ActivityNotFoundException` + toast.
- Zoom pour couvrir N points : centre = moyenne des coordonnées ; zoom déduit de l'étendue (span < 0.01° → 14-15 ; < 0.05° → 12 ; < 0.2° → 10 ; < 1° → 8 ; sinon 6) — même heuristique que la vue interne de l'app.
- Émulateur : Maps non connecté affiche son écran d'accueil (« Profitez d'une carte personnalisée ») — vérifier l'intent via `dumpsys activity activities | grep topResumedActivity` (com.google.android.apps.maps), pas via la capture.
