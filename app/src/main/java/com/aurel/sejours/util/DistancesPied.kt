package com.aurel.sejours.util

import android.os.Handler
import android.os.Looper
import com.aurel.sejours.Trajets
import java.util.Locale

/** Données mémorisées d'un segment à pied entre deux étapes consécutives :
 *  extrémités (lat/lon), distance (marche_m) et géométrie OSRM (trame_json,
 *  null si le segment n'a jamais été routé). Sert au pré-remplissage du
 *  cache [DistancesPied.peuplerCacheTrame] à l'ouverture d'une journée. */
data class SegmentTrame(
    val al: Double,
    val alo: Double,
    val cl: Double,
    val co: Double,
    val marcheM: Double? = null,
    val trameJson: String? = null
)

/** Distance à pied entre deux étapes consécutives : vrai tracé OSRM quand la
 *  droite est sous [SEUIL_KM], sinon la droite elle-même (router plus de
 *  2 km à pied n'a pas de sens). Cache mémoire + callback thread principal ;
 *  la distance réelle est ensuite persistée dans marche_m. La géométrie du
 *  chemin piéton ([trameSync] : couples [lat, lon] prêts pour GeoPoint) est
 *  mise en cache AVEC les km : un seul appel OSRM par paire de points. À
 *  l'ouverture d'une journée, [peuplerCacheTrame] recharge les caches depuis
 *  la persistance (marche_m / trame_json) : un segment déjà routé n'est
 *  jamais re-routé. */
object DistancesPied {

    /** Au-delà de cette distance à vol d'oiseau, aucun routage OSRM. */
    const val SEUIL_KM = 2.0

    private val cache = HashMap<String, Double>()
    private val cacheTrame = HashMap<String, List<DoubleArray>>()
    private val attentes = HashMap<String, MutableList<(Double) -> Unit>>()
    private val attentesTrame = HashMap<String, MutableList<(List<DoubleArray>?) -> Unit>>()

    /** Injecte un récupérateur OSRM (tests unitaires) ; null = [Trajets]. */
    var recuperateur: ((Double, Double, Double, Double) -> Double?)? = null

    /** Injecte un récupérateur de géométrie OSRM (tests unitaires) ;
     *  null = [Trajets]. Dès qu'un des deux hooks est posé, plus aucun
     *  réseau réel n'est émis (mode test). */
    var recuperateurTrame: ((Double, Double, Double, Double) -> List<DoubleArray>?)? = null

    // Lazy : le Handler principal n'est touché que sur le chemin réseau.
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Vide les caches (tests unitaires). */
    fun viderCache() {
        cache.clear()
        cacheTrame.clear()
        attentes.clear()
        attentesTrame.clear()
    }

    private fun cle(al: Double, alo: Double, cl: Double, co: Double) =
        String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", al, alo, cl, co)

    /** Distance réelle connue pour le segment, null si pas encore calculée. */
    fun kmConnue(al: Double, alo: Double, cl: Double, co: Double): Double? =
        cache[cle(al, alo, cl, co)]

    /** Distance synchrone : cache, sinon droite si au-delà du seuil, sinon
     *  tracé OSRM (réseau !) avec repli sur la droite en cas d'échec. Le km
     *  et la géométrie sont mis en cache ensemble (un seul appel par paire). */
    fun distanceSync(al: Double, alo: Double, cl: Double, co: Double): Double? {
        val k = cle(al, alo, cl, co)
        cache[k]?.let { return it }
        val direct = haversineKm(al, alo, cl, co)
        if (direct > SEUIL_KM) {
            cache[k] = direct
            return direct
        }
        val (reel, trame) = telecharger(al, alo, cl, co)
        val km = reel ?: direct
        cache[k] = km
        if (trame != null) cacheTrame[k] = trame
        return km
    }

    /** Distance asynchrone : callback immédiat si en cache (ou au-delà du
     *  seuil), sinon routage OSRM en arrière-plan puis callback sur le thread
     *  principal (repli droite en cas d'échec). */
    fun demande(
        al: Double, alo: Double, cl: Double, co: Double,
        onPret: (Double) -> Unit
    ) {
        val k = cle(al, alo, cl, co)
        cache[k]?.let {
            onPret(it)
            return
        }
        val direct = haversineKm(al, alo, cl, co)
        if (direct > SEUIL_KM) {
            onPret(distanceSync(al, alo, cl, co) ?: direct)
            return
        }
        val liste = attentes.getOrPut(k) { ArrayList() }
        liste.add(onPret)
        if (liste.size > 1) return // un routage déjà en cours pour ce segment
        Thread {
            val km = distanceSync(al, alo, cl, co) ?: direct
            cache[k] = km
            main.post {
                attentes.remove(k)?.forEach { it(km) }
            }
        }.start()
    }

