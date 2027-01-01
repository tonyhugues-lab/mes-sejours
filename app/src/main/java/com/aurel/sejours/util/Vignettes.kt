package com.aurel.sejours.util

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView

/**
 * Vignettes photo des galeries (étape et journée) : vue carrée et décodage
 * MediaStore partagés entre [com.aurel.sejours.PhotosEtapeActivity] et
 * [com.aurel.sejours.PhotosJourneeActivity] — une seule définition du
 * rendu, aucun copier-coller entre les deux activités.
 */

/**
 * Vignette carrée standard de galerie : hauteur imposée égale à la largeur
 * (mesure), [ImageView.ScaleType.CENTER_CROP] et interstices TRÈS fins
 * (padding de 2 px autour de chaque photo — seam cheveu comme la capture de
 * référence Google Photos de l'utilisateur ; l'ancienne valeur 6 px laissait
 * des bordures visibles entre les photos).
 */
fun nouvelleVignette(context: Context): AppCompatImageView =
    object : AppCompatImageView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, widthSpec) // vignette carrée
        }
    }.apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setPadding(2, 2, 2, 2)
    }

/**
 * Décode une photo MediaStore (`content://…`) en mémoire downsampling pour
 * une vignette : la photo pleine résolution est trop lourde pour des cells
 * de quelques centaines de pixels. L'appelant décide du fil d'exécution
 * (les galeries chargent ces vignettes hors du fil UI).
 */
fun decoderVignette(resolver: ContentResolver, uriStr: String): Bitmap? {
    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
    // Une ligne MediaStore défectueuse (provider en erreur d'E/S) ne doit pas
    // faire tomber toute la galerie : vignette vide plutôt que crash.
    return try {
        resolver.openFileDescriptor(Uri.parse(uriStr), "r")?.use {
            BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, opts)
        }
    } catch (e: Exception) {
        null
    }
}