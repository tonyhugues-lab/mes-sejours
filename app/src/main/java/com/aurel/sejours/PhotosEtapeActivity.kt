package com.aurel.sejours

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatImageView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aurel.sejours.data.Db
import com.aurel.sejours.util.decoderVignette
import com.aurel.sejours.util.nouvelleVignette

/**
 * Galerie des photos correspondant à une étape :
 * grille de vignettes (même journée + GPS dans le rayon), clic → visionneuse zoomable.
 */
class PhotosEtapeActivity : AppCompatActivity() {

    // Android 10+ redige le GPS EXIF des photos sans ACCESS_MEDIA_LOCATION.
    private val demandePermLocation = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { recreate() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 29 && !Galerie.locationAccordee(this)) {
            demandePermLocation.launch(Galerie.PERM_LOCATION)
        }
        val etapeId = intent.getLongExtra(EXTRA_ETAPE_ID, -1)
        val db = Db.of(this)
        val etape = db.etape(etapeId)
        val jour = etape?.journeeId?.let { db.journee(it) }
        val photos = if (etape != null && jour != null)
            Galerie.photosEtape(Galerie.photosDuJour(this, jour.date), etape.lat, etape.lon)
        else emptyList()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101010.toInt())
        }
        root.addView(
            TextView(this).apply {
                text = "📷 ${photos.size} " + if (photos.size > 1) "photos" else "photo" +
                    (etape?.lieu?.let { " — $it" } ?: "")
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 18f
                setPadding(48, 48, 48, 24)
            }
        )
        val rv = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@PhotosEtapeActivity, 3)
            clipToPadding = false
            setPadding(18, 0, 18, 24)
        }
        rv.adapter = AdaptateurVignettes(photos)
        root.addView(
            rv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f
            )
        )
        setContentView(root)
    }

    companion object {
        const val EXTRA_ETAPE_ID = "etape_id"
    }

    private inner class AdaptateurVignettes(
        private val photos: List<PhotoGalerie>
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        inner class VH(val img: AppCompatImageView) : RecyclerView.ViewHolder(img)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            // Vignette carrée partagée avec la galerie journalière (util/Vignettes).
            val img = nouvelleVignette(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            return VH(img)
        }

        override fun getItemCount() = photos.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val p = photos[position]
            val img = (holder as VH).img
            img.contentDescription = p.nom
            chargerVignette(img, p.uri)
            img.setOnClickListener {
                val i = Intent(this@PhotosEtapeActivity, ImageViewerActivity::class.java)
                i.putExtra(ImageViewerActivity.EXTRA_PATH, p.uri)
                startActivity(i)
            }
        }

        private fun chargerVignette(img: AppCompatImageView, uriStr: String) {
            // Décodage partagé avec la galerie journalière (util/Vignettes) :
            // même rendu, aucun copier-coller entre les deux galeries.
            val bmp = decoderVignette(contentResolver, uriStr)
            if (bmp != null) img.setImageBitmap(bmp)
        }
    }
}