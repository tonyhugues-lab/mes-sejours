package com.aurel.sejours

import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

/**
 * Flow de permissions de la galerie photo, partagé entre
 * [JourneeActivity] et [PhotosJourneeActivity] : permission de lecture des
 * images ([Galerie.permission]), puis — Android 10+ — permission de GPS EXIF
 * ([Galerie.PERM_LOCATION]) sans laquelle Android redige les coordonnées.
 *
 * [surPhotosPret] est appelé dès que les photos sont lisibles (ou immédiatement
 * si tout est déjà accordé — appeler alors [demarrer] une fois binding et db
 * initialisés). Un refus ne déclenche rien : le comportement est celui des
 * écrans existants (galerie vide, journal tracé).
 *
 * À instancier en initialisation de champ de l'activité : les launchers
 * d'ActivityResult doivent être enregistrés avant STARTED.
 */
class DemandeurPhotosGalerie(
    private val activity: AppCompatActivity,
    private val surPhotosPret: () -> Unit
) {

    private val demandePermPhotos = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { accorde ->
        if (accorde && Build.VERSION.SDK_INT >= 29 && !Galerie.locationAccordee(activity)) {
            demandePermLocation.launch(Galerie.PERM_LOCATION)
        } else if (accorde) {
            surPhotosPret()
        }
    }

    // Android 10+ redige le GPS EXIF des photos sans ACCESS_MEDIA_LOCATION.
    private val demandePermLocation = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { accorde ->
        if (accorde) surPhotosPret()
    }

    /** Demande la première permission manquante, ou appelle [surPhotosPret]. */
    fun demarrer() {
        if (!Galerie.permissionAccordee(activity)) {
            demandePermPhotos.launch(Galerie.permission(activity))
        } else if (Build.VERSION.SDK_INT >= 29 && !Galerie.locationAccordee(activity)) {
            demandePermLocation.launch(Galerie.PERM_LOCATION)
        } else {
            surPhotosPret()
        }
    }
}