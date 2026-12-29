package com.aurel.sejours

import com.aurel.sejours.data.Etape
import com.aurel.sejours.util.distanceMarcheEntre
import com.aurel.sejours.util.estVolDOiseau
import com.aurel.sejours.util.libelleDistance
import com.aurel.sejours.util.libelleDistanceAvant
import com.aurel.sejours.util.libelleDistanceOiseau
import com.aurel.sejours.util.marcheImpossible
import com.aurel.sejours.util.minutesMarche
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EtapesDistTest {

    private fun etape(
        id: Long,
        lat: Double? = null,
        lon: Double? = null,
        trajet: Boolean = false,
        docId: Long? = null,
        marche: Double? = null
    ) = Etape(
        id = id, journeeId = 1, ordre = id.toDouble(), lieu = "E$id",
        heure = null, heureFin = null, description = if (trajet) "≈ trajet" else "",
        lat = lat, lon = lon, lien = null, trajetJson = if (trajet) "{}" else null,
        documentId = docId, documentNom = null, marcheM = marche
    )

    @Test
    fun `pas d'étape précédente = pas de ligne`() {
        assertNull(libelleDistanceAvant(listOf(etape(1, 48.8, 2.3, marche = 1.2)), 0, null))
    }

    @Test
    fun `distance mémorisée format kilomètres`() {
        val lst = listOf(etape(1, 48.8, 2.3), etape(2, 48.9, 2.3, marche = 11.119))
        assertEquals("🚶 11,1 km", libelleDistanceAvant(lst, 1, null))
    }

    @Test
    fun `distance mémorisée format mètres`() {
        val lst = listOf(etape(1, 48.8, 2.3), etape(2, 48.805, 2.3, marche = 0.5559))
        assertEquals("🚶 556 m", libelleDistanceAvant(lst, 1, null))
    }

    @Test
    fun `trajets ignorés pour chercher la précédente`() {
        val lst = listOf(
            etape(1, trajet = true), etape(2, 48.8, 2.3), etape(3, 48.81, 2.3, marche = 1.112)
        )
        assertEquals("🚶 1,1 km", libelleDistanceAvant(lst, 2, null))
    }

    @Test
    fun `trajet entre les deux = pas de distance`() {
        val lst = listOf(
            etape(1, 48.8, 2.3), etape(2, trajet = true), etape(3, 48.81, 2.3, marche = 1.112)
        )
        // Le segment 1→3 est couvert par le trajet 2 : pas de distance à pied.
        assertNull(libelleDistanceAvant(lst, 2, null))
    }

    @Test
    fun `précédente hôtel = masquée`() {
        val lst = listOf(etape(1, 48.8, 2.3, docId = 7, marche = 11.119), etape(2, 48.9, 2.3, marche = 11.119))
        assertNull(libelleDistanceAvant(lst, 1, 7))
    }

    @Test
    fun `distance non calculée = masquée`() {
        val lst = listOf(etape(1, 48.8, 2.3), etape(2, 48.9, 2.3))
        assertNull(libelleDistanceAvant(lst, 1, null))
    }

    @Test
    fun `segment très court = affiché`() {
        val lst = listOf(etape(1, 48.8, 2.3), etape(2, 48.8001, 2.3001, marche = 0.011))
        assertEquals("🚶 11 m", libelleDistanceAvant(lst, 1, null))
    }

    @Test
    fun `positions identiques = 0 m affiché`() {
        val lst = listOf(etape(1, 48.8, 2.3), etape(2, 48.8, 2.3, marche = 0.0))
        assertEquals("🚶 0 m", libelleDistanceAvant(lst, 1, null))
    }

    @Test
    fun `distanceMarcheEntre respecte trajet hôtel et positions`() {
        val prev = etape(1, 48.8, 2.3)
        val prevHotel = etape(2, 48.8, 2.3, docId = 7)
        assertNull(distanceMarcheEntre(null, false, 48.9, 2.3, null))
        assertNull(distanceMarcheEntre(prev, true, 48.9, 2.3, null))
        assertNull(distanceMarcheEntre(prevHotel, false, 48.9, 2.3, 7))
        assertNotNull(distanceMarcheEntre(prev, false, 48.9, 2.3, null))
    }

    @Test
    fun `marcheImpossible compare minutes de marche et écart horaire`() {
        // 3 km ≈ 36 min de marche : 10 min d'écart = impossible.
        assertTrue(marcheImpossible(3.0, "09:00", "09:10"))
        // 1 h d'écart : largement faisable.
        assertFalse(marcheImpossible(3.0, "09:00", "10:00"))
        // Heure manquante : seule une marche d'plus d'une heure signale.
        assertFalse(marcheImpossible(3.0, null, "09:10"))
        assertTrue(marcheImpossible(8.9, null, null))
        assertFalse(marcheImpossible(null, "09:00", "09:10"))
        // Franchissement de minuit géré.
        assertTrue(marcheImpossible(3.0, "23:50", "00:10"))
        // Petits segments jamais signalés (167 m même sans écart horaire).
        assertFalse(marcheImpossible(0.167, "18:00", "18:00"))
        assertEquals(36, minutesMarche(3.0))
    }

    @Test
    fun `libelleDistance formats`() {
        assertEquals("🚶 258 m", libelleDistance(0.258))
        assertEquals("🚶 1,1 km", libelleDistance(1.1))
        assertNull(libelleDistance(null))
        assertEquals("🚶 10 m", libelleDistance(0.01))
        assertEquals("🚶 0 m", libelleDistance(0.0))
    }

    @Test
    fun `libelleDistanceOiseau oiseau après la distance avant l'alerte`() {
        // Segment routé réel (trame) : pas d'oiseau, avec ou sans alerte.
        assertEquals("🚶 1,2 km", libelleDistanceOiseau(1.2, false, false))
        assertEquals("🚶 1,2 km ⚠️", libelleDistanceOiseau(1.2, true, false))
        // Segment à vol d'oiseau : oiseau après la distance, avant le ⚠️.
        assertEquals("🚶 1,2 km 🐦", libelleDistanceOiseau(1.2, false, true))
        assertEquals("🚶 1,2 km 🐦 ⚠️", libelleDistanceOiseau(1.2, true, true))
        // 0 m (positions identiques) : jamais d'oiseau.
        assertEquals("🚶 0 m", libelleDistanceOiseau(0.0, false, false))
        // Distance non calculée : pas de libellé.
        assertNull(libelleDistanceOiseau(null, false, true))
    }

    @Test
    fun `estVolDOiseau exige une trame absente et une distance non nulle`() {
        assertTrue(estVolDOiseau(null, 1.2))                        // pas de trame, km > 0
        assertFalse(estVolDOiseau("[[48.8,2.3],[48.9,2.4]]", 1.2))  // segment routé
        assertFalse(estVolDOiseau(null, 0.0))                       // positions identiques
        assertFalse(estVolDOiseau(null, null))                      // distance inconnue
    }
}