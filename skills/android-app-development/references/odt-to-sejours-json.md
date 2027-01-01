# Extraire un carnet de voyage ODT → JSON d'import « Mes Séjours »

L'utilisateur rédige ses journées de voyage en OpenDocument (.odt) dans un dossier numéroté
(ex. `C:\Users\<user>\Downloads\<Ville>\01 - <PLACES>.odt`). Recette vérifiée pour convertir un
fichier en JSON importable par l'app.

## 1. Lire l'ODT

- Un .odt est un **zip** : `content.xml` porte le texte, `Pictures/*` les images embarquées
  (cartes illustrées, photos) — extraire l'image de la journée qui correspond à la carte/plan
  comme image de couverture. Un carnet MULTI-JOURS peut porter plusieurs images : les mapper
  dans l'ordre des sections du document (Jour 1/2/3) via leur position dans `content.xml`
  (occurrences « Pictures/ » + titres/paragraphes précédents) ; écarter les images non
  cartographiques (photo d'icône, logo). Redimensionner avant base64 (vignette ≤ ~1000 px,
  JPEG q≈78) pour garder le JSON transportable.
- **Positionner chaque image dans le document** : scanner `content.xml` avec UN SEUL regex
  alternant `xlink:href="Pictures/([^"]+)"` et les paragraphes `((?:(?!xlink:href).)*?)`
  (le lookahead négatif empêche l'alternative paragraphe d'avaler une image — avec un regex
  naïf les images disparaissent du scan). Mémoriser le dernier paragraphe texte vu avant
  chaque image pour la rattacher. Image juste après le titre/parcours = carte d'ensemble →
  couverture ; image coincée entre deux sections d'étapes = image de cette étape → document
  lié à l'étape (voir §4).
- Paragraphes : regex `<text:p[^>]*>(.*?)</text:p>`, puis strip des tags internes et
  décodage des entités (`&amp;`…). Conserver l'ordre des paragraphes.
- **Piège nom de fichier** : les noms exportés LibreOffice/Word peuvent contenir des espaces
  insécables (U+00A0, ex. « … carte\xa0fini… »). Un chemin littéral en Python échoue en
  FileNotFoundError ; **globber par préfixe** (`glob(r'…\Tokyo\01*')`) au lieu du nom exact.
- **ODT « tableau aplati »** (observé sur les itinéraires multi-jours détaillés) : le tableau
  « Heure | Étape | Détails » est écrit avec UNE cellule par paragraphe — la regex mono-ligne
  « HH:MM – HH:MM titre » n'y trouve RIEN ; prévoir un parseur qui parcourt les paragraphes et
  fusionne les groupes de cellules (heure / titre / description), en fusionnant les titres
  repliés sur deux paragraphes (« Fushimi Inari + TOUR » / « COMPLET DU MONT INARI »).
