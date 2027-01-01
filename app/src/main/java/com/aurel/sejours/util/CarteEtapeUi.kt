package com.aurel.sejours.util

/**
 * Règle de place de la ligne méta de la carte étape (maquettes C1-C6, pile
 * photos P5 validée) : estimation de largeur 100 % pure (aucune référence
 * Android d'exécution), testable en JVM comme [PhotosJourUi].
 *
 * Décide si les puces document nommées et le lien tiennent dans la ligne
 * méta, ou s'ils basculent sur la ligne 2 sous la barre d'action. La
 * distance et la pile photos restent toujours en méta.
 */

/** Où la carte étape place les puces document et le lien. */
enum class PlacementMeta {
    /** Tout tient dans la ligne méta. */
    META,

    /** Les puces document et le lien basculent sous la barre d'action. */
    LIGNE2
}

object CarteEtapeUi {

    // ------------------------------------------------- estimations en dp
    // Toutes les valeurs sont des ESTIMATIONS volontairement simples
    // (largeurs de texte moyennes), documentées une par une : la règle ne
    // doit jamais être plus précise que le rendu réel, seulement assez
    // juste pour basculer au bon moment.

    /** Distance à pied « 2,0 km à pied » : ~5,2 dp par caractère (11 sp). */
    const val DP_PAR_CARACTERE_DISTANCE = 5.2f

    // Pile photos (P5) : vignette carrée de 22 dp, chevauchement de 8 dp
    // entre deux vignettes → chaque vignette supplémentaire visible ajoute
    // 22 - 8 = 14 dp. Le cercle « +N » (22 dp, chevauchement de 6 dp avec
    // la dernière vignette) ajoute 22 - 6 = 16 dp. Au-delà de 3 photos,
    // seules les 3 premières sont affichées.
    const val DP_VIGNETTE = 22f
    const val DP_CHEVAUCHEMENT_VIGNETTE = 8f
    const val DP_CHEVAUCHEMENT_CERCLE = 6f

    /** Rayon des coins arrondis des miniatures (6 dp, maquette P5). */
    const val DP_RAYON_VIGNETTE = 6f

    /** Nombre maximum de vignettes visibles dans la pile. */
    const val NB_VIGNETTES_MAX = 3

    // Puce document nommée : icône fichier 11 dp + écart 4 dp + texte
    // (10,5 sp, ~5,6 dp par caractère, plafonné à 150 dp ≈ 24 caractères —
    // au-delà le TextView tronque avec ellipsis, la puce ne grossit plus)
    // + padding horizontal 9 + 9 dp.
    const val DP_ICONE_DOC = 11f
    const val DP_GAP_ICONE_TEXTE = 4f
    const val DP_PAR_CARACTERE_DOC = 5.6f
    const val CARACTERES_DOC_MAX = 24
    const val DP_PADDING_PUCE_DOC = 18f

    /** Puce lien « 🔗 Lien » : ~60 dp. */
    const val DP_PUCE_LIEN = 60f

    /** Cluster d'actions P8 : 2 cercles de 40 dp + 8 dp d'écart = 88 dp. */
    const val DP_CERCLES_ACTIONS = 88f

    /** Écart de 8 dp entre deux éléments adjacents de la ligne. */
    const val DP_GAP = 8f

    /**
     * Largeur estimée de la pile photos (P5) pour [nbPhotos] photos :
     * 0 si aucune ; sinon 22 + (k-1) × 14 dp pour k = min(nb, 3)
     * vignettes, augmentée de 16 dp pour le cercle « +N » si nb > 3.
     */
    fun largeurPilePhotos(nbPhotos: Int): Float {
        if (nbPhotos <= 0) return 0f
        val visibles = minOf(nbPhotos, NB_VIGNETTES_MAX)
        var largeur = DP_VIGNETTE +
            (visibles - 1) * (DP_VIGNETTE - DP_CHEVAUCHEMENT_VIGNETTE)
        if (nbPhotos > NB_VIGNETTES_MAX) {
            largeur += DP_VIGNETTE - DP_CHEVAUCHEMENT_CERCLE
        }
        return largeur
    }

    /**
     * Largeur estimée d'une puce document nommée pour un nom de
     * [nbCaracteres] caractères : icône + écart + texte plafonné à
     * [CARACTERES_DOC_MAX] caractères (le nom plus long est tronqué avec
     * ellipsis, la puce ne dépasse pas cette largeur) + padding.
     */
    fun largeurPuceDoc(nbCaracteres: Int): Float =
        DP_ICONE_DOC + DP_GAP_ICONE_TEXTE +
            minOf(nbCaracteres, CARACTERES_DOC_MAX) * DP_PAR_CARACTERE_DOC +
            DP_PADDING_PUCE_DOC

    /**
     * Décision de place pour la carte étape.
     *
     * Somme des largeurs estimées de TOUS les éléments de la ligne méta :
     * distance (si [longueurDist] > 0), pile photos (si [nbPhotos] > 0),
     * une puce par nom dans [longueursNomsDocs], la puce lien (si
     * [aLien]), le cluster d'actions P8 (toujours compté), plus un écart
     * de [DP_GAP] par élément adjacent.
     *
     * Renvoie [PlacementMeta.LIGNE2] si la somme dépasse [largeurDispoDp]
     * (strictement) : les puces document ET le lien basculent sous la
     * barre d'action, la distance et la pile photos restent en méta.
     * Sinon [PlacementMeta.META].
     */
    fun ouBasculerDocs(
        largeurDispoDp: Float,
        longueurDist: Int,
        nbPhotos: Int,
        longueursNomsDocs: List<Int>,
        aLien: Boolean
    ): PlacementMeta {
        var nbElements = 0
        var somme = 0f
        if (longueurDist > 0) {
            somme += longueurDist * DP_PAR_CARACTERE_DISTANCE
            nbElements++
        }
        val pile = largeurPilePhotos(nbPhotos)
        if (pile > 0f) {
            somme += pile
            nbElements++
        }
        for (longueur in longueursNomsDocs) {
            somme += largeurPuceDoc(longueur)
            nbElements++
        }
        if (aLien) {
            somme += DP_PUCE_LIEN
            nbElements++
        }
        // Le cluster d'actions P8 (Maps + œil) est toujours présent.
        somme += DP_CERCLES_ACTIONS
        nbElements += 2
        // Un écart de 8 dp par élément adjacent.
        if (nbElements > 1) somme += (nbElements - 1) * DP_GAP
        return if (somme > largeurDispoDp) PlacementMeta.LIGNE2 else PlacementMeta.META
    }
}