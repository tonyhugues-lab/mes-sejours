package com.aurel.sejours

import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView

/**
 * Adaptateur du slider horizontal de [ImageViewerActivity] : une page
 * [PagePhotoZoomable] par uri de photo.
 *
 * Le holder est recyclé : [PagePhotoZoomable.reinitialiser] vidée l'image
 * et l'état de zoom avant de charger la nouvelle photo, pour qu'une page
 * recyclée ne garde ni l'ancienne image ni un geste bloqué.
 *
 * @param chemins uris des photos de la planche (ou une seule uri en mode
 * legacy [ImageViewerActivity.EXTRA_PATH]).
 */
class AdaptateurSliderPhotos(
    private val chemins: List<String>
) : RecyclerView.Adapter<AdaptateurSliderPhotos.PageHolder>() {

    /** Holder d'une page : le [PagePhotoZoomable] lui-même. */
    class PageHolder(val page: PagePhotoZoomable) : RecyclerView.ViewHolder(page)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        // Une page = tout l'écran ; le layout manager horizontal s'occupe
        // du défilement page par page.
        val params = RecyclerView.LayoutParams(
            RecyclerView.LayoutParams.MATCH_PARENT,
            RecyclerView.LayoutParams.MATCH_PARENT
        )
        return PageHolder(PagePhotoZoomable(parent.context).apply { layoutParams = params })
    }

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        holder.page.reinitialiser()
        holder.page.chargerPhoto(chemins[position])
    }

    override fun getItemCount(): Int = chemins.size
}