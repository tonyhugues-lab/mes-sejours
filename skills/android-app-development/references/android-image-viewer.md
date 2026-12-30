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
- Double-tap : toggle fit ↔ fit×2,5 autour du point touché.
- Test sur émulateur : le pinch n'est pas injectable (`input`) ; vérifier par double-tap envoyé
  dans UNE commande shell (`input tap X Y; input tap X Y`) — voir `references/emulator-ui-testing.md`.
