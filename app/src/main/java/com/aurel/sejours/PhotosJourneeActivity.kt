package com.aurel.sejours

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatImageView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aurel.sejours.data.Db
import com.aurel.sejours.databinding.ActivityPhotosJourneeBinding
import com.aurel.sejours.databinding.ItemSliderEtapeBinding
import com.aurel.sejours.util.Dates
import com.aurel.sejours.util.GroupePhotosEtape
import com.aurel.sejours.util.PhotosJourUi
import com.aurel.sejours.util.decoderVignette
import com.aurel.sejours.util.nouvelleVignette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Galerie photo de la journée (maquettes validées É2/É3/É4) :
 * - slider horizontal en haut : UNE carte photo (~3:4) par étape ayant des
 *   photos, nom de l'étape en overlay blanc sur dégradé sombre, carte
 *   suivante en peek ; clic → défile la vue verticale jusqu'au début du
 *   groupe de photos de cette étape ;
 * - grille en dessous : TOUTES les photos du jour, 3 par ligne par défaut,
 *   pinch → 2 par ligne (minimum), re-pinch → 3 (maximum) ;
 * - TOUT l'écran défile ensemble (le slider n'est pas fixe) ;
 * - aucun autre bouton dans la galerie (seul le chevron retour de la
 *   barre teal).
 *
 * La logique pure (regroupement par étape, ordre de la planche, clamp du
 * span, visibilité du bouton) vit dans [PhotosJourUi] ; les vignettes et le
 * décodage MediaStore sont partagés avec [PhotosEtapeActivity] via
 * util/Vignettes ; le flow de permissions est partagé via
 * [DemandeurPhotosGalerie].
 */
class PhotosJourneeActivity : AppCompatActivity() {

    companion object {
        // Même convention d'extras que les autres activités de journée.
        const val EXTRA_JOURNEE_ID = "journee_id"
        const val EXTRA_SEJOUR_ID = "sejour_id"
    }

    private lateinit var binding: ActivityPhotosJourneeBinding
    private lateinit var db: Db
    private var journeeId: Long = -1

    // État de la galerie, recalculé à chaque chargement des photos.
    private var groupes: List<GroupePhotosEtape> = emptyList()
    private var planche: List<PhotoGalerie> = emptyList()
    private var spanActuel = PhotosJourUi.SPAN_DEFAUT
    private lateinit var grilleLM: GrilleToutesRangées

    // Permissions galerie : mêmes launchers que JourneeActivity, via le
    // flow partagé. Un refus laisse la galerie vide (comportement existant).
    private val demandeurPhotos = DemandeurPhotosGalerie(this) { chargerPhotos() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPhotosJourneeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = Db.of(this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }

        journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1)

        val j = db.journee(journeeId)
        if (j == null) {
            finish()
            return
        }
        // Barre teal : nom de la journée + sous-ligne courte (date longue,
        // puis pays du séjour le cas échéant), dans le style des autres écrans.
        supportActionBar?.title = j.nom ?: "Journée du ${Dates.longFr(j.date)}"
        supportActionBar?.subtitle = if (j.nom != null) buildString {
            append(Dates.longFr(j.date))
            db.sejour(j.sejourId)?.pays?.let { append(" · $it") }
        } else null

        binding.rvSlider.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvSlider.adapter = AdaptateurSlider()
        grilleLM = GrilleToutesRangées(this, spanActuel)
        binding.rvGrille.layoutManager = grilleLM
        binding.rvGrille.adapter = AdaptateurGrille()
        brancherPinch()