    /** Géométrie du chemin piéton connue pour le segment (couples
     *  [lat, lon]), cache seul : null si pas encore calculée (au-delà du
     *  seuil, échec OSRM ou jamais demandée). */
    fun trameConnue(al: Double, alo: Double, cl: Double, co: Double): List<DoubleArray>? =
        cacheTrame[cle(al, alo, cl, co)]

    /** Géométrie synchrone : cache, sinon null si la paire est déjà résolue
     *  (un seul appel OSRM par paire), au-delà du seuil ou positions
     *  identiques. Sous le seuil : le MÊME appel OSRM que [distanceSync]
     *  (km + géométrie mis en cache ensemble). null en cas d'échec OSRM
     *  (la droite à vol d'oiseau est alors mémorisée comme km). */
    fun trameSync(al: Double, alo: Double, cl: Double, co: Double): List<DoubleArray>? {
        val k = cle(al, alo, cl, co)
        cacheTrame[k]?.let { return it }
        if (cache.containsKey(k)) return null // paire déjà résolue : pas de second appel
        val direct = haversineKm(al, alo, cl, co)
        if (direct > SEUIL_KM || (al == cl && alo == co)) return null
        val (reel, trame) = telecharger(al, alo, cl, co)
        cache[k] = reel ?: direct
        if (trame != null) cacheTrame[k] = trame
        return trame
    }

    /** Géométrie asynchrone : callback immédiat si en cache (ou si la paire
     *  est déjà résolue, au-delà du seuil, ou positions identiques), sinon
     *  routage OSRM en arrière-plan puis callback sur le thread principal
     *  (null en cas d'échec : la carte garde la droite). */
    fun demandeTrame(
        al: Double, alo: Double, cl: Double, co: Double,
        onPret: (List<DoubleArray>?) -> Unit
    ) {
        val k = cle(al, alo, cl, co)
        cacheTrame[k]?.let {
            onPret(it)
            return
        }
        if (cache.containsKey(k)) {
            onPret(null)
            return
        }
        val direct = haversineKm(al, alo, cl, co)
        if (direct > SEUIL_KM || (al == cl && alo == co)) {
            onPret(null)
            return
        }
        val liste = attentesTrame.getOrPut(k) { ArrayList() }
        liste.add(onPret)
        if (liste.size > 1) return // un routage déjà en cours pour ce segment
        Thread {
            val trame = trameSync(al, alo, cl, co)
            main.post {
                attentesTrame.remove(k)?.forEach { it(trame) }
            }
        }.start()
    }

    /** Pré-remplit les caches depuis la persistance d'une journée (étapes
     *  chargées) : pour chaque segment déjà routé (trame_json décodable,
     *  segment ≤ [SEUIL_KM]), dépose la géométrie dans le cache trame et la
     *  distance mémorisée (marche_m, km réels OSRM) dans le cache km —
     *  [kmConnue], [trameConnue] et [trameSync] répondent alors sans aucun
     *  appel réseau. Les segments non routés ne sont pas touchés : leur
     *  routage OSRM reste possible à la demande. */
    fun peuplerCacheTrame(segments: List<SegmentTrame>) {
        for (s in segments) {
            val json = s.trameJson ?: continue // non routé : on ne touche à rien
            if (haversineKm(s.al, s.alo, s.cl, s.co) > SEUIL_KM) continue
            val trame = decodeTrame(json) ?: continue
            if (trame.size < 2) continue
            val k = cle(s.al, s.alo, s.cl, s.co)
            cacheTrame[k] = trame
            s.marcheM?.let { cache[k] = it }
        }
    }

    /** Récupération unique km + géométrie : hooks de test s'ils sont posés
     *  (jamais de réseau réel en tests), sinon un seul appel OSRM avec
     *  géométrie complète ([Trajets.piedRouteSync]). */
    private fun telecharger(
        al: Double, alo: Double, cl: Double, co: Double
    ): Pair<Double?, List<DoubleArray>?> {
        val recKm = recuperateur
        val recTrame = recuperateurTrame
        if (recKm != null || recTrame != null) {
            return recKm?.invoke(al, alo, cl, co) to recTrame?.invoke(al, alo, cl, co)
        }
        val r = Trajets.piedRouteSync(al, alo, cl, co) ?: return null to null
        return r.first to r.second
    }
}