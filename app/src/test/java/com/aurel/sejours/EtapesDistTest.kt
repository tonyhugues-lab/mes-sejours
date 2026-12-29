package com.aurel.sejours

import com.aurel.sejours.data.Etape
import com.aurel.sejours.util.libelleDistanceAvant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EtapesDistTest {

    private fun etape(
        id: Long,
        lat: Double? = null,
        lon: Double? = null,
        trajet: Boolean = false,
        docId: Long? = null
    ) = Etape(
        id = id, journeeId = 1, ordre = id.toDouble(), lieu = "E$id",
        heure = null, heureFin = null, description = if (trajet) "≈ trajet" else "",
        lat = lat, lon = lon, lien = null, trajetJson = if (trajet) "{}" else null,
        documentId = docId, documentNom = null
    )

    @Test
    fun `pas d'étape précédente = pas de ligne`() {
        assertNull(libelleDistanceAvant(listOf(etape(1, 48.8, 2.3)), 0, null))
    }

    @Test
    fun `trajets ignorés pour la précédente`() {
        val lst = listOf(
            etape(1, 48.8, 2.3), etape(2, trajet = true), etape(3, 48.81, 2.3)
        )
        val s = libelleDistanceAvant(lst, 2, null)
        assertEquals("🚶 ≈ 1,1 km de l'étape précédente", s)
    }

    @Test
    fun `précédente hôtel = masquée`() {
        val lst = listOf(etape(1, 48.8, 2.3, docId = 7), etape(2, 48.9, 2.3))
        assertNull(libelleDistanceAvant(lst, 1, 7))
        // Sans hôtel dans le séjour, la ligne revient.
        assertEquals("🚶 ≈ 11,1 km de l'étape précédente", libelleDistanceAvant(lst, 1, null))
    }

    @Test
    fun `position manquante = masquée`() {
        val lst = listOf(etape(1), etape(2, 48.9, 2.4))
        assertNull(libelleDistanceAvant(lst, 1, null))
    }

    @Test
    fun `segment trop court = masquée`() {
        val lst = listOf(etape(1, 48.8, 2.3), etape(2, 48.8001, 2.3001))
        assertNull(libelleDistanceAvant(lst, 1, null))
    }

    @Test
    fun `format mètres et kilomètres`() {
        val lst = listOf(etape(1, 48.8, 2.3), etape(2, 48.805, 2.3))
        assertEquals("🚶 ≈ 556 m de l'étape précédente", libelleDistanceAvant(lst, 1, null))
    }
}