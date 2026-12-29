package com.aurel.sejours.util

import com.aurel.sejours.data.Etape
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Distance à pied affichée sur une carte étape (km mémorisés dans
 *  etapes.marche_m), ou null si la ligne est masquée : masquée quand il n'y a
 *  pas d'étape précédente (les trajets ne comptent pas), qu'un trajet
 *  enregistré se trouve entre les deux points ou que la précédente est
 *  l'hôtel du séjour. Un segment même nul (positions identiques) s'affiche. */
fun libelleDistanceAvant(
    etapes: List<Etape>,
    position: Int,
    hotelId: Long?
): String? {
    val idx = idxPrecedentSegment(etapes, position, hotelId) ?: return null
    val km = etapes[position].marcheM ?: return null
    return libelleDistance(km)
}

/** Index de l'étape réelle précédente pour le segment à pied : null si le
 *  segment est masqué (pas de précédente, précédente = hôtel du séjour ou
 *  trajet enregistré entre les deux points). */
fun idxPrecedentSegment(etapes: List<Etape>, position: Int, hotelId: Long?): Int? {
    if (position <= 0) return null
    var prevIdx = -1
    for (j in position - 1 downTo 0) {
        if (!estTrajet(etapes[j])) {
            prevIdx = j
            break
        }
    }
    if (prevIdx < 0) return null
    val p = etapes[prevIdx]
    if (hotelId != null && p.documentId == hotelId) return null
    for (j in prevIdx + 1 until position) {
        if (estTrajet(etapes[j])) return null
    }
    return prevIdx
}

/** Distance à pied (km) entre deux points GPS (haversine). */
fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(dLon / 2) * sin(dLon / 2)
    return r * 2 * atan2(Math.sqrt(h), Math.sqrt(1 - h))
}

/** Libellé compact de distance à pied (« 🚶 258 m »), null si non calculée.
 *  Tous les segments s'affichent, y compris 0 m (positions identiques). */
fun libelleDistance(km: Double?): String? {
    val b = libelleDistanceBrute(km) ?: return null
    return "🚶 $b"
}

/** Distance en clair, sans emoji : « 258 m », « 1,1 km » ; null si non
 *  calculée. Utilisée notamment par les trajets 100 % à pied. */
fun libelleDistanceBrute(km: Double?): String? {
    val v = km ?: return null
    if (v < 0) return null
    return if (v < 1) "${Math.round(v * 1000)} m"
    else String.format(Locale.FRANCE, "%.1f km", v)
}

/** Vitesse moyenne à pied retenue pour juger la faisabilité d'un segment. */
private const val VITESSE_MARCHE_KMH = 5.0

/** Minutes de marche pour un segment (allure moyenne 5 km/h). */
fun minutesMarche(km: Double): Int = Math.ceil(km / VITESSE_MARCHE_KMH * 60).toInt()

private fun hhmm(s: String?): Int? {
    val parts = s?.trim()?.split(":") ?: return null
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h * 60 + m
}

/** Minutes disponibles entre la fin de l'étape précédente et le début de la
 *  suivante ; null si l'une des heures manque. */
fun minutesDisponibles(finPrev: String?, debCur: String?): Int? {
    val fin = hhmm(finPrev) ?: return null
    val deb = hhmm(debCur) ?: return null
    var d = deb - fin
    if (d < 0) d += 1440
    return d
}

/** Vrai si le segment paraît impossible à pied : un segment de plus de 5 min
 *  de marche qui dépasse l'écart horaire disponible (fin de la précédente →
 *  début de la suivante), ou de plus d'une heure de marche quand aucune heure
 *  n'est renseignée. Les petits segments ne sont jamais signalés. */
fun marcheImpossible(km: Double?, finPrev: String?, debCur: String?): Boolean {
    val v = km ?: return false
    val mins = minutesMarche(v)
    if (mins <= 5) return false
    val disp = minutesDisponibles(finPrev, debCur)
    if (disp == null) return mins > 60
    return mins > disp
}

/** Variante « card étape » : même règle avec le km mémorisé et les heures des
 *  deux étapes (fin de la précédente = heureFin ou heure ; début = heure). */
