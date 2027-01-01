package com.aurel.sejours

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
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
 *
 * Le clic d'une vignette ouvre la visionneuse en lui passant tout le
 * contexte de la planche : voir le contrat d'extras documenté dans le
 * companion ([EXTRA_PATHS], [EXTRA_INDEX], [EXTRA_NUMEROS], [EXTRA_DATES]).
 */
class PhotosJourneeActivity : AppCompatActivity() {

    companion object {
        // Même convention d'extras que les autres activités de journée.
        const val EXTRA_JOURNEE_ID = "journee_id"
        const val EXTRA_SEJOUR_ID = "sejour_id"

        // --- Contrat d'extras de la visionneuse enrichie ------------------
        // (lu par [ImageViewerActivity] dans une passe ultérieure ; cet
        // écran est le seul producteur). Au clic d'une vignette de la
        // planche — et de toute autre entrée de cet écran ouvrant la
        // visionneuse — l'Intent porte :
        //
        // - [ImageViewerActivity.EXTRA_PATH] (rétrocompatibilité) : uri
        //   MediaStore de la photo cliquée ;
        // - [EXTRA_PATHS] : ArrayList<String>, les uris de TOUTE la
        //   planche dans le MÊME ordre que la grille, c'est-à-dire
        //   l'ordre de [PhotosJourUi.planche] : photos groupées par étape
        //   dans l'ordre du slider, puis les photos du jour sans étape qui
        //   ferment la planche ;
        // - [EXTRA_INDEX] : Int, index 0-based de la photo cliquée dans
        //   [EXTRA_PATHS] ;
        // - [EXTRA_NUMEROS] : IntArray de même taille que [EXTRA_PATHS],
        //   le numéro d'étape de chaque photo : rang 1-based du groupe
        //   d'étape dans l'ordre du slider ([PhotosJourUi.grouperParEtape]) ;
        //   0 pour une photo sans étape. Une photo retenue par plusieurs
        //   étapes porte le rang de la PREMIÈRE (celle où la planche la
        //   place, même règle que [PhotosJourUi.planche]).
        // - [EXTRA_DATES] : LongArray de même taille que [EXTRA_PATHS], la
        //   date en millisecondes de chaque photo — celle utilisée pour
        //   l'appairage/tri dans [Galerie.photosDuJour] : DATE_TAKEN si
        //   renseigné, sinon DATE_MODIFIED ; 0L si introuvable (ne devrait
        //   pas arriver : la planche provient de la même sélection
        //   MediaStore).
        const val EXTRA_PATHS = "paths"
        const val EXTRA_INDEX = "index"
        const val EXTRA_NUMEROS = "numeros"
        const val EXTRA_DATES = "dates"
    }

    private lateinit var binding: ActivityPhotosJourneeBinding
    private lateinit var db: Db
    private var journeeId: Long = -1

    // État de la galerie, recalculé à chaque chargement des photos.
    private var groupes: List<GroupePhotosEtape> = emptyList()
    private var planche: List<PhotoGalerie> = emptyList()
    // Plumbing de la visionneuse enrichie : parallèles à [planche] (même
    // ordre), calculés avec elle — numéro d'étape 1-based (0 = sans étape)
    // et date en millisecondes (DATE_TAKEN sinon DATE_MODIFIED).
    private var plancheNumeros: IntArray = IntArray(0)
    private var plancheDates: LongArray = LongArray(0)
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

