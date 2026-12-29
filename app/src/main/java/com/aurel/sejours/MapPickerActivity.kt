package com.aurel.sejours

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aurel.sejours.databinding.ActivityMapPickerBinding
import com.aurel.sejours.util.Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONArray

class MapPickerActivity : AppCompatActivity() {

    private data class ResultatPOI(
        val lat: Double,
        val lon: Double,
        val label: String,
        val sous: String
    )

    private lateinit var binding: ActivityMapPickerBinding
    private var marqueur: Marker? = null
    private var lat: Double? = null
    private var lon: Double? = null
    private var nomLieu: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMapPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }

        OfflineCarte.brancher(this, binding.map)
        binding.map.setMultiTouchControls(true)
        binding.map.setBuiltInZoomControls(false) // boutons personnalisés
        MiniCarte.envelopper(binding.map, surPleinEcran = { basculerPleinEcran() })
        // La barre du bas recouvrirait les boutons de la pile : la relever.
        val cadreCarte = binding.map.parent as android.widget.FrameLayout
        (cadreCarte.getChildAt(1) as? android.view.ViewGroup)?.let { pile ->
            val lp = pile.layoutParams as android.widget.FrameLayout.LayoutParams
            lp.bottomMargin = (150 * resources.displayMetrics.density).toInt()
            pile.layoutParams = lp
        }

        val lat0 = intent.getDoubleExtra("lat", Double.NaN)
        val lon0 = intent.getDoubleExtra("lon", Double.NaN)
        val clat = intent.getDoubleExtra("clat", Double.NaN)
        val clon = intent.getDoubleExtra("clon", Double.NaN)
        val czoom = intent.getDoubleExtra("czoom", Double.NaN)
        // Les points du jour passés par l'écran d'édition d'étape : affichés
        // en marqueurs et utilisés pour le cadrage si aucun centre explicite.
        val pts = ArrayList<Triple<Double, Double, String?>>()
        intent.getStringExtra("pts")?.let { s ->
            try {
                val ja = JSONArray(s)
                for (i in 0 until ja.length()) {
                    val a = ja.getJSONArray(i)
                    val lab = a.optString(2, "").ifEmpty { null }
                    pts.add(Triple(a.getDouble(0), a.getDouble(1), lab))
                }
            } catch (ex: Exception) {
                DebugLog.e("CARTE", "points du jour illisibles", ex)
            }
        }
        for (p in pts) {
            val m = Marker(binding.map)
            m.position = GeoPoint(p.first, p.second)
            val num = p.third?.toIntOrNull()
            if (num != null) m.setIcon(iconeNumero(num))
            else m.setIcon(Icons.goutte(this))
            m.setAnchor(
                0.5f,
                if (num != null) Marker.ANCHOR_CENTER else Icons.GOUTTE_ANCHOR_Y
            )
            m.title = p.third
            binding.map.overlays.add(m)
        }
        // Centre par défaut immédiat : osmdroid ne doit pas se mettre en page
        // sans centre (le cadrage post-mise en page suivra).
        binding.map.controller.setCenter(GeoPoint(46.6, 2.4))
        binding.map.controller.setZoom(5.0)
        if (!lat0.isNaN() && !lon0.isNaN()) {
            binding.map.controller.setCenter(GeoPoint(lat0, lon0))
            binding.map.controller.setZoom(14.0)
        } else if (pts.isNotEmpty()) {
            // Attends la mise en page de la carte (sinon zoom sur taille 0).
            binding.map.post { cadrer(pts.map { GeoPoint(it.first, it.second) }) }
        } else if (!clat.isNaN() && !clon.isNaN()) {
            binding.map.controller.setCenter(GeoPoint(clat, clon))
            binding.map.controller.setZoom(if (czoom.isNaN()) 6.0 else czoom)
        } else {
            binding.map.controller.setCenter(GeoPoint(46.6, 2.4))
            binding.map.controller.setZoom(5.0)
        }

        binding.map.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                if (p != null) poser(p)
                return false
            }

            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p != null) poser(p)
                return false
            }
        }))

        binding.btnConfirmer.setOnClickListener {
            val la = lat
            val lo = lon
            if (la != null && lo != null) {
                val i = Intent()
                i.putExtra("lat", la)
                i.putExtra("lon", lo)
                nomLieu?.let { i.putExtra("nom", it) }
                setResult(RESULT_OK, i)
                finish()
            }
        }
        binding.btnAnnuler.setOnClickListener { finish() }

        binding.btnSearch.setOnClickListener { lancerRecherche() }
        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                lancerRecherche()
                true
            } else {
                false
            }
        }
        // Nom de l'étape passé par l'écran d'édition : préremplit la recherche.
        intent.getStringExtra("nom")?.takeIf { it.isNotBlank() }?.let { nom ->
            binding.etSearch.setText(nom)
            binding.etSearch.setSelection(nom.length)
        }
    }

    private fun lancerRecherche() {
        val q = binding.etSearch.text?.toString()?.trim().orEmpty()
        if (q.isEmpty()) return
        binding.resultsBox.removeAllViews()
        binding.resultsBox.visibility = View.VISIBLE
        binding.resultsBox.addView(ligneResultat("Recherche…", null))
        // Nominatim en IO (coroutine annulée à la destruction de l'activité
        // via lifecycleScope), puis affichage des résultats sur le fil
        // principal.
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                try {
                    rechercherNominatim(q)
                } catch (e: Exception) {
                    DebugLog.e("NOMINATIM", "échec recherche « $q »", e)
                    emptyList()
                }
            }
            DebugLog.i("NOMINATIM", "recherche « $q » → " +
                (if (res.size == 1) "1 résultat" else "${res.size} résultats"))
            binding.resultsBox.removeAllViews()
            if (res.isEmpty()) {
                binding.resultsBox.addView(ligneResultat("Aucun résultat", null))
            } else {
                for (r in res) binding.resultsBox.addView(ligneResultat(r.label, r.sous) { choisirPOI(r) })
            }
        }
    }

    private fun rechercherNominatim(q: String): List<ResultatPOI> {
        val url = URL(
            "https://nominatim.openstreetmap.org/search?format=json&limit=6" +
                "&accept-language=" + SourcesCartes.tagLangue() +
                "&addressdetails=1&namedetails=1" +
                "&q=" + URLEncoder.encode(q, "UTF-8")
        )
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "MesSejoursApp/1.0 (application personnelle)")
        conn.connectTimeout = 10000
        conn.readTimeout = 10000
        val texte = conn.inputStream.bufferedReader().use { it.readText() }
        val arr = JSONArray(texte)
        val out = ArrayList<ResultatPOI>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            // Nom le plus lisible d'abord : français, anglais, romaji, puis local.
            val nd = o.optJSONObject("namedetails")
            val label = sequenceOf(
                nd?.optString("name:fr"),
                nd?.optString("name:en"),
                nd?.optString("name:ja-Latn"),
                o.optString("name"),
                o.optString("display_name")
            ).firstOrNull { !it.isNullOrEmpty() } ?: ""
            // Sous-ligne : type en français + adresse lisible (ville, pays…).
            val ad = o.optJSONObject("address")
            val ville = ad?.optString("city").orEmpty().ifEmpty { ad?.optString("suburb").orEmpty() }
            val pays = ad?.optString("country").orEmpty()
            val lieu = listOf(ville, pays).filter { it.isNotEmpty() }.distinct().joinToString(", ")
            val sous = listOf(typeEnFrancais(o.optString("class"), o.optString("type")), lieu)
                .filter { it.isNotEmpty() }.joinToString(" · ")
            out.add(ResultatPOI(o.getDouble("lat"), o.getDouble("lon"), label, sous))
        }
        return out
    }

    /** Type OSM traduit en français pour la sous-ligne des résultats. */
    private fun typeEnFrancais(cls: String, type: String): String = when (type) {
        "restaurant" -> "Restaurant"
        "cafe" -> "Café"
        "bar" -> "Bar"
        "fast_food" -> "Restauration rapide"
        "hotel" -> "Hôtel"
        "museum" -> "Musée"
        "attraction" -> "Attraction touristique"
        "viewpoint" -> "Point de vue"
        "artwork" -> "Œuvre d'art"
        "gallery" -> "Galerie"
        "theatre" -> "Théâtre"
        "cinema" -> "Cinéma"
        "park" -> "Parc"
        "garden" -> "Jardin"
        "zoo" -> "Zoo"
        "aquarium" -> "Aquarium"
        "archaeological_site" -> "Site archéologique"
        "board" -> "Panneau d'information"
        "information" -> "Panneau d'information"
        "place_of_worship" -> "Lieu de culte"
        "shinto_shrine" -> "Sanctuaire shinto"
        "temple" -> "Temple"
        "station" -> "Gare"
        "bus_station" -> "Gare routière"
        "ferry_terminal" -> "Terminal ferry"
        "airport" -> "Aéroport"
        "shop" -> "Boutique"
        "marketplace" -> "Marché"
        "city" -> "Ville"
        "suburb" -> "Quartier"
        "neighbourhood" -> "Quartier"
        "house" -> "Maison"
        else -> type.ifEmpty { cls }
    }

    /** Ligne de résultat : nom en tête, sous-ligne grise (type · lieu). */
    private fun ligneResultat(texte: String, sous: String? = null, onClick: (() -> Unit)? = null): View {
        val box = android.widget.LinearLayout(this)
        box.orientation = android.widget.LinearLayout.VERTICAL
        val pad = (14 * resources.displayMetrics.density).toInt()
        box.setPadding(pad, pad, pad, pad)
        val tv = TextView(this)
        tv.text = texte
        tv.textSize = 15f
        box.addView(tv)
        if (!sous.isNullOrEmpty()) {
            val tv2 = TextView(this)
            tv2.text = sous
            tv2.textSize = 12f
            tv2.setTextColor(0xFF666666.toInt())
            box.addView(tv2)
        }
        if (onClick != null) box.setOnClickListener { onClick() }
        return box
    }

    private fun choisirPOI(r: ResultatPOI) {
        val p = GeoPoint(r.lat, r.lon)
        poser(p, r.label)
        binding.map.controller.animateTo(p)
        binding.map.controller.setZoom(15.0)
        binding.resultsBox.visibility = View.GONE
    }

    /** Zoome au minimum pour que tous les points tiennent sur la carte. */
    private fun cadrer(points: List<GeoPoint>) {
        val lats = points.map { it.latitude }
        val lons = points.map { it.longitude }
        val minLat = lats.min()
        val maxLat = lats.max()
        val minLon = lons.min()
        val maxLon = lons.max()
        val centre = GeoPoint((minLat + maxLat) / 2, (minLon + maxLon) / 2)
        if (maxLat - minLat < 0.0005 && maxLon - minLon < 0.0005) {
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

    /** Icône ronde teal avec un numéro blanc : marqueur d'étape numéroté
     *  (délègue au helper partagé [Icons]). */
    private fun iconeNumero(n: Int): Drawable = Icons.numero(this, n)

    // ------------------------------------------- plein écran de la carte

    private var pleinEcran = false

    /** Masque toolbar, recherche et barre du bas : la carte remplit l'écran. */
    private fun basculerPleinEcran() {
        pleinEcran = !pleinEcran
        val v = if (pleinEcran) View.GONE else View.VISIBLE
        binding.appBar.visibility = v
        binding.barreRecherche.visibility = v
        binding.barreBas.visibility = v
        // La pile ne doit plus être relevée quand la barre du bas disparaît.
        val pile = (binding.map.parent as android.widget.FrameLayout).getChildAt(1)
        (pile as? android.view.ViewGroup)?.let { p ->
            val lp = p.layoutParams as android.widget.FrameLayout.LayoutParams
            lp.bottomMargin =
                if (pleinEcran) (12 * resources.displayMetrics.density).toInt()
                else (150 * resources.displayMetrics.density).toInt()
            p.layoutParams = lp
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (pleinEcran) {
            basculerPleinEcran()
            return
        }
        super.onBackPressed()
    }

    private fun poser(point: GeoPoint, label: String? = null) {
        marqueur?.let { binding.map.overlays.remove(it) }
        val m = Marker(binding.map)
        m.position = point
        m.setIcon(Icons.goutte(this))
        m.setAnchor(0.5f, Icons.GOUTTE_ANCHOR_Y)
        binding.map.overlays.add(m)
        marqueur = m
        lat = point.latitude
        lon = point.longitude
        nomLieu = label
        binding.tvCoord.text = buildString {
            if (label != null) append(label + "\n")
            append(String.format(Locale.ROOT, "%.5f, %.5f", lat, lon))
        }
        binding.btnConfirmer.isEnabled = true
    }

    override fun onResume() {
        super.onResume()
        binding.map.onResume()
    }

    override fun onPause() {
        super.onPause()
        binding.map.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.map.onDetach()
    }
}