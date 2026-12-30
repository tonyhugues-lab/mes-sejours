# Photos libres sans clé API — sources et choix

Décisions vérifiées pour alimenter des covers thématiques (pays, ville) sans clé API.

## Tableau de décision

| Source | Thème par recherche | Clé | Verdict |
|---|---|---|---|
| **Openverse** `api.openverse.org/v1/images/?q=<requête>&page_size=N` | oui (`q=japan landscape`…) | non | ✅ source principale : JSON `results[].url` = URL directe du fichier (Flickr staticflickr…), téléchargeable tel quel. Mettre un header `User-Agent` propre. |
| **Wikimedia Commons** `action=query&generator=search` | oui en théorie | non | ❌ CirrusSearch sature : `cirrussearch-too-busy-error` quasi systématique — non fiable. `list=categorymembers` fonctionne mais renvoie le contenu de la catégorie (drapeaux, cartes, photos historiques), pas des paysages. |
| **picsum.photos** `picsum.photos/id/<id>/W/H` | non (photos aléatoires stables par id) | non | ✅ uniquement pour placeholders génériques, pas pour un thème. |
| Unsplash / Pexels | oui | OUI | hors sujet ici (clé). |

## Patron éprouvé (covers — écran de choix internet)

L'app NE contient plus de carrousel/slider ni de cache disque : le choix d'une cover passe par un écran dédié (`CoverPickerActivity`) qui interroge Openverse à la demande. L'ancien mécanisme (cache `files/presets/<slug>/`, repli drawables génériques, bouton ↻ page aléatoire 1..5) a été retiré à la demande utilisateur.

1. **Requête préremplie la plus spécifique** : nom du pays (séjour) ou lieu de la première étape non-trajet (journée) — jamais une description d'itinéraire complète, la pertinence Openverse chute sur les phrases longues.
2. **Défilement infini, pas de pagination manuelle** : `page_size=20` ; un `OnScrollListener` (GridLayoutManager) déclenche le chargement de la page suivante quand `findLastVisibleItemPosition() >= urls.size - 6` ; gardes `loading` + `endReached` pour ne pas doubler les requêtes ; « Aucune image trouvée » seulement si la grille est vide. **Incrémenter le compteur `page` uniquement dans la branche de SUCCÈS du fetch** : un compteur figé fait que chaque `onScrolled` suivant re-télécharge la page 1 et la grille se remplit d'images en double (bug signalé par l'utilisateur) ; ne pas l'incrémenter en cas d'échec, sinon une page manque définitivement. Après scroll de test, vérifier par vision qu'aucune vignette n'apparaît deux fois.
3. **Téléchargement des vignettes en thread** (`inSampleSize=3`, cache `HashMap<url, Bitmap>`), `img.tag = url` posé avant le thread pour ignorer les binds périmés au recyclage.
4. **Choix = dialog de confirmation** (« Utiliser cette image ? ») puis téléchargement du fichier original dans `files/couvertures/<nom>.jpg` (nom stable par entité : `sejour_<id>.jpg`, `jour_<id>.jpg`) et `setResult` avec le chemin — l'écran d'édition n'a qu'à poser la cover.
5. **Header `User-Agent` propre** sur chaque appel Openverse.
6. **Nettoyer la requête avant l'API** (retirer emojis/symboles : `Regex("[^\\p{L}\\p{N} ]+")` → espace) : un lieu saisi avec emojis/flèches renvoie 0 résultat — dans un écran à grille, l'échec est visible immédiatement (contrairement à l'ancien repli silencieux sur des génériques).
7. Inspecter des planches de candidats en une seule vision si besoin : planche-contact HTML (grille `<img>` + légendes) → capture headless Chrome → un `vision_analyze` (recette dans `claude-design`, « Delivering Visuals in Chat »).