        demandeurPhotos.demarrer()
    }

    /** Charge les photos du jour (I/O MediaStore + EXIF hors fil UI) puis
     *  reconstruit groupes/planche et rafraîchit slider + grille. */
    private fun chargerPhotos() {
        val j = db.journee(journeeId) ?: return
        lifecycleScope.launch {
            // Les deux lectures MediaStore (photos du jour + millis par uri)
            // partagent la même sélection : la date renvoyée est exactement
            // celle utilisée pour l'appairage/tri dans Galerie.photosDuJour.
            val (photos, datesParUri) = withContext(Dispatchers.IO) {
                Galerie.photosDuJour(this@PhotosJourneeActivity, j.date) to
                    datesMediaStore(j.date)
            }
            val etapes = db.etapes(journeeId)
            groupes = PhotosJourUi.grouperParEtape(etapes, photos)
            planche = PhotosJourUi.planche(groupes, photos)
            // Plumbing de la visionneuse enrichie : parallèles à la planche.
            plancheNumeros = numerosParEtape()
            plancheDates = LongArray(planche.size) { i ->
                datesParUri[planche[i].uri] ?: 0L
            }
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

    /**
     * Numéro d'étape de chaque photo de la planche, parallèle à [planche] :
     * rang 1-based du PREMIER groupe d'étape (ordre du slider) contenant la
     * photo — même règle que [PhotosJourUi.planche], qui place une photo
     * proche de plusieurs étapes dans la première qui la retient. Les
     * photos sans étape (celles qui ferment la planche) valent 0.
     */
    private fun numerosParEtape(): IntArray {
        val rang = HashMap<String, Int>()
        var numero = 1
        for (g in groupes) {
            for (p in g.photos) {
                if (!rang.containsKey(p.uri)) rang[p.uri] = numero
            }
            numero++
        }
        return IntArray(planche.size) { i -> rang[planche[i].uri] ?: 0 }
    }

    /**
     * Date en millisecondes de chaque photo du jour [journeeDate], indexée
     * par uri MediaStore : DATE_TAKEN si renseigné, sinon DATE_MODIFIED —
     * exactement la colonne utilisée pour l'appairage/tri dans
     * [Galerie.photosDuJour] (même sélection, mêmes bornes via
     * [Galerie.bornesJour]). La ligne [PhotoGalerie] ne portant pas le
     * millis, on le recalcule ici. Appelé hors fil UI (voir
     * [chargerPhotos]).
     */
    private fun datesMediaStore(journeeDate: String): Map<String, Long> {
        val (debut, fin) = Galerie.bornesJour(journeeDate)
        val out = HashMap<String, Long>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_MODIFIED
        )
        val selection = "(${MediaStore.Images.Media.DATE_TAKEN} >= ? AND " +
            "${MediaStore.Images.Media.DATE_TAKEN} <= ?) OR " +
            "(${MediaStore.Images.Media.DATE_TAKEN} IS NULL AND " +
            "${MediaStore.Images.Media.DATE_MODIFIED} >= ? AND " +
            "${MediaStore.Images.Media.DATE_MODIFIED} <= ?)"
        contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection, selection,
            arrayOf(debut.toString(), fin.toString(), debut.toString(), fin.toString()),
            null
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iTaken = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val iModified = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val uriStr = Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString()
                ).toString()
                val ms = if (c.isNull(iTaken)) c.getLong(iModified) else c.getLong(iTaken)
                out[uriStr] = ms
            }
        }
        return out
    }

    // ------------------------------------------- pinch de la grille

    // Facteur cumulé du pincement en cours, remis à 1 à chaque nouveau geste
    // et après chaque changement de span appliqué.
    private var facteurCumule = 1f

    // Vrai dès qu'un pincement (≥ 2 pointeurs) est en cours : sert à avaler
    // l'UP final sans le laisser déclencher le clic d'une vignette.
    private var pincementEnCours = false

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

    /**
     * Le pincement est capturé au niveau de l'ACTIVITÉ ([dispatchTouchEvent]) :
     * c'est le seul endroit qui voit CHAQUE événement tactile avant la
     * hiérarchie de vues (chaîne ViewRootImpl → DecorView →
     * Window.Callback/Activity → ViewGroup).
     *
     * Pourquoi pas un OnTouchListener sur rvGrille (ni même sur binding.root) :
     * un ViewGroup ne consulte son propre OnTouchListener que lorsqu'AUCUN de
     * ses enfants n'a pris la cible tactile. Or la grille est entièrement
     * recouverte de vignettes cliquables et l'écran défile dans un
     * NestedScrollView : le premier doigt devient la cible d'une vignette, le
     * détecteur ne reçoit jamais le second doigt et le pincement ne se
     * déclenche jamais (symptôme « le pinch ne marche pas », v133).
     *
     * Contrat :
     * - 1 doigt seul → [super.dispatchTouchEvent] : le scroll du écran
     *   entier et les clics vers les vignettes passent normalement ;
     * - ≥ 2 pointeurs (du second doigt levé compris) → tout le geste est
     *   consommé ici : ni le NestedScrollView ni les vignettes ne peuvent
     *   le transformer en défilement ou en clic, et l'interception résiduelle
     *   des parents est bloquée via requestDisallowInterceptTouchEvent.
     * La logique de seuils (quand changer de span) reste dans
     * [PhotosJourUi.spanApresPincement], seule source de vérité.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        detecteurPinch.onTouchEvent(ev)
        val action = ev.actionMasked
        // Décision de consommation et transition d'état : logique pure dans
        // [PhotosJourUi.toucheConsommee] / [PhotosJourUi.pincementEnCoursApres].
        val consommee = PhotosJourUi.toucheConsommee(action, ev.pointerCount, pincementEnCours)
        val etatAvant = pincementEnCours
        pincementEnCours = PhotosJourUi.pincementEnCoursApres(action, pincementEnCours)
        if (pincementEnCours != etatAvant) {
            // Bloque (ou relâche) l'interception sur le conteneur racine et
            // tous ses parents : le geste 2 doigts ne doit pas être détourné.
            binding.root.requestDisallowInterceptTouchEvent(pincementEnCours)
        }
        return if (consommee) true else super.dispatchTouchEvent(ev)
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
     *  avec la galerie d'étape ; clic → visionneuse plein écran, avec tout
     *  le contrat d'extras documenté dans le companion. */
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
                // Index relu au clic (pas au bind) : la planche peut avoir
                // été rechargée entre les deux.
                val pos = holder.bindingAdapterPosition
                if (pos !in planche.indices) return@setOnClickListener
                startActivity(
                    Intent(this@PhotosJourneeActivity, ImageViewerActivity::class.java)
                        // Rétrocompatibilité : uri de la photo cliquée.
                        .putExtra(ImageViewerActivity.EXTRA_PATH, planche[pos].uri)
                        // Contrat visionneuse enrichie (voir companion) :
                        // planche complète dans l'ordre de la grille, index
                        // cliqué, numéro d'étape et date en millisecondes.
                        .putStringArrayListExtra(EXTRA_PATHS, ArrayList(planche.map { it.uri }))
                        .putExtra(EXTRA_INDEX, pos)
                        .putExtra(EXTRA_NUMEROS, plancheNumeros)
                        .putExtra(EXTRA_DATES, plancheDates)
                )
            }
        }
    }
}