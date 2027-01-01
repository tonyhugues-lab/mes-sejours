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