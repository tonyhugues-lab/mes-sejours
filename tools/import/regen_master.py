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

Usage :
  python regen_master.py --odt-dir <dossier ODT> --master <json> [--documents <dossier>]
                         [--cache <dossier>] [--report <json>] [--dry-run] [--sync-etapes]

Format de sortie : DEUX listes identiques (journees racine + sejour.journees),
indent=2, UTF-8 non échappé, CRLF. Backup horodaté dans le scratch avant écriture (sauf
--dry-run). Aucun commit, aucune release : cet script ne fait que produire le master.
"""
import argparse, base64, datetime, glob, hashlib, html, json, os, re, shutil, subprocess, sys, zipfile
from urllib.parse import quote
from urllib.request import Request, urlopen

DATE_RE = re.compile(r'(\d{1,2})/(\d{1,2})/(\d{4})')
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
    """§2 : date JJ/MM/AAAA présente dans l'ODT = ancre (année conservée telle quelle ;
    une année incohérente avec le séjour est normalisée par l'appelant via master)."""
    for p in paras[:6]:  # titre / premières lignes
        m = DATE_RE.search(p)
        if m:
            return '%s-%02d-%02d' % (m.group(3), int(m.group(2)), int(m.group(1)))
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
                   'titre': norm(reste), 'desc': []}
            out.append(cur)
        elif cur is not None:
            if JOUR_RE.match(p) or DATE_RE.search(p):
                cur = None  # note de fin / gabarit : on coupe
            else:
                cur['desc'].append(p)
    for e in out:
        e['desc'] = '\n'.join(e['desc'])
    return out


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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--odt-dir', required=True)
    ap.add_argument('--master', required=True)
    ap.add_argument('--documents', default=None, help='sous-dossier documents/ (défaut: <odt-dir>/documents)')
    ap.add_argument('--cache', default=None, help='défaut: <dossier-master>/.import-cache')
    ap.add_argument('--report', default=None)
    ap.add_argument('--dry-run', action='store_true')
    ap.add_argument('--sync-etapes', action='store_true', help='ajoute au master les étapes ODT absentes')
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

    # 1. Parse ODT + ancrage
    odts = sorted(glob.glob(os.path.join(a.odt_dir, '*.odt')))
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
            rap['journées'].append({'titre': o['titre'], 'action': 'non appariée (absente du master)'})
            continue
        used.add(id(jour))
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
    if a.report:
        json.dump(rap, open(a.report, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
    json.dump(geo, open(geo_path, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
    json.dump(docs_cache, open(docs_path, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
    if not a.dry_run:
        scratch = os.environ.get('TMPDIR') or os.environ.get('SCRATCH') or os.path.expanduser('~')
        backup = os.path.join(scratch, 'master-backup-%s.json' % datetime.datetime.now().strftime('%Y%m%d-%H%M%S'))
        shutil.copyfile(a.master, backup)
        open(a.master, 'w', encoding='utf-8', newline='').write(out)
        rap['backup'] = backup
    print(json.dumps(rap, indent=2, ensure_ascii=False))


if __name__ == '__main__':
    main()