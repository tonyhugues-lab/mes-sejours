package com.aurel.sejours

import com.aurel.sejours.util.CarteEtapeUi
import com.aurel.sejours.util.PlacementMeta
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests unitaires de la règle de place de la carte étape ([CarteEtapeUi]) :
 * les cas des maquettes C1-C6 (pile photos P5 validée, puces document
 * nommées, lien) et les cas bord. Logique JVM pure — aucune référence
 * Android d'exécution, comme [PhotosJourUiTest].
 */
class CarteEtapeUiTest {

    /**
     * Largeur de référence des cas « maquette » : ligne méta d'une carte
     * téléphone d'environ 400 dp (écran moins marges et paddings), largeur
     * typique où les cas validés par l'utilisateur tiennent ou basculent.
     */
    private val largeurCarte = 380f

    // Repères des maquettes : « Fiche technique.pdf » (19 caractères),
    // « Plan du périmètre.pdf » (21), « Bon de commande.pdf » (19),
    // « Facture hotel.pdf » (17), « Recu hotel.odt » (14). Distance courte
    // « 0,4 km » (6 caractères), longue « 2,0 km à pied » (13).

    // --------------------------------------------- cas des maquettes C1-C6

    /** C1 — rien (ni distance, ni photo, ni document, ni lien) → META. */
    @Test
    fun c1RienNeTientEnMeta() {
        assertEquals(
            PlacementMeta.META,
            CarteEtapeUi.ouBasculerDocs(largeurCarte, 0, 0, emptyList(), false)
        )
    }

    /** C2 — 1 document court + distance courte, sans photo → META. */
    @Test
    fun c2UnDocCourtEtDistanceCourteTiennentEnMeta() {
        assertEquals(
            PlacementMeta.META,
            CarteEtapeUi.ouBasculerDocs(largeurCarte, 6, 0, listOf(19), false)
        )
    }

    /** C3 — 3 noms moyens de documents → LIGNE2. */
    @Test
    fun c3TroisDocsBasculentEnLigne2() {
        assertEquals(
            PlacementMeta.LIGNE2,
            CarteEtapeUi.ouBasculerDocs(largeurCarte, 13, 0, listOf(21, 19, 17), false)
        )
    }

    /** C4 — pile 5 photos + 1 doc court + distance courte → META
     *  (la pile et le nom tiennent encore à côté). */
    @Test
    fun c4PilePhotosEtDocCourtTiennentEnMeta() {
        assertEquals(
            PlacementMeta.META,
            CarteEtapeUi.ouBasculerDocs(largeurCarte, 6, 5, listOf(19), false)
        )
    }

    /** C5 — pile 5 photos + 3 documents → LIGNE2. */
    @Test
    fun c5PilePhotosEtTroisDocsBasculentEnLigne2() {
        assertEquals(
            PlacementMeta.LIGNE2,
            CarteEtapeUi.ouBasculerDocs(largeurCarte, 13, 5, listOf(21, 19, 17), false)
        )
    }

    /** C6 — pile 9 photos + 2 documents + lien → LIGNE2. */
    @Test
    fun c6SaturationAvecLienBasculeEnLigne2() {
        assertEquals(
            PlacementMeta.LIGNE2,
            CarteEtapeUi.ouBasculerDocs(largeurCarte, 13, 9, listOf(21, 14), true)
        )
    }

    // --------------------------------------------- cas bord

    /** Document très long seul → LIGNE2 : le nom est plafonné à 24
     *  caractères (ellipsis), mais la puce plafonnée + le cluster d'actions
     *  dépassent déjà la méta d'un écran étroit. */
    @Test
    fun docTresLongSeulBasculeEnLigne2() {
        // Au-delà de 24 caractères, la puce ne grossit plus (ellipsis).
        assertEquals(CarteEtapeUi.largeurPuceDoc(24), CarteEtapeUi.largeurPuceDoc(60), 0.001f)
        // Méta étroite (petit écran) : puce plafonnée + cluster → débord.
        assertEquals(
            PlacementMeta.LIGNE2,
            CarteEtapeUi.ouBasculerDocs(250f, 0, 0, listOf(60), false)
        )
    }

    /** Distance très longue → LIGNE2. */
    @Test
    fun distanceTresLongueBasculeEnLigne2() {
        // 50 caractères × 5,2 dp + cluster d'actions + écarts > 312 dp
        // (écran 360 dp moins 48 dp).
        assertEquals(
            PlacementMeta.LIGNE2,
            CarteEtapeUi.ouBasculerDocs(312f, 50, 0, emptyList(), false)
        )
    }

    /** La bascule est stricte : à égalité exacte, tout tient en méta. */
    @Test
    fun frontiereEgaliteResteEnMeta() {
        // Cluster d'actions seul : 88 + un écart de 8 = 96 dp exactement.
        assertEquals(
            PlacementMeta.META,
            CarteEtapeUi.ouBasculerDocs(96f, 0, 0, emptyList(), false)
        )
        assertEquals(
            PlacementMeta.LIGNE2,
            CarteEtapeUi.ouBasculerDocs(95f, 0, 0, emptyList(), false)
        )
    }

    // --------------------------------------------- largeurs estimées

    /** Pile P5 : 22 + (k-1) × 14 dp, + 16 dp pour le cercle « +N » au-delà
     *  de 3 photos. */
    @Test
    fun largeurPilePhotos() {
        assertEquals(0f, CarteEtapeUi.largeurPilePhotos(0), 0.001f)
        assertEquals(22f, CarteEtapeUi.largeurPilePhotos(1), 0.001f)
        assertEquals(36f, CarteEtapeUi.largeurPilePhotos(2), 0.001f)
        assertEquals(50f, CarteEtapeUi.largeurPilePhotos(3), 0.001f)
        assertEquals(66f, CarteEtapeUi.largeurPilePhotos(5), 0.001f)
        assertEquals(66f, CarteEtapeUi.largeurPilePhotos(9), 0.001f)
    }

    /** Puce doc : 11 icône + 4 écart + 18 padding = 33 dp sans texte ;
     *  ~5,6 dp par caractère plafonné à 24. */
    @Test
    fun largeurPuceDoc() {
        assertEquals(33f, CarteEtapeUi.largeurPuceDoc(0), 0.001f)
        assertEquals(167.4f, CarteEtapeUi.largeurPuceDoc(24), 0.01f)
        assertEquals(CarteEtapeUi.largeurPuceDoc(24), CarteEtapeUi.largeurPuceDoc(80), 0.001f)
    }
}
