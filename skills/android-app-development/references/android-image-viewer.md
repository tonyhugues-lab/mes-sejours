# Vue image plein écran zoomable + menu d'action d'un document

Recette vérillée (sejours v79+) pour « voir » un document image avec zoom au doigt, et le menu
Voir/Modifier qui l'ouvre.

## Menu d'action sur le chip document

Clic simple sur le chip « 📄 <nom> » d'une étape → `PopupMenu` ancré sur le chip avec deux items
« Voir » / « Modifier » :
- Voir → image (jpg/jpeg/png/webp/gif/bmp) → `ImageViewerActivity` (extra chemin absolu) ; sinon
  `FileProvider.getUriForFile(this, "$packageName.fileprovider", f)` + `ACTION_VIEW` avec le type
  résolu (`contentResolver.getType`) + `FLAG_GRANT_READ_URI_PERMISSION` ; sans fichier → toast.
- Modifier → éditeur de document existant (`EXTRA_DOC_ID` + `EXTRA_SEJOUR_ID`).
Le `paths.xml` du FileProvider doit couvrir `docs/` (déjà le cas dans sejours).

## ImageViewerActivity (ZoomableImageView)

- Fond noir, ImageView `ScaleType.MATRIX`, bouton ✕ en haut à droite (`x = largeur - 160dp`),
  retour système pour fermer.
- **Ajustement initial obligatoire** : `post { ajusterAuCadre() }` après `setImageDrawable`
  (largeur/hauteur = 0 avant layout). `fit = min(w/dw, h/dh)` ; `minScale = fit`,
  `maxScale = fit * 8` ; matrice = `postScale(fit)` + `postTranslate` de centrage. Oublier cet
  ajusté laisse l'image en haut-gauche à sa taille intrinsèque (« l'image est dans le coin »).
- Pincement : `ScaleGestureDetector.onScale` → `postScale(reel, reel, focusX, focusY)` avec
  `reel = nouveau/ancien`, puis clamp.
- Pan : à la MAIN dans `onTouchEvent` (ACTION_MOVE, deltas `x - lastX`), gardé par
  `scale > minScale && !scaleDetector.isInProgress` — NE PAS surcharger `onScroll` de
  `SimpleOnGestureListener` (échec de compilation «overrides nothing» sur ce SDK).
- `clampPan()` : translate contraint — si `dw > w` alors `tx coerceIn(w - dw, 0)` sinon recentrage
  `(w - dw)/2` (idem hauteur) ; delta appliqué par `postTranslate`.
- Double-tap : toggle fit ↔ fit×2,5 autour du point touché — au fit ZOOMER (×2,5), zoomé revenir au fit ; les branches inversées compilent et relisent bien en revue : les differer par diff pixel sur émulateur (capture avant/après) avant de livrer.
- Test sur émulateur : le pinch n'est pas injectable (`input`) ; vérifier par double-tap envoyé dans UNE commande shell avec intervalle contrôlé (`input tap X Y; sleep 0.15; input tap X Y`) — voir `references/emulator-ui-testing.md`.

## Arbitrage tactile : pinch sous enfants cliquables, page zoomable dans un pager

- **Un `OnTouchListener` posé sur un ViewGroup n'est consulté que si AUCUN enfant n'a pris la
targete tactile** : derrière des enfants cliquables (vignettes d'une grille RecyclerView avec
`setOnClickListener`), le premier doigt devient toujours la cible d'un enfant et le
`ScaleGestureDetector` ne voit jamais le second pointeur — le pincement meurt en silence alors que
le code « est bien branché ». Monter la détection en amont : surcharger **`Activity.dispatchTouchEvent`**
(premier maillon ViewRootImpl → DecorView → Window.Callback → hiérarchie, donc voit tous les
evenements quel que soit leur cible). Contrat : 1 pointeur → `super.dispatchTouchEvent` strict
(scroll/clic intacts) ; ≥2 pointeurs → événement consommé, `requestDisallowInterceptTouchEvent`
émis sur le parent intercepteur UNIQUEMENT aux transitions d'état, et UP final avalé (pas de clic
fantôme sur la vignette). Extraire la décision en logique pure testable (constantes d'actions
masquées + machine à états `toucheConsommee(action, nbPointeurs, pincementEnCours)`) : le geste
n'est pas injectable sur l'émulateur, les tests JVM portent la preuve.
- **Page zoomable dans un pager horizontal** (RecyclerView + `LinearSnapHelper`) : la page réclame
le geste au parent par `requestDisallowInterceptTouchEvent(true)` au DOWN seulement si elle est
déjà zoomée (ou pincement en cours) — au fit, le swipe doit changer de page ; réclamer aussitôt à
`ACTION_POINTER_DOWN` (pincement probable) ; relâcher au retour au fit et à UP/CANCEL. Sans ça le
pager vole le pan/pinch ; avec ça au fit, le swipe navigue.
- **`LinearSnapHelper` : un drag < moitié de la largeur de page repage la page courante** (snap vers
la page la plus proche) — ce n'est pas un bug ni un geste mort ; prouver une navigation par un drag
> moitié de page OU en visant une frontière de contenu dont le libellé change (deux pages d'un même
groupe portent le même texte — voir `references/emulator-ui-testing.md`).
- Recyclage d'un holder pager : `reinitialiser()` avant chaque bind (image vidée, matrice à
l'identité, geste rendu au parent) — sans ça une page recyclée garde l'état zoom de la photo
précédente.

## Slider journée : une page par photo, max UNE page par geste (user spec)

- Spec utilisateur : ouverte depuis la galerie journalière, la visionneuse est un slider
horizontal (RecyclerView + snap) à une page par photo de la journée ; la photo cliquée en
pleine écran avec zoom classique (pinch clampé fit↔×8, double-tap ×2,5/fit, zoom out clampé au
fit) ; un swipe horizontal au fit affiche la photo suivante/précédente ; la barre haute
« Étape N · jj/mm/aaaa hh:mm » et le bouton partager se mettent à jour à chaque page snapée ;
fallback mono-page (EXTRA_PATH seul) sans barre.
- Borne par geste (« même slide fort, une photo à la fois ») : sous-classe `LinearSnapHelper` et
clamp `findTargetSnapPosition` à `courante ± 1` (courante = index mis à jour au scroll IDLE) —
garantie STRUCTURELLE quelle que soit la vélocité du fling ou la distance du glisser ; en
complément sous-classe RecyclerView et bride la vélocité de fling (`override fun
fling(velocityX: Int, velocityY: Int): Boolean` — le type de retour Boolean est obligatoire).
- Un clamp trop bas (< ~2000 px/s sur un écran 1080 de large) rend les slides forts INACTIFS :
le fling bridé ne atteint plus la zone snap de la page suivante et le snap repage la page
courante — calibrer empiriquement (~4000 px/s) avec un discriminant d'INDICE (frontière de
groupe ou horodatage de photo), jamais la présence seule d'un libellé.
