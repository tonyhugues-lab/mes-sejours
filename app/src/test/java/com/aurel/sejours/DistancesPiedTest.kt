package com.aurel.sejours

import com.aurel.sejours.util.DistancesPied
import com.aurel.sejours.util.SegmentTrame
import com.aurel.sejours.util.encodeTrame
import com.aurel.sejours.util.haversineKm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/** Segments à pied entre étapes : vrai tracé OSRM sous 2 km à vol d'oiseau,
 *  droite au-delà ; cache et repli en cas d'échec OSRM. La géométrie du
 *  chemin piéton (trame) est mise en cache avec les km : un seul appel OSRM
 *  simulé par paire de points. */
class DistancesPiedTest {

    @Before
    fun avant() {
        DistancesPied.viderCache()
        DistancesPied.recuperateur = null
        DistancesPied.recuperateurTrame = null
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

    // ------------------------------------------- géométrie du chemin piéton

    @Test
    fun `trame sous 2 km récupérée puis servie par le cache un seul appel par paire`() {
        var appelsKm = 0
        var appelsTrame = 0
        DistancesPied.recuperateur = { _, _, _, _ ->
            appelsKm++
            1.2
        }
        DistancesPied.recuperateurTrame = { _, _, _, _ ->
            appelsTrame++
            listOf(
                doubleArrayOf(48.8, 2.3),
                doubleArrayOf(48.805, 2.305),
                doubleArrayOf(48.81, 2.31)
            )
        }
        val t1 = DistancesPied.trameSync(48.8, 2.3, 48.81, 2.31)
        assertEquals(3, t1!!.size)
        // Un seul OSRM simulé par paire : km et trame viennent du même appel.
        assertEquals(1, appelsKm)
        assertEquals(1, appelsTrame)
        // La trame est en cache : second appel sans réseau simulé.
        val t2 = DistancesPied.trameSync(48.8, 2.3, 48.81, 2.31)
        assertSame(t1, t2)
        assertEquals(1, appelsKm)
        assertEquals(1, appelsTrame)
        // Les km sont aussi en cache (même appel) : distanceSync sans réseau.
        assertEquals(1.2, DistancesPied.distanceSync(48.8, 2.3, 48.81, 2.31)!!, 1e-9)
        assertEquals(1, appelsKm)
    }

    @Test
    fun `trame au-delà de 2 km nulle immédiate km haversine`() {
        var appels = 0
        DistancesPied.recuperateur = { _, _, _, _ ->
            appels++
            9.9
        }
        DistancesPied.recuperateurTrame = { _, _, _, _ ->
            appels++
            listOf(doubleArrayOf(48.8, 2.3), doubleArrayOf(48.95, 2.35))
        }
        assertNull(DistancesPied.trameSync(48.8, 2.3, 48.95, 2.35))
        val direct = haversineKm(48.8, 2.3, 48.95, 2.35)
        assertEquals(direct, DistancesPied.distanceSync(48.8, 2.3, 48.95, 2.35)!!, 1e-9)
        assertEquals(0, appels) // aucun OSRM au-delà du seuil
    }

    @Test
    fun `échec OSRM trame nulle km haversine`() {
        DistancesPied.recuperateur = { _, _, _, _ -> null }
        DistancesPied.recuperateurTrame = { _, _, _, _ -> null }
        val direct = haversineKm(48.8, 2.3, 48.81, 2.31)
        assertNull(DistancesPied.trameSync(48.8, 2.3, 48.81, 2.31))
        // Repli : la distance reste la droite à vol d'oiseau.
        assertEquals(direct, DistancesPied.distanceSync(48.8, 2.3, 48.81, 2.31)!!, 1e-9)
        assertNull(DistancesPied.trameConnue(48.8, 2.3, 48.81, 2.31))
    }

    @Test
    fun `demandeTrame avec cache callback immédiat`() {
        val trame = listOf(
            doubleArrayOf(48.8, 2.3),
            doubleArrayOf(48.81, 2.31)
        )
        DistancesPied.recuperateur = { _, _, _, _ -> 0.5 }
        DistancesPied.recuperateurTrame = { _, _, _, _ -> trame }
        DistancesPied.trameSync(48.8, 2.3, 48.81, 2.31)
        var recu: List<DoubleArray>? = null
        DistancesPied.demandeTrame(48.8, 2.3, 48.81, 2.31) { recu = it }
        assertSame(trame, recu)
    }

    @Test
    fun `demandeTrame au-delà du seuil callback nul immédiat`() {
        var appels = 0
        DistancesPied.recuperateurTrame = { _, _, _, _ ->
            appels++
            listOf(doubleArrayOf(48.8, 2.3), doubleArrayOf(48.95, 2.35))
        }
        var appele = false
        DistancesPied.demandeTrame(48.8, 2.3, 48.95, 2.35) { appele = true }
        assertEquals(true, appele)
        assertEquals(0, appels) // pas de routage au-delà du seuil
    }

    // ------------------------------------- pré-remplissage depuis la base

    @Test
    fun `peuplerCacheTrame sert km et trame sans aucun appel`() {
        var appels = 0
        DistancesPied.recuperateur = { _, _, _, _ ->
            appels++
            9.9
        }
        DistancesPied.recuperateurTrame = { _, _, _, _ ->
            appels++
            null
        }
        val trame = listOf(
            doubleArrayOf(48.8, 2.3),
            doubleArrayOf(48.805, 2.305),
            doubleArrayOf(48.81, 2.31)
        )
        DistancesPied.peuplerCacheTrame(
            listOf(
                SegmentTrame(
                    48.8, 2.3, 48.81, 2.31,
                    marcheM = 1.2, trameJson = encodeTrame(trame)
                )
            )
        )
        // km mémorisés servis sans réseau simulé.
        assertEquals(1.2, DistancesPied.kmConnue(48.8, 2.3, 48.81, 2.31)!!, 1e-9)
        assertEquals(1.2, DistancesPied.distanceSync(48.8, 2.3, 48.81, 2.31)!!, 1e-9)
        // trame décodée servie sans réseau simulé.
        val t = DistancesPied.trameSync(48.8, 2.3, 48.81, 2.31)
        assertNotNull(t)
        assertEquals(3, t!!.size)
        assertEquals(48.805, t[1][0], 1e-6)
        assertEquals(0, appels)
    }

    @Test
    fun `peuplerCacheTrame ignore non routé au-delà du seuil et illisible`() {
        var appels = 0
        DistancesPied.recuperateur = { _, _, _, _ ->
            appels++
            9.9
        }
        DistancesPied.recuperateurTrame = { _, _, _, _ ->
            appels++
            null
        }
        // Jamais routé (pas de JSON) : caches laissés vides, le routage OSRM
        // reste possible à la demande.
        DistancesPied.peuplerCacheTrame(
            listOf(SegmentTrame(48.8, 2.3, 48.81, 2.31, marcheM = 0.5, trameJson = null))
        )
        assertNull(DistancesPied.kmConnue(48.8, 2.3, 48.81, 2.31))
        assertNull(DistancesPied.trameConnue(48.8, 2.3, 48.81, 2.31))
        // Au-delà du seuil : trame JSON ignorée même si présente.
        DistancesPied.peuplerCacheTrame(
            listOf(
                SegmentTrame(
                    48.8, 2.3, 48.95, 2.35, marcheM = 18.0,
                    trameJson = encodeTrame(
                        listOf(doubleArrayOf(48.8, 2.3), doubleArrayOf(48.95, 2.35))
                    )
                )
            )
        )
        assertNull(DistancesPied.trameConnue(48.8, 2.3, 48.95, 2.35))
        // JSON illisible : ignoré aussi.
        DistancesPied.peuplerCacheTrame(
            listOf(
                SegmentTrame(
                    48.8, 2.3, 48.81, 2.31, marcheM = 1.0, trameJson = "passe pas du json"
                )
            )
        )
        assertNull(DistancesPied.trameConnue(48.8, 2.3, 48.81, 2.31))
        assertNull(DistancesPied.kmConnue(48.8, 2.3, 48.81, 2.31))
        assertEquals(0, appels) // le peuplement n'appelle jamais le réseau
    }
}