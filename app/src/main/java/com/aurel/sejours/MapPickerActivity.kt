package com.aurel.sejours

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aurel.sejours.databinding.ActivityMapPickerBinding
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

    private data class ResultatPOI(val lat: Double, val lon: Double, val label: String)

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
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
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
                for (r in res) binding.resultsBox.addView(ligneResultat(r.label) { choisirPOI(r) })
            }
        }
    }

    private fun rechercherNominatim(q: String): List<ResultatPOI> {
        val url = URL(
            "https://nominatim.openstreetmap.org/search?format=json&limit=6" +
                "&accept-language=" + SourcesCartes.tagLangue() + "&q=" + URLEncoder.encode(q, "UTF-8")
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
            val label = o.optString("name", "").ifEmpty { o.optString("display_name") }
            out.add(ResultatPOI(o.getDouble("lat"), o.getDouble("lon"), label))
        }
        return out
    }

    private fun ligneResultat(texte: String, onClick: (() -> Unit)?): TextView {
        val tv = TextView(this)
        tv.text = texte
        tv.textSize = 15f
        val pad = (14 * resources.displayMetrics.density).toInt()
        tv.setPadding(pad, pad, pad, pad)
        if (onClick != null) tv.setOnClickListener { onClick() }
        return tv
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

    /** Icône ronde teal avec un numéro blanc : marqueur d'étape numéroté. */
    private fun iconeNumero(n: Int): Drawable {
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
        p.color = Color.parseColor("#00796B")
        p.textAlign = Paint.Align.CENTER
        p.textSize = 15 * d
        p.typeface = Typeface.DEFAULT_BOLD
        val ty = size / 2f - (p.descent() + p.ascent()) / 2
        c.drawText(n.toString(), size / 2f, ty, p)
        return BitmapDrawable(resources, bmp)
    }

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
        m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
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