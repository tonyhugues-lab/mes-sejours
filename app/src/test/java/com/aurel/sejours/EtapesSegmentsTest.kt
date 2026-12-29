package com.aurel.sejours

import com.aurel.sejours.data.Etape
import com.aurel.sejours.util.segmentsMarche
import org.junit.Assert.assertEquals
import org.junit.Test

/** Helper pur [segmentsMarche] : segments pointillés tracés sur la carte
 *  journée entre étapes consécutives, avec les mêmes règles de visibilité
 *  que la distance affichée sur les cards étape. */
class EtapesSegmentsTest {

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
    fun `deux étapes consécutives positionnées avec distance = un segment`() {
        val lst = listOf(
            etape(1, 48.8, 2.3, marche = 1.2),
            etape(2, 48.81, 2.31, marche = 0.9)
        )
        assertEquals(listOf(0 to 1), segmentsMarche(lst, null))
    }

    @Test
    fun `trois étapes consécutives = deux segments`() {
        val lst = listOf(
            etape(1, 48.8, 2.3, marche = 1.0),
            etape(2, 48.81, 2.31, marche = 0.9),
            etape(3, 48.82, 2.32, marche = 0.8)
        )
        assertEquals(listOf(0 to 1, 1 to 2), segmentsMarche(lst, null))
    }

    @Test
    fun `trajet intercalé = segment masqué`() {
        val lst = listOf(
            etape(1, 48.8, 2.3, marche = 1.2),
            etape(2, trajet = true),
            etape(3, 48.81, 2.31, marche = 0.9)
        )
        // Le trajet couvre le segment 1→3, comme la card étape.
        assertEquals(emptyList<Pair<Int, Int>>(), segmentsMarche(lst, null))
    }

    @Test
    fun `précédente hôtel = segment masqué`() {
        val lst = listOf(
            etape(1, 48.8, 2.3, docId = 7, marche = 1.2),
            etape(2, 48.81, 2.31, marche = 0.9)
        )
        assertEquals(emptyList<Pair<Int, Int>>(), segmentsMarche(lst, 7))
    }

    @Test
    fun `distance non calculée = segment masqué`() {
        val lst = listOf(
            etape(1, 48.8, 2.3, marche = 1.2),
            etape(2, 48.81, 2.31) // marcheM null : pas de distance calculée
        )
        assertEquals(emptyList<Pair<Int, Int>>(), segmentsMarche(lst, null))
    }

    @Test
    fun `coordonnées manquantes = segment masqué`() {
        // Position de la précédente manquante.
        val sansPrev = listOf(
            etape(1, null, null, marche = 1.2),
            etape(2, 48.81, 2.31, marche = 0.9)
        )
        assertEquals(emptyList<Pair<Int, Int>>(), segmentsMarche(sansPrev, null))
        // Position de l'étape actuelle manquante.
        val sansCur = listOf(
            etape(1, 48.8, 2.3, marche = 1.2),
            etape(2, 48.81, null, marche = 0.9)
        )
        assertEquals(emptyList<Pair<Int, Int>>(), segmentsMarche(sansCur, null))
    }

    @Test
    fun `une seule étape = liste vide`() {
        assertEquals(
            emptyList<Pair<Int, Int>>(),
            segmentsMarche(listOf(etape(1, 48.8, 2.3, marche = 1.2)), null)
        )
        assertEquals(emptyList<Pair<Int, Int>>(), segmentsMarche(emptyList(), null))
    }

    @Test
    fun `étape trajet en position actuelle = jamais de segment`() {
        val lst = listOf(
            etape(1, 48.8, 2.3, marche = 1.2),
            etape(2, trajet = true, marche = 0.5)
        )
        assertEquals(emptyList<Pair<Int, Int>>(), segmentsMarche(lst, null))
    }
}