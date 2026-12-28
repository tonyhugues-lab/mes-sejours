package com.aurel.sejours

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.Etape
import com.aurel.sejours.data.Journee
import com.aurel.sejours.databinding.ActivityJourneeBinding
import com.aurel.sejours.databinding.DialogTrajetBinding
import com.aurel.sejours.databinding.ItemEtapeBinding
import com.aurel.sejours.databinding.ItemEtapeTrajetBinding
import com.aurel.sejours.util.Dates
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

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
    private val markers = ArrayList<Marker>()

    // Marqueur d'une étape (par id) + son numéro, pour le mettre en avant au clic.
    private val markerParEtapeId = HashMap<Long, Marker>()
    private val numeroParMarker = HashMap<Marker, Int>()
    private var marqueurMisEnAvant: Marker? = null
    private var cadreFait = false // cadrage auto effectué sur cet écran
    private val traces = ArrayList<Polyline>()
    private val tracesSauv = ArrayList<TraceSauve>()

    // Photos de la galerie correspondant aux étapes de la journée (jamais exportées).
    private var photosJour: List<PhotoGalerie> = emptyList()
    private val demandePermPhotos = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { accorde ->
        if (accorde && Build.VERSION.SDK_INT >= 29 && !Galerie.locationAccordee(this)) {
            demandePermLocation.launch(Galerie.PERM_LOCATION)
        } else if (accorde) {
            chargerPhotos()
        }
    }

    // Android 10+ redige le GPS EXIF des photos sans ACCESS_MEDIA_LOCATION.
    private val demandePermLocation = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { accorde ->
        if (accorde) chargerPhotos()
    }

    // Retour depuis « Nouvelle étape » : la carte recadre pour inclure le
    // point ajouté (au retour d'une modification, le zoom est conservé).
    private val ajoutEtape = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK &&
            res.data?.getBooleanExtra(EtapeEditActivity.EXTRA_AJOUT, false) == true
        ) {
            cadreFait = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityJourneeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = Db(this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }

        journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1)
        sejourId = intent.getLongExtra(EXTRA_SEJOUR_ID, -1)

        adapter = EtapeAdapter()
        binding.rvEtapes.layoutManager = LinearLayoutManager(this)
        binding.rvEtapes.adapter = adapter
        if (!Galerie.permissionAccordee(this)) demandePermPhotos.launch(Galerie.permission(this))
        else if (Build.VERSION.SDK_INT >= 29 && !Galerie.locationAccordee(this)) {
            demandePermLocation.launch(Galerie.PERM_LOCATION)
        }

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
        binding.map.setMultiTouchControls(true)
        binding.map.setBuiltInZoomControls(false) // boutons +/- personnalisés ci-dessous
        val sejour = db.sejour(sejourId)
        if (sejour?.lat != null && sejour.lon != null) {
            binding.map.controller.setCenter(GeoPoint(sejour.lat, sejour.lon))
            binding.map.controller.setZoom(sejour.zoom ?: 6.0)
        } else {
            binding.map.controller.setZoom(6.0)
            binding.map.controller.setCenter(GeoPoint(46.6, 2.4))
        }

        // Boutons zoom en bas à droite de la carte.
        binding.btnZoomIn.setOnClickListener { binding.map.controller.zoomIn() }
        binding.btnPleinEcran.setOnClickListener { basculerPleinEcran() }
        binding.btnZoomOut.setOnClickListener { binding.map.controller.zoomOut() }

        // Le FAB déplie la liste des actions : nouvelle étape / Google Maps.
        binding.fab.setOnClickListener {
            binding.fabMenu.visibility =
                if (binding.fabMenu.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        binding.fabPlus.setOnClickListener {
            binding.fabMenu.visibility = View.GONE
            val i = Intent(this, EtapeEditActivity::class.java)
            i.putExtra(EtapeEditActivity.EXTRA_JOURNEE_ID, journeeId)
            i.putExtra(EtapeEditActivity.EXTRA_SEJOUR_ID, sejourId)
            ajoutEtape.launch(i)
        }
        binding.btnGoogleMap.setOnClickListener {
            binding.fabMenu.visibility = View.GONE
            ouvrirGoogleMaps()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_journee, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_trajets -> {
                ouvrirTrajets()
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
        photosJour = Galerie.photosDuJour(this, journee.date)
    }

    private fun refresh() {
        majCouverture()
        val j = db.journee(journeeId)
        if (j == null) {
            finish()
            return
        }
        journee = j
        chargerTrace(j.traceJson)
        chargerPhotos()
        supportActionBar?.title = journee.nom?.let { "$it — ${Dates.longFr(j.date)}" }
            ?: "Journée du ${Dates.longFr(j.date)}"

        etapes.clear()
        etapes.addAll(db.etapes(journeeId))
        purgerTracesOrphelines()
        adapter.notifyDataSetChanged()
        binding.emptyEtapes.visibility = if (etapes.isEmpty()) View.VISIBLE else View.GONE
        majMarqueurs()
    }

    private fun majCouverture() {
        couvertureOuverte = true
        binding.imgCouverture.layoutParams.height =
            (resources.displayMetrics.density * 180f).toInt()
        val j = db.journee(journeeId)
        val f = j?.couverture?.let { java.io.File(it) }
        couverturePresente = f != null && f.exists()
        if (f != null && f.exists()) {
            binding.imgCouverture.setImageBitmap(
                android.graphics.BitmapFactory.decodeFile(f.absolutePath))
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

    private fun majMarqueurs() {
        markers.forEach { binding.map.overlays.remove(it) }
        markers.clear()
        markerParEtapeId.clear()
        numeroParMarker.clear()
        marqueurMisEnAvant = null
        val points = ArrayList<GeoPoint>()
        val avecCoord = ArrayList<Pair<Int, Etape>>()
        for ((i, e) in etapes.withIndex())
            if (e.lat != null && e.lon != null) avecCoord.add(i to e)
        var numero = 0
        for ((_, e) in avecCoord) {
            val m = Marker(binding.map)
            m.position = GeoPoint(e.lat!!, e.lon!!)
            if (estTrajet(e)) {
                // Un trajet enregistré n'est pas une étape : pastille transport.
                m.setIcon(iconeEmoji("🚆"))
            } else {
                numero++
                m.setIcon(iconeNumero(numero))
                numeroParMarker[m] = numero
            }
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            m.title = e.lieu?.ifEmpty { null } ?: e.description.ifEmpty { null } ?: "Étape"
            m.snippet = e.heure
            markers.add(m)
            markerParEtapeId[e.id] = m
            points.add(GeoPoint(e.lat!!, e.lon!!))
        }
        // Les hôtels du séjour (avec position) apparaissent avec une icône hôtel,
        // seulement si la journée tombe dans leur période de séjour.
        for (d in db.documents(sejourId)) {
            if (d.type == com.aurel.sejours.data.DocumentType.HOTEL &&
                d.lat != null && d.lon != null &&
                (d.date == null || d.date <= journee.date) &&
                (d.dateFin == null || journee.date <= d.dateFin)
            ) {
                val hp = GeoPoint(d.lat, d.lon)
                val m = Marker(binding.map)
                m.position = hp
                m.setIcon(iconeHotel())
                m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                m.title = d.nom
                m.snippet = "Hôtel" + (d.date?.let { " · ${Dates.court(d.date)}" } ?: "")
                markers.add(m)
                points.add(hp)
            }
        }
        val depLat = journee.departLat
        val depLon = journee.departLon
        if (depLat != null && depLon != null) {
            val dp = GeoPoint(depLat, depLon)
            val m = Marker(binding.map)
            m.position = dp
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            m.title = "Départ : ${journee.departNom ?: ""}"
            m.snippet = "Point de départ"
            markers.add(m)
            points.add(dp)
        }
        val arrLat = journee.arriveeLat
        val arrLon = journee.arriveeLon
        if (arrLat != null && arrLon != null) {
            val ap = GeoPoint(arrLat, arrLon)
            val m = Marker(binding.map)
            m.position = ap
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            m.title = "Arrivée : ${journee.arriveeNom ?: ""}"
            m.snippet = "Point d'arrivée"
            markers.add(m)
            points.add(ap)
        }
        // Tous les trajets sauvegardés (entre étapes, hôtel↔étape, etc.)
        // sont tracés avec leur géométrie réelle ; sans trajet défini, aucun trait.
        traces.forEach { binding.map.overlays.remove(it) }
        traces.clear()
        for (t in tracesSauv) {
            if (t.pts.size < 2) continue
            val pl = Polyline(binding.map)
            pl.setPoints(t.pts.map { GeoPoint(it[0], it[1]) })
            pl.color = Color.parseColor("#1976D2")
            pl.width = 8f
            binding.map.overlays.add(pl)
            traces.add(pl)
        }
        // Les marqueurs sont ajoutés après la ligne : ils restent au-dessus.
        markers.forEach { binding.map.overlays.add(it) }
        // Premier affichage (ouverture / changement de journée) : la carte cadre
        // tous les points. Au retour depuis un détail, le zoom de l'utilisateur
        // est conservé.
        if (!cadreFait && points.isNotEmpty()) {
            cadreFait = true
            // Attends la mise en page de la carte (sinon zoom calculé sur
            // une taille 0).
            binding.map.post { cadrerCarte(points) }
        }
    }

    /** Zoome au minimum pour que tous les points tiennent sur la carte (marge incluse). */
    private fun cadrerCarte(points: List<GeoPoint>) {
        val lats = points.map { it.latitude }
        val lons = points.map { it.longitude }
        val minLat = lats.min()
        val maxLat = lats.max()
        val minLon = lons.min()
        val maxLon = lons.max()
        val centre = GeoPoint((minLat + maxLat) / 2, (minLon + maxLon) / 2)
        if (maxLat - minLat < 0.0005 && maxLon - minLon < 0.0005) {
            // Un seul point : zoom quartier.
            binding.map.controller.setCenter(centre)
            binding.map.controller.setZoom(15.0)
            return
        }
        val padLat = (maxLat - minLat) * 0.35 + 0.004
        val padLon = (maxLon - minLon) * 0.35 + 0.004
        binding.map.zoomToBoundingBox(
            org.osmdroid.util.BoundingBox(
                (maxLat + padLat).coerceAtMost(90.0),
                (maxLon + padLon).coerceAtMost(180.0),
                (minLat - padLat).coerceAtLeast(-90.0),
                (minLon - padLon).coerceAtLeast(-180.0)
            ),
            true
        )
    }

    /** Au clic sur une étape : son marqueur passe au premier plan (au-dessus des
     *  autres) et son numéro s'agrandit pour le repérer. */
    private fun mettreEnAvant(e: Etape) {
        val m = markerParEtapeId[e.id] ?: return
        // Rend l'icône normale au marqueur mis en avant précédemment.
        val ancien = marqueurMisEnAvant
        if (ancien != null && ancien !== m) {
            numeroParMarker[ancien]?.let { ancien.setIcon(iconeNumero(it)) }
        }
        // Dessiné en dernier : il passe au-dessus des autres marqueurs.
        binding.map.overlays.remove(m)
        binding.map.overlays.add(m)
        val num = numeroParMarker[m]
        if (num != null) {
            m.setIcon(iconeNumero(num, grosse = true))
            marqueurMisEnAvant = m
        } else {
            marqueurMisEnAvant = null
        }
    }

    /** Icône ronde teal avec un numéro blanc : marqueur d'étape numéroté. */
    private fun iconeNumero(n: Int, grosse: Boolean = false): Drawable {
        val d = resources.displayMetrics.density
        val size = ((if (grosse) 46 else 34) * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        c.drawCircle(size / 2f, size / 2f, size / 2f - d, p)
        p.color = Color.parseColor("#00796B")
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2 * d
        c.drawCircle(size / 2f, size / 2f, size / 2f - 2 * d, p)
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#00796B")
        p.textAlign = Paint.Align.CENTER
        p.textSize = (if (grosse) 20 else 15) * d
        p.typeface = Typeface.DEFAULT_BOLD
        val ty = size / 2f - (p.descent() + p.ascent()) / 2
        c.drawText(n.toString(), size / 2f, ty, p)
        return BitmapDrawable(resources, bmp)
    }

    /** Icône ronde avec un emoji centré : marqueur hôtel, transport… */
    private fun iconeEmoji(emoji: String): Drawable {
        val d = resources.displayMetrics.density
        val size = (34 * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        c.drawCircle(size / 2f, size / 2f, size / 2f - d, p)
        p.color = Color.parseColor("#00796B")
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2 * d
        c.drawCircle(size / 2f, size / 2f, size / 2f - 2 * d, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.textSize = 17 * d
        val ty = size / 2f - (p.descent() + p.ascent()) / 2
        c.drawText(emoji, size / 2f, ty, p)
        return BitmapDrawable(resources, bmp)
    }

    /** Icône ronde avec l'emoji hôtel : marqueur d'hôtel. */
    private fun iconeHotel(): Drawable = iconeEmoji("🏨")

    /** Un trajet sauvegardé : identifiant, extrémités, géométrie complète. */
    private class TraceSauve(val id: Long, val de: DoubleArray, val arr: DoubleArray, val pts: List<DoubleArray>)

    /** Charge la liste des trajets sauvegardés (format tableau, ou ancien objet unique). */
    private fun chargerTrace(json: String?) {
        tracesSauv.clear()
        if (json == null) return
        fun pt(a: org.json.JSONArray) = doubleArrayOf(a.getDouble(0), a.getDouble(1))
        fun pts(j: org.json.JSONObject): List<DoubleArray> {
            val jp = j.getJSONArray("pts")
            val out = ArrayList<DoubleArray>()
            for (i in 0 until jp.length()) out.add(pt(jp.getJSONArray(i)))
            return out
        }
        try {
            if (json.trim().startsWith("[")) {
                val ja = org.json.JSONArray(json)
                for (i in 0 until ja.length()) {
                    val jo = ja.getJSONObject(i)
                    tracesSauv.add(
                        TraceSauve(
                            jo.optLong("id", (i + 1).toLong()),
                            pt(jo.getJSONArray("de")), pt(jo.getJSONArray("arr")), pts(jo)
                        )
                    )
                }
            } else {
                val jo = org.json.JSONObject(json)
                tracesSauv.add(
                    TraceSauve(1L, pt(jo.getJSONArray("de")), pt(jo.getJSONArray("arr")), pts(jo))
                )
            }
        } catch (ex: Exception) {
            DebugLog.e("CARTE", "trace illisible", ex)
        }
    }

    /**
     * Supprime les traces orphelines : aucun trajet de la journée ne les
     * référence (par id ou par extrémité). Couvre les annulations de la
     * fenêtre de sélection et les anciens trajets sans traceId.
     */
    private fun purgerTracesOrphelines() {
        if (tracesSauv.isEmpty()) return
        fun egale(t: DoubleArray, lat: Double, lon: Double) =
            Math.abs(t[0] - lat) < 0.0005 && Math.abs(t[1] - lon) < 0.0005
        data class Ref(val id: Long, val de: DoubleArray?, val arr: DoubleArray?)
        val refs = try {
            etapes.filter { estTrajet(it) }.map { e ->
                var id = -1L
                var de: DoubleArray? = null
                var arr: DoubleArray? = null
                val jo = org.json.JSONObject(e.trajetJson ?: "{}")
                id = jo.optLong("traceId", -1L)
                fun pt(k: String): DoubleArray? =
                    if (jo.has(k)) {
                        val a = jo.getJSONArray(k)
                        doubleArrayOf(a.getDouble(0), a.getDouble(1))
                    } else null
                de = pt("de"); arr = pt("arr")
                if (arr == null && e.lat != null && e.lon != null) {
                    arr = doubleArrayOf(e.lat, e.lon)
                }
                Ref(id, de, arr)
            }
        } catch (ex: Exception) {
            // trajet_json illisible : on garde toutes les traces par prudence
            DebugLog.e("CARTE", "purge orphelines abandonnée", ex)
            return
        }
        val avant = tracesSauv.size
        tracesSauv.removeAll { t ->
            refs.none { r ->
                (r.id > 0 && r.id == t.id) ||
                    (r.arr != null && (egale(r.arr, t.de[0], t.de[1]) || egale(r.arr, t.arr[0], t.arr[1]))) ||
                    (r.de != null && (egale(r.de, t.de[0], t.de[1]) || egale(r.de, t.arr[0], t.arr[1])))
            }
        }
        if (tracesSauv.size != avant) {
            val n = avant - tracesSauv.size
            DebugLog.i("CARTE", if (n == 1) "1 trace orpheline purgée" else "$n traces orphelines purgées")
            sauvegarderTraces()
        }
    }

    private fun sauvegarderTraces() {
        val ja = org.json.JSONArray()
        for (t in tracesSauv) {
            val jo = org.json.JSONObject()
            jo.put("id", t.id)
            jo.put("de", org.json.JSONArray().put(t.de[0]).put(t.de[1]))
            jo.put("arr", org.json.JSONArray().put(t.arr[0]).put(t.arr[1]))
            val jp = org.json.JSONArray()
            for (p in t.pts) jp.put(org.json.JSONArray().put(p[0]).put(p[1]))
            jo.put("pts", jp)
            ja.put(jo)
        }
        try {
            db.setTrace(journeeId, ja.toString())
        } catch (ex: Exception) {
            DebugLog.e("CARTE", "sauvegarde trace impossible", ex)
        }
    }

    private fun ouvrirTrajets() {
        val pts = ArrayList<Trajets.PointJournee>()
        val sources = ArrayList<Any?>() // étape ou document à l'origine de chaque point
        val docs = db.documents(sejourId)
        // L'hôtel apparaît en premier dans la liste des points.
        for (d in docs) {
            if (d.type == com.aurel.sejours.data.DocumentType.HOTEL &&
                d.lat != null && d.lon != null
            ) {
                pts.add(Trajets.PointJournee("${d.type.emoji} ${d.nom}", d.lat, d.lon))
                sources.add(d)
            }
        }
        // Seulement les étapes (les trajets enregistrés ne sont pas des points).
        // Numérotation des étapes comme la carte : les trajets ne comptent pas.
        var nEtape = 0
        for (e in etapes) {
            if (estTrajet(e)) continue
            if (e.lat != null && e.lon != null) {
                nEtape++
                val base = e.lieu?.ifEmpty { null }
                    ?: e.description.ifEmpty { null }
                    ?: "Étape"
                pts.add(Trajets.PointJournee("$nEtape. $base", e.lat, e.lon))
                sources.add(e)
            }
        }
        val sansPos = docs.filter { it.lat == null || it.lon == null }
        if (sansPos.isNotEmpty()) {
            toast("Sans position, donc non utilisables comme points de trajet : " +
                sansPos.joinToString(", ") { it.nom } +
                " (ouvrez le document pour définir sa position)")
        }
        if (pts.size < 2) {
            toast("Ajoutez au moins deux points avec une position dans cette journée")
            return
        }
        val labels = pts.map { it.label }.toTypedArray()
        val b = DialogTrajetBinding.inflate(layoutInflater)
        val adapt = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        b.actFrom.setAdapter(adapt)
        b.actFrom.setText(labels[0], false)
        // Par défaut, arrivée = l'étape 1 (première étape avec position).
        val etape1 = etapes.firstOrNull { e -> !estTrajet(e) && e.lat != null && e.lon != null }
        var ti = labels.size - 1
        var trouve = false
        if (etape1 != null) {
            for (i in 1 until pts.size) {
                if (Math.abs(pts[i].lat - etape1.lat!!) < 0.0005 &&
                    Math.abs(pts[i].lon - etape1.lon!!) < 0.0005
                ) { ti = i; trouve = true; break }
            }
        }
        if (!trouve) {
            for (i in labels.indices.reversed()) {
                if (pts[i].lat != pts[0].lat || pts[i].lon != pts[0].lon) {
                    ti = i
                    break
                }
            }
        }
        b.actTo.setAdapter(adapt)
        b.actTo.setText(labels[ti], false)

        // Heure de départ : heure de FIN du point de départ ; s'il n'en a pas
        // (hôtel par exemple), heure du point d'arrivée moins 45 minutes.
        // Recalculée à chaque changement de point, initialisée à l'ouverture.
        fun heureFinPoint(i: Int): String? = when (val s = sources.getOrNull(i)) {
            is com.aurel.sejours.data.Etape -> s.heureFin
            is com.aurel.sejours.data.DocumentItem -> s.heureFin
            else -> null
        }
        fun heurePoint(i: Int): String? = when (val s = sources.getOrNull(i)) {
            is com.aurel.sejours.data.Etape -> s.heure
            is com.aurel.sejours.data.DocumentItem -> s.heure
            else -> null
        }
        fun moins45(hhmm: String): String? {
            val h = hhmm.substringBefore(":").toIntOrNull() ?: return null
            val m = hhmm.substringAfter(":", "").toIntOrNull() ?: return null
            val t = (((h * 60 + m - 45) % 1440) + 1440) % 1440
            return String.format(java.util.Locale.ROOT, "%02d:%02d", t / 60, t % 60)
        }
        // Étape correspondant à un point donné (pour les heures liées au calcul).
        fun proche(lat: Double, lon: Double): Etape? = sources.filterIsInstance<Etape>().firstOrNull { e ->
            e.lat != null && e.lon != null &&
                Math.hypot(e.lat - lat, e.lon - lon) < 0.0005
        }
        var heureDep: String? = null
        var heureDepManuelle = false // posée par le sélecteur d'heure
        fun idxFrom() = Math.max(0, labels.indexOf(b.actFrom.text.toString()))
        fun idxTo() = Math.max(0, labels.indexOf(b.actTo.text.toString()))
        fun majHeureDep() {
            b.btnHeureDep.text = if (heureDep == null)
                "Heure de départ (facultatif)"
            else "Heure de départ : $heureDep"
        }
        fun calculeHeureDep() {
            val hf = heureFinPoint(idxFrom())
            heureDep = if (hf != null) hf else heurePoint(idxTo())?.let { moins45(it) }
            majHeureDep()
        }
        calculeHeureDep()
        b.actFrom.setOnItemClickListener { _, _, _, _ -> calculeHeureDep() }
        b.actTo.setOnItemClickListener { _, _, _, _ -> calculeHeureDep() }
        b.actFrom.setOnClickListener { b.actFrom.showDropDown() }
        b.actTo.setOnClickListener { b.actTo.showDropDown() }

        b.btnHeureDep.setOnClickListener {
            val base = (heureDep ?: Trajets.heureMaintenant())
            val h = base.substringBefore(":").toIntOrNull() ?: 9
            val m = base.substringAfter(":", "").toIntOrNull() ?: 0
            val picker = com.google.android.material.timepicker.MaterialTimePicker.Builder()
                .setHour(h.coerceIn(0, 23)).setMinute(m)
                .setTimeFormat(if (android.text.format.DateFormat.is24HourFormat(this))
                    com.google.android.material.timepicker.TimeFormat.CLOCK_24H
                else com.google.android.material.timepicker.TimeFormat.CLOCK_12H)
                .build()
            picker.addOnPositiveButtonClickListener {
                heureDep = String.format(java.util.Locale.ROOT, "%02d:%02d", picker.hour, picker.minute)
                heureDepManuelle = true
                majHeureDep()
            }
            picker.show(supportFragmentManager, "heureDep")
        }

        b.btnCalculer.setOnClickListener {
            val fi = Math.max(0, labels.indexOf(b.actFrom.text.toString()))
            val ti2 = Math.max(0, labels.indexOf(b.actTo.text.toString()))
            if (fi == ti2) {
                b.tvResult.text = "Choisissez deux points différents."
                return@setOnClickListener
            }
            val p1 = pts[fi]
            val p2 = pts[ti2]
            b.tvResult.text = "Calcul en cours…"
            if (b.rbPied.isChecked) {
                Trajets.pied(p1.lat, p1.lon, p2.lat, p2.lon) { r ->
                    runOnUiThread { b.tvResult.text = r }
                }
                Trajets.piedGeo(p1.lat, p1.lon, p2.lat, p2.lon) { geo, min ->
                    runOnUiThread {
                        if (geo.size >= 2) {
                            // Le trajet à pied passe par la fenêtre de sélection
                            // (« Choisir ce trajet ») comme bus/train.
                            // La trace n'est mémorisée qu'au CHOIX de l'itinéraire.
                            val debut = heureDep ?: Trajets.heureMaintenant()
                            val j = Trajets.jsonPied(
                                journee.date, debut, if (min > 0) min else 1,
                                labels.getOrNull(fi) ?: "Départ", labels.getOrNull(ti2) ?: "Arrivée",
                                geo
                            )
                            val fPied = java.io.File(filesDir, "trajet_pied.json")
                            fPied.writeText(j)
                            val i = Intent(this, TrajetPickerActivity::class.java)
                            i.putExtra(TrajetPickerActivity.EXTRA_RAW_FILE, fPied.absolutePath)
                            i.putExtra(TrajetPickerActivity.EXTRA_JOURNEE_ID, journeeId)
                            i.putExtra(TrajetPickerActivity.EXTRA_TO_LAT, p2.lat)
                            i.putExtra(TrajetPickerActivity.EXTRA_TO_LON, p2.lon)
                            i.putExtra(TrajetPickerActivity.EXTRA_FROM_LAT, p1.lat)
                            i.putExtra(TrajetPickerActivity.EXTRA_FROM_LON, p1.lon)
                            i.putExtra(TrajetPickerActivity.EXTRA_FROM_HEURE, heureDep)
                            startActivity(i)
                        }
                    }
                }
            } else {
                val etapeFrom = proche(p1.lat, p1.lon)
                val etapeTo = proche(p2.lat, p2.lon)
                // Le trajet peut débuter quand la dernière étape se termine ;
                // l'utilisateur peut imposer une heure de départ.
                val departSouhaitee = heureDep ?: (etapeFrom?.heureFin ?: etapeFrom?.heure)
                val arriveeSouhaitee = if (heureDepManuelle) null else etapeTo?.heure
                DebugLog.i("TRAJETS", "étapes liées : from=${etapeFrom?.heure}→${etapeFrom?.heureFin} " +
                    "to=${etapeTo?.heure} · depart=$departSouhaitee arrivee=$arriveeSouhaitee")
                Trajets.planTransports(p1.lat, p1.lon, p2.lat, p2.lon, journee.date,
                    departSouhaitee, arriveeSouhaitee) { raw, fallback ->
                    runOnUiThread {
                        if (raw == null) {
                            b.tvResult.text = fallback ?: "Aucun itinéraire trouvé."
                        } else {
                            DebugLog.i("TRAJETS", "ouverture fenêtre itinéraires")
                            b.tvResult.text = "Itinéraires ouverts dans la fenêtre dédiée."
                            val i = Intent(this, TrajetPickerActivity::class.java)
                            // Le JSON brut MOTIS peut être très volumineux : on le passe
                            // par fichier (un Intent trop gros fait planer l'app).
                            val fRaw = java.io.File(filesDir, "trajet_raw.json")
                            fRaw.writeText(raw)
                            i.putExtra(TrajetPickerActivity.EXTRA_RAW_FILE, fRaw.absolutePath)
                            i.putExtra(TrajetPickerActivity.EXTRA_JOURNEE_ID, journeeId)
                            i.putExtra(TrajetPickerActivity.EXTRA_TO_LAT, p2.lat)
                            i.putExtra(TrajetPickerActivity.EXTRA_TO_LON, p2.lon)
                            i.putExtra(TrajetPickerActivity.EXTRA_FROM_LAT, p1.lat)
                            i.putExtra(TrajetPickerActivity.EXTRA_FROM_LON, p1.lon)
                            i.putExtra(TrajetPickerActivity.EXTRA_FROM_HEURE, departSouhaitee)
                            startActivity(i)
                        }
                    }
                }
            }
        }
        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle("Trajet entre deux points")
            .setView(b.root)
            .setPositiveButton("Fermer", null)
            .show()
        // Rafraîchit la journée quelle que soit la façon de fermer (Fermer ou retour).
        dlg.setOnDismissListener { refresh() }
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
                binderTrajet(holder.b, e)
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
            b.tvDescription.text = e.description
            b.tvDescription.visibility = if (e.description.isEmpty()) View.GONE else View.VISIBLE
            val trajet = estTrajet(e)
            b.card.setCardBackgroundColor(if (trajet) couleurTrajet else couleurNormale)
            val aDoc = e.documentId != null && e.documentNom != null
            b.btnDoc.visibility = if (aDoc) View.VISIBLE else View.GONE
            b.btnDoc.text = "📄 ${e.documentNom}"
            b.btnDoc.setOnClickListener { anchor ->
                androidx.appcompat.widget.PopupMenu(this@JourneeActivity, anchor).apply {
                    menu.add(0, 1, 0, "Voir")
                    menu.add(0, 2, 1, "Modifier")
                    setOnMenuItemClickListener { item ->
                        when (item.itemId) {
                            1 -> voirDocument(e.documentId!!)
                            2 -> {
                                val i = Intent(
                                    this@JourneeActivity, DocumentEditActivity::class.java
                                )
                                i.putExtra(DocumentEditActivity.EXTRA_DOC_ID, e.documentId)
                                i.putExtra(DocumentEditActivity.EXTRA_SEJOUR_ID, sejourId)
                                startActivity(i)
                            }
                        }
                        true
                    }
                    show()
                }
            }
            // Nombre de photos de la galerie correspondant à l'étape (jour + GPS).
            val photos = Galerie.photosEtape(photosJour, e.lat, e.lon)
            b.btnPhotos.visibility = if (photos.isEmpty()) View.GONE else View.VISIBLE
            b.btnPhotos.text = "📷 ${photos.size} " + if (photos.size > 1) "photos" else "photo"
            b.btnPhotos.setOnClickListener {
                val i = Intent(this@JourneeActivity, PhotosEtapeActivity::class.java)
                i.putExtra(PhotosEtapeActivity.EXTRA_ETAPE_ID, e.id)
                startActivity(i)
            }
            // Un clic sur l'étape centre la carte sur ce point (déplacement immédiat).
            // Un double-clic zoome en plus au niveau 16.
            b.root.setOnClickListener {
                if (e.lat != null && e.lon != null) {
                    mettreEnAvant(e)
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
        }
    }

    private fun estTrajet(e: Etape) =
        e.trajetJson != null || e.description.startsWith("≈")

    /** Carte trajet « maquette C3 » : en-tête heures + timeline horizontale
     *  (un nœud par leg : pastille colorée + mini-libellé, reliés par un trait). */
    private fun binderTrajet(b: ItemEtapeTrajetBinding, e: Etape) {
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
            val tr = j.optInt("transfers", 0)
            val corr = if (tr == 0) "0 correspondance" else "$tr correspondances"
            b.tvSub.text = "≈ $dmin min · $corr"
            val jl = j.optJSONArray("legs") ?: JSONArray()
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