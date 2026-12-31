#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Régénération MONO-PASSE du JSON maître « Mes Séjours » depuis les carnets ODT.

Une seule exécution = parse des ODT → datation (§2 du skill) → recadrage des dates du
master → documents (§7) → écriture + rapport de changements. Pas de tour de réflexions
intermédiaires : le rapport EST la vérification.

Règle §8 : « régénérer = partir du maître existant et compléter, PAS reconstruire depuis
les ODT » — les étapes/GPS/couvertures validés du master sont conservés ; seuls la datation
et les documents sont resourcés ; les étapes présentes dans les ODT mais absentes du master
sont SIGNALÉES (jamais ajoutées d'office ; --sync-etapes pour les ajouter).

Caches durables dans <dossier-master>/.import-cache/ (gitignoré) :
  - geo.json   : titre normalisé → {lat, lon} — alimenté depuis le master à chaque run ;
                 seules les étapes nouvelles appellent Nominatim (1 req/s).
  - docs.json  : sha256 du fichier → {fichier_nom, type, doc_apparie} — si le fichier est
                 inchangé et que le document apparie existe en master, on réutilise le
                 fichier_b64 déjà présent sans relire le PDF ni relancer pdftotext.

--ajouter-jours : journées ODT ancrées sur une date absente du master → CRÉÉES.
  Un sidecar validé du dossier master (jour-*.json ou *-journees-*.json, hors master
  lui-même) couvrant la date prime : les journées sont COPIÉES telles quelles (pas de
  re-géocodage) — ex. Kyoto 17→21/05 et voyage 06/07/30/31/05. Sinon parse de l'ODT
  (sections par lignes-date) ; GPS cache geo → Nominatim (1 req/s, User-Agent ASCII
  strict) → omis ; un ODT portant la contrainte « ne pas calculer les positions GPS »
  voit toutes ses clés lat/lon omises (aucun appel Nominatim, aucune entrée cache geo).
  Réécriture : quand un ODT plus récent gagne une collision de date (l'ancien est
  signalé « remplacée »), la journée master prend SES ÉTAPES du sidecar jour-*.json de
  même date (ex. Yanaka.odt → jour-yanaka.json, 12/05) ; nom/couverture conservés.
  Les autres journées gardent le comportement §8. Le master est trié par date.

Usage :
  python regen_master.py --odt-dir <dossier ODT> --master <json> [--documents <dossier>]
                         [--cache <dossier>] [--report <json>] [--dry-run] [--sync-etapes]
                         [--ajouter-jours]

Format de sortie : DEUX listes identiques (journees racine + sejour.journees),
indent=2, UTF-8 non échappé, CRLF. Backup horodaté dans le scratch avant écriture (sauf
--dry-run). Aucun commit, aucune release : cet script ne fait que produire le master.
"""
import argparse, base64, copy, datetime, glob, hashlib, html, json, os, re, shutil, subprocess, sys, time, unicodedata, zipfile
from urllib.parse import quote
from urllib.request import Request, urlopen

DATE_RE = re.compile(r'(\d{1,2})/(\d{1,2})/(\d{4})')
DATE_MOIS_RE = re.compile(r'(?i)(\d{1,2})\s*(janvier|f[ée]vrier|mars|avril|mai|juin|juillet|ao[ûu]t|septembre|octobre|novembre|d[ée]cembre)\s*(\d{4})')
_MOIS = {m: i + 1 for i, m in enumerate(['janvier', 'fevrier', 'mars', 'avril', 'mai', 'juin', 'juillet', 'aout', 'septembre', 'octobre', 'novembre', 'decembre'])}
HEURE_RE = re.compile(r'^\s*(\d{1,2})[h:]\s*(\d{2})\s*[-–—]\s*(\d{1,2})[h:]\s*(\d{2})\s*(.*)$')
JOUR_RE = re.compile(r'(?i)^\s*jour\s*(\d+)\b')


def norm(s: str) -> str:
    """Espaces normalisés (U+00A0 inclus), comme dans la recette validée."""
    return re.sub(r'\s+', ' ', s.replace('\u00a0', ' ')).strip()


def odt_texte(path: str) -> list:
    """Paragraphes texte d'un .odt (zip → content.xml), un paragraphe par ligne."""
    xml = zipfile.ZipFile(path).read('content.xml').decode('utf-8', 'replace')
    xml = xml.replace('</text:p>', '\n').replace('</text:h>', '\n')
    paras = [norm(html.unescape(re.sub(r'<[^>]+>', '', p))) for p in xml.split('\n')]
    return [p for p in paras if p]


def ancre_date(paras: list) -> str:
    """§2 : date JJ/MM/AAAA ou « jour mois-lettres AAAA » présente dans l'ODT = ancre
    (année conservée telle quelle ; une année incohérente avec le séjour est normalisée
    par l'appelant via master)."""
    for p in paras[:6]:  # titre / premières lignes
        m = DATE_RE.search(p)
        if m:
            return '%s-%02d-%02d' % (m.group(3), int(m.group(2)), int(m.group(1)))
        m = DATE_MOIS_RE.search(p)
        if m:
            mois = ''.join(c for c in unicodedata.normalize('NFD', m.group(2).lower())
                           if not unicodedata.combining(c))
            if mois in _MOIS:
                return '%s-%02d-%02d' % (m.group(3), _MOIS[mois], int(m.group(1)))
    return ''


def titre_sans_date(paras: list) -> str:
    for p in paras[:3]:
        t = DATE_RE.sub('', p).strip(' ,-–—:')
        if t:
            return t
    return paras[0] if paras else ''


def etapes_odt(paras: list) -> list:
    """Créneaux détectés par regex d'heure en début de paragraphe ; description =
    paragraphes suivants jusqu'au prochain créneau."""
    out, cur = [], None
    for p in paras:
        m = HEURE_RE.match(p)
        if m:
            h1, m1, h2, m2, reste = m.groups()
            cur = {'heure': '%02d:%s – %02d:%s' % (int(h1), m1, int(h2), m2),
                   'titre': nettoie_adresse(norm(reste)), 'desc': []}
            out.append(cur)
        elif cur is not None:
            if JOUR_RE.match(p) or DATE_RE.search(p):
                cur = None  # note de fin / gabarit : on coupe
            else:
                c = nettoie_adresse(p)
                if c:
                    cur['desc'].append(c)
    for e in out:
        e['desc'] = '\n'.join(e['desc'])
    return out


LIEU_MOUVEMENT_RE = re.compile(r'^\s*(?:≈|→|marche|trajet|train|métro|metro|bus)\b', re.IGNORECASE)
GPS_INTERDIT_RE = re.compile(r'(?i)ne pas calculer les positions gps')
# Adresse ODT (« adresse : <rue>, <ville> <code postal>[, pays] ») : segment à retirer
# du titre et de la description (règle utilisateur 2026-12-31 : la description porte le
# texte de l'étape, sauf l'adresse). Coupe du « adresse : » jusqu'au code postal (+ pays
# facultatif, + point final collant) ; paragraphe entièrement adresse → paragraphe vide.
ADRESSE_RE = re.compile(r'(?i)adresse\s*:\s*.*?\d{3,4}[- ]?\d{4}(?:\s*,\s*[A-Z][a-z]+)?\.?\s*')


def nettoie_adresse(txt: str) -> str:
    m = ADRESSE_RE.search(txt)
    if m:
        txt = txt[:m.start()] + txt[m.end():]
        # résidus de la coupe : parenthèses vidées (« (, ) »), espaces doublés.
        txt = re.sub(r'\(\s*,?\s*\)', '', txt)
        txt = re.sub(r'\s{2,}', ' ', txt)
        return txt
    if re.match(r'(?i)\s*adresse\s*:', txt):
        return ''
    return txt


def ligne_heure_simple(p: str):
    """Ligne d'horaire tolérante : « 10h45 — TITRE », « 12:45 – TITRE »,
    « 09h30 - 10h15 — TITRE » (heure de fin facultative). (heure, heure_fin, titre)
    ou None."""
    m = re.match(r'^\s*(\d{1,2})[h:]\s*(\d{2})\s*(?:[-–—]\s*(\d{1,2})[h:]\s*(\d{2}))?\s*[-–—]?\s*(.*)$', p)
    if not m:
        return None
    h1, m1, h2, m2, titre = m.groups()
    return ('%02d:%s' % (int(h1), m1),
            ('%02d:%s' % (int(h2), m2)) if h2 else '',
            norm(titre))


def decouper_jours_odt(paras: list) -> list:
    """Découpe un ODT multi-journées par lignes-date pures (JJ/MM/AAAA) :
    [(date ISO, [paragraphes de la journée]), ...]. Le préambule (titre, contraintes)
    est ignoré pour les journées."""
    sections, cur_d, cur = [], None, []
    for p in paras:
        m = re.match(r'^\s*(\d{1,2})/(\d{1,2})/(\d{4})\s*$', p)
        if m:
            if cur_d is not None:
                sections.append((cur_d, cur))
            cur_d = '%s-%02d-%02d' % (m.group(3), int(m.group(2)), int(m.group(1)))
            cur = []
            continue
        if cur_d is not None:
            cur.append(p)
    if cur_d is not None:
        sections.append((cur_d, cur))
    return sections


def etapes_section(paras: list) -> list:
    """Étapes d'une section de journée : lignes d'horaire (ligne_heure_simple),
    description = paragraphes suivants jusqu'à la ligne d'horaire suivante."""
    out, cur = [], None
    for p in paras:
        hs = ligne_heure_simple(p)
        if hs:
            heure, fin, titre = hs
            cur = {'heure': heure, 'heure_fin': fin, 'titre': nettoie_adresse(titre), 'desc': []}
            out.append(cur)
        elif cur is not None:
            c = nettoie_adresse(p)
            if c:
                cur['desc'].append(c)
    for e in out:
        e['desc'] = '\n'.join(e['desc'])
    return out


def geocode_nominatim(lieu: str):
    """Nominatim — User-Agent ASCII strict (un tiret cadratin casse les en-têtes
    latin-1) ; l'appelant espacer 1 req/s. Retourne (lat, lon) ou (None, None)."""
    url = ('https://nominatim.openstreetmap.org/search?format=json&limit=1'
           '&accept-language=fr&q=' + quote(lieu))
    req = Request(url, headers={'User-Agent': 'MesSejours-import/1.0 (import personnel ODT sejours)'})
    try:
        with urlopen(req, timeout=30) as r:
            res = json.loads(r.read().decode('utf-8'))
        if res:
            return float(res[0]['lat']), float(res[0]['lon'])
    except Exception:
        pass
    return None, None


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 16), b''):
            h.update(chunk)
    return h.hexdigest()


