# -*- coding: utf-8 -*-
# EXEMPLE trip-specifique (Japon 2027) : extraction de 2 PDF vers des entrées de documents.
# La procédure GÉNÉRIQUE d'import des documents (découverte du dossier documents/ à l'exécution,
# lecture de chaque fichier, appariement aux documents déjà présents par entité/nom/résa,
# création seulement si aucune correspondance) est décrite dans
# skills/android-app-development/references/odt-to-sejours-json.md §7.
# Ne pas réutiliser ce script tel quel : il contient cette fois-ci des données de voyage en dur.
import base64, json, os

DOCS = r"C:\Users\Aurel\Downloads\Tokyo\documents"
OUT = r"C:\Users\Aurel\AppData\Local\hermes\cache\scratch\pdf-docs.json"

def b64file(name):
    with open(os.path.join(DOCS, name), "rb") as f:
        raw = f.read()
    return base64.b64encode(raw).decode("ascii")

billets_notes = ("Vol aller Genève (GVA) → Abou Dabi (AUH) le 6 mai 2027 à 10:45 (EY146, arrival 19:00), "
                 "correspondance 2h25, puis Abou Dabi → Tokyo Narita (NRT) le 6-7 mai 2027 à 21:25, arrivée 12:45 le 7 mai (EY800). "
                 "Retour Tokyo (NRT) → Abou Dabi le 30 mai 2027 à 18:00 (EY801, arrivée 00:20 le 31 mai), correspondance 2h05, "
                 "puis Abou Dabi → Genève (GVA) le 31 mai 2027 à 02:25, arrivée 07:10 (EY145). "
                 "Compagnie Etihad Airways, résa n° BFR-45775404, billet électronique n° 607-9234739174, au nom d'Aurélien Baccarelli.")

hotel_notes = ("Hébergement « Shinjuku Tokyo Apartment Near Wakamatsu-kawada Station », Shinjuku City, Japan. "
               "Arrivée vendredi 7 mai 2027, départ dimanche 16 mai 2027. "
               "Réservation n° 5535002289 au nom de Géraldine Dubois, payée le 27 oct. 2026 (montant 94 908).")

docs = [
    {
        "fichier_nom": "Billet avion.pdf",
        "type": "AVION",
        "date": "2027-05-06",
        "date_fin": "2027-05-31",
        "heure": "10:45",
        "heure_fin": "07:10",
        "lat": None,
        "lon": None,
        "nom": "Billet avion Tokyo",
        "notes": billets_notes,
        "outils": "pdftotext (poppler, /ucrt64/bin/pdftotext) en mode -layout",
        "texte_extrait": (
            "Billet électronique de votre réservation — Numéro de réservation : BFR-45775404 — "
            "Aurélien Baccarelli — Numéro de billet électronique : 607-9234739174. "
            "Départs, 6 mai 2027 : 10:45 Genève (GVA) Terminal T1 → 19:00 Abou Dabi (AUH) Terminal A, vol EY146, Etihad Airways, durée 6 h 15 min, classe Economy. "
            "Transfert 2 h 25 min. 21:25 Abou Dabi (AUH) 6 mai 2027 → 12:45 Tokyo Narita (NRT) 7 mai 2027, vol EY800, durée 10 h 20 min. "
            "Arrivées, 30 mai 2027 : 18:00 Tokyo (NRT) → 00:20 Abou Dabi (AUH) 31 mai 2027, vol EY801, durée 11 h 20 min. "
            "Transfert 2 h 05. 02:25 Abou Dabi (AUH) 31 mai 2027 → 07:10 Genève (GVA) 31 mai 2027, vol EY145, durée 6 h 45 min. "
            "Bagages : poids total ne dépassant pas 25 kg. Travix Nederland B.V."
        ),
    },
    {
        "fichier_nom": "Hotel Tokyo 07.05 au 16.05.pdf",
        "type": "HOTEL",
        "date": "2027-05-07",
        "date_fin": "2027-05-16",
        "heure": None,
        "heure_fin": None,
        "lat": None,
        "lon": None,
        "nom": "Réservation hôtel Tokyo",
        "notes": hotel_notes,
        "outils": "pdftotext (poppler, /ucrt64/bin/pdftotext) en mode -layout",
        "texte_extrait": (
            "Voici votre reçu — Numéro De Réservation : 5535002289. "
            "Vos coordonnées : Géraldine Dubois, geraldinedubois82@gmail.com, Date : 27 oct. 2026. "
            "Détails de la réservation : Nom de l'établissement : Shinjuku Tokyo Apartment Near Wakamatsu-kawada Station ; "
            "Adresse : Shinjuku City, Japan ; Numéro de réservation : 162-0056 / 5535002289. "
            "Arrivée : vendredi 7 mai 2027. Départ : dimanche 16 mai 2027. Montant payé le 27 oct. 2026 : 94 908. "
            "Reçu généré automatiquement — preuve de transaction, n'est pas une facture."
        ),
    },
]

for d in docs:
    d["fichier_b64"] = b64file(d["fichier_nom"])
    d["taille_b64_octets"] = len(d["fichier_b64"])

os.makedirs(os.path.dirname(OUT), exist_ok=True)
with open(OUT, "w", encoding="utf-8") as f:
    json.dump(docs, f, ensure_ascii=False, indent=2)

print("écrit:", OUT, os.path.getsize(OUT), "octets")
for d in docs:
    print(d["fichier_nom"], "b64:", d["taille_b64_octets"])