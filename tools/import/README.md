# tools/import — pipeline JSON maître ↔ ODT / documents

Ce dossier outille la **régénération du JSON maître** des séjours (fichier personnel, gitignoré)
depuis les carnets ODT et le dossier `documents/` du voyage.

## Règle générique (imposée par le propriétaire du projet)

Le script d'import **ne contient aucun document en dur et ne force aucune date** :

- **Datation** : une date présente dans l'ODT (JJ/MM/AAAA) est l'ancre de la journée ; sinon les
  dates se suivent selon la lecture des fichiers ODT (marqueur « Jour n » en tête).
- **Documents** : à chaque exécution, **lister le dossier `documents/`**, lire chaque fichier trouvé
  (nom d'entité, n° de résa/vol, dates lues dans le fichier), puis :
  - correspondance avec un document déjà présent (nom de document, entité, n° de résa) → **greffer**
    le fichier sur ce document (`fichier_nom` + `fichier_b64`) ;
  - aucune correspondance → créer l'entrée (type et dates déduits du contenu lu).

La procédure détaillée (odt2json, extraction PDF `pdftotext -layout`, appariement, pluriels,
deux listes identiques racine + `sejour`) vit dans
`skills/android-app-development/references/odt-to-sejours-json.md` (§2 datation, §7 documents).

## Contenu

- `exemples/` : scripts **trip-spécifiques** (Japon 2027) ayant servi à produire le maître courant —
  `build_pdf_docs.py` (extraction de 2 PDF vers des entrées de documents) et `merge_master.py`
  (régénération du maître : insertion d'une journée, recalage des dates Osaka, documents).
  Ils contiennent cette fois-ci des données de voyage en dur : **exemples de forme, pas des outils
  réutilisables tels quels** — chaque en-tête le rappelle.
- Aucun script générique n'est figé ici : la découverte des documents est une **procédure**
  (voir règle générique ci-dessus), pas une liste de fichiers.

## Mémo d'exécution (cette machine)

- ODT du voyage : `C:\Users\Aurel\Downloads\Tokyo\` (01…06 + Osaka) et `Tokyo\documents\`.
- Master : `D:\IA\Android\apps\sejours\japon-journees-2027.json` (gitignoré ; sauvegarde horodatée
  avant toute régénération).
- Écriture du maître : `indent=2`, UTF-8, CRLF ; les DEUX listes (`journees` racine et
  `sejour.journees`) restent identiques.