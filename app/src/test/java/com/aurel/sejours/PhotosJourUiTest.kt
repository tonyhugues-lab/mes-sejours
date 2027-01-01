package com.aurel.sejours

import com.aurel.sejours.data.Etape
import com.aurel.sejours.util.PhotosJourUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests unitaires de la logique pure de la galerie journalière
 *  ([PhotosJourUi]) : regroupement par étape, ordre de la planche, clamp du
 *  span au pinch, hauteur de la grille et visibilité du bouton photo.
 *  Logique JVM pure — Galerie.photosEtape est déterministe (haversine +
 *  rayon) et DebugLog renvoie des valeurs par défaut en tests unitaires. */
class PhotosJourUiTest {

    private fun etape(id: Long, lat: Double?, lon: Double?, lieu: String = "Étape $id") =
        Etape(
            id = id, journeeId = 1, heure = null, lieu = lieu, description = "",
            lat = lat, lon = lon, documentId = null, documentNom = null
        )

    private fun photo(uri: String, lat: Double, lon: Double) =
        PhotoGalerie(uri, lat, lon, uri.substringAfterLast('/'))

    private fun uris(photos: List<PhotoGalerie>) = photos.map { it.uri.substringAfterLast('/') }

    // --------------------------------------------- regroupement par étape

    @Test
    fun regroupementSuitLOrdreDesEtapesEtExclSansPhotoNiGps() {
        val a = etape(1, 35.6600, 139.7300)
        val b = etape(2, 35.6800, 139.7700)
        val sansGps = etape(3, null, null)
        val pa = photo("a1", 35.6605, 139.7305) // ~70 m de A
        val pb = photo("b1", 35.6802, 139.7702) // ~30 m de B
        val groupes = PhotosJourUi.grouperParEtape(listOf(a, sansGps, b), listOf(pb, pa))
        assertEquals(listOf(1L, 2L), groupes.map { it.etape.id })
        assertEquals(listOf("a1"), uris(groupes[0].photos))
        assertEquals(listOf("b1"), uris(groupes[1].photos))
    }

    @Test
    fun etapeSansPhotoDansLeRayonEstExclue() {
        val a = etape(1, 35.6600, 139.7300)
        val loin = photo("z", 36.0000, 140.0000) // ~40 km : hors rayon
        assertTrue(PhotosJourUi.grouperParEtape(listOf(a), listOf(loin)).isEmpty())
        // Étape avec GPS mais aucune photo du tout.
        assertTrue(PhotosJourUi.grouperParEtape(listOf(a), emptyList()).isEmpty())
    }

    @Test
    fun ordreDesPhotosDansChaqueEtapeSuitLaListeDuJour() {
        val a = etape(1, 35.6600, 139.7300)
        val b = etape(2, 35.6800, 139.7700)
        val a1 = photo("a1", 35.6601, 139.7301)
        val a2 = photo("a2", 35.6602, 139.7302)
        val b1 = photo("b1", 35.6801, 139.7701)
        // Liste du jour « mélangée » : le regroupement préserve cet ordre
        // à l'intérieur de chaque étape.
        val groupes = PhotosJourUi.grouperParEtape(listOf(a, b), listOf(b1, a1, a2))
        assertEquals(listOf("a1", "a2"), uris(groupes[0].photos))
        assertEquals(listOf("b1"), uris(groupes[1].photos))
    }

    // --------------------------------------------- planche de la grille

    @Test
    fun plancheOrdreDesEtapesPuisOrdreDesPhotos() {
        val a = etape(1, 35.6600, 139.7300)
        val b = etape(2, 35.6800, 139.7700)
        val a1 = photo("a1", 35.6601, 139.7301)
        val a2 = photo("a2", 35.6602, 139.7302)
        val b1 = photo("b1", 35.6801, 139.7701)
        val groupes = PhotosJourUi.grouperParEtape(listOf(a, b), listOf(b1, a1, a2))
        val planche = PhotosJourUi.planche(groupes, listOf(b1, a1, a2))
        assertEquals(listOf("a1", "a2", "b1"), uris(planche))
    }

    @Test
    fun photosSansEtapeFermentLaPlancheDansLOrdreDOrigine() {
        val a = etape(1, 35.6600, 139.7300)
        val a1 = photo("a1", 35.6601, 139.7301)
        val z1 = photo("z1", 36.0000, 140.0000)
        val z2 = photo("z2", 36.1000, 140.1000)
        val jour = listOf(z1, a1, z2)
        val groupes = PhotosJourUi.grouperParEtape(listOf(a), jour)
        val planche = PhotosJourUi.planche(groupes, jour)
        assertEquals(listOf("a1", "z1", "z2"), uris(planche))
    }