- **ODT fragmenté (titres sur plusieurs paragraphes, horaires espacés)** : certains ODT
  (observé : journée Akihabara/Ryōgoku) répartisent le TITRE d'une étape sur des paragraphes
  consécutifs (« Départ » / « de l'appartement ») et portent des horaires avec espaces
  (« 08 h 20 – 09 h 30 », « 14 h », « 08 h 00 ») et des artefacts de liste (« |– »). Parseur :
  une ligne d'horaire = paragraphe matchant un motif « N h NN » (espaces tolérés) ; regrouper
  les paragraphes suivants du titre jusqu'au premier paragraphe « adresse : », à la description
  ou à la ligne d'horaire suivante ; ignorer les artefacts. Un ODT peut contredire son propre
  titre (préambule « samedi 15 mai 2027 » vs fichier « Lundi 10 mai 2027 ») : la date du
  titre/fichier est retenue, la contradiction est signalée dans le rapport — jamais tranchée en silence.
- **Piège `<text:line-break/>` (observé sur « 03 - YANAKA fini avec carte.odt »)** : un même `<text:p>` peut porter titre + adresse + texte de description séparés par des `<text:line-break/>` ; une extraction qui strippe les tags sans les convertir les fusionne (« … MIKADO PANAdresse : … JaponLe Grand Cèdre … »). Convertir `<text:line-break/>` en séparateur de paragraphe AVANT le strip des tags ; les collages SANS line-break (« des pieds.On y vient ») sont dans la source — les garder fidèles. Sections d'un ODT de journée : lignes d'horaire tolérantes (« 10h — TITRE » sans minutes, « 11h00 environ — ») ET titres sans horaire (« YUYAKE DANDAN — … », « ET TEAMLAB PLANETS ? ») ; arrêter au premier bloc post-journée (CHECK-LIST / Adresses récapitulatives / Modifications / Problèmes). Adresse Google-Maps collée au texte (« Adresse : Japon, 〒110-0002 Tokyo, … 1号栋Deux options… ») : ADRESSE_RE seule laisse la queue — couper jusqu'au dernier idéogramme. Réécriture des descriptions du maître depuis un ODT : aligner les sections ODT ↔ étapes maître par similarité de tokens (ratio ≥ 0.3 + description non vide) comme garde-fou avant écriture ; backup horodaté, miroir racine↔sejour réassigné, relecture du fichier après écriture.
- **Motif de ligne d'horaire tolérant (validé sur 13 ODT, 2027-01-01)** : `^\s*(puces ■☂★•⚪+)?(\d{1,2})\s*[hH:]\s*(\d{2})?(?:\s*[-–—à/]\s*(\d{1,2})\s*[hH:]\s*(\d{2})?)?(?:\s*environ?)?\s*(?:\([^)]*\))?\s*[-–—→:]?\s*(.+)$` — H majuscule (« 17H25 »), espaces internes (« 08 h 20 – 09 h 30 »), préfixes de puces, séparateurs de plage `-`/`–`/`à`/`/`, « environ », note entre parenthèses, `→` avant le titre. **Piège de backtrack** : une cellule d'heure pure (« 7h00–9h00 », « 09:30 », « 19:00+ ») matche ce motif par backtrack avec un « titre » = fragment (« 30 », « 9h00 ») → reclasser en cellule quand le titre capturé ne contient AUCUNE lettre (idéogrammes compris) ; normaliser les heures dans les DEUX formats (« 17h00 » ET « 17:00 » — un `nh()` qui ne gère que le « h » fait disparaître les heures des triplets).
- **Appariement étapes maître ↔ sections ODT (multi-ODT)** : filtrer les stopwords français dans les jetons (« de » seul fait matcher « Aéroport de Narita » avec n'importe quelle section) ; score = ratio d'intersection/min + **bonus +2 si l'heure de la section == heure de l'étape** (le ratio min sur-value les titres courts : « KAPPABASHI » 1.0 bat « Couteaux… » 0.67 alors que l'heure exacte tranche) ; repli = première section libre à heure égale. Sections non appariées : rattachées à l'étape ancre précédente (titre contenant trajet/direction/rejoindre/marche/retour → ancre SUIVANTE). Étapes sans section : « claim » sur une ligne de contenu (ratio ≥ 0.5), contenu jusqu'à la frontière time/cellule/STOP/■■.
- **Deux modes de parse** : lignes d'horaire présentes → mode « lignes » (cellules = contenu de tableau, formatées en triplets « HH:MM – titre : détails », frontière = prochaine time/cellule/STOP/encart ■■) ; aucune → mode « cellules » (chaque heure nue = section, titre = paragraphe suivant non-en-tête, en sautant les résidus « env. »/« environ »/« + » portés sur leur propre paragraphe). Encarts ■■ (≥2 puces) = contenu brut jusqu'à une ligne à puces inférieures ou time/STOP. STOP = check-list/carnet de tampon/récapitulatif/programme-heure/adresses récapitulatives/modifications/problèmes. Découpage multi-jours : « JOUR n » (Kyoto), « Jour n – » (Osaka), lignes-date JJ/MM/AAAA (Avion).
- **Réécriture en place du maître (17 journées, 2027-01-01)** : ne remplacer que si `len(nouvelle) > len(ancienne) + 10` (jamais rétrécir un maître déjà riche — les journées importées antérieurement avec texte complet sont conservées) ; jointure des paragraphes = `\n` ; plusieurs ODT/copies sur la même date → arbitrer par mtime et le signaler (doublon Kyoto racine vs Tokyo, Shinagawa 6 vs 8 sections).
- **Descriptions du maître : saut de ligne après chaque phrase** (préférence user, tranchée 2027-01-01) : césurer après `. ! ? …` seulement si la phrase suivante commence par une majuscule/chiffre/`«`/`"`/`(`/idéogramme ; protéger les abréviations (M, Mme, Mlle, etc., ex, cf, aph), les initiales (mot d'1 lettre) et ne jamais toucher aux nombres (« 100 000 », « 17h00. », décimales, « 24h/24 ») ni aux `\n` déjà présents (sauts de paragraphe de l'ODT, tableaux). Appliquer aux DEUX miroirs racine↔sejour ; backup avant. Un ODT peut porter une section en paragraphe continu (ex. Tennoji = 1 seul `<text:p>`) → la césure en phrases est ce qui la rend lisible dans l'app.
- **Contrôles portés par le document lui-même** : un ODT peut porter des consignes de traitement
  explicites (« Pour ce fichier ne pas calculer les positions GPS ») — scanner le texte brut
  pour ces contraintes AVANT tout géocodage et les respecter (zéro Nominatim, clés lat/lon
  omises au schéma master, le dire au rapport).
- **Découpage multi-jours** : marqueurs « JOUR n » ; quand ils sont absents ou ne couvrent
  qu'une partie du document (ODT de journées voyage : plusieurs dates, un seul marqueur),
  découper par **lignes-date distinctes JJ/MM/AAAA** — une section par date, la date du jour
  = sa ligne-date.

## 2. Structure typique du carnet

- Titre : « JOUR n » + noms de lieux séparés par →. Le « JOUR n » DU TEXTE fait foi pour la position dans le voyage ; le numéro de fichier (01, 02…) est un simple indice et peut ne pas correspondre (observé : fichier 01 contient « JOUR 4 », fichier 04 « JOUR 5 »). Si l'utilisateur ne connaît pas l'ordre, le déduire des contraintes internes aux documents (numéros « JOUR n » explicites, références de jour de semaine type « samedi et dimanche », jours de fermeture) puis exposer les hypothèses ; la date d'import reste modifiable dans l'app.
- **Règle générique de datation (demande utilisateur 2026-12-30) : le script de conversion/import ne doit JAMAIS forcer de dates.** (1) Si le carnet porte une date (imprimée sur la carte/la couverture, ou note explicite type « ajout de la date 17/05/2027 », « on va partir le 16 de Tokyo ») → elle est prise en compte telle quelle comme ancre, et les journées du même carnet se suivent naturellement (+1 jour par « Jour n »). (2) Si AUCUNE date : les dates des journées **se suivent selon la lecture des ODT** — ordre de lecture = marqueurs internes « JOUR n » d'abord, ordre des fichiers à défaut — en reprenant au lendemain de la dernière journée connue (ou du 1er jour du séjour) ; exposer la séquence retenue à l'utilisateur.
- Créneaux au format « 7h00 – 9h00 », « 11h45 – 13h00 », « 17h00/17h30+ » : chaque créneau
  porte un lieu, une description (paragraphes suivants), des adresses japonaises dans le texte
  (ex. 1-6-8 Jingumae), des notes à ne pas perdre (goshuin, tampons, horaires à revérifier).
- Le titre du fichier donne le nom de la journée (parties avant « → »).
- **Date imprimée sur le document ≠ date à attribuer** : la carte illustrée embarquée peut porter sa propre date (ex. « lundi 11 mai 2027 ») ; avant de la reprendre comme `date` de la journée, vérifier qu'elle ne collisionne pas avec une journée existante du JSON cible — l'import fusionne PAR DATE et remplace les étapes (écrasement silencieux d'une journée voisine). Collision → première date libre de la séquence, et le signaler à l'utilisateur.
- **Date ANCRÉE par le carnet = prioritaire sur l'ordre déduit** : scanner le texte brut de `content.xml` pour les motifs de date (jour de semaine + mois, `AAAA-MM-JJ`, `JJ/MM/AAAA`) AVEC leur contexte (±150 caractères) — une date seule posée sur une carte ne suffit pas (bullet précédent), mais une date portée par un titre de section ou par une note explicite du carnet (« ajout de la date 17/05/2027 », « on va partir le 16 de Tokyo ») ANCRE la journée : recalculer les dates des journées concernées dans le JSON maître (et le dire à l'utilisateur) plutôt que de conserver un ordre déduit périmé. Croiser avec la DB de l'app (`SELECT id, date, nom FROM journees`) pour exposer les écarts maître/app/document. Les dates en toutes lettres sans contexte de journée (résidus de gabarit LibreOffice type « 9 février 2024 », « 30 novembre 2026 ») ne sont PAS des ancres — seules les dates JJ/MM/AAAA et les notes explicites du carnet ancrent. Scan rapide « quels ODT portent une date ? » : `scripts/scan_odt_dates.py <dossier> [filtre]` — liste par fichier les dates JJ/MM/AAAA (ancres possibles), les dates en toutes lettres (résidus de gabarit à écarter) et les marqueurs « Jour n ».

## 3. Géocodage des lieux

- Nominatim (voir `references/osm-nominatim.md`) : ~1 req/s (sleep 1,1 s entre requêtes),
  User-Agent requis. Pour chaque lieu, requêter d'abord l'adresse complète, sinon le nom
  romanisé + « Tokyo ».
- En cas de miss (sanctuaires/stades), simplifier la requête (« Meiji Jingū, Tokyo », « Meiji Jingu Stadium, Shinjuku, Tokyo ») — les variantes romajisées/anglaises marchent mieux que les adresses japonaises complètes.
- **Vérifier le `display_name` renvoyé avant d'accepter le point** : une requête peut retomber sur un POI voisin (ex. « Hamarikyu Gardens » → un immeuble de Ginza) ; en cas de discordance, relancer avec le nom en langue locale (ex. 浜離宮恩賜庭園) — le nom japonais local hit le vrai POI.
- Géocodage EN LOT de toutes les étapes : suffixer ville+pays par journée (Tokyo/Osaka),
  maintain une table de substitution pour les noms colloquiaux (« teamLab Planets (option) »
  → « TeamLab Planets TOKYO », « Grande roue Don Quijote » → quartier), et ÉCARTER du lot ce
  qui n'est pas un POI : repas, soirées libres, mouvements « A → B » (pas de GPS pertinent).
  Deux passes suffisent (requête directe, puis variante/raccord au quartier) ; laisser null
  plutôt qu'inventer une position.
- **Avant de re-géocoder une journée lors d'une régénération : réutiliser les sources validées** — JSON d'import par journée déjà produit (étapes avec GPS + cover) et tables de géocodage (`geo*.json`) du scratch/projet ; ne re-géocoder que les lieux absents de ces sources. Re-géocoder un GPS déjà validé ré-expose aux misses Nominatim et peut casser des positions que l'utilisateur a validées.

## 4. Schéma du JSON d'import (clés en snake_case !)

```json
{
  "type": "mes-sejours",
  "version": 1,
  "sejour_cible": "<nom du séjour existant, ex. Japon>",
  "sejour": {
    "nom": "…", "date_debut": "…", "date_fin": "…", "pays": "…",
    "journees": [{
      "date": "YYYY-MM-DD",
      "nom": "<titre du fichier>",
      "couverture_b64": "<base64 NO_WRAP de l'image extraite de Pictures/>",
      "etapes": [{
        "heure": "07:00", "heure_fin": "09:00",
        "lieu": "…", "description": "…",
        "lat": 35.67, "lon": 139.70,
        "ordre": 1.0
      }]
    }]
  }
}
```

- `sejour_cible` : l'import ajoute la journée au séjour du même nom au lieu d'en créer un.
- **`journees` vit sous `sejour`** : l'importeur lit `sejour.journees` d'abord (la racine n'est qu'un repli toléré ; un fichier d'une journée doit donc mettre `journees` sous `sejour`). Le fichier MAÎTRE porte DEUX listes (racine + `sejour`) à garder identiques : avant un ajout, vérifier que leurs dates coïncident puis appendre le MÊME objet aux deux ; une copie racine périmée ne casse pas l'import mais fausse toute réplication offline du même format.
- **Un log de succès ne prouve pas une écriture** : le log `SEJOURS/APP: import JSON : séjour id N` et le toast « Séjour importé » s'affichent MÊME quand la boucle des journées n'a rien trouvé à écrire (imbrication erronée) — l'import « réussit » sans rien changer. Ne jamais conclure à un import réussi sans relire la DB (étape 5.3) : nom + comptage d'étapes des journées cibles.
- `couverture_b64` : l'import décode et écrit dans `filesDir/couvertures/`, et l'applique
  MÊME quand la journée existe déjà (fusion `couverture ?: exist.couverture`) — sans ça,
  ré-importer un JSON enrichi de covers ne change rien sur les journées existantes.
- **Documents liés aux étapes** : entrée dans `sejour.documents` (`nom`, `type`, `notes`,
  `lat`/`lon` du lieu, `fichier_nom`, `fichier_b64` compressée) + clé `"document": "<nom>"`
  sur l'étape correspondante ; l'import résout le lien par nom et écrit le fichier dans
  `filesDir/docs/<séjour>/`. L'export relit `fichier_b64` — le document survit au round-trip.
- **Post-traitement hors app = copies indépendantes** : après `json.load`, `d["journees"]`
  (racine) et `d["sejour"]["journees"]` sont deux listes DIFFÉRENTES ; enrichir l'une (GPS,
  covers) sans réassigner `d["sejour"]["journees"] = d["journees"]` laisse l'import lire la
  copie périmée — import « réussi », aucun changement en base, diagnostic impossible sans
  relire la DB. Réassigner (ou ne modifier qu'une seule liste) avant de réécrire le fichier.
- `ordre` = 1.0, 2.0… (position dans le voyage).
- **Clé du nom de journée = `nom`, jamais `titre`** : un sidecar écrit avec `titre` diverge du maître au merge (le maître et les sidecars existants portent `{date, nom, etapes}`) ; avant de livrer un sidecar (ou de le accepter d'un sous-agent), comparer `sorted(journée.keys())` à la clé journée du maître.

## Description d'étape = texte ODT sauf l'adresse (règle utilisateur 2026-12-31)

Le champ `description` d'une étape porte le texte de l'étape tel qu'écrit dans l'ODT (paragraphes suivants la ligne d'horaire), **sauf l'adresse** : segment « adresse : … » coupé de `adresse :` jusqu'au code postal (+ pays facultatif, + point collant), résidus de coupe (parenthèses vidées, espaces doublés) nettoyés (`nettoie_adresse`, regen_master) ; paragraphe entièrement adresse = paragraphe retiré. Applicable au parse ODT ET aux copies/écritures de sidecars. Les fragments d'adresse SANS marqueur « adresse : » (collés par d'anciennes générations) ne sont pas détectables : reparse de l'ODT si besoin.

## Couverture de journée (règle 2026-12-31)

La plus grande image de l'ODT couvrant la journée (> 100 ko, Thumbnails exclus ; redim. 1600 px + JPEG q82) devient `couverture_b64` de la journée (regen_master §2ter) ; une couverture déjà présente est conservée ; journée dont l'ODT n'a pas d'image (ex. Kyoto, Avion) : pas de couverture. Les ODT Downloadés de Drive doivent être copiés dans le dossier ODT local scanné par le pipeline. Ancre de date : `JJ/MM/AAAA` OU « jour mois-lettres AAAA » (« Vendredi 7 mai 2027 »).

## Nom des journées (règle utilisateur 2026-12-31)

Le `nom` d'une journée vient du **premier ODT qui la couvre** (ordre de découverte du dossier). Un ODT ultérieur sur la même date **ajoute des étapes sans toucher au nom** de la journée ; ne jamais proposer de renommage à l'utilisateur.

## Choix de la source : dossier local vs Google Drive

Quand l'utilisateur demande une génération de JSON à partir des ODT : présenter une liste de sélection (clarify) — dossier local (défaut) ou Google Drive. Si Google Drive : dossier partagé « Japon » id `1Y7RwEJAJyRKW0kHQVMiTu2cMIYXnFuN1` (public vérifié le 2026-12-31 ; si l'écran de connexion Google apparaît, le partage est redevenu restreint → s'arrêter et le signaler). Lister les fichiers au navigateur (lignes avec attribut `data-id`), télécharger chaque ODT via `curl 'https://drive.google.com/uc?export=download&id=<ID>'` (téléchargement anonyme vérifié) vers un dossier local de copie, puis lancer le pipeline (parseurs + regen_master.py + caches) sur les copies. Le dossier contient aussi un sous-dossier `documents/` (PDF à greffer selon §7). **Partage restreint (écran de connexion Google) : s'arrêter et le signaler — jamais de saisie d'identifiants** ; demander à l'utilisateur de passer le partage en « toute personne ayant le lien » ou de fournir une copie locale.
Envoi depuis un lien anonyme IMPOSSIBLE : l'UI Drive en navigation anonyme n'expose aucun contrôle d'envoi (pas d'`input[type=file]`, pas de bouton « Nouveau ») — un partage public ne donne que la lecture/téléchargement anonymes ; téléverser exige une session Google connectée (navigateur local avec accord utilisateur, ou envoi manuel par l'utilisateur), jamais une promesse d'upload depuis le lien public.
Repérer un fichier que l'utilisateur vient d'ajouter : relister le dossier et differ les `data-id` contre la liste précédente. **Seuls les fichiers .odt sont des fichiers de journée (règle utilisateur explicite)** : un Google Doc (« Document sans titre »…) n'est JAMAIS une journée, mais peut porter consignes et corrections — l'exporter en texte (`https://docs.google.com/document/d/<id>/export?format=txt`), signaler son contenu à l'utilisateur, et ne rien appliquer sans validation explicite (des corrections lues dans un document annexe ont déjà déclenché un « Stop »).

## Vitesse d'exécution (import)

- **Mono-passe** : regrouper parse → diff → écriture → rapport en UNE exécution de script (ou une seule série d'appels) ; chaque tour de réflexions entre deux outils coûte 30 à 130 s sur modèle local — c'est le poste de temps n°1 (mesuré : ~60 % du temps total d'une régénération).
- **Vérifier par le rapport de changements uniquement** : ne pas relire d'artefacts intermédiaires après écriture du master (risque d'artefacts périmés) ; le rapport (journées modifiées/ajoutées/supprimées, documents rattachés/créés, étapes géocodées, anomalies) EST la vérification.
- **Caches** : coords réutilisées du master par titre (ou heure+titre) — pas de Nominatim sauf étapes nouvelles ; dump ODT parsé réutilisable entre relances.

- **Un séjour sans hôtel pour certaines journées est NORMAL** (tous les hôtels ne sont pas réservés) : ne pas le signaler comme anomalie ni tenter d'y remédier lors de la génération ; seule la contradiction hôtel-réservation réel (dates réservées vs journées) mérite une question à l'utilisateur.

1. `adb push` du JSON (chemin Windows scratch, pas `/tmp` MSYS) dans Téléchargements.
2. Import via Menu principal → « Importer un séjour (JSON) » ; le picker français affiche
   « Téléchargements », bouton « ENREGISTRER »/fichier.
3. Vérifier en base via `run-as` (la journée est bien ajoutée au bon séjour, comptage des
   étapes) et screenshot de la page journée (bannière couverture + liste).
4. **Vérifier le chemin de fusion (état périmé du téléphone)** : un signalement « fichier absent
   sur mon téléphone » vient presque toujours d'un import INITIAL fait avec une app ou un JSON
   antérieurs (les b64 étaient ignorés) — pas d'un bug de la version courante. Pour le prouver :
   simuler cet état sur l'émulateur avant la ré-import (vider la colonne cible : `UPDATE documents
   SET fichier=NULL` + `rm` des fichiers dans `filesDir`, idem `couverture` pour les journées),
   ré-importer le JSON maître, puis relire la DB — c'est le seul chemin que le téléphone a pu
   emprunter, et le seul qui démontre que `fichier_b64`/`couverture_b64` se greffent sur un
   enregistrement EXISTANT (update, pas insert). Si la fusion passe, la réponse utilisateur est
   « mettre à jour l'app + ré-importer le JSON », pas un correctif de code.
5. Supprimer la journée témoin de l'émulateur (DELETE via sqlite3 sur le pull run-as,
   write-back par `run-as … cat >`). Les vraies données de l'utilisateur vivent sur son
   téléphone, pas sur l'émulateur.

## 6. Attacher l'ODT TEL QUEL (sans conversion ni JSON)

Quand l'utilisateur demande « ajoute ce document odt avec les autres » (le joindre à la liste
des documents du séjour, pas l'importer en étapes) : copier le fichier BRUT dans
`filesDir/docs/<sejourId>/` (`adb push` vers `/data/local/tmp` puis `run-as … sh -c 'cp …'` —
quoting et stdin dans `references/emulator-ui-testing.md`) + une ligne `documents`
(nom = titre du fichier, type `AUTRE`, date = jour du programme, notes = résumé d'une ligne).
Pas d'import JSON : elle s'ouvrira par une application externe un jour (comme les autres
fichiers non-image). **L'image de couverture de la journée fait partie de la procédure
d'import d'un ODT** : extraire l'image du plan depuis `Pictures/` (§1, regex alternée,
candidat = image suivant le titre/paragraphe d'objectif) et l'appliquer à la journée —
`couverture` en base pour l'émulateur (fichier copié sous `files/couvertures/`),
`couverture_b64` dans le JSON maître — même quand l'ODT n'est joint que comme document
et que la journée a été intégrée séparément. Vérifier dans l'onglet « Documents » du
séjour (capture) ET sur la bannière de la journée, pas seulement en base.

## 7. Le sous-dossier `documents/` du voyageur : pièces au niveau du SÉJOUR

- En important un dossier de voyage (`Downloads/<Ville>/` avec ses ODT numérotés), vérifier
  aussi le sous-dossier `documents/` : fichiers autonomes (PDF…) à attacher **au niveau du
  séjour** (onglet Documents du séjour), PAS à parser en journées/étapes. Observé dans
  `Tokyo/documents` (2026-12-30) : `Billet avion.pdf`, `Hotel Tokyo 07.05 au 16.05.pdf`.
- Lire le PDF (extraction de texte : pdftotext/pypdf) AVANT de classer : le nom de fichier
  ne suffit presque jamais (nom de l'hôtel, numéro de vol, horaires sont dedans).
- Types (`DocumentType` : AVION ✈️, HOTEL 🏨, SPECTACLE 🎭, TRANSPORT 🚆, RESTAURANT 🍽️,
  VISITE 🧭, AUTRE 📄) : billet d'avion → AVION (date/heure issues du PDF) ; réservation
  d'hôtel → HOTEL avec `date`/`date_fin` (motif « 07.05 au 16.05 » = jour.mois, année =
  celle du séjour) ; indécidable → AUTRE avec une note d'une ligne.
- Position (lat/lon) : géocoder (Nominatim) UNIQUEMENT si le document donne un nom/adresse.
  Un document HOTEL sans position est INERTE pour le lien hôtel↔journée et pour le marqueur
  hôtel (la Db ne retient que les HOTEL avec lat/lon non nuls) mais reste visible dans la
  liste ; le dire à l'utilisateur : c'est la Position du formulaire document qui active le lien.
- **Découverte générique, jamais de documents en dur** (demande utilisateur 2026-12-30) : le
  script/procedure LISTE le dossier `documents/` à chaque exécution, lit chaque fichier
  trouvé et décide de son sort — aucune liste de fichiers ni de types codée en dur dans le
  script ni dans le maître : le JSON maître ne porte que des documents DÉCOUVERTS dans le
  dossier (ou créés par l'utilisateur dans l'app).
- **Appariement avant création** : si le fichier découvert correspond à un document déjà
  présent dans le séjour (nom du document, nom d'entité lu dans le fichier — ex. le nom de
  l'hôtel dans le PDF de réservation vs le document hôtel positionné —, numéro de résa),
  **greffer le fichier sur ce document** (`fichier_nom` + `fichier_b64`) au lieu de créer une
  seconde entrée : un document du séjour ne doit pas exister deux fois, et une réservation
  ne crée JAMAIS un second document de type HOTEL quand un document hôtel positionné existe —
  elle devient sa pièce physique. Un document sans fichier physique ne doit rester que pour
  un document créé à la main dans l'app et pour lequel aucun fichier du dossier ne correspond.
- Si aucun document existant ne correspond : créer l'entrée (type/date déduits du contenu lu).
- Route d'intégration qui atteint le téléphone de l'utilisateur : JSON maître
  (`sejour.documents` : `nom`, `type`, `date`, `date_fin`, `notes`, `fichier_nom`,
  `fichier_b64`) + `sejour_cible` (les documents appariés par nom sont mis à jour sur place).
  Le push brut dans `filesDir/docs/<séjourId>/` + ligne `documents` (§6) ne sert qu'à la
  vérification sur l'émulateur.
- Vérification : capture de l'onglet « Documents » du séjour (fichier ouvertible) + relecture
  DB (nom/type/dates), jamais le seul log d'import.

## 8. Régénérer le fichier MAÎTRE (toutes les journées + documents)

- Le maître vit à la racine du repo projet (`<app>-journees-<année>.json`, ex.
  `japon-journees-2027.json`) : `indent=2`, UTF-8 non échappé, fins de ligne CRLF ;
  SAUVEGARDER une copie horodatée dans le scratch avant toute réécriture.
- Régénérer = PARTIR du maître existant et compléter, PAS reconstruire depuis les ODT :
  réutiliser les journées déjà importées (GPS/covers validés), insérer les journées
  manquantes depuis leur source validée (JSON par journée du scratch), appliquer les
  dates ancrées (§2), ajouter les documents du dossier `documents/` (§7) avec
  `fichier_b64` ; trier `journees` par date ; garder le miroir racine ↔ `sejour` (§4).
- **Changer une date de journée dans le maître crée des orphelins côté appareil** : l'import
  fusionne PAR DATE — les journées portant l'ancienne date survivent comme doublons. Après
  l'import de vérification sur l'émulateur, supprimer par id les journées orphelines
  (`DELETE FROM journees WHERE id IN (…)`) et relire la DB ; sur le téléphone de
  l'utilisateur, le dire pour qu'il supprime les orphelins.
- **Sidecars validés COPIÉS, pas re-géocodés** : les JSON d'import par journée posés à la
  racine du repo (`jour-*.json`, `*-journees-*.json`) dont la date est absente du maître sont
  copiés TELS QUELS dans le maître (étapes + GPS validés) ; un sidecar dont la date existe
  déjà dans le maître sans réécriture ODT plus récente est **ignoré et signalé**
 (« sidecar ignoré ») — jamais d'écrasement silencieux d'une journée.
- **Collision de date à contenu COMPLÉMENTAIRE → merge, pas remplacement** : si la date du
  sidecar existe déjà dans le maître mais que le contenu complète la journée (ex. étapes du
  soir ajoutées à une journée d'arrivée), présenter les options (remplacer / fusionner /
  renuméroter) ; si fusion : appendre les étapes du sidecar à la journée du maître, re-trier
  par `heure`, garder le `nom` du maître sauf demande explicite, miroir + backup horodaté
  avant écriture.
- **Collision de date = l'ODT le plus récent (mtime) gagne** : l'ODT plus ancien sur la même
  date est signalé « remplacée par un ODT plus récent ». Si l'utilisateur SUPPRIME ensuite le
  fichier le plus récent (doublon déclaré), la source de vérité = le fichier subsistant :
  réaligner dessus les sorties déjà produites (sidecars, étapes) et supprimer les sidecars
  construits depuis la source supprimée.
- **Idempotence mesurée** : sans ODT ni PDF modifié et caches en place, la régénération
  complète (parse → appariement → miroir → rapport) tient en ~200 ms et ne produit AUCUNE
  action (dry-run sans changement = rapport vide d'actions) ; dry-run d'abord, run réel
  ensuite, rapport = vérification. Ce qui coûte vraiment du temps : ODT nouveau/modifié
  (Nominatim 1 req/s), PDF modifié (miss du cache docs), réécriture d'une journée.
- Vérification : inspection du fichier (journées racine vs sejour, dates, comptes d'étapes,
  documents) + import sur l'émulateur + relecture DB (§5) ; le log d'import ne prouve rien.
