package com.aurel.sejours

import com.aurel.sejours.data.DocumentItem
import com.aurel.sejours.data.DocumentType
import com.aurel.sejours.data.Etape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tests unitaires de [TrajetPlanning] : aides pures de planification du
 * dialogue « Trajet entre deux points » (heures dérivées, proximité,
 * index de sélection et arrivée par défaut).
 *
 * JVM pur (pas de Robolectric) : [TrajetPlanning] ne dépend que des
 * modèles [Etape]/[DocumentItem] et de [Trajets.PointJournee].
 */
class TrajetPlanningTest {

    private fun etape(
        id: Long, heure: String? = null, heureFin: String? = null,
        lat: Double? = null, lon: Double? = null
    ) = Etape(
        id = id, journeeId = 1, heure = heure, lieu = "L$id", description = "",
        lat = lat, lon = lon, documentId = null, documentNom = null,
        heureFin = heureFin
    )

    private fun doc(
        id: Long, nom: String = "Hôtel", heure: String? = null, heureFin: String? = null,
        lat: Double? = null, lon: Double? = null
    ) = DocumentItem(
        id = id, sejourId = 1, nom = nom, type = DocumentType.HOTEL,
        date = null, heure = heure, fichier = null, notes = null,
        lat = lat, lon = lon, heureFin = heureFin
    )

    private fun pt(label: String, lat: Double, lon: Double) =
        Trajets.PointJournee(label, lat, lon)

    // ------------------------------------------------------------- heureFinPoint

    @Test
    fun heureFinPointLitLaFinDEtape() {
        val sources = listOf<Any?>(etape(1, heureFin = "10:30"))
        assertEquals("10:30", TrajetPlanning.heureFinPoint(sources, 0))
    }

    @Test
    fun heureFinPointLitLaFinDeDocument() {
        val sources = listOf<Any?>(doc(1, heureFin = "09:00"))
        assertEquals("09:00", TrajetPlanning.heureFinPoint(sources, 0))
    }

    @Test
    fun heureFinPointNullSiPasDeFinNiDeSource() {
        val sources = listOf<Any?>(etape(1, heure = "08:00"), "pas un point")
        assertNull(TrajetPlanning.heureFinPoint(sources, 0))
        assertNull(TrajetPlanning.heureFinPoint(sources, 1))
        assertNull(TrajetPlanning.heureFinPoint(sources, 9)) // index hors liste
    }

    // ---------------------------------------------------------------- heurePoint

    @Test
    fun heurePointLitLaHeureDEtapeOuDeDocument() {
        val sources = listOf<Any?>(etape(1, heure = "08:15"), doc(2, heure = "09:45"))
        assertEquals("08:15", TrajetPlanning.heurePoint(sources, 0))
        assertEquals("09:45", TrajetPlanning.heurePoint(sources, 1))
        assertNull(TrajetPlanning.heurePoint(sources, 2))
    }

    // ------------------------------------------------------------------ moins45

    @Test
    fun moins45RetardeDeQuaranteCinqMinutes() {
        assertEquals("09:45", TrajetPlanning.moins45("10:30"))
        assertEquals("00:15", TrajetPlanning.moins45("01:00")) // boucle sur 24 h
        assertEquals("23:59", TrajetPlanning.moins45("00:44"))
        assertEquals("08:45", TrajetPlanning.moins45("09:30"))
    }

    @Test
    fun moins45NullSiHeureIllisible() {
        assertNull(TrajetPlanning.moins45("abc"))
        assertNull(TrajetPlanning.moins45("10:xx"))
        assertNull(TrajetPlanning.moins45(""))
    }

    // -------------------------------------------------------- heureDepartDerivee

    @Test
    fun heureDepartDeriveePrioriteAFinDuDepart() {
        val sources = listOf<Any?>(
            etape(1, heure = "08:00", heureFin = "10:30"),
            etape(2, heure = "12:00")
        )
        // Fin du point de départ d'abord : 10:30, pas 12:00 − 45 = 11:15.
        assertEquals("10:30", TrajetPlanning.heureDepartDerivee(sources, 0, 1))
    }