        demandeurPhotos.demarrer()
    }

    /** Charge les photos du jour (I/O MediaStore + EXIF hors fil UI) puis
     *  reconstruit groupes/planche et rafraîchit slider + grille. */
    private fun chargerPhotos() {
        val j = db.journee(journeeId) ?: return
        lifecycleScope.launch {
            val photos = withContext(Dispatchers.IO) {
                Galerie.photosDuJour(this@PhotosJourneeActivity, j.date)
            }
            val etapes = db.etapes(journeeId)
            groupes = PhotosJourUi.grouperParEtape(etapes, photos)
            planche = PhotosJourUi.planche(groupes, photos)
            binding.rvSlider.visibility = if (groupes.isEmpty()) View.GONE else View.VISIBLE
            binding.rvSlider.adapter?.notifyDataSetChanged()
            binding.rvGrille.adapter?.notifyDataSetChanged()
            majHauteurGrille()
            binding.emptyPhotos.visibility =
                if (planche.isEmpty()) View.VISIBLE else View.GONE
            DebugLog.i(
                "GALERIE",
                "journée ${j.date} : ${planche.size} photo(s) du jour, " +
                    "${groupes.size} étape(s) avec photo(s)"
            )
        }
    }

    // ------------------------------------------- pinch de la grille

    // Facteur cumulé du pincement en cours, remis à 1 à chaque nouveau geste
    // et après chaque changement de span appliqué.
    private var facteurCumule = 1f

    private val detecteurPinch by lazy {
        ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
                facteurCumule = 1f
                return true
            }

            override fun onScale(d: ScaleGestureDetector): Boolean {
                facteurCumule *= d.scaleFactor
                val nouveau = PhotosJourUi.spanApresPincement(spanActuel, facteurCumule)
                if (nouveau != spanActuel) {
                    spanActuel = nouveau
                    facteurCumule = 1f
                    grilleLM.spanCount = nouveau
                    majHauteurGrille()
                    DebugLog.i("GALERIE", "pinch : grille → $nouveau photo(s) par ligne")
                }
                return true
            }
        })
    }

    /** Le pinch est détecté sur la grille ; dès que deux doigts touchent, le
     *  multi-touch est consommé (requestDisallowInterceptTouchEvent) pour ne
     *  pas le confondre avec un défilement vertical du écran entier. Un doigt
     *  seul laisse passer le scroll et les clics vers la grille. */
    private fun brancherPinch() {
        binding.rvGrille.setOnTouchListener { v, event ->
            detecteurPinch.onTouchEvent(event)
            if (event.pointerCount >= 2) {
                v.parent?.requestDisallowInterceptTouchEvent(true)
                true
            } else {
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
    }

    // ------------------------------------------- slider → grille

    /** Défile la vue verticale jusqu'au début du groupe de photos de l'étape
     *  [g] dans la grille (ligne = index dans la planche / span courant). */
    private fun defilerVersGroupe(g: GroupePhotosEtape) {
        val premiere = g.photos.firstOrNull() ?: return
        val pos = planche.indexOfFirst { it.uri == premiere.uri }
        if (pos < 0) return
        binding.rvGrille.post {
            val largeur = binding.rvGrille.width -
                binding.rvGrille.paddingLeft - binding.rvGrille.paddingRight
            if (largeur <= 0) return@post
            val cellule = largeur / spanActuel
            val y = binding.rvGrille.top + (pos / spanActuel) * cellule
            binding.scrollGalerie.smoothScrollTo(0, y)
        }
    }

    // ------------------------------------------- décodage des vignettes

    /** Décode la vignette hors fil UI ; le tag URI évite d'afficher une
     *  photo périmée quand la vue a été recyclée pour une autre position. */
    private fun chargerVignette(img: AppCompatImageView, uriStr: String) {
        img.setImageBitmap(null)
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                decoderVignette(contentResolver, uriStr)
            }
            if (bmp != null && img.tag == uriStr) img.setImageBitmap(bmp)
        }
    }

    // ------------------------------------------- hauteur de la grille

    /**
     * GridLayoutManager ne sait pas se mesurer en wrap_content dans un
     * conteneur scrollable (il ne mesure que la première page) : la grille
     * reçoit donc une hauteur explicite, rangées × cellule carrée (logique
     * pure dans [PhotosJourUi.hauteurGrille]). Tout l'écran défile ensuite
     * ensemble dans le NestedScrollView.
     */
    private fun majHauteurGrille() {
        binding.rvGrille.post {
            val rv = binding.rvGrille
            val largeur = rv.width - rv.paddingLeft - rv.paddingRight
            if (largeur <= 0) return@post
            val hauteur = PhotosJourUi.hauteurGrille(largeur, spanActuel, planche.size)
            val lp = rv.layoutParams
            if (lp.height != hauteur) {
                lp.height = hauteur
                rv.layoutParams = lp
            }
        }
    }

    // ------------------------------------------- layout managers

    /**
     * La grille ne défile jamais seule : c'est tout l'écran (NestedScrollView)
     * qui défile, donc [canScrollVertically] renvoie false. Sa hauteur est
     * imposée explicitement par [majHauteurGrille].
     */
    private class GrilleToutesRangées(
        context: android.content.Context,
        spanCount: Int
    ) : GridLayoutManager(context, spanCount) {
        override fun canScrollVertically(): Boolean = false
    }

    // ------------------------------------------- adapters

    /** Slider : une carte par étape ayant au moins une photo. */
    private inner class AdaptateurSlider :
        RecyclerView.Adapter<AdaptateurSlider.VH>() {

        inner class VH(val b: ItemSliderEtapeBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemSliderEtapeBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = groupes.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val g = groupes[position]
            val b = holder.b
            val couverture = g.photos.first()
            b.tvNomEtape.text = g.etape.lieu ?: ""
            b.tvNomEtape.visibility =
                if (g.etape.lieu.isNullOrEmpty()) View.GONE else View.VISIBLE
            b.imgPhoto.tag = couverture.uri
            b.imgPhoto.contentDescription = "Photo de ${g.etape.lieu ?: "l'étape"}"
            chargerVignette(b.imgPhoto, couverture.uri)
            b.card.setOnClickListener { defilerVersGroupe(g) }
        }
    }

    /** Grille : toutes les photos de la journée, vignettes carrées partagées
     *  avec la galerie d'étape ; clic → visionneuse plein écran existante. */
    private inner class AdaptateurGrille :
        RecyclerView.Adapter<AdaptateurGrille.VH>() {

        inner class VH(val img: AppCompatImageView) : RecyclerView.ViewHolder(img)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val img = nouvelleVignette(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            return VH(img)
        }

        override fun getItemCount() = planche.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val p = planche[position]
            val img = holder.img
            img.tag = p.uri
            img.contentDescription = p.nom
            chargerVignette(img, p.uri)
            img.setOnClickListener {
                startActivity(
                    Intent(this@PhotosJourneeActivity, ImageViewerActivity::class.java)
                        .putExtra(ImageViewerActivity.EXTRA_PATH, p.uri)
                )
            }
        }
    }
}