package com.aurel.sejours

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests unitaires de la logique pure de recherche galerie (sans Android). */
class GalerieTest {

    @Test
    fun bornesJourCouvreLaJournéeEntière() {
        val (debut, fin) = Galerie.bornesJour("2027-05-11")
        assertEquals(86400000L - 1, fin - debut)
    }

    @Test
    fun distanceMEnMetres() {
        // Un degré de latitude ≈ 111,19 km.
        val d = Galerie.distanceM(0.0, 0.0, 1.0, 0.0)
        assertTrue("distance=$d", d in 111000.0..111400.0)
        // Distance nulle.
        assertEquals(0.0, Galerie.distanceM(35.66, 139.73, 35.66, 139.73), 0.001)
        // Roppongi → gare de Tokyo ≈ 3,5 km (doit dépasser le rayon).
        val d2 = Galerie.distanceM(35.6595, 139.7296, 35.6812, 139.7671)
        assertTrue("distance=$d2", d2 > Galerie.RAYON_M)
    }

    @Test
    fun photosEtapeFiltreParRayonEtGps() {
        val r = Galerie.RAYON_M
        val proche = PhotoGalerie("content://x/1", 35.6595, 139.7296, "a.jpg")
        val limite = PhotoGalerie("content://x/2", 35.6595 + r / 111000.0 * 0.9, 139.7296, "b.jpg")
        val loin = PhotoGalerie("content://x/3", 35.6812, 139.7671, "c.jpg")
        val toutes = listOf(proche, limite, loin)
        val match = Galerie.photosEtape(toutes, 35.6595, 139.7296)
        assertEquals(listOf("a.jpg", "b.jpg"), match.map { it.nom })
        // Étape sans GPS : aucune photo.
        assertTrue(Galerie.photosEtape(toutes, null, null).isEmpty())
    }
}