    @Test
    fun photoProcheDeDeuxEtapesNApparaitQuUneFoisDansLaPlanche() {
        val a = etape(1, 35.6600, 139.7300)
        val b = etape(2, 35.6620, 139.7300) // ~220 m de A
        val p = photo("p", 35.6610, 139.7300) // ~110 m des deux
        val groupes = PhotosJourUi.grouperParEtape(listOf(a, b), listOf(p))
        assertEquals(2, groupes.size) // les deux étapes la retiennent
        val planche = PhotosJourUi.planche(groupes, listOf(p))
        assertEquals(1, planche.size) // mais la planche ne la montre qu'une fois
    }

    // --------------------------------------------- pinch / clamp du span

    @Test
    fun pinchEcarteVers2ParLigneEtJamais1() {
        assertEquals(2, PhotosJourUi.spanApresPincement(3, PhotosJourUi.SEUIL_ECARTE))
        assertEquals(2, PhotosJourUi.spanApresPincement(3, 2.0f))
        assertEquals(2, PhotosJourUi.spanApresPincement(2, PhotosJourUi.SEUIL_ECARTE))
    }

    @Test
    fun pinchRapprocheVers3ParLigneEtJamaisPlus() {
        assertEquals(3, PhotosJourUi.spanApresPincement(2, PhotosJourUi.SEUIL_RAPPROCHE))
        assertEquals(3, PhotosJourUi.spanApresPincement(2, 0.1f))
        assertEquals(3, PhotosJourUi.spanApresPincement(3, 0.5f))
    }

    @Test
    fun gesteNeutreNeChangePasLeSpan() {
        assertEquals(3, PhotosJourUi.spanApresPincement(3, 1.0f))
        assertEquals(2, PhotosJourUi.spanApresPincement(2, 1.1f))
    }

    @Test
    fun spanHorsBornesEstClampé() {
        // Span hypothétiquement hors bornes : toujours clampé dans [2, 3].
        assertEquals(2, PhotosJourUi.spanApresPincement(1, PhotosJourUi.SEUIL_ECARTE))
        assertEquals(3, PhotosJourUi.spanApresPincement(5, PhotosJourUi.SEUIL_RAPPROCHE))
    }

    // --------------------------------------------- consommation du pinch

    @Test
    fun unDoigtSeulNestJamaisConsommeMemeEnPincementTheorique() {
        // DOWN un doigt : le scroll et le clic doivent toujours passer.
        assertFalse(PhotosJourUi.toucheConsommee(PhotosJourUi.TOUCHE_DOWN, 1, false))
        assertFalse(PhotosJourUi.toucheConsommee(PhotosJourUi.TOUCHE_DOWN, 1, true))
        // MOVE / UP un doigt sans pincement : passés à la hiérarchie.
        assertFalse(PhotosJourUi.toucheConsommee(2, 1, false)) // ACTION_MOVE
        assertFalse(PhotosJourUi.toucheConsommee(PhotosJourUi.TOUCHE_UP, 1, false))
        assertFalse(PhotosJourUi.toucheConsommee(PhotosJourUi.TOUCHE_CANCEL, 1, false))
    }

    @Test
    fun toutEvenementADeuxPointeursEstConsomme() {
        // Second doigt posé, déplacement et lever d'un doigt : consommés.
        assertTrue(PhotosJourUi.toucheConsommee(PhotosJourUi.TOUCHE_POINTER_DOWN, 2, false))
        assertTrue(PhotosJourUi.toucheConsommee(2, 2, true)) // ACTION_MOVE
        assertTrue(PhotosJourUi.toucheConsommee(PhotosJourUi.TOUCHE_POINTER_UP, 2, true))
    }

    @Test
    fun leverFinalApresPincementEstAvalePourBloquerLeClic() {
        // UP un doigt avec pincement en cours : avalé (sinon la vignette sous
        // le premier doigt, qui n'a jamais reçu d'UP, resterait en attente).
        assertTrue(PhotosJourUi.toucheConsommee(PhotosJourUi.TOUCHE_UP, 1, true))
        assertTrue(PhotosJourUi.toucheConsommee(PhotosJourUi.TOUCHE_CANCEL, 1, true))
    }

