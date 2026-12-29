package com.aurel.sejours.util

import com.aurel.sejours.data.Etape
import java.util.Locale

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
    if (km < 0.05) return null
    return if (km < 1) {
        "🚶 ≈ ${Math.round(km * 1000)} m de l'étape précédente"
    } else {
        "🚶 ≈ " + String.format(Locale.FRANCE, "%.1f km de l'étape précédente", km)
    }
}

private fun estTrajet(e: Etape) = e.trajetJson != null || e.description.startsWith("≈")