    @Test
    fun heureDepartDeriveeSinonArriveeMoins45() {
        val sources = listOf<Any?>(
            doc(1, nom = "Hôtel"),           // pas d'heure de fin
            etape(2, heure = "12:00")
        )
        assertEquals("11:15", TrajetPlanning.heureDepartDerivee(sources, 0, 1))
    }

    @Test
    fun heureDepartDeriveeNullSiRien() {
        val sources = listOf<Any?>(doc(1), doc(2))
        assertNull(TrajetPlanning.heureDepartDerivee(sources, 0, 1))
    }

    // ------------------------------------------------------------------- proche

    @Test
    fun procheTrouveLEtapeVoisine() {
        val e = etape(1, lat = 48.85, lon = 2.35)
        val sources = listOf<Any?>(doc(2, lat = 48.85, lon = 2.35), e)
        // À moins de 0,0005° : trouvée. Les documents sont ignorés.
        assertEquals(e, TrajetPlanning.proche(sources, 48.8502, 2.3501))
        assertNull(TrajetPlanning.proche(sources, 48.86, 2.36)) // trop loin
    }

    @Test
    fun procheNullSiAucuneEtapeVoisine() {
        val sources = listOf<Any?>(doc(1, lat = 48.85, lon = 2.35))
        assertNull(TrajetPlanning.proche(sources, 48.85, 2.35))
        assertNull(TrajetPlanning.proche(emptyList(), 48.85, 2.35))
    }

    @Test
    fun procheIgnoreEtapesSansCoordonnees() {
        val sources = listOf<Any?>(etape(1)) // lat/lon nulles
        assertNull(TrajetPlanning.proche(sources, 48.85, 2.35))
    }

    // --------------------------------------------------------------------- idx

    @Test
    fun idxRetourneLaPositionDuLibelle() {
        val labels = listOf("🏨 Hôtel", "1. Shibuya", "2. Musée")
        assertEquals(1, TrajetPlanning.idx(labels, "1. Shibuya"))
        assertEquals(2, TrajetPlanning.idx(labels, "2. Musée"))
        assertEquals(0, TrajetPlanning.idx(labels, "libellé inconnu")) // repli sur 0
    }

    // -------------------------------------------------------- idxArriveeDefaut

    @Test
    fun idxArriveeDefautEstLaPremiereEtape() {
        val pts = listOf(
            pt("🏨 Hôtel", 48.85, 2.35),
            pt("1. Shibuya", 35.68, 139.76),
            pt("2. Musée", 35.69, 139.77)
        )
        val etape1 = etape(1, lat = 35.68, lon = 139.76)
        assertEquals(1, TrajetPlanning.idxArriveeDefaut(pts, etape1))
    }

    @Test
    fun idxArriveeDefautTolereLesArrondis() {
        val pts = listOf(
            pt("🏨 Hôtel", 48.85, 2.35),
            pt("1. A", 35.68002, 139.76001) // à moins de 0,0005° de l'étape 1
        )
        val etape1 = etape(1, lat = 35.68, lon = 139.76)
        assertEquals(1, TrajetPlanning.idxArriveeDefaut(pts, etape1))
    }

    @Test
    fun idxArriveeDefautSinonDernierPointDistinct() {
        val pts = listOf(
            pt("🏨 Hôtel", 48.85, 2.35),
            pt("1. A", 35.68, 139.76),
            pt("2. B", 35.69, 139.77)
        )
        // Étape 1 absente des points (ex. trajets uniquement) : dernier point
        // différent du premier.
        assertEquals(2, TrajetPlanning.idxArriveeDefaut(pts, null))
        assertEquals(2, TrajetPlanning.idxArriveeDefaut(pts, etape(9, lat = 0.0, lon = 0.0)))
    }

    @Test
    fun idxArriveeDefautSinonDernierPoint() {
        val pts = listOf(
            pt("🏨 Hôtel", 48.85, 2.35),
            pt("1. A", 48.85, 2.35) // même position que le premier
        )
        assertEquals(1, TrajetPlanning.idxArriveeDefaut(pts, null))
    }
}