    @Test
    fun etatPincementDemarreAuSecondDoigtFinitAuDernierLever() {
        // Démarre au POINTER_DOWN, se termine au UP/CANCEL ou à un nouveau DOWN.
        assertFalse(PhotosJourUi.pincementEnCoursApres(PhotosJourUi.TOUCHE_DOWN, true))
        assertTrue(PhotosJourUi.pincementEnCoursApres(PhotosJourUi.TOUCHE_POINTER_DOWN, false))
        // MOVE et POINTER_UP laissent l'état inchangé.
        assertTrue(PhotosJourUi.pincementEnCoursApres(2, true))
        assertTrue(PhotosJourUi.pincementEnCoursApres(PhotosJourUi.TOUCHE_POINTER_UP, true))
        assertFalse(PhotosJourUi.pincementEnCoursApres(PhotosJourUi.TOUCHE_UP, true))
        assertFalse(PhotosJourUi.pincementEnCoursApres(PhotosJourUi.TOUCHE_CANCEL, true))
        // Un geste un doigt ne déclenche jamais de pincement.
        assertFalse(PhotosJourUi.pincementEnCoursApres(2, false))
    }

    @Test
    fun sequencePinchCompleteConsommeDuSecondDoigtAuLever() {
        // Séquence réelle : DOWN(1) → POINTER_DOWN(2) → MOVE(2) →
        // POINTER_UP(2) → UP(1). Le premier DOWN passe (clic/scroll), tout
        // le reste est avalé, et l'état se termine proprement.
        var pincement = false
        val consommee = mutableListOf<Boolean>()
        val suite = listOf(
            PhotosJourUi.TOUCHE_DOWN to 1,
            PhotosJourUi.TOUCHE_POINTER_DOWN to 2,
            2 to 2, // ACTION_MOVE
            PhotosJourUi.TOUCHE_POINTER_UP to 2,
            PhotosJourUi.TOUCHE_UP to 1
        )
        for ((action, pointeurs) in suite) {
            consommee.add(PhotosJourUi.toucheConsommee(action, pointeurs, pincement))
            pincement = PhotosJourUi.pincementEnCoursApres(action, pincement)
        }
        assertEquals(listOf(false, true, true, true, true), consommee)
        assertFalse(pincement) // le geste suivant repart proprement
    }

    // --------------------------------------------- visibilité du bouton

    @Test
    fun boutonPhotosVisibleUniquementSiUneEtapeADesPhotos() {
        assertFalse(PhotosJourUi.boutonPhotosVisible(emptyList()))
        val a = etape(1, 35.6600, 139.7300)
        val p = photo("p", 35.6601, 139.7301)
        val groupes = PhotosJourUi.grouperParEtape(listOf(a), listOf(p))
        assertTrue(PhotosJourUi.boutonPhotosVisible(groupes))
    }

    // --------------------------------------------- hauteur de la grille

    @Test
    fun hauteurGrilleEnRangéesDeCelluleCarrée() {
        assertEquals(900, PhotosJourUi.hauteurGrille(900, 3, 7))  // 3 rangées × 300
        assertEquals(1800, PhotosJourUi.hauteurGrille(900, 2, 7)) // 4 rangées × 450
        assertEquals(333, PhotosJourUi.hauteurGrille(1000, 3, 1)) // 1 rangée × 333
    }

    @Test
    fun hauteurGrilleCasBords() {
        assertEquals(0, PhotosJourUi.hauteurGrille(0, 3, 5))
        assertEquals(0, PhotosJourUi.hauteurGrille(900, 3, 0))
        assertEquals(0, PhotosJourUi.hauteurGrille(900, 0, 5))
    }

    // --------------------------------------------- cas bords

    @Test
    fun listesVidesNProvoquentAucuneErreur() {
        assertTrue(
            PhotosJourUi.grouperParEtape(emptyList(), listOf(photo("p", 0.0, 0.0))).isEmpty()
        )
        assertTrue(PhotosJourUi.planche(emptyList(), emptyList()).isEmpty())
        // Aucune étape : les photos du jour ferment la planche telles quelles.
        val p1 = photo("p1", 35.66, 139.73)
        val p2 = photo("p2", 35.67, 139.74)
        assertEquals(listOf("p1", "p2"), uris(PhotosJourUi.planche(emptyList(), listOf(p1, p2))))
    }
}