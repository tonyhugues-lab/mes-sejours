package com.aurel.sejours.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * Aides au décodage d'images : downsampling des couvertures et grosses
 * images. Une photo de 12 Mpx décodée pleine résolution pèse ~48 Mo en RAM ;
 * les couvertures ne s'affichent jamais plus grandes qu'un écran, on borne
 * donc les dimensions décodées à [MAX_DIM_COOUVERTURE] pixels.
 */

/** Dimension maximale (px) visée au décodage des couvertures/grosses images. */
const val MAX_DIM_COOUVERTURE = 2048

/**
 * Calcule le facteur d'échantillonnage (`inSampleSize`) à appliquer au
 * décodage d'une image de [largeur]×[hauteur] pour que son plus grand côté
 * ne dépasse pas [maxDim].
 *
 * Le facteur est toujours une puissance de 2 (contrainte d'`inSampleSize`)
 * et au minimum 1 : une image déjà contenue dans [maxDim] n'est pas
 * échantillonnée, et on s'arrête dès que le facteur suivant ferait passer
 * le côté le plus grand sous la cible.
 */
fun calculerInSampleSize(largeur: Int, hauteur: Int, maxDim: Int): Int {
    if (maxDim <= 0 || largeur <= 0 || hauteur <= 0) return 1
    val plusGrand = maxOf(largeur, hauteur)
    if (plusGrand <= maxDim) return 1
    var echantillon = 1
    while (plusGrand / (echantillon * 2) >= maxDim) {
        echantillon *= 2
    }
    return echantillon
}

/**
 * Décode l'image du fichier [chemin] en deux passes : lecture des seules
 * dimensions (`inJustDecodeBounds`, sans allouer de pixels), puis décodage
 * avec l'[calculerInSampleSize] calculé depuis [maxDim] — le motif standard
 * Android pour éviter les erreurs de mémoire sur les grosses photos.
 *
 * Retourne null si le fichier est illisible ou n'est pas une image.
 */
fun decoderEchantillonne(chemin: String, maxDim: Int = MAX_DIM_COOUVERTURE): Bitmap? {
    val optionsDimensions = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeFile(chemin, optionsDimensions)
    if (optionsDimensions.outWidth <= 0 || optionsDimensions.outHeight <= 0) return null
    val echantillon = calculerInSampleSize(optionsDimensions.outWidth, optionsDimensions.outHeight, maxDim)
    val optionsDecodage = BitmapFactory.Options().apply {
        inSampleSize = echantillon
    }
    return BitmapFactory.decodeFile(chemin, optionsDecodage)
}