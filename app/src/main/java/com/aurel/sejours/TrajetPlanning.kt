package com.aurel.sejours

import com.aurel.sejours.data.DocumentItem
import com.aurel.sejours.data.Etape

/**
 * Aides pures de planification d'un trajet entre deux points, extraites du
 * dialogue « Trajet entre deux points » de [JourneeActivity] : heures lues
 * sur les points (étapes ou documents), proximité géographique, index de
 * sélection et index d'arrivée par défaut.
 *
 * Objet sans dépendance Android : testable en JVM pur ([TrajetPlanningTest]).
 */
object TrajetPlanning {

    /** Heure de FIN du point d'indice [i] (étape ou document) ; null sinon. */
    fun heureFinPoint(sources: List<Any?>, i: Int): String? =
        when (val s = sources.getOrNull(i)) {
            is Etape -> s.heureFin
            is DocumentItem -> s.heureFin
            else -> null
        }

    /** Heure du point d'indice [i] (étape ou document) ; null sinon. */
    fun heurePoint(sources: List<Any?>, i: Int): String? =
        when (val s = sources.getOrNull(i)) {
            is Etape -> s.heure
            is DocumentItem -> s.heure
            else -> null
        }

    /** [hhmm] moins 45 minutes, bouclée sur 24 h ; null si illisible. */
    fun moins45(hhmm: String): String? {
        val h = hhmm.substringBefore(":").toIntOrNull() ?: return null
        val m = hhmm.substringAfter(":", "").toIntOrNull() ?: return null
        val t = (((h * 60 + m - 45) % 1440) + 1440) % 1440
        return String.format(java.util.Locale.ROOT, "%02d:%02d", t / 60, t % 60)
    }

    /**
     * Heure de départ dérivée d'un couple (départ, arrivée) : heure de FIN
     * du point de départ si elle existe, sinon heure du point d'arrivée
     * moins 45 minutes ; null si les deux manquent.
     */
    fun heureDepartDerivee(sources: List<Any?>, iFrom: Int, iTo: Int): String? =
        heureFinPoint(sources, iFrom)
            ?: heurePoint(sources, iTo)?.let { moins45(it) }

    /**
     * Première étape (parmi les sources) à moins de 0,0005° du point
     * (distance euclidienne) ; null si aucune.
     */
    fun proche(sources: List<Any?>, lat: Double, lon: Double): Etape? =
        sources.filterIsInstance<Etape>().firstOrNull { e ->
            e.lat != null && e.lon != null &&
                Math.hypot(e.lat - lat, e.lon - lon) < 0.0005
        }

    /** Index d'un libellé dans la liste des points ; 0 si absent. */
    fun idx(labels: List<String>, texte: String): Int = Math.max(0, labels.indexOf(texte))

    /**
     * Index du point d'arrivée par défaut : l'étape 1 si elle figure dans
     * les points (à moins de 0,0005° près), sinon le dernier point
     * différent du premier ; à défaut, le dernier point de la liste.
     */
    fun idxArriveeDefaut(pts: List<Trajets.PointJournee>, etape1: Etape?): Int {
        var ti = pts.size - 1
        var trouve = false
        val lat1 = etape1?.lat
        val lon1 = etape1?.lon
        if (lat1 != null && lon1 != null) {
            for (i in 1 until pts.size) {
                if (Math.abs(pts[i].lat - lat1) < 0.0005 &&
                    Math.abs(pts[i].lon - lon1) < 0.0005
                ) { ti = i; trouve = true; break }
            }
        }
        if (!trouve) {
            for (i in pts.indices.reversed()) {
                if (pts[i].lat != pts[0].lat || pts[i].lon != pts[0].lon) {
                    ti = i
                    break
                }
            }
        }
        return ti
    }
}