"""EXEMPLE trip-specifique (Japon 2027) : régénération du JSON maître de CE séjour.
Les règles GÉNÉRIQUES (datation depuis les ODT sans dates forcées, découverte générique des
documents, deux listes identiques, indent=2 UTF-8 CRLF) sont dans
skills/android-app-development/references/odt-to-sejours-json.md (§2 datation, §7 documents).

Régénère le JSON maître « Mes Séjours » du séjour Japon :
- insère la journée Kappabashi + Asakusa (source : scratch/journee-kappabashi-asakusa.json) ;
- recale les dates des journées Osaka sur les dates imprimées du carnet ODT
  (« on va partir le 16 de Tokyo », « ajout de la date 17/05/2027 ») : Jour 1 = 17/05, 2 = 18/05, 3 = 19/05 ;
- ajoute les documents du sous-dossier Tokyo/documents (scratch/pdf-docs.json) ;
- maintient les DEUX listes (racine + sejour) identiques ; écrit avec indent=2, UTF-8, CRLF.
Sauvegarde préalable du fichier existant dans scratch/master-backup-<horodatage>.json.
"""
import copy
import json
import shutil
import time

MASTER = r'D:\IA\Android\apps\sejours\japon-journees-2027.json'
KAPP = r'C:\Users\Aurel\AppData\Local\hermes\cache\scratch\journee-kappabashi-asakusa.json'
PDFS = r'C:\Users\Aurel\AppData\Local\hermes\cache\scratch\pdf-docs.json'

DATES_OSAKA = {'Osaka 1': '2027-05-17', 'Osaka 2': '2027-05-18', 'Osaka 3': '2027-05-19'}

shutil.copyfile(MASTER, rf'C:\Users\Aurel\AppData\Local\hermes\cache\scratch\master-backup-{int(time.time())}.json')
d = json.load(open(MASTER, encoding='utf-8'))
sejour = d['sejour']

# 1. Divergence de dates Osaka (carnet ODT : départ de Tokyo le 16, jour 1 = 17/05).
for j in sejour['journees']:
    nom = (j.get('nom') or '')
    for prefix, date in DATES_OSAKA.items():
        if nom.startswith(prefix):
            if j['date'] != date:
                print(f'date recalée : {nom[:40]} {j["date"]} -> {date}')
            j['date'] = date

# 2. Journée Kappabashi + Asakusa (absente du maître).
k = json.load(open(KAPP, encoding='utf-8'))
kj = k['sejour']['journees'][0]
if not any((j.get('nom') or '').startswith('Kappabashi') for j in sejour['journees']):
    sejour['journees'].append(copy.deepcopy(kj))
    print('journée ajoutée :', kj['date'], kj['nom'], f"({len(kj.get('etapes', []))} étapes, cover {bool(kj.get('couverture_b64'))})")
else:
    print('journée Kappabashi déjà présente — ignorée')

# 2bis. Kawaii Monster Land : la note « Modifié » de l'ODT 01 fait foi (13h00–13h30)
# contre le tableau récapitulatif périmé (12h00–13h00) dont partait le maître.
for j in sejour['journees']:
    for e in j.get('etapes', []):
        if (e.get('lieu') or '').startswith('Kawaii Monster'):
            if e.get('heure') != '13:00' or e.get('heure_fin') != '13:30':
                print(f'heure corrigée : {e["lieu"]} {e.get("heure")}-{e.get("heure_fin")} -> 13:00-13:30')
            e['heure'] = '13:00'
            e['heure_fin'] = '13:30'

# 3. Documents du séjour (PDF de Tokyo/documents).
try:
    docs = json.load(open(PDFS, encoding='utf-8'))
except FileNotFoundError:
    docs = []
    print('ATTENTION : pdf-docs.json absent — documents PDF non ajoutés')
existants = {x.get('nom') for x in sejour.get('documents', [])} | {x.get('fichier_nom') for x in sejour.get('documents', [])}
for x in docs:
    if x.get('nom') in existants or x.get('fichier_nom') in existants:
        print('document déjà présent — ignoré :', x.get('nom'))
        continue
    sejour.setdefault('documents', []).append({
        'nom': x['nom'], 'type': x['type'], 'date': x.get('date'),
        'date_fin': x.get('date_fin'), 'heure': x.get('heure'),
        'heure_fin': x.get('heure_fin'), 'lat': None, 'lon': None,
        'notes': x.get('notes'), 'fichier_nom': x.get('fichier_nom'),
        'fichier_b64': x.get('fichier_b64'),
    })
    print('document ajouté :', x['nom'], '|', x['type'], '|', x.get('date'), '->', x.get('date_fin'))

# 4. Tri par date + miroir racine <-> sejour.
sejour['journees'].sort(key=lambda j: j['date'])
d['journees'] = copy.deepcopy(sejour['journees'])

with open(MASTER, 'w', encoding='utf-8', newline='\r\n') as f:
    json.dump(d, f, ensure_ascii=False, indent=2)

print('--- journée du maître régénéré :')
for j in sejour['journees']:
    print('  ', j['date'], '|', (j.get('nom') or '')[:50], '|', len(j.get('etapes', [])), 'étapes')
print('--- documents :')
for x in sejour.get('documents', []):
    print('  ', x.get('nom'), '|', x.get('type'), '|', x.get('date'), '->', x.get('date_fin'), '| b64', bool(x.get('fichier_b64')))