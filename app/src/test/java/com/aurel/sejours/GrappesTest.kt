package com.aurel.sejours

import com.aurel.sejours.util.Grappe
import com.aurel.sejours.util.disperser
import com.aurel.sejours.util.grouper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Helper pur [grouper] : clustering par grille pixel de la carte journée
 *  (maquette validée : cellule de 64 px, bulle numérotée dès ≥ 2 points).
 *  Logique JVM pure — aucune référence Android ni osmdroid. */
class GrappesTest {

    private val cell = 64.0

    @Test
    fun `quatre points dans la même cellule = un groupe de quatre`() {
        // Cellule (0,0) : tout ce qui est dans [0, 64) × [0, 64).
        val coords = listOf(
            1.0 to 2.0,
            63.0 to 63.0,
            32.5 to 0.0,
            0.0 to 63.9
        )
        val groupes = grouper(coords, cell)
        assertEquals(1, groupes.size)
        val g: Grappe = groupes[0]
        assertEquals(0 to 0, g.cellule)
        assertEquals(4, g.points.size)
        // Ordre d'entrée conservé au sein du groupe.
        assertEquals(coords, g.points)
    }

    @Test
    fun `points éloignés = groupes unitaires`() {
        val coords = listOf(
            10.0 to 10.0,   // cellule (0,0)
            200.0 to 10.0,  // cellule (3,0)
            10.0 to 300.0,  // cellule (0,4)
            500.0 to 500.0  // cellule (7,7)
        )
        val groupes = grouper(coords, cell)
        assertEquals(4, groupes.size)
        assertTrue(groupes.all { it.points.size == 1 })
        // Ordre d'apparition des cellules dans l'entrée conservé.
        assertEquals(
            listOf(0 to 0, 3 to 0, 0 to 4, 7 to 7),
            groupes.map { it.cellule }
        )
    }

    @Test
    fun `centre = moyenne des centres de cellule`() {
        // Deux cellules remplies ; le centre de chaque groupe est le centre
        // de sa cellule : ((col + 0,5) × 64, (lig + 0,5) × 64).
        val coords = listOf(
            70.0 to 10.0,   // cellule (1,0) → centre (96, 32)
            100.0 to 20.0,  // cellule (1,0) → même centre
            10.0 to 200.0   // cellule (0,3) → centre (32, 224)
        )
        val groupes = grouper(coords, cell)
        assertEquals(2, groupes.size)
        val g10 = groupes.first { it.cellule == 1 to 0 }
        assertEquals(96.0 to 32.0, g10.centrePixel)
        val g03 = groupes.first { it.cellule == 0 to 3 }
        assertEquals(32.0 to 224.0, g03.centrePixel)
    }

    @Test
    fun `pas de cellule vide dans le résultat`() {
        // Des points très éloignés laissent d'immenses cellules vides entre
        // eux : le résultat ne doit contenir que les cellules remplies.
        val coords = listOf(
            0.0 to 0.0,     // cellule (0,0)
            10000.0 to 0.0, // cellule (156,0) — 155 cellules vides entre
            0.0 to 20000.0  // cellule (0,312)
        )
        val groupes = grouper(coords, cell)
        assertEquals(3, groupes.size)
        assertEquals(
            setOf(0 to 0, 156 to 0, 0 to 312),
            groupes.map { it.cellule }.toSet()
        )
        // Chaque cellule renvoyée est non vide par construction.
        assertTrue(groupes.all { it.points.isNotEmpty() })
        // Et l'entrée vide ne produit aucun groupe (aucune cellule vide).
        assertTrue(grouper(emptyList(), cell).isEmpty())
    }

    // --- Dispersion des coordonnées identiques (éventail au grand zoom) ---

    private fun assertDecalage(
        attendu: Pair<Double, Double>,
        obtenu: Pair<Double, Double>,
        delta: Double = 1e-6
    ) {
        assertEquals(attendu.first, obtenu.first, delta)
        assertEquals(attendu.second, obtenu.second, delta)
    }

    @Test
    fun `deux coordonnées identiques = décalages opposés haut et bas`() {
        // k=2 : départ à -90° (haut de l'écran), pas de 180° → (0,-R) puis (0,+R).
        val r = 10.0
        val coord = 35.71425 to 139.7889 // « Achats Kappabashi »
        val decalages = disperser(listOf(coord, coord), r)
        assertEquals(2, decalages.size)
        assertDecalage(0.0 to -r, decalages[0])
        assertDecalage(0.0 to r, decalages[1])
    }

    @Test
    fun `trois coordonnées identiques = pas de 120 degrés`() {
        val r = 10.0
        val coord = 48.8566 to 2.3522
        val decalages = disperser(listOf(coord, coord, coord), r)
        assertEquals(3, decalages.size)
        // Chaque décalage reste sur le cercle de rayon R.
        for ((dx, dy) in decalages) assertEquals(r, Math.hypot(dx, dy), 1e-6)
        // Pas de 120° entre décalages consécutifs : cos(120°) = -0,5.
        val rCarre = r * r
        val cos01 = (decalages[0].first * decalages[1].first +
            decalages[0].second * decalages[1].second) / rCarre
        val cos12 = (decalages[1].first * decalages[2].first +
            decalages[1].second * decalages[2].second) / rCarre
        assertEquals(-0.5, cos01, 1e-6)
        assertEquals(-0.5, cos12, 1e-6)
    }

    @Test
    fun `quatre coordonnées identiques = croix`() {
        val r = 10.0
        val coord = 43.2965 to 5.3698
        val decalages = disperser(listOf(coord, coord, coord, coord), r)
        assertEquals(4, decalages.size)
        // -90°, 0°, 90°, 180° → haut, droite, bas, gauche : une croix.
        assertDecalage(0.0 to -r, decalages[0])
        assertDecalage(r to 0.0, decalages[1])
        assertDecalage(0.0 to r, decalages[2])
        assertDecalage(-r to 0.0, decalages[3])
    }

    @Test
    fun `coordonnée seule = décalage nul`() {
        // k=1 : rien à disperser, le marqueur reste sur son ancre.
        val decalages = disperser(listOf(35.71425 to 139.7889), 10.0)
        assertEquals(1, decalages.size)
        assertDecalage(0.0 to 0.0, decalages[0])
    }

    @Test
    fun `écart de 1e-7 degré = mêmes coordonnées, 1e-4 = distinctes`() {
        val r = 10.0
        // 1e-7 degré (< 1e-6) : arrondi identique → même point → k=2, dispersés.
        val pres = listOf(35.0 to 139.0, (35.0 + 1e-7) to 139.0)
        val decPres = disperser(pres, r)
        assertEquals(2, decPres.size)
        assertDecalage(0.0 to -r, decPres[0])
        assertDecalage(0.0 to r, decPres[1])
        // 1e-4 degré (~11 m, > 1e-6) : arrondis distincts → deux points seuls.
        val lointains = listOf(35.0 to 139.0, (35.0 + 1e-4) to 139.0)
        val decLoin = disperser(lointains, r)
        assertEquals(2, decLoin.size)
        assertDecalage(0.0 to 0.0, decLoin[0])
        assertDecalage(0.0 to 0.0, decLoin[1])
    }
}