def pdftext(path: str) -> str:
    try:
        r = subprocess.run(['pdftotext', '-layout', path, '-'], capture_output=True, timeout=30)
        return r.stdout.decode('utf-8', 'replace')
    except Exception:
        return ''


def image_couverture_b64(chemin_odt):
    """Plus grande image de l'ODT (> 100 ko, Thumbnails exclus) en base64.
    Redimensionnée à 1600 px max côté + JPEG q82 si PIL disponible, sinon octets bruts."""
    import zipfile, base64, io
    try:
        z = zipfile.ZipFile(chemin_odt)
        imgs = [(n, z.getinfo(n).file_size) for n in z.namelist()
                if n.lower().endswith(('.png', '.jpg', '.jpeg'))
                and 'thumbnail' not in n.lower()]
        imgs.sort(key=lambda x: -x[1])
        if not imgs or imgs[0][1] <= 100_000:
            return None
        data = z.read(imgs[0][0])
    except Exception:
        return None
    try:
        from PIL import Image
        im = Image.open(io.BytesIO(data)).convert('RGB')
        im.thumbnail((1600, 1600))
        buf = io.BytesIO()
        im.save(buf, 'JPEG', quality=82)
        data = buf.getvalue()
    except Exception:
        pass
    return base64.b64encode(data).decode('ascii')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--odt-dir', required=True)
    ap.add_argument('--master', required=True)
    ap.add_argument('--documents', default=None, help='sous-dossier documents/ (défaut: <odt-dir>/documents)')
    ap.add_argument('--cache', default=None, help='défaut: <dossier-master>/.import-cache')
    ap.add_argument('--report', default=None)
    ap.add_argument('--dry-run', action='store_true')
    ap.add_argument('--sync-etapes', action='store_true', help='ajoute au master les étapes ODT absentes')
    ap.add_argument('--ajouter-jours', action='store_true',
                    help='crée les journées ODT ancrées sur une date absente du master '
                         '(sidecar jour-*.json / *-journees-*.json en priorité : copie sans '
                         'géocodage ; sinon parse ODT + GPS cache→Nominatim→omis) ; remplace les '
                         'étapes des journées réécrites (collision de date gagnée par un ODT plus '
                         'récent) depuis le sidecar jour-*.json de même date ; trie par date')
    a = ap.parse_args()

    docs_dir = a.documents or os.path.join(a.odt_dir, 'documents')
    cache_dir = a.cache or os.path.join(os.path.dirname(os.path.abspath(a.master)), '.import-cache')
    os.makedirs(cache_dir, exist_ok=True)
    geo_path, docs_path = os.path.join(cache_dir, 'geo.json'), os.path.join(cache_dir, 'docs.json')
    geo = json.load(open(geo_path, encoding='utf-8')) if os.path.exists(geo_path) else {}
    docs_cache = json.load(open(docs_path, encoding='utf-8')) if os.path.exists(docs_path) else {}

    raw = open(a.master, 'rb').read().decode('utf-8')
    m = json.loads(raw)
    root = m['journees']

    # 1. Parse ODT + ancrage. Ordre : fichier ODT le PLUS RÉCENT d'abord — quand deux
    # ODT portent la même date (l'utilisateur réécrit une journée, ex. Yanaka.odt qui
    # remplace « 03 - YANAKA fini avec carte.odt »), le plus récent remplace le jour ;
    # l'ancien est signalé « remplacé » au rapport.
    odts = sorted(glob.glob(os.path.join(a.odt_dir, '*.odt')),
                  key=lambda f: os.path.getmtime(f), reverse=True)
    parse = []
    for f in odts:
        paras = odt_texte(f)
        parse.append({'fichier': os.path.basename(f), 'paras': paras,
                      'date': ancre_date(paras), 'titre': titre_sans_date(paras),
                      'etapes': etapes_odt(paras)})

    # 2. Recadrage des dates : journée master appariée par titre normalisé (la date peut
    #    avoir bougé côté ODT, le titre non), sinon par date.
    rap = {'journées': [], 'documents': [], 'étapes_ods_absentes': [], 'anomalies': []}
    used = set()
    pris = {}  # date → fichier ODT déjà apparié (le plus récent gagne la collision)
    rewrite_dates = set()  # dates d'une collision « remplacée » (ODT plus récent gagnant)
    creations = []         # ODT ancrés sur une date absente du master (--ajouter-jours)
    for o in parse:
        cle_t = o['titre'].lower()
        jour = None
        for j in root:
            if j.get('nom', '').lower().strip() == cle_t and id(j) not in used:
                jour = j; break
        if jour is None:
            # contenu réciproque : le titre ODT porte des préfixes (« JOUR 4 — », « Tokyo 2027 — »…)
            # que le nom du master n'a pas, et inversement — inclusio dans un sens ou l'autre.
            for j in root:
                nom = j.get('nom', '').lower().strip()
                if id(j) not in used and nom and (cle_t in nom or nom in cle_t):
                    jour = j; break
        if jour is None and o['date']:
            for j in root:
                if j.get('date') == o['date'] and id(j) not in used:
                    jour = j; break
        if jour is None:
            if o['date'] and o['date'] in pris:
                rap['journées'].append({'titre': o['titre'],
                                        'action': 'remplacée par un ODT plus récent (%s, même date)' % pris[o['date']]})
                rewrite_dates.add(o['date'])
            elif (a.ajouter_jours and o['date']
                  and o['date'] not in {x.get('date') for x in root}):
                creations.append(o)  # journée à créer — traitée après la boucle (§8 inchangé)
            else:
                rap['journées'].append({'titre': o['titre'], 'action': 'non appariée (absente du master)'})
            continue
        used.add(id(jour))
        if o['date']:
            pris[o['date']] = o['fichier']
        if o['date']:
            ancienne = jour.get('date')
            jour['date'] = o['date']
            if ancienne != o['date']:
                rap['journées'].append({'titre': o['titre'], 'action': 'date recadrée',
                                        'avant': ancienne, 'apres': o['date']})
        else:
            rap['journées'].append({'titre': o['titre'], 'action': 'aucune date ODT — date master conservée'})
        # cache geo alimenté depuis le master (clé = lieu, champ titre du schéma master)
        for e in jour.get('etapes', []):
            if e.get('lat') is not None and e.get('lieu'):
                geo[e['lieu'].lower().strip()] = {'lat': e['lat'], 'lon': e['lon']}
        # Étapes ODT absentes du master : un créneau ODT est reconnu s'il CHEVAUCHE un
        # créneau master de la journée (le master regroupe/scinde différemment des ODT :
        # 06:45–08:30 côté ODT vs 06:45–08:00 + 08:00–08:30 côté master = le même créneau).
        # Seuls les créneaux sans chevauchement (trajets non saisis, jamais vus) sont
        # signalés — jamais ajoutés d'office (§8), sauf --sync-etapes.
        def minutes(hhmm):
            h, _, mi = hhmm.partition(':')
            try:
                return int(h) * 60 + int(mi)
            except ValueError:
                return -1
        intervals_master = [(minutes(e.get('heure') or ''), minutes(e.get('heure_fin') or ''))
                            for e in jour.get('etapes', [])]
        vus = set()
        for e in o['etapes']:
            h1, _, h2 = e['heure'].partition(' – ')
            cle = (h1, h2, norm(e['titre']).lower())
            if not e['titre'] or cle in vus:
                continue
            vus.add(cle)
            a1, a2 = minutes(h1), minutes(h2)
            chevauche = any(b1 < a2 and a1 < b2 for b1, b2 in intervals_master if b1 >= 0 and b2 >= 0)
            if not chevauche:
                rap['étapes_ods_absentes'].append({'jour': o['titre'], 'heure': e['heure'],
                                                   'titre': e['titre']})
                if a.sync_etapes:
                    c = geo.get(norm(e['titre']).lower())
                    if c is None:
                        rap['anomalies'].append('étape « %s » sans coords en cache geo ni master : ajoutée avec GPS null' % e['titre'])
                        c = {'lat': None, 'lon': None}
                    jour['etapes'].append({'heure': h1, 'heure_fin': h2, 'lieu': e['titre'],
                                           'description': e['desc'], 'lat': c['lat'], 'lon': c['lon']})

    # 2bis. --ajouter-jours : création des journées absentes du master (sidecars validés
    # en priorité — copie sans re-géocodage — sinon parse ODT), réécriture des journées
    # dont un ODT plus récent gagne la date, puis tri par date.
    if a.ajouter_jours:
        master_abs = os.path.abspath(a.master)
        sidecars, used_sidecars = [], set()
        for pat in ('jour-*.json', '*-journees-*.json'):
            for f in sorted(glob.glob(os.path.join(os.path.dirname(master_abs), pat))):
                if os.path.abspath(f) == master_abs:
                    continue
                try:
                    sd = json.load(open(f, encoding='utf-8'))
                except Exception as exc:
                    rap['anomalies'].append('sidecar %s illisible : %s' % (os.path.basename(f), exc))
                    continue
                sidecars.append((os.path.basename(f),
                                 sd.get('journees') or (sd.get('sejour') or {}).get('journees') or []))

        def dates_master():
            return {x.get('date') for x in root}

        # (a) création : sidecar validé en priorité (copie brute, PAS de re-géocodage),
        # sinon parse de l'ODT (sections par lignes-date) avec GPS cache → Nominatim → omis.
        for o in creations:
            src = next(((nom, js) for nom, js in sidecars
                        if any(j.get('date') == o['date'] for j in js)), None)
            if src is not None:
                nom_f, js = src
                used_sidecars.add(nom_f)
                ajoutees = []
                for j in js:
                    if j.get('date') and j['date'] not in dates_master():
                        for e in j.get('etapes', []):
                            e['lieu'] = nettoie_adresse(e.get('lieu') or '')
                            e['description'] = nettoie_adresse(e.get('description') or '')
                        root.append(copy.deepcopy(j))
                        ajoutees.append(j)
                        for e in j.get('etapes', []):
                            if e.get('lat') is not None and e.get('lieu'):
                                geo[e['lieu'].lower().strip()] = {'lat': e['lat'], 'lon': e['lon']}
                rap['journées'].append({'titre': o['titre'], 'date': o['date'],
                                        'action': '%d journée(s) créée(s) — copie de %s (pas de géocodage)'
                                                  % (len(ajoutees), nom_f)})
                for j in ajoutees:
                    rap['journées'].append({'titre': j.get('nom') or j.get('date'),
                                            'action': 'journée ajoutée (copie du sidecar)',
                                            'date': j.get('date'), 'etapes': len(j.get('etapes', []))})
            else:
                interdit = any(GPS_INTERDIT_RE.search(p) for p in o['paras'])
                creees = 0
                for d, sec in decouper_jours_odt(o['paras']):
                    if d in dates_master():
                        continue
                    etapes = []
                    for e in etapes_section(sec):
                        step = {'heure': e['heure']}
                        if e['heure_fin']:
                            step['heure_fin'] = e['heure_fin']
                        step['lieu'] = e['titre']
                        step['description'] = e['desc']
                        if not interdit and e['titre'] and not LIEU_MOUVEMENT_RE.match(e['titre']):
                            c = geo.get(e['titre'].lower().strip())
                            if c is not None:
                                step['lat'], step['lon'] = c['lat'], c['lon']
                            else:
                                time.sleep(1.1)  # Nominatim : 1 req/s
                                lat, lon = geocode_nominatim(e['titre'])
                                if lat is not None:
                                    step['lat'], step['lon'] = lat, lon
                                    geo[e['titre'].lower().strip()] = {'lat': lat, 'lon': lon}
                        etapes.append(step)
                    root.append({'date': d, 'nom': o['titre'], 'etapes': etapes})
                    creees += 1
                    rap['journées'].append({'titre': o['titre'], 'action': 'journée créée (parse ODT)',
                                            'date': d, 'etapes': len(etapes),
                                            'gps': 'omis (contrainte ODT)' if interdit
                                            else 'cache geo → Nominatim → omis'})
                if not creees:
                    rap['journées'].append({'titre': o['titre'],
                                            'action': 'non appariée (absente du master)'})

        # (b) réécriture : sidecar jour-*.json dont la date est une date de collision
        # (un ODT plus récent y a remplacé un plus ancien) → la journée master prend SES
        # ÉTAPES du sidecar ; nom et couverture conservés.
        for nom_f, js in sidecars:
            if not nom_f.startswith('jour-'):
                continue
            for j in js:
                d = j.get('date')
                if d in rewrite_dates:
                    jour = next((x for x in root if x.get('date') == d), None)
                    if jour is None:
                        continue
                    anciennes = len(jour.get('etapes', []))
                    jour['etapes'] = copy.deepcopy(j.get('etapes', []))
                    for e in jour['etapes']:
                        e['lieu'] = nettoie_adresse(e.get('lieu') or '')
                        e['description'] = nettoie_adresse(e.get('description') or '')
                    for e in jour['etapes']:
                        if e.get('lat') is not None and e.get('lieu'):
                            geo[e['lieu'].lower().strip()] = {'lat': e['lat'], 'lon': e['lon']}
                    rap['journées'].append({'titre': jour.get('nom') or d,
                                            'action': 'étapes remplacées depuis %s '
                                                      '(réécriture ODT la plus récente)' % nom_f,
                                            'date': d, 'etapes_avant': anciennes,
                                            'etapes_apres': len(jour['etapes'])})
                elif nom_f not in used_sidecars and d in dates_master():
                    rap['journées'].append({'titre': nom_f,
                                            'action': 'sidecar ignoré (pas de réécriture ODT pour %s)' % d})

        # (c) tri par date
        root.sort(key=lambda j: j.get('date') or '')
        rap['journées'].append({'action': 'master trié par date', 'n_journees': len(root)})

    # 2ter. Couvertures : l'image du ODT couvrant la journée (le plus récent muni d'une
    # image > 100 ko) devient sa couverture_b64 ; une couverture déjà présente est
    # conservée. Journée sans ODT imageable : pas de couverture.
    for j in root:
        if j.get('couverture_b64'):
            continue
        d = j.get('date')
        for o in parse:  # parse est trié du plus récent au plus ancien
            if o['date'] != d:
                continue
            b64 = image_couverture_b64(os.path.join(a.odt_dir, o['fichier']))
            if b64:
                j['couverture_b64'] = b64
                rap['journées'].append({'titre': j.get('nom') or d,
                                        'action': 'couverture = image ODT %s' % o['fichier'],
                                        'date': d})
                break

    # 3. Documents : hash SHA-256 ; fichier inchangé + document apparie présent en master
    #    → réutilisation du fichier_b64 existant sans relecture (cache docs.json).
    docs_master = m['sejour'].get('documents', [])
    for f in sorted(glob.glob(os.path.join(docs_dir, '*'))):
        if not os.path.isfile(f):
            continue
        h = sha256_file(f)
        nom_f = os.path.basename(f)
        entree = docs_cache.get(h)
        doc = None
        for d in docs_master:
            if entree and d.get('fichier_nom') == entree.get('fichier_nom'):
                doc = d; break
        if doc is not None and doc.get('fichier_b64'):
            rap['documents'].append({'fichier': nom_f, 'action': 'cache hit — b64 master réutilisé',
                                     'doc': doc.get('nom') or doc.get('titre')})
            continue
        # miss : lecture + appariement générique (§7) — pdftotext si disponible
        texte = pdftext(f) if f.lower().endswith('.pdf') else ''
        rap['documents'].append({'fichier': nom_f, 'action': 'cache miss — appariement à faire (§7)',
                                 'apercu_texte': texte[:120]})
        docs_cache[h] = {'fichier_nom': nom_f, 'appariement': 'manuel (§7)'}

    # 4. Miroir + écriture
    m['sejour']['journees'] = m['journees']
    assert m['journees'] == m['sejour']['journees']
    out = json.dumps(m, indent=2, ensure_ascii=False).replace('\n', '\r\n')
    rap['dry_run'] = a.dry_run
    rap['dates_master'] = [j.get('date') for j in sorted(m['journees'], key=lambda x: x.get('date') or '')]
    scratch = os.environ.get('TMPDIR') or os.environ.get('SCRATCH') or os.path.expanduser('~')
    backup = os.path.join(scratch, 'master-backup-%s.json' % datetime.datetime.now().strftime('%Y%m%d-%H%M%S'))
    if not a.dry_run:
        rap['backup'] = backup
    if a.report:
        json.dump(rap, open(a.report, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
    json.dump(geo, open(geo_path, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
    json.dump(docs_cache, open(docs_path, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
    if not a.dry_run:
        shutil.copyfile(a.master, backup)
        open(a.master, 'w', encoding='utf-8', newline='').write(out)
    print(json.dumps(rap, indent=2, ensure_ascii=False))


if __name__ == '__main__':
    main()