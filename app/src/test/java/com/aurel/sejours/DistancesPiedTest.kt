package com.aurel.sejours

import com.aurel.sejours.util.DistancesPied
import com.aurel.sejours.util.haversineKm
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Segments à pied entre étapes : vrai tracé OSRM sous 2 km à vol d'oiseau,
 *  droite au-delà ; cache et repli en cas d'échec OSRM. */
class DistancesPiedTest {

    @Before
    fun avant() {
        DistancesPied.viderCache()
        DistancesPied.recuperateur = null
    }

    @Test
    fun `au-delà de 2 km la droite sans routage`() {
        var appels = 0
        DistancesPied.recuperateur = { _, _, _, _ ->
            appels++
            9.9
        }
        val km = DistancesPied.distanceSync(48.8, 2.3, 48.95, 2.35) // ~18 km
        assertEquals(0, appels)
        assertEquals(haversineKm(48.8, 2.3, 48.95, 2.35), km!!, 1e-9)
        // La droite est mémorisée : pas de second calcul.
        assertEquals(haversineKm(48.8, 2.3, 48.95, 2.35), DistancesPied.kmConnue(48.8, 2.3, 48.95, 2.35)!!, 1e-9)
        assertEquals(0, appels)
    }

    @Test
    fun `sous 2 km tracé réel puis cache`() {
        var appels = 0
        DistancesPied.recuperateur = { _, _, _, _ ->
            appels++
            1.234
        }
        assertEquals(1.234, DistancesPied.distanceSync(48.8, 2.3, 48.81, 2.31)!!, 1e-9)
        assertEquals(1, appels)
        assertEquals(1.234, DistancesPied.distanceSync(48.8, 2.3, 48.81, 2.31)!!, 1e-9)
        assertEquals(1, appels) // servis par le cache
    }

    @Test
    fun `échec OSRM repli sur la droite`() {
        DistancesPied.recuperateur = { _, _, _, _ -> null }
        val direct = haversineKm(48.8, 2.3, 48.81, 2.31)
        assertEquals(direct, DistancesPied.distanceSync(48.8, 2.3, 48.81, 2.31)!!, 1e-9)
    }

    @Test
    fun `demande avec cache callback immédiat`() {
        DistancesPied.recuperateur = { _, _, _, _ -> 0.5 }
        DistancesPied.distanceSync(48.8, 2.3, 48.81, 2.31)
        var recu = -1.0
        DistancesPied.demande(48.8, 2.3, 48.81, 2.31) { recu = it }
        assertEquals(0.5, recu, 1e-9)
    }

    @Test
    fun `demande au-delà du seuil droite immédiate`() {
        var appels = 0
        DistancesPied.recuperateur = { _, _, _, _ ->
            appels++
            7.7
        }
        var recu = -1.0
        DistancesPied.demande(48.8, 2.3, 48.95, 2.35) { recu = it }
        assertEquals(0, appels)
        assertEquals(haversineKm(48.8, 2.3, 48.95, 2.35), recu, 1e-9)
    }
}