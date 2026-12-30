package com.aurel.sejours

import com.aurel.sejours.util.Grappe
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
}