fun marcheImpossibleAvant(etapes: List<Etape>, position: Int, hotelId: Long?): Boolean {
    val idx = idxPrecedentSegment(etapes, position, hotelId) ?: return false
    val p = etapes[idx]
    return marcheImpossible(etapes[position].marcheM, p.heureFin ?: p.heure, etapes[position].heure)
}

/** Libellé de distance ; si le segment paraît impossible à pied dans l'écart
 *  horaire, un panneau ⚠️ est ajouté à droite. */
fun libelleDistanceAvecAlerte(km: Double?, alerte: Boolean): CharSequence? {
    val base = libelleDistance(km) ?: return null
    return if (alerte) "$base ⚠️" else base
}

/** Vrai si le segment s'affiche à vol d'oiseau : aucune géométrie OSRM
 *  mémorisée (trame_json null) et distance non nulle. Les 0 m (positions
 *  identiques) restent sans oiseau. */
fun estVolDOiseau(trameJson: String?, km: Double?): Boolean =
    trameJson == null && (km ?: 0.0) > 0.0

/** Libellé de distance avec oiseau 🐦 pour un segment à vol d'oiseau :
 *  l'oiseau est placé après la distance et avant le ⚠️, ex.
 *  « 🚶 1,2 km 🐦 ⚠️ ». Un segment routé (trame réelle) passe
 *  volDOiseau = false et reste inchangé. */
fun libelleDistanceOiseau(km: Double?, alerte: Boolean, volDOiseau: Boolean): CharSequence? {
    val base = libelleDistance(km) ?: return null
    val oiseau = if (volDOiseau) " 🐦" else ""
    return if (alerte) "$base$oiseau ⚠️" else "$base$oiseau"
}

/** Segments à pied d'une journée avec leurs données mémorisées (distance +
 *  géométrie OSRM JSON) : mêmes règles de masquage que [segmentsMarche].
 *  Sert au pré-remplissage du cache [DistancesPied.peuplerCacheTrame] à
 *  l'ouverture, pour ne pas re-interroger l'API OSRM d'un segment déjà
 *  routé. */
fun segmentsTrameMemorisee(etapes: List<Etape>, hotelId: Long?): List<SegmentTrame> =
    segmentsMarche(etapes, hotelId).map { (pi, ci) ->
        val p = etapes[pi]
        val c = etapes[ci]
        SegmentTrame(p.lat!!, p.lon!!, c.lat!!, c.lon!!, c.marcheM, c.trameJson)
    }

/** Couples (indice précédente, indice actuelle) des segments à pied à tracer
 *  sur la carte journée : mêmes règles que la distance affichée sur la card
 *  étape ([idxPrecedentSegment] + position des deux étapes + distance
 *  calculée). Sert au tracé pointillé de [CarteJournee]. */
fun segmentsMarche(etapes: List<Etape>, hotelId: Long?): List<Pair<Int, Int>> {
    val out = ArrayList<Pair<Int, Int>>()
    for (position in etapes.indices) {
        if (estTrajet(etapes[position])) continue
        val prevIdx = idxPrecedentSegment(etapes, position, hotelId) ?: continue
        val p = etapes[prevIdx]
        val c = etapes[position]
        if (p.lat == null || p.lon == null) continue
        if (c.lat == null || c.lon == null) continue
        if (c.marcheM == null) continue
        out.add(prevIdx to position)
    }
    return out
}

/** Distance à pied (km) depuis l'étape réelle précédente, ou null : aucun calcul
 *  quand un trajet enregistré sépare les deux points, que la précédente est
 *  l'hôtel du séjour, ou qu'une position manque. */
fun distanceMarcheEntre(
    prev: Etape?,
    trajetEntre: Boolean,
    curLat: Double?,
    curLon: Double?,
    hotelId: Long?
): Double? {
    val p = prev ?: return null
    if (trajetEntre) return null
    if (hotelId != null && p.documentId == hotelId) return null
    val al = p.lat ?: return null
    val alo = p.lon ?: return null
    val cl = curLat ?: return null
    val co = curLon ?: return null
    return haversineKm(al, alo, cl, co)
}

private fun estTrajet(e: Etape) = e.trajetJson != null || e.description.startsWith("≈")