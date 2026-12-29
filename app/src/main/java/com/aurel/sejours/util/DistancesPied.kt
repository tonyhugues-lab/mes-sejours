package com.aurel.sejours.util

import android.os.Handler
import android.os.Looper
import com.aurel.sejours.Trajets
import java.util.Locale

/** Distance à pied entre deux étapes consécutives : vrai tracé OSRM quand la
 *  droite est sous [SEUIL_KM], sinon la droite elle-même (router plus de
 *  2 km à pied n'a pas de sens). Cache mémoire + callback thread principal ;
 *  la distance réelle est ensuite persistée dans marche_m. */
object DistancesPied {

    /** Au-delà de cette distance à vol d'oiseau, aucun routage OSRM. */
    const val SEUIL_KM = 2.0

    private val cache = HashMap<String, Double>()
    private val attentes = HashMap<String, MutableList<(Double) -> Unit>>()

    /** Injecte un récupérateur OSRM (tests unitaires) ; null = [Trajets]. */
    var recuperateur: ((Double, Double, Double, Double) -> Double?)? = null

    // Lazy : le Handler principal n'est touché que sur le chemin réseau.
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Vide le cache (tests unitaires). */
    fun viderCache() {
        cache.clear()
        attentes.clear()
    }

    private fun cle(al: Double, alo: Double, cl: Double, co: Double) =
        String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", al, alo, cl, co)

    /** Distance réelle connue pour le segment, null si pas encore calculée. */
    fun kmConnue(al: Double, alo: Double, cl: Double, co: Double): Double? =
        cache[cle(al, alo, cl, co)]

    /** Distance synchrone : cache, sinon droite si au-delà du seuil, sinon
     *  tracé OSRM (réseau !) avec repli sur la droite en cas d'échec. */
    fun distanceSync(al: Double, alo: Double, cl: Double, co: Double): Double? {
        val k = cle(al, alo, cl, co)
        cache[k]?.let { return it }
        val direct = haversineKm(al, alo, cl, co)
        if (direct > SEUIL_KM) {
            cache[k] = direct
            return direct
        }
        val reel = (recuperateur ?: Trajets::distancePiedKm).invoke(al, alo, cl, co)
        val km = reel ?: direct
        cache[k] = km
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
}