package com.aurel.sejours

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.DocumentItem
import com.aurel.sejours.data.Etape
import com.aurel.sejours.databinding.ActivityEtapeEditBinding
import com.aurel.sejours.util.PoiInfos
import com.aurel.sejours.util.distanceMarcheEntre
import com.aurel.sejours.util.libelleDistanceAvecAlerte
import com.aurel.sejours.util.marcheImpossible
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import org.json.JSONArray
import java.util.Locale

class EtapeEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_JOURNEE_ID = "journee_id"
        const val EXTRA_SEJOUR_ID = "sejour_id"
        const val EXTRA_ETAPE_ID = "etape_id"
        const val EXTRA_AJOUT = "ajout"
    }

    private lateinit var db: Db
    private lateinit var binding: ActivityEtapeEditBinding
    private var journeeId: Long = -1
    private var sejourId: Long = -1
    private var etapeId: Long = -1
    private var heure: String? = null
    private var heureFin: String? = null
    private var rang: Double? = null
    private var ordre: Double? = null
    private var lat: Double? = null
    private var lon: Double? = null
    // Position d'origine de l'étape (mode modification) : détecte un
    // déplacement pour effacer la trame OSRM mémorisée (paire périmée).
    private var latOriginale: Double? = null
    private var lonOriginale: Double? = null
    private var documentId: Long? = null
    private var marqueurPos: Marker? = null
    private var poiLat: Double? = null
    private var poiLon: Double? = null
    private val docs = ArrayList<DocumentItem>()
    private val libellesDoc = ArrayList<String>()

    private val pickMap = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            lat = res.data?.getDoubleExtra("lat", 0.0)
            lon = res.data?.getDoubleExtra("lon", 0.0)
            res.data?.getStringExtra("nom")?.let { nom ->
                if (nom.isNotEmpty()) binding.etLieu.setText(nom)
            }
            majPosition()
        }
    }

    private val nouveauDoc = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val id = res.data?.getLongExtra(DocumentEditActivity.EXTRA_DOC_ID_RESULT, -1) ?: -1
            if (id > 0) {
                chargerDocs()
                documentId = id
                majDoc()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEtapeEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = Db.of(this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }

        journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1)
        sejourId = intent.getLongExtra(EXTRA_SEJOUR_ID, -1)
        etapeId = intent.getLongExtra(EXTRA_ETAPE_ID, -1)

        if (etapeId > 0) {
            supportActionBar?.title = "Modifier l'étape"
            db.etape(etapeId)?.let { e ->
                heure = e.heure
                heureFin = e.heureFin
                rang = e.rang
                ordre = e.ordre
                binding.etLieu.setText(e.lieu)
                binding.etDescription.setText(e.description)
                binding.etLien.setText(e.lien ?: "")
                lat = e.lat
                lon = e.lon
                latOriginale = e.lat
                lonOriginale = e.lon
                documentId = e.documentId
            }
        } else {
            supportActionBar?.title = "Nouvelle étape"
        }

        chargerDocs()
        majDoc()
        majHeure()
        majHeureFin()
        OfflineCarte.brancher(this, binding.map)
        binding.map.setBuiltInZoomControls(false)
        binding.map.setMultiTouchControls(true)
        binding.map.setOnTouchListener { v, _ ->
            (v.parent as? ViewGroup)?.requestDisallowInterceptTouchEvent(true)
            false
        }
        majPosition()

        binding.btnHeure.setOnClickListener { choisirHeure() }
        binding.btnHeureFin.setOnClickListener { choisirHeureFin() }
        binding.btnPickMap.setOnClickListener { choisirSurCarte() }
        binding.btnClearPos.setOnClickListener {
            lat = null
            lon = null
            majPosition()
        }
        binding.btnNewDoc.setOnClickListener {
            val i = Intent(this, DocumentEditActivity::class.java)
            i.putExtra(DocumentEditActivity.EXTRA_SEJOUR_ID, sejourId)
            nouveauDoc.launch(i)
        }
        binding.btnEnregistrer.setOnClickListener { enregistrer() }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_form, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_supprimer)?.isVisible = etapeId > 0
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_supprimer && etapeId > 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Supprimer cette étape ?")
                .setPositiveButton("Supprimer") { _, _ ->
                    db.deleteEtape(etapeId)
                    finish()
                }
                .setNegativeButton("Annuler", null)
                .show()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun chargerDocs() {
        docs.clear()
        docs.addAll(db.documents(sejourId))
        libellesDoc.clear()
        libellesDoc.add("Aucun document")
        for (d in docs) {
            libellesDoc.add("${d.type.emoji} ${d.nom} (${d.type.label})")
        }
        binding.actDoc.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, libellesDoc))
        binding.actDoc.setOnItemClickListener { _, _, position, _ ->
            documentId = if (position == 0) null else docs[position - 1].id
        }
        binding.actDoc.setOnClickListener { binding.actDoc.showDropDown() }
    }

    private fun majDoc() {
        val idx = if (documentId == null) {
            0
        } else {
            docs.indexOfFirst { it.id == documentId } + 1
        }
        binding.actDoc.setText(libellesDoc.getOrElse(idx) { libellesDoc[0] }, false)
    }

    private fun majHeure() {
        binding.btnHeure.text =
            if (heure == null) "Heure (facultatif)" else "Heure : $heure"
    }

    private fun majHeureFin() {
        binding.btnHeureFin.text =
            if (heureFin == null) "Heure de fin (facultatif)" else "Heure de fin : $heureFin"
    }

    private fun choisirHeureFin() {
        val nowH = Trajets.heureMaintenant().substringBefore(":").toIntOrNull() ?: 9
        val h = heureFin?.substringBefore(":")?.toIntOrNull()
            ?: (heure?.substringBefore(":")?.toIntOrNull()?.plus(1) ?: nowH)
        val m = heureFin?.substringAfter(":", "")?.toIntOrNull() ?: 0
        val picker = MaterialTimePicker.Builder().setHour(h.coerceIn(0, 23)).setMinute(m)
            .setTimeFormat(if (android.text.format.DateFormat.is24HourFormat(this))
                com.google.android.material.timepicker.TimeFormat.CLOCK_24H
            else com.google.android.material.timepicker.TimeFormat.CLOCK_12H).build()
        picker.addOnPositiveButtonClickListener {
            heureFin = String.format(Locale.ROOT, "%02d:%02d", picker.hour, picker.minute)
            majHeureFin()
        }
        picker.show(supportFragmentManager, "heureFin")
    }

    private fun majPosition() {
        binding.tvPosition.text = if (lat != null && lon != null) {
            String.format(Locale.ROOT, "Position : %.5f, %.5f", lat, lon)
        } else {
            "Position non définie"
        }
        binding.btnClearPos.visibility =
            if (lat != null && lon != null) View.VISIBLE else View.GONE
        val km = kmPreview()
        val prev = prevEtape()
        val alerte = marcheImpossible(
            km,
            prev?.let { it.heureFin ?: it.heure },
            heure ?: heureFin
        )
        val lab = libelleDistanceAvecAlerte(km, alerte)
        binding.tvDistance.text = lab ?: ""
        binding.tvDistance.visibility = if (lab == null) View.GONE else View.VISIBLE
        majPoiInfo()
        majCarte()
    }

    /** Infos complémentaires du point (géocodage inversé Nominatim), affichées
     *  sous la position GPS ; mises en cache par coordonnées. */
    private fun majPoiInfo() {
        val la = lat
        val lo = lon
        if (la == null || lo == null) {
            poiLat = null
            poiLon = null
            binding.tvPoiInfo.visibility = View.GONE
            return
        }
        if (poiLat == la && poiLon == lo) return
        poiLat = la
        poiLon = lo
        binding.tvPoiInfo.visibility = View.VISIBLE
        binding.tvPoiInfo.text = "…"
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    PoiInfos.reverse(la, lo)
                } catch (e: Exception) {
                    DebugLog.e("NOMINATIM", "reverse échoué ($la,$lo)", e)
                    null
                }
            }
            if (poiLat == la && poiLon == lo) {
                if (r == null) {
                    binding.tvPoiInfo.visibility = View.GONE
                } else {
                    binding.tvPoiInfo.text =
                        listOf(r.nom, r.sous).filter { it.isNotEmpty() }.joinToString(" · ")
                }
            }
        }
    }

    /** Carte de prévisualisation : hauteur nulle sans position (le MapView
     *  gonflé dans le XML doit rester VISIBLE à l'attach, sinon osmdroid garde
     *  une projection dégénérée) et centrée sur le point choisi. */
    private fun majCarte() {
        val pos = lat != null && lon != null
        val d = resources.displayMetrics.density
        val lp = binding.mapBox.layoutParams as android.widget.LinearLayout.LayoutParams
        lp.height = if (pos) (220 * d).toInt() else 0
        lp.topMargin = if (pos) (12 * d).toInt() else 0
        binding.mapBox.layoutParams = lp
        if (!pos) {
            marqueurPos?.let { binding.map.overlays.remove(it) }
            marqueurPos = null
            return
        }
        val g = GeoPoint(lat!!, lon!!)
        val m = marqueurPos ?: Marker(binding.map).also {
            it.setIcon(com.aurel.sejours.util.Icons.goutte(this))
            it.setAnchor(0.5f, com.aurel.sejours.util.Icons.GOUTTE_ANCHOR_Y)
            marqueurPos = it
            binding.map.overlays.add(it)
        }
        m.position = g
        m.title = binding.etLieu.text?.toString().orEmpty()
        binding.map.controller.setCenter(g)
        binding.map.controller.setZoom(15.0)
    }

    override fun onResume() {
        super.onResume()
        binding.map.onResume()
    }

    override fun onPause() {
        super.onPause()
        binding.map.onPause()
    }

    /** Distance à pied depuis l'étape réelle précédente (règles communes avec
     *  les cartes étape : jamais de trajet ni d'hôtel entre les deux points). */
    private fun kmPreview(): Double? {
        val j = db.journee(journeeId) ?: return null
        val lst = db.etapes(journeeId)
        val hotelId = db.hotelAssocie(sejourId, j.date)?.id
        val fin = if (etapeId > 0) lst.indexOfFirst { it.id == etapeId } else lst.size
        if (fin <= 0) return null
        var prev: Etape? = null
        var trajetEntre = false
        for (i in 0 until fin) {
            val e = lst[i]
            if (e.trajetJson != null || e.description.startsWith("≈")) {
                trajetEntre = true
                continue
            }
            trajetEntre = false
            prev = e
        }
        return distanceMarcheEntre(prev, trajetEntre, lat, lon, hotelId)
    }

    /** Dernière étape réelle (non trajet) avant la présente : sert au contrôle
     *  de faisabilité à pied de la distance affichée. */
    private fun prevEtape(): Etape? {
        val lst = db.etapes(journeeId)
        val fin = if (etapeId > 0) lst.indexOfFirst { it.id == etapeId } else lst.size
        var prev: Etape? = null
        for (i in 0 until fin) {
            val e = lst[i]
            if (e.trajetJson != null || e.description.startsWith("≈")) continue
            prev = e
        }
        return prev
    }

    private fun choisirHeure() {
        val nowH = Trajets.heureMaintenant().substringBefore(":").toIntOrNull() ?: 9
        val h = heure?.substringBefore(":")?.toIntOrNull() ?: nowH
        val m = heure?.substringAfter(":", "")?.toIntOrNull() ?: 0
        val picker = MaterialTimePicker.Builder().setHour(h).setMinute(m)
            .setTimeFormat(if (android.text.format.DateFormat.is24HourFormat(this))
                com.google.android.material.timepicker.TimeFormat.CLOCK_24H
            else com.google.android.material.timepicker.TimeFormat.CLOCK_12H).build()
        picker.addOnPositiveButtonClickListener {
            heure = String.format(Locale.ROOT, "%02d:%02d", picker.hour, picker.minute)
            majHeure()
        }
        picker.show(supportFragmentManager, "heure")
    }

    private fun choisirSurCarte() {
        val i = Intent(this, MapPickerActivity::class.java)
        if (lat != null && lon != null) {
            i.putExtra("lat", lat)
            i.putExtra("lon", lon)
        }
        db.sejour(sejourId)?.let { s ->
            if (s.lat != null && s.lon != null) {
                i.putExtra("clat", s.lat)
                i.putExtra("clon", s.lon)
                s.zoom?.let { i.putExtra("czoom", it) }
            }
        }
        // Les points du jour (étapes numérotées, départ, arrivée) pour que la
        // carte montre où on en est et cadre correctement. L'étape en cours
        // n'est PAS dessinée ici : son marqueur « goutte » au premier plan est
        // dessiné par le picker depuis lat/lon, mais son numéro est consommé
        // pour que la numérotation reste identique aux cards.
        val ja = JSONArray()
        var n = 0
        for (e in db.etapes(journeeId)) {
            if (e.trajetJson != null || e.description.startsWith("≈")) continue
            val la = e.lat ?: continue
            val lo = e.lon ?: continue
            n++
            if (e.id == etapeId) continue
            ja.put(JSONArray().put(la).put(lo).put(n.toString()))
        }
        db.journee(journeeId)?.let { j ->
            if (j.departLat != null && j.departLon != null) {
                ja.put(JSONArray().put(j.departLat).put(j.departLon).put("Départ"))
            }
            if (j.arriveeLat != null && j.arriveeLon != null) {
                ja.put(JSONArray().put(j.arriveeLat).put(j.arriveeLon).put("Arrivée"))
            }
        }
        i.putExtra("pts", ja.toString())
        // Nom de l'étape en cours : préremplit la recherche du picker.
        binding.etLieu.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            i.putExtra("nom", it)
        }
        pickMap.launch(i)
    }

    private fun enregistrer() {
        val lieu = binding.etLieu.text?.toString()?.trim().orEmpty()
        val description = binding.etDescription.text?.toString()?.trim().orEmpty()
        val lien = binding.etLien.text?.toString()?.trim().orEmpty().ifEmpty { null }
        if (lieu.isEmpty()) {
            toast("Le nom de l'étape est obligatoire")
            return
        }
        if (lieu.isEmpty() && description.isEmpty()) {
            toast("Renseignez au moins un lieu ou une description")
            return
        }
        if (etapeId > 0) {
            db.updateEtape(
                etapeId, heure, lieu.ifEmpty { null }, description, lat, lon, documentId,
                heureFin, rang, ordre, lien
            )
            val km = kmPreview()
            db.setMarche(etapeId, km)
            // Segment masqué (km null) : la trame est effacée avec la distance
            // (même règle que Db.calculerDistancesMarche).
            if (km == null) db.setTrame(etapeId, null)
            // Position modifiée : la géométrie OSRM mémorisée du segment
            // arrivant (cette étape) et de celui partant (la réelle étape
            // suivante) ne correspond plus à la paire de points ; effacées,
            // le routage sera refait à l'ouverture.
            if (lat != latOriginale || lon != lonOriginale) {
                db.setTrame(etapeId, null)
                db.effacerTrameEtapeSuivante(journeeId, etapeId)
            }
        } else {
            val id = db.insertEtape(
                journeeId, heure, lieu.ifEmpty { null }, description, lat, lon, documentId,
                heureFin, null, null, null, lien
            )
            db.setMarche(id, kmPreview())
            // Signale un AJOUT : la journée recadrera sa carte sur le nouveau point.
            val r = Intent()
            r.putExtra(EXTRA_AJOUT, true)
            setResult(RESULT_OK, r)
        }
        finish()
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}