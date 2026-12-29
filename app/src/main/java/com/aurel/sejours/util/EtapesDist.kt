package com.aurel.sejours.util

import com.aurel.sejours.data.Etape
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Distance à vol d'oiseau (km) entre deux points GPS (haversine). */
fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(dLon / 2) * sin(dLon / 2)
    return r * 2 * atan2(Math.sqrt(h), Math.sqrt(1 - h))
}

/** Distance à pied affichée sur une carte étape, ou null si la ligne est masquée :
 *  masquée quand il n'y a pas d'étape précédente (les trajets ne comptent pas),
 *  que la précédente est l'hôtel du séjour, qu'une position manque, ou que le
 *  segment est trop court (< 50 m, même seuil que le chip km de la journée). */
fun libelleDistanceAvant(
    etapes: List<Etape>,
    position: Int,
    hotelId: Long?
): String? {
    if (position <= 0) return null
    var prev: Etape? = null
    for (j in position - 1 downTo 0) {
        val ej = etapes[j]
        val trajet = ej.trajetJson != null || ej.description.startsWith("≈")
        if (!trajet) {
            prev = ej
            break
        }
    }
    val p = prev ?: return null
    if (hotelId != null && p.documentId == hotelId) return null
    val a = etapes[position]
    val al = a.lat ?: return null
    val alo = a.lon ?: return null
    val pl = p.lat ?: return null
    val plo = p.lon ?: return null
    val km = haversineKm(al, alo, pl, plo)
    if (km < 0.05) return null
    return if (km < 1) {
        "🚶 ≈ ${Math.round(km * 1000)} m de l'étape précédente"
    } else {
        "🚶 ≈ " + String.format(Locale.FRANCE, "%.1f km de l'étape précédente", km)
    }
}