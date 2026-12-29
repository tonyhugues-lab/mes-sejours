package com.aurel.sejours.util

import com.aurel.sejours.data.Etape
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Distance à pied affichée sur une carte étape (km mémorisés dans
 *  etapes.marche_m), ou null si la ligne est masquée : masquée quand il n'y a
 *  pas d'étape précédente (les trajets ne comptent pas), qu'un trajet
 *  enregistré se trouve entre les deux points, que la précédente est l'hôtel
 *  du séjour, que la distance n'est pas encore calculée, ou que le segment est
 *  trop court (< 50 m, même seuil que le chip km de la journée). */
fun libelleDistanceAvant(
    etapes: List<Etape>,
    position: Int,
    hotelId: Long?
): String? {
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
    val km = etapes[position].marcheM ?: return null
    return libelleDistance(km)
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

/** Libellé compact de distance à pied (« 🚶 258 m »), null si masquée
 *  (non calculée ou segment < 50 m). */
fun libelleDistance(km: Double?): String? {
    val v = km ?: return null
    if (v < 0.05) return null
    return if (v < 1) "🚶 ${Math.round(v * 1000)} m"
    else "🚶 " + String.format(Locale.FRANCE, "%.1f km", v)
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