package com.aurel.sejours

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatImageView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aurel.sejours.data.Db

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
            val img = object : AppCompatImageView(parent.context) {
                override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                    super.onMeasure(widthSpec, widthSpec) // vignette carrée
                }
            }.apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(6, 6, 6, 6)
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
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            val bmp = contentResolver.openFileDescriptor(Uri.parse(uriStr), "r")?.use {
                BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, opts)
            }
            if (bmp != null) img.setImageBitmap(bmp)
        }
    }
}