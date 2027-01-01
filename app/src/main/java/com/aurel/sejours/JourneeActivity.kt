package com.aurel.sejours

import android.content.Intent
import android.graphics.Outline
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.Etape
import com.aurel.sejours.data.Journee
import com.aurel.sejours.databinding.ActivityJourneeBinding
import com.aurel.sejours.databinding.ItemEtapeBinding
import com.aurel.sejours.databinding.ItemEtapeTrajetBinding
import com.aurel.sejours.util.CarteEtapeUi
import com.aurel.sejours.util.Dates
import com.aurel.sejours.util.DistancesPied
import com.aurel.sejours.util.PhotosJourUi
import com.aurel.sejours.util.PlacementMeta
import com.aurel.sejours.util.decoderEchantillonne
import com.aurel.sejours.util.decoderVignette
import com.aurel.sejours.util.encodeTrame
import com.aurel.sejours.util.estVolDOiseau
import com.aurel.sejours.util.GeoLinks
import com.aurel.sejours.util.idxPrecedentSegment
import com.aurel.sejours.util.libelleDistanceOiseau
import com.aurel.sejours.util.libelleDistanceBrute
import com.aurel.sejours.util.haversineKm
import com.aurel.sejours.util.marcheImpossible
import com.aurel.sejours.util.segmentsTrameMemorisee
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint

class JourneeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_JOURNEE_ID = "journee_id"
        const val EXTRA_SEJOUR_ID = "sejour_id"
    }

    private lateinit var db: Db
    private lateinit var binding: ActivityJourneeBinding
    private var journeeId: Long = -1
    private var sejourId: Long = -1
    private var couvertureOuverte = true
    private var couverturePresente = false
    private lateinit var journee: Journee
    private val etapes = ArrayList<Etape>()
    private lateinit var adapter: EtapeAdapter

    // Contrôleur de la carte (marqueurs, tracés, cadrage) — voir CarteJournee.
    private lateinit var carte: CarteJournee

    // Photos de la galerie correspondant aux étapes de la journée (jamais exportées).
    private var photosJour: List<PhotoGalerie> = emptyList()
    // Hôtel du séjour couvrant la journée : ses coordonnées marquent les étapes
    // « hôtel » pour lesquelles la distance à pied précédente est masquée.
    private var hotelIdJournee: Long? = null
    // Bascule « Afficher trajets à pied » (menu ⋮) : mémoire par instance,
    // défaut OFF à chaque ouverture. Jamais persistée.
    private var segmentsMarcheVisibles = false
    // Permissions galerie photo (lecture des images, puis GPS EXIF Android 10+) :
    // flow partagé avec PhotosJourneeActivity via DemandeurPhotosGalerie. Un refus
    // ne déclenche rien : la galerie reste vide (comportement existant).
    private val demandeurPhotos = DemandeurPhotosGalerie(this) { chargerPhotos() }

    // Retour depuis « Nouvelle étape » : la carte recadre pour inclure le
    // point ajouté (au retour d'une modification, le zoom est conservé).
    private val ajoutEtape = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK &&
            res.data?.getBooleanExtra(EtapeEditActivity.EXTRA_AJOUT, false) == true
        ) {
            carte.recadrer()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityJourneeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = Db.of(this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }

        journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1)
        sejourId = intent.getLongExtra(EXTRA_SEJOUR_ID, -1)

        adapter = EtapeAdapter()
        binding.rvEtapes.layoutManager = LinearLayoutManager(this)
        binding.rvEtapes.adapter = adapter
        demandeurPhotos.demarrer()

        // En scrollant la liste, la couverture remonte pour laisser la carte en haut.
        binding.rvEtapes.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && couvertureOuverte && couverturePresente) {
                    couvertureOuverte = false
                    animerCouverture(false)
                } else if (dy < 0 && !couvertureOuverte && couverturePresente &&
                    rv.computeVerticalScrollOffset() <= 0) {
                    couvertureOuverte = true
                    animerCouverture(true)
                }
            }
        })

        OfflineCarte.brancher(this, binding.map)
        MiniCarte.bulleSurClicVide(binding.map)
        binding.map.setMultiTouchControls(true)
        binding.map.setBuiltInZoomControls(false) // boutons +/- personnalisés ci-dessous
        carte = CarteJournee(binding.map, db, sejourId, ::estTrajet)
        carte.centrageInitial()

        // Boutons zoom en bas à droite de la carte.
        binding.btnZoomIn.setOnClickListener { binding.map.controller.zoomIn() }
        binding.btnPleinEcran.setOnClickListener { basculerPleinEcran() }
        binding.btnZoomOut.setOnClickListener { binding.map.controller.zoomOut() }

        // Le FAB déplie la liste des actions : nouvelle étape / Google Maps.
        binding.fab.setOnClickListener {
            binding.fabMenu.visibility =
                if (binding.fabMenu.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        // Clics portés par les lignes entières (libellé + FAB mini) : les FAB
        // sont non cliquables dans le XML pour que le wrapper reçoive le clic.
        binding.ligneEtape.setOnClickListener {
            binding.fabMenu.visibility = View.GONE
            val i = Intent(this, EtapeEditActivity::class.java)
            i.putExtra(EtapeEditActivity.EXTRA_JOURNEE_ID, journeeId)
            i.putExtra(EtapeEditActivity.EXTRA_SEJOUR_ID, sejourId)
            ajoutEtape.launch(i)
        }
        binding.ligneMaps.setOnClickListener {
            binding.fabMenu.visibility = View.GONE
            ouvrirGoogleMaps()
        }
        // « Trajet entre les points » : déplacé du menu overflow vers le menu
        // FAB (position 2), libellé court « Trajet » (spec utilisateur).
        binding.ligneTrajet.setOnClickListener {
            binding.fabMenu.visibility = View.GONE
            ouvrirTrajets()
        }
        // Galerie photo : visible seulement si au moins une étape a des photos
        // (visibilité gérée par majBoutonPhotos, logique partagée PhotosJourUi).
        binding.lignePhotos.setOnClickListener {
            binding.fabMenu.visibility = View.GONE
            val i = Intent(this, PhotosJourneeActivity::class.java)
            i.putExtra(PhotosJourneeActivity.EXTRA_JOURNEE_ID, journeeId)
            i.putExtra(PhotosJourneeActivity.EXTRA_SEJOUR_ID, sejourId)
            startActivity(i)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_journee, menu)
        // Défaut OFF à chaque ouverture : le titre XML initial reste juste.
        menu.findItem(R.id.action_segments_marche)?.setTitle(titreSegmentsMarche())
        return true
    }

    private fun titreSegmentsMarche() =
        if (segmentsMarcheVisibles) "Masquer trajets à pied" else "Afficher trajets à pied"

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_segments_marche -> {
                segmentsMarcheVisibles = !segmentsMarcheVisibles
                item.setTitle(titreSegmentsMarche())
                carte.setSegmentsMarchesVisibles(segmentsMarcheVisibles)
                true
            }
            R.id.action_modifier_journee -> {
                val i = Intent(this, JourneeEditActivity::class.java)
                i.putExtra(JourneeEditActivity.EXTRA_JOURNEE_ID, journeeId)
                i.putExtra(JourneeEditActivity.EXTRA_SEJOUR_ID, sejourId)
                startActivity(i)
                true
            }
            R.id.action_supprimer_journee -> {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Supprimer cette journée ?")
                    .setMessage("L'itinéraire de cette journée sera supprimé.")
                    .setPositiveButton("Supprimer") { _, _ ->
                        db.deleteJournee(journeeId)
                        finish()
                    }
                    .setNegativeButton("Annuler", null)
                    .show()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onResume() {
        super.onResume()
        binding.map.onResume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        binding.map.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.map.onDetach()
    }

    private fun chargerPhotos() {
        // journee n'est chargé qu'en refresh() : un appel du demandeur avant
        // (permissions déjà accordées au onCreate) est sans effet — refresh()
        // rechargera de toute façon.
        if (!::journee.isInitialized) return
        photosJour = Galerie.photosDuJour(this, journee.date)
        majBoutonPhotos()
    }

    /** La ligne « Galerie » du menu FAB ne s'affiche que si au moins une étape
     *  de la journée a des photos (logique partagée avec la galerie,
     *  PhotosJourUi). La visibilité est posée sur la ligne entière pour que
     *  libellé et FAB se masquent ensemble. */
    private fun majBoutonPhotos() {
        val groupes = PhotosJourUi.grouperParEtape(etapes, photosJour)
        binding.lignePhotos.visibility =
            if (PhotosJourUi.boutonPhotosVisible(groupes)) View.VISIBLE else View.GONE
    }

    private fun refresh() {
        majCouverture()
        val j = db.journee(journeeId)
        if (j == null) {
            finish()
            return
        }
        journee = j
        hotelIdJournee = db.hotelAssocie(sejourId, journee.date)?.id
        carte.chargerTrace(j.traceJson)
        chargerPhotos()
        supportActionBar?.title = journee.nom?.let { "$it — ${Dates.longFr(j.date)}" }
            ?: "Journée du ${Dates.longFr(j.date)}"

        etapes.clear()
        etapes.addAll(db.etapes(journeeId))
        // Distances à pied : calculées et mémorisées à l'ouverture si absentes
        // (jamais pour un segment couvert par un trajet ou précédé de l'hôtel).
        if (db.calculerDistancesMarche(journeeId, sejourId, journee.date) > 0) {
            etapes.clear()
            etapes.addAll(db.etapes(journeeId))
        }
        // Caches km/trame pré-remplis depuis la base : un segment déjà routé
        // ne re-sollicite jamais l'API OSRM à l'ouverture.
        DistancesPied.peuplerCacheTrame(segmentsTrameMemorisee(etapes, hotelIdJournee))
        carte.purgerTracesOrphelines(journeeId, etapes)
        adapter.notifyDataSetChanged()
        binding.emptyEtapes.visibility = if (etapes.isEmpty()) View.VISIBLE else View.GONE
        carte.majMarqueurs(journee, etapes)
        majBoutonPhotos()
    }

    private fun majCouverture() {
        couvertureOuverte = true
        binding.imgCouverture.layoutParams.height =
            (resources.displayMetrics.density * 180f).toInt()
        val j = db.journee(journeeId)
        val f = j?.couverture?.let { java.io.File(it) }
        couverturePresente = f != null && f.exists()
        if (f != null && f.exists()) {
            // Downsampling : la couverture s'affiche en 180 dp de haut,
            // inutile de décoder la photo pleine résolution.
            binding.imgCouverture.setImageBitmap(decoderEchantillonne(f.absolutePath))
            binding.imgCouverture.visibility = View.VISIBLE
        } else {
            binding.imgCouverture.visibility = View.GONE
        }
    }

    private var animCouverture: android.animation.ValueAnimator? = null

    private fun animerCouverture(ouvrir: Boolean) {
        animCouverture?.cancel()
        val h = resources.displayMetrics.density * 180f
        val from = if (ouvrir) 0f else binding.imgCouverture.layoutParams.height.toFloat()
        val to = if (ouvrir) h else 0f
        if (ouvrir) binding.imgCouverture.visibility = View.VISIBLE
        animCouverture = android.animation.ValueAnimator.ofFloat(from, to).apply {
            duration = 220
            addUpdateListener {
                binding.imgCouverture.layoutParams.height = (it.animatedValue as Float).toInt()
                binding.imgCouverture.requestLayout()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!ouvrir && !couvertureOuverte) binding.imgCouverture.visibility = View.GONE
                }
            })
            start()
        }
    }

    /** Délègue le dialogue « Trajet entre deux points » à [DialogueTrajets]. */
    private var dialogueTrajets: DialogueTrajets? = null

    /** Au CHOIX d'un trajet dans la fenêtre de sélection (résultat positif),
     *  la modal de recherche de trajet se ferme. */
    private val pickerLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r ->
        if (r.resultCode == RESULT_OK) dialogueTrajets?.fermer()
    }

    private fun ouvrirTrajets() {
        dialogueTrajets = DialogueTrajets(
            activity = this,
            db = db,
            sejourId = sejourId,
            journeeId = journeeId,
            dateJournee = journee.date,
            etapes = etapes,
            estTrajet = ::estTrajet,
            lancerPicker = { i -> pickerLauncher.launch(i) },
            surFermeture = {
                dialogueTrajets = null
                refresh()
            }
        ).also { it.ouvrir() }
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    /** Ouvre le document d'une étape : visionneuse si image, sinon application externe. */
    private fun voirDocument(docId: Long) {
        val d = db.document(docId)
        val f = d?.fichier?.let { java.io.File(it) }?.takeIf { it.exists() }
        if (f == null) {
            toast("Aucun fichier joint à ce document")
            return
        }
        val ext = f.name.lowercase().substringAfterLast('.', "")
        if (ext in listOf("jpg", "jpeg", "png", "webp", "gif", "bmp")) {
            startActivity(
                Intent(this, ImageViewerActivity::class.java)
                    .putExtra(ImageViewerActivity.EXTRA_PATH, f.absolutePath)
            )
        } else {
            try {
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    this, "$packageName.fileprovider", f
                )
                val type = contentResolver.getType(uri) ?: "application/octet-stream"
                startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
            } catch (ex: Exception) {
                toast("Impossible d'ouvrir le fichier")
            }
        }
    }

    private fun couleur(attr: Int): Int {
        val ta = theme.obtainStyledAttributes(intArrayOf(attr))
        val c = ta.getColor(0, 0)
        ta.recycle()
        return c
    }

    private val couleurTrajet by lazy {
        couleur(com.google.android.material.R.attr.colorPrimaryContainer)
    }
    private val couleurNormale by lazy {
        couleur(com.google.android.material.R.attr.colorSurface)
    }

    // ------------------------------------------- plein écran de la carte

    private var pleinEcranJournee = false

    /** La carte de la journée prend toute la place (liste masquée), ou revient. */
    private fun basculerPleinEcran() {
        pleinEcranJournee = !pleinEcranJournee
        val cadre = binding.map.parent as View
        val lp = cadre.layoutParams as android.widget.LinearLayout.LayoutParams
        if (pleinEcranJournee) {
            binding.zoneEtapes.visibility = View.GONE
            binding.fab.visibility = View.GONE
            binding.fabMenu.visibility = View.GONE
            lp.height = 0
            lp.weight = 1f
        } else {
            binding.zoneEtapes.visibility = View.VISIBLE
            binding.fab.visibility = View.VISIBLE
            lp.height = (220 * resources.displayMetrics.density).toInt()
            lp.weight = 0f
        }
        cadre.layoutParams = lp
        cadre.requestLayout()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (pleinEcranJournee) {
            basculerPleinEcran()
            return
        }
        super.onBackPressed()
    }

    /** Ouvre le lien web d'une étape dans le navigateur (schéma ajouté si absent). */
    private fun ouvrirLien(brut: String) {
        val url = if (brut.startsWith("http://") || brut.startsWith("https://")) brut else "https://$brut"
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (ex: Exception) {
            DebugLog.e("APP", "ouverture du lien $url impossible", ex)
            android.widget.Toast.makeText(
                this, "Ouverture du lien impossible", android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    inner class EtapeAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        inner class VH(val b: ItemEtapeBinding) : RecyclerView.ViewHolder(b.root)

        /** Carte « trajet » (maquette C3 : timeline horizontale). */
        inner class VHT(val b: ItemEtapeTrajetBinding) : RecyclerView.ViewHolder(b.root)

        override fun getItemViewType(position: Int) =
            if (estTrajet(etapes[position])) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            if (viewType == 1) VHT(ItemEtapeTrajetBinding.inflate(LayoutInflater.from(parent.context), parent, false))
            else VH(ItemEtapeBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = etapes.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val e = etapes[position]
            if (holder is VHT) {
                binderTrajet(holder.b, e, position)
                return
            }
            val b = (holder as VH).b
            b.tvHeure.text = when {
                !e.heure.isNullOrEmpty() && !e.heureFin.isNullOrEmpty() -> "${e.heure} – ${e.heureFin}"
                else -> e.heure ?: "--:--"
            }
            // Numéro d'étape (même compteur que la carte : les trajets ne comptent pas).
            var numEtape: Int? = null
            if (!estTrajet(e) && e.lat != null && e.lon != null) {
                var n = 0
                for (j in 0 until position) {
                    val ej = etapes[j]
                    if (!estTrajet(ej) && ej.lat != null && ej.lon != null) n++
                }
                numEtape = n + 1
            }
            b.tvLieu.text = if (numEtape != null) "$numEtape. ${e.lieu}" else e.lieu
            b.tvLieu.visibility = if (e.lieu.isNullOrEmpty()) View.GONE else View.VISIBLE
            // Bouton « Google Maps » : ouvre la carte au point de l'étape.
            // Masqué quand l'étape n'a pas de position connue.
            if (e.lat != null && e.lon != null) {
                val latE = e.lat
                val lonE = e.lon
                b.btnMaps.visibility = View.VISIBLE
                b.btnMaps.setOnClickListener {
                    try {
                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(GeoLinks.lienGoogleMaps(latE, lonE))
                            )
                        )
                    } catch (ex: Exception) {
                        DebugLog.e("APP", "ouverture Google Maps impossible", ex)
                        toast("Impossible d'ouvrir Google Maps")
                    }
                }
            } else {
                b.btnMaps.visibility = View.GONE
            }
            b.tvDescription.text = e.description
            b.tvDescription.visibility = if (e.description.isEmpty()) View.GONE else View.VISIBLE
            // Distance à pied depuis la précédente étape (masquée si la
            // précédente est l'hôtel du séjour : voir util.EtapesDist).
            val idxPrev = idxPrecedentSegment(etapes, position, hotelIdJournee)
            val pLat = etapes.getOrNull(idxPrev ?: -1)?.lat
            val pLon = etapes.getOrNull(idxPrev ?: -1)?.lon
            // Distance réelle OSRM si déjà calculée ; « … » pendant le routage.
            val km = if (pLat != null && pLon != null && e.lat != null && e.lon != null) {
                DistancesPied.kmConnue(pLat, pLon, e.lat, e.lon)
            } else null
            b.tvDistance.visibility = if (idxPrev == null) View.GONE else View.VISIBLE
            b.tvDistance.text = when {
                idxPrev == null -> ""
                km != null -> {
                    val ph = etapes[idxPrev].heureFin ?: etapes[idxPrev].heure
                    // Oiseau 🐦 : segment à vol d'oiseau (pas de trame OSRM
                    // mémorisée), après la distance et avant le ⚠️.
                    libelleDistanceOiseau(
                        km, marcheImpossible(km, ph, e.heure),
                        estVolDOiseau(e.trameJson, km)
                    ) ?: ""
                }
                else -> "…"
            }
            // Routage OSRM du segment (≤ 2 km à vol d'oiseau) puis persistance.
            if (idxPrev != null && km == null &&
                pLat != null && pLon != null && e.lat != null && e.lon != null
            ) {
                val al = pLat
                val alo = pLon
                val cl = e.lat
                val co = e.lon
                DistancesPied.demande(al, alo, cl, co) { reel ->
                    // 0 m est une valeur valide (positions identiques).
                    if (reel >= 0) {
                        val actuelle = e.marcheM
                        if (actuelle == null || Math.abs(reel - actuelle) > 0.001) {
                            db.setMarche(e.id, reel)
                        }
                        // Géométrie OSRM du segment (si le routage a réussi) :
                        // persistée sur l'étape arrivée (même convention que
                        // marche_m) et reflétée dans la liste pour que le
                        // libellé perde l'oiseau 🐦 dès ce rebind.
                        DistancesPied.trameConnue(al, alo, cl, co)?.let { trame ->
                            val json = encodeTrame(trame)
                            db.setTrame(e.id, json)
                            if (position < etapes.size && etapes[position].id == e.id) {
                                etapes[position] = e.copy(trameJson = json)
                            }
                        }
                        // Différé : un notifyItemChanged pendant le layout
                        // (callback synchrone au bind) fait planter RecyclerView.
                        b.root.post { notifyItemChanged(position) }
                    }
                }
            }
            // Sans distance, la première puce colle au bord gauche.
            (b.btnDoc.layoutParams as android.view.ViewGroup.MarginLayoutParams).leftMargin =
                if (idxPrev == null) 0 else (8 * resources.displayMetrics.density).toInt()
            val trajet = estTrajet(e)
            b.card.setCardBackgroundColor(if (trajet) couleurTrajet else couleurNormale)
            // --- Documents : puces NOMMÉES (maquettes C1-C6) ---
            // Le modèle ne porte qu'UN SEUL document par étape (0 ou 1), mais
            // la règle de place et les puces restent génériques (une puce par
            // nom, dans l'ordre) : la liste suit un futur modèle multi-docs.
            val docId = e.documentId
            val docNom = e.documentNom
            val pucesDoc = ArrayList<View>()
            val nomsDocs = ArrayList<String>()
            if (docId != null && docNom != null) {
                nomsDocs.add(docNom)
                pucesDoc.add(construirePuceDoc(docNom) { anchor -> menuDocument(anchor, docId) })
            }
            // --- Pile photos « maquette P5 » : miniatures + cercle « +N » ---
            // Nombre de photos de la galerie correspondant à l'étape (jour + GPS).
            val photos = Galerie.photosEtape(photosJour, e.lat, e.lon)
            construirePilePhotos(b.btnPhotos, photos)
            // Clic sur la pile : comportement actuel inchangé (galerie étape).
            b.btnPhotos.setOnClickListener {
                val i = Intent(this@JourneeActivity, PhotosEtapeActivity::class.java)
                i.putExtra(PhotosEtapeActivity.EXTRA_ETAPE_ID, e.id)
                startActivity(i)
            }
            // Un clic sur l'étape centre la carte sur ce point (déplacement immédiat).
            // Un double-clic zoome en plus au niveau 16.
            b.root.setOnClickListener {
                if (e.lat != null && e.lon != null) {
                    carte.mettreEnAvant(e)
                    val pt = GeoPoint(e.lat, e.lon)
                    val maintenant = android.os.SystemClock.uptimeMillis()
                    val precedent = b.root.tag as? Long ?: 0L
                    b.root.tag = maintenant
                    if (maintenant - precedent < 350) {
                        // Double-clic : pan animé puis +2 niveaux de zoom (×4).
                        binding.map.controller.animateTo(pt)
                        val z = binding.map.projection.zoomLevel
                        binding.map.controller.setZoom((z + 2).coerceIn(0.0, 19.0))
                        DebugLog.i("CARTE", "double-clic étape « ${e.lieu} » → zoom $z → ${z + 2}")
                    } else {
                        // Clic simple : défilement animé vers le point (pas de saut).
                        binding.map.controller.animateTo(pt)
                    }
                } else {
                    ouvrirDetail(e)
                }
            }
            b.btnDetail.setOnClickListener { ouvrirDetail(e) }
            val lien = e.lien
            b.btnLien.visibility = if (lien.isNullOrBlank()) View.GONE else View.VISIBLE
            if (!lien.isNullOrBlank()) {
                b.btnLien.setOnClickListener { ouvrirLien(lien) }
            }
            // --- Règle de place méta / ligne 2 (règle pure util.CarteEtapeUi,
            // maquettes C1-C6) : la distance et la pile photos restent en
            // méta ; les puces document et le lien basculent sous la barre
            // d'action si la ligne déborde. Largeur par défaut écran-48 dp tant
            // que la carte n'est pas mesurée, puis re-mesure en post{} (pas de
            // flicker : ligne2 GONE par défaut).
            val longueurDist = b.tvDistance.text?.length ?: 0
            val longueursNomsDocs = nomsDocs.map { it.length }
            val aLien = !lien.isNullOrBlank()
            val densite = resources.displayMetrics.density
            val largeurDefautDp = resources.displayMetrics.widthPixels / densite - 48f
            val placement = CarteEtapeUi.ouBasculerDocs(
                largeurDefautDp, longueurDist, photos.size, longueursNomsDocs, aLien
            )
            placerDocsEtLien(b, pucesDoc, placement == PlacementMeta.LIGNE2)
            b.root.post {
                // La vue peut avoir été recyclée pour une autre position : ne
                // repositionner que si c'est toujours la même étape.
                if (position < etapes.size && etapes[position].id == e.id && b.meta.width > 0) {
                    val reel = CarteEtapeUi.ouBasculerDocs(
                        b.meta.width / densite, longueurDist, photos.size,
                        longueursNomsDocs, aLien
                    )
                    if (reel != placement) {
                        placerDocsEtLien(b, pucesDoc, reel == PlacementMeta.LIGNE2)
                    }
                }
            }
        }
    }

    // ------------------------------------------------- carte étape P5 / C1-C6

    /**
     * Puce document NOMMÉE (maquettes C1-C6) : fond bg_tag_doc arrondi,
     * icône fichier teal 11 dp + nom 10,5 sp teal (une seule ligne, ellipsis
     * END, largeur max 150 dp — au-delà le nom est tronqué). Le clic ouvre
     * le même menu Voir/Modifier que l'ancienne puce « 📄 ».
     */
    private fun construirePuceDoc(nom: String, onClic: (View) -> Unit): View {
        val d = resources.displayMetrics.density
        val puce = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_tag_doc)
            setPadding((9 * d).toInt(), (3 * d).toInt(), (9 * d).toInt(), (3 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isClickable = true
            setOnClickListener { onClic(this) }
        }
        val icone = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams((11 * d).toInt(), (11 * d).toInt())
            setImageResource(R.drawable.ic_fichier)
        }
        val texte = TextView(this).apply {
            text = nom
            setTextColor(ContextCompat.getColor(this@JourneeActivity, R.color.teal_700))
            textSize = 10.5f
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = (150 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = (4 * d).toInt() }
        }
        puce.addView(icone)
        puce.addView(texte)
        return puce
    }

    /**
     * Menu contextuel d'un document de l'étape : Voir / Modifier — même
     * comportement que l'ancienne puce « 📄 » btnDoc.
     */
    private fun menuDocument(anchor: View, docId: Long) {
        androidx.appcompat.widget.PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, "Voir")
            menu.add(0, 2, 1, "Modifier")
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> voirDocument(docId)
                    2 -> {
                        val i = Intent(this@JourneeActivity, DocumentEditActivity::class.java)
                        i.putExtra(DocumentEditActivity.EXTRA_DOC_ID, docId)
                        i.putExtra(DocumentEditActivity.EXTRA_SEJOUR_ID, sejourId)
                        startActivity(i)
                    }
                }
                true
            }
            show()
        }
    }

    /**
     * Pile photos « maquette P5 » : jusqu'à 3 miniatures carrées de 22 dp
     * (coins arrondis 6 dp, CENTER_CROP) chevauchées de 8 dp — les 3
     * premières photos de l'étape — puis, si l'étape a plus de photos, un
     * cercle teal de 22 dp « +N » (N = photos au-delà de 3, chevauchement
     * de 6 dp). Pile GONE si l'étape n'a pas de photo ; le clic (posé par
     * l'appelant sur le conteneur) ouvre la galerie de l'étape.
     */
    private fun construirePilePhotos(conteneur: LinearLayout, photos: List<PhotoGalerie>) {
        conteneur.removeAllViews()
        if (photos.isEmpty()) {
            conteneur.visibility = View.GONE
            return
        }
        conteneur.visibility = View.VISIBLE
        val d = resources.displayMetrics.density
        val cote = (CarteEtapeUi.DP_VIGNETTE * d).toInt()
        val chevauchement = (CarteEtapeUi.DP_CHEVAUCHEMENT_VIGNETTE * d).toInt()
        val chevauchementCercle = (CarteEtapeUi.DP_CHEVAUCHEMENT_CERCLE * d).toInt()
        val rayon = CarteEtapeUi.DP_RAYON_VIGNETTE * d
        photos.take(CarteEtapeUi.NB_VIGNETTES_MAX).forEachIndexed { i, photo ->
            val vignette = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(cote, cote).apply {
                    // Chevauchement de 8 dp entre deux miniatures.
                    if (i > 0) marginStart = -chevauchement
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
                // Tag URI : évite d'afficher une photo périmée si la vue est
                // recyclée pendant le décodage asynchrone.
                tag = photo.uri
                // Coins arrondis 6 dp : le bitmap est découpé sur l'outline.
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, rayon)
                    }
                }
            }
            chargerVignette(vignette, photo.uri)
            conteneur.addView(vignette)
        }
        if (photos.size > CarteEtapeUi.NB_VIGNETTES_MAX) {
            val reste = photos.size - CarteEtapeUi.NB_VIGNETTES_MAX
            val cercle = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(cote, cote).apply {
                    marginStart = -chevauchementCercle
                }
                setBackgroundResource(R.drawable.bg_cercle_teal)
                setTextColor(Color.WHITE)
                textSize = 8.5f
                setTypeface(typeface, Typeface.BOLD)
                gravity = android.view.Gravity.CENTER
                text = "+$reste"
            }
            conteneur.addView(cercle)
        }
    }

    /**
     * Décode la vignette hors fil UI (util.Vignettes, partagé avec les
     * galeries) ; le tag URI évite d'afficher une photo périmée quand la vue
     * a été recyclée pour une autre étape (même motif que
     * [com.aurel.sejours.PhotosJourneeActivity]).
     */
    private fun chargerVignette(img: ImageView, uriStr: String) {
        img.setImageBitmap(null)
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                decoderVignette(contentResolver, uriStr)
            }
            if (bmp != null && img.tag == uriStr) img.setImageBitmap(bmp)
        }
    }

    /**
     * (Re)place les puces document et le lien selon la décision de
     * [CarteEtapeUi] : dans la ligne méta (puces dans le conteneur btnDoc,
     * lien juste après la pile photos) ou sur la ligne 2 sous la barre
     * d'action. Les vues sont re-parentées avec leurs clics (rien n'est
     * recréé) ; ligne2 reste GONE tant qu'elle est vide (pas de flicker).
     */
    private fun placerDocsEtLien(
        b: ItemEtapeBinding,
        puces: List<View>,
        enLigne2: Boolean
    ) {
        val gap = (CarteEtapeUi.DP_GAP * resources.displayMetrics.density).toInt()
        // Les puces du bind précédent sont retirées des deux côtés ; les
        // nouvelles sont posées là où la règle les place.
        b.btnDoc.removeAllViews()
        b.ligne2.removeAllViews()
        if (enLigne2) {
            puces.forEachIndexed { i, puce ->
                (puce.layoutParams as LinearLayout.LayoutParams).marginStart =
                    if (i == 0) 0 else gap
                b.ligne2.addView(puce)
            }
            if (b.btnLien.parent !== b.ligne2) {
                (b.btnLien.parent as? ViewGroup)?.removeView(b.btnLien)
                b.ligne2.addView(b.btnLien)
            }
            b.ligne2.visibility =
                if (puces.isEmpty() && b.btnLien.visibility != View.VISIBLE) View.GONE
                else View.VISIBLE
        } else {
            puces.forEachIndexed { i, puce ->
                (puce.layoutParams as LinearLayout.LayoutParams).marginStart =
                    if (i == 0) 0 else gap
                b.btnDoc.addView(puce)
            }
            // Le lien revient en méta, juste après la pile photos.
            if (b.btnLien.parent !== b.meta) {
                (b.btnLien.parent as? ViewGroup)?.removeView(b.btnLien)
                b.meta.addView(b.btnLien, b.meta.indexOfChild(b.btnPhotos) + 1)
            }
            b.ligne2.visibility = View.GONE
        }
        // Le conteneur btnDoc ne prend de la place que s'il a des puces.
        b.btnDoc.visibility = if (puces.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun estTrajet(e: Etape) =
        e.trajetJson != null || e.description.startsWith("≈")

    /** Carte trajet « maquette C3 » : en-tête heures + timeline horizontale
     *  (un nœud par leg : pastille colorée + mini-libellé, reliés par un trait). */
    private fun binderTrajet(b: ItemEtapeTrajetBinding, e: Etape, position: Int) {
        val ctx = b.root.context
        val d = ctx.resources.displayMetrics.density
        b.card.setCardBackgroundColor(couleurNormale)
        b.tvHeures.text = ""
        b.tvSub.text = e.description ?: ""
        b.timeline.removeAllViews()
        val j = try {
            JSONObject(e.trajetJson ?: "")
        } catch (ex: Exception) {
            null
        }
        if (j != null) {
            val dep = j.optString("depart", "")
            val arr = j.optString("arrivee", "")
            if (dep.isNotEmpty() && arr.isNotEmpty()) b.tvHeures.text = "$dep → $arr"
            val dmin = j.optInt("dureeMin", 0)
            val jl = j.optJSONArray("legs") ?: JSONArray()
            val pied = jl.length() > 0 && (0 until jl.length()).all {
                jl.optJSONObject(it)?.optString("mode", "").orEmpty().uppercase() == "WALK"
            }
            val extra: String? = if (pied) {
                var km = BilletViews.distancePied(j)
                if (km == null && e.lat != null && e.lon != null) {
                    var prev: Etape? = null
                    var k = position - 1
                    while (k >= 0) {
                        val x = etapes[k]
                        if (!estTrajet(x) && x.lat != null && x.lon != null) {
                            prev = x
                            break
                        }
                        k--
                    }
                    if (prev != null) {
                        km = haversineKm(prev.lat!!, prev.lon!!, e.lat!!, e.lon!!)
                    }
                }
                km?.let { libelleDistanceBrute(it) }
            } else {
                val tr = j.optInt("transfers", 0)
                if (tr == 0) "0 correspondance" else "$tr correspondances"
            }
            b.tvSub.text = "≈ $dmin min" + (extra?.let { " · $it" } ?: "")
            for (i in 0 until jl.length()) {
                val leg = jl.getJSONObject(i)
                val mode = leg.optString("mode", "")
                val ligne = leg.optString("ligne", "")
                val dleg = leg.optInt("dureeMin", 0)
                if (i > 0) {
                    // Trait horizontal reliant les nœuds (aligné sur le centre des pastilles).
                    val conn = View(ctx)
                    conn.setBackgroundColor(0xFFCFE8E5.toInt())
                    val lp = LinearLayout.LayoutParams(0, (2 * d).toInt(), 1f)
                    lp.topMargin = (3 * d).toInt()
                    lp.gravity = android.view.Gravity.TOP
                    conn.layoutParams = lp
                    b.timeline.addView(conn)
                }
                val node = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER_HORIZONTAL
                }
                // Largeur fixe : évite que le libellé soit mesuré à la largeur de la pastille.
                node.layoutParams = LinearLayout.LayoutParams(
                    (46 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT
                )
                val dot = View(ctx)
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(BilletViews.couleurMode(mode))
                    setSize((9 * d).toInt(), (9 * d).toInt())
                }
                dot.layoutParams = LinearLayout.LayoutParams((9 * d).toInt(), (9 * d).toInt())
                node.addView(dot)
                // Libellé : un seul TextView à dessin composé (icône du mode + durée),
                // pour un mesure fiable en largeur wrap.
                val lab = TextView(ctx).apply {
                    textSize = 9.5f
                    setSingleLine()
                    setTextColor(Color.parseColor("#8D6E63"))
                    text = "$dleg′"
                    val dr = androidx.core.content.ContextCompat.getDrawable(ctx, BilletViews.iconeMode(mode))
                    dr?.setTint(BilletViews.couleurMode(mode))
                    val s = (12 * d).toInt()
                    dr?.setBounds(0, 0, s, s)
                    setCompoundDrawables(dr, null, null, null)
                    compoundDrawablePadding = (3 * d).toInt()
                }
                node.addView(lab)
                b.timeline.addView(node)
            }
        }
        b.root.setOnClickListener { ouvrirDetail(e) }
    }

    /** Ouvre Google Maps centré sur la journée : le centre est la moyenne
     *  des étapes. Format d'URL classique (?q=), compris par toutes les
     *  versions de l'app Maps. (Google Maps n'affiche plusieurs épingles
     *  que via le mode « trajet ».) */
    private fun ouvrirGoogleMaps() {
        val pts = ArrayList<Pair<Double, Double>>()
        for (e in etapes) {
            if (estTrajet(e)) continue
            val la = e.lat ?: continue
            val lo = e.lon ?: continue
            pts.add(la to lo)
        }
        if (pts.isEmpty()) {
            toast("Aucune étape avec une position dans cette journée")
            return
        }
        val clat = pts.map { it.first }.average()
        val clon = pts.map { it.second }.average()
        val uri = android.net.Uri.parse(
            "https://www.google.com/maps?q=$clat,$clon"
        )
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (ex: Exception) {
            toast("Google Maps introuvable sur cet appareil")
        }
    }

    private fun ouvrirDetail(e: Etape) {
        if (estTrajet(e)) {
            val i = Intent(this, TrajetDetailActivity::class.java)
            i.putExtra(TrajetDetailActivity.EXTRA_ETAPE_ID, e.id)
            i.putExtra(TrajetDetailActivity.EXTRA_JOURNEE_ID, journeeId)
            i.putExtra(TrajetDetailActivity.EXTRA_SEJOUR_ID, sejourId)
            startActivity(i)
        } else {
            val i = Intent(this, EtapeEditActivity::class.java)
            i.putExtra(EtapeEditActivity.EXTRA_ETAPE_ID, e.id)
            i.putExtra(EtapeEditActivity.EXTRA_JOURNEE_ID, journeeId)
            i.putExtra(EtapeEditActivity.EXTRA_SEJOUR_ID, sejourId)
            startActivity(i)
        }
    }
}