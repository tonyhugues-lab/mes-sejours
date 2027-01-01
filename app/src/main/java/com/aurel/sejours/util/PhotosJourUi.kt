package com.aurel.sejours.util

import com.aurel.sejours.Galerie
import com.aurel.sejours.PhotoGalerie
import com.aurel.sejours.data.Etape

/**
 * Logique pure de la galerie photo journalière (aucune référence Android
 * d'exécution) : regroupement des photos par étape, ordre de la planche,
 * pincement de la grille et visibilité du bouton photo. Partagée par
 * [com.aurel.sejours.JourneeActivity] et
 * [com.aurel.sejours.PhotosJourneeActivity] pour éviter tout copier-coller.
 */

/** Les photos de la journée correspondant à une étape (GPS dans le rayon). */
data class GroupePhotosEtape(val etape: Etape, val photos: List<PhotoGalerie>)

object PhotosJourUi {

    /** Bornes du nombre de photos par ligne de la grille (jamais 1). */
    const val SPAN_MIN = 2
    const val SPAN_MAX = 3
    const val SPAN_DEFAUT = 3

    /**
     * Facteurs cumulés du pincement qui changent le nombre de colonnes :
     * écarter les doigts (facteur ≥ [SEUIL_ECARTE]) → une colonne de moins
     * (grossit les photos) ; rapprocher (facteur ≤ [SEUIL_RAPPROCHE]) → une
     * colonne de plus. En dessous, le geste est ignoré (bruit du doigt).
     */
    const val SEUIL_ECARTE = 1.3f
    const val SEUIL_RAPPROCHE = 0.75f

    /**
     * Regroupe les photos de la journée par étape, dans l'ordre des étapes de
     * la journée. Sont exclues : les étapes sans coordonnées GPS (rien n'est
     * associable) et les étapes sans photo dans le rayon de la galerie.
     */
    fun grouperParEtape(
        etapes: List<Etape>,
        photosJour: List<PhotoGalerie>
    ): List<GroupePhotosEtape> {
        val out = ArrayList<GroupePhotosEtape>()
        for (e in etapes) {
            val photos = Galerie.photosEtape(photosJour, e.lat, e.lon)
            if (photos.isNotEmpty()) out.add(GroupePhotosEtape(e, photos))
        }
        return out
    }

    /**
     * Planche de la galerie : TOUTES les photos de la journée, dans l'ordre
     * des étapes puis l'ordre des photos dans chaque étape. Une photo proche
     * de deux étapes n'apparaît qu'une fois (celle de la première étape qui
     * la retient). Les photos du jour sans étape correspondante (prises hors
     * rayon) ferment la planche, dans leur ordre d'origine : la grille montre
     * la journée entière, pas seulement les photos rattachées à une étape.
     */
    fun planche(
        groupes: List<GroupePhotosEtape>,
        photosJour: List<PhotoGalerie>
    ): List<PhotoGalerie> {
        val out = ArrayList<PhotoGalerie>()
        val vus = HashSet<String>()
        for (g in groupes) {
            for (p in g.photos) {
                if (vus.add(p.uri)) out.add(p)
            }
        }
        for (p in photosJour) {
            if (vus.add(p.uri)) out.add(p)
        }
        return out
    }

    /**
     * Nombre de colonnes de la grille après un pincement dont le facteur
     * cumulé est [facteurCumule] (écarter → [SPAN_MIN], rapprocher →
     * [SPAN_MAX]) ; la valeur est toujours bornée dans [SPAN_MIN, SPAN_MAX].
     */
    fun spanApresPincement(spanActuel: Int, facteurCumule: Float): Int {
        val nouveau = when {
            facteurCumule >= SEUIL_ECARTE -> spanActuel - 1
            facteurCumule <= SEUIL_RAPPROCHE -> spanActuel + 1
            else -> spanActuel
        }
        return nouveau.coerceIn(SPAN_MIN, SPAN_MAX)
    }

    // ---------------------------------------------------- consommation du pinch
    // Décision « quel événement tactile l'activité doit-elle avaler » pour que
    // le pincement ne soit transformé ni en défilement (NestedScrollView) ni
    // en clic (vignettes cliquables). Logique pure : les actions sont les
    // constantes masquées MotionEvent.ACTION_* (DOWN = 0, UP = 1, CANCEL = 3,
    // POINTER_DOWN = 5, POINTER_UP = 6), transmises par l'activité via
    // MotionEvent.actionMasked — aucune référence Android d'exécution.

    const val TOUCHE_DOWN = 0
    const val TOUCHE_UP = 1
    const val TOUCHE_CANCEL = 3
    const val TOUCHE_POINTER_DOWN = 5
    const val TOUCHE_POINTER_UP = 6

    /**
     * [actionMasque] est l'action masquée de l'événement, [nbPointeurs] le
     * nombre de pointeurs posés, [pincementEnCours] l'état du pincement
     * AVANT traitement. Renvoie vrai si l'événement doit être consommé au
     * niveau de l'activité (faux : il passe à la hiérarchie de vues).
     *
     * Règles :
     * - [TOUCHE_DOWN] (nouveau geste un doigt) : jamais consommé — le
     *   défilement et le clic doivent passer ;
     * - tout événement à ≥ 2 pointeurs ([TOUCHE_POINTER_DOWN], MOVE,
     *   [TOUCHE_POINTER_UP]) : consommé — le geste appartient au pincement
     *   jusqu'au lever du dernier doigt ;
     * - [TOUCHE_UP] / [TOUCHE_CANCEL] : consommés seulement si un pincement
     *   est en cours (on avale l'UP final pour que la vignette sous le
     *   premier doigt ne le transforme pas en clic), passés sinon.
     */
    fun toucheConsommee(
        actionMasque: Int,
        nbPointeurs: Int,
        pincementEnCours: Boolean
    ): Boolean {
        return when {
            actionMasque == TOUCHE_DOWN -> false
            nbPointeurs >= 2 -> true
            else -> pincementEnCours
        }
    }

    /**
     * Nouvel état du pincement APRÈS traitement de [actionMasque], sachant
     * l'état [pincementEnCours] avant : un pincement démarre au
     * [TOUCHE_POINTER_DOWN] (second doigt posé) et se termine au lever du
     * dernier doigt ([TOUCHE_UP] / [TOUCHE_CANCEL]) ou à un nouveau
     * [TOUCHE_DOWN] ; MOVE et [TOUCHE_POINTER_UP] le laissent inchangé.
     */
    fun pincementEnCoursApres(actionMasque: Int, pincementEnCours: Boolean): Boolean {
        return when (actionMasque) {
            TOUCHE_DOWN, TOUCHE_UP, TOUCHE_CANCEL -> false
            TOUCHE_POINTER_DOWN -> true
            else -> pincementEnCours
        }
    }

    /**
     * Hauteur de la grille en pixels : nombre de rangées × côté de la
     * cellule carrée. La galerie journalière impose cette hauteur à sa
     * RecyclerView : GridLayoutManager ne sait pas se mesurer en
     * wrap_content dans un conteneur scrollable (il ne mesure que la
     * première page), donc tout l'écran défile ensemble dans le
     * NestedScrollView avec une hauteur explicite.
     */
    fun hauteurGrille(largeurTotale: Int, span: Int, nbPhotos: Int): Int {
        if (largeurTotale <= 0 || span <= 0 || nbPhotos <= 0) return 0
        val cellule = largeurTotale / span
        val rangées = (nbPhotos + span - 1) / span
        return rangées * cellule
    }

    /** Le bouton photo du menu FAB ne s'affiche que si une étape a des photos. */
    fun boutonPhotosVisible(groupes: List<GroupePhotosEtape>): Boolean =
        groupes.isNotEmpty()
}