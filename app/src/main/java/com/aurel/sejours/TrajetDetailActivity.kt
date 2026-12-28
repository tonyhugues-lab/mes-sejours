package com.aurel.sejours

import android.graphics.Typeface
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.aurel.sejours.data.Db
import com.aurel.sejours.databinding.ActivityTrajetDetailBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker

/**
 * Détail d'une étape de type « trajet » : billet « maquette 3 »
 * avec la carte du tracé en dessous.
 */
class TrajetDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ETAPE_ID = "etape_id"
        const val EXTRA_JOURNEE_ID = "journee_id"
        const val EXTRA_SEJOUR_ID = "sejour_id"
    }

    private lateinit var db: Db
    private lateinit var binding: ActivityTrajetDetailBinding
    private var etapeId: Long = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTrajetDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }
        db = Db.of(this)

        etapeId = intent.getLongExtra(EXTRA_ETAPE_ID, -1L)
        val e = db.etape(etapeId)
        if (e == null) {
            finish()
            return
        }
        supportActionBar?.title = "Détail du trajet"

        OfflineCarte.brancher(this, binding.map)
        binding.map.setMultiTouchControls(true) // zoom au pincement
        binding.map.setBuiltInZoomControls(false) // boutons personnalisés
        MiniCarte.envelopper(binding.map, surPleinEcran = { basculerPleinEcran() })
        // Centre immédiat : osmdroid se met en page avant le cadrage du tracé
        // (post-mise en page) ; sans centre, la première mise en page plante.
        binding.map.controller.setCenter(GeoPoint(e.lat ?: 46.6, e.lon ?: 2.4))
        binding.map.controller.setZoom(if (e.lat != null) 13.0 else 5.0)

        var json: JSONObject? = null
        try {
            if (e.trajetJson != null) json = JSONObject(e.trajetJson)
        } catch (ex: Exception) {
            DebugLog.e("TRAJETS", "détail trajet illisible", ex)
        }

        if (json == null) {
            // Ancien trajet enregistré avant trajet_json : afficher au moins le résumé.
            binding.container.addView(
                note(e.lieu ?: "Trajet", 15f, true, 0xFF4E342E.toInt())
            )
            if (e.description.isNotEmpty()) {
                binding.container.addView(note(e.description, 13f, false, 0xFF8D6E63.toInt()))
            }
        } else {
            binding.container.addView(BilletViews.construire(this, json))
        }
        dessinerCarte(e, json)
    }

    private fun note(t: String, size: Float, gras: Boolean, couleur: Int): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            if (gras) setTypeface(typeface, Typeface.BOLD)
            setTextColor(couleur)
            setPadding(0, dp(10), 0, 0)
        }

    // ------------------------------------------------- carte du tracé

    private fun dessinerCarte(e: com.aurel.sejours.data.Etape, j: JSONObject?) {
        val map = binding.map
        fun pt(a: org.json.JSONArray) = GeoPoint(a.getDouble(0), a.getDouble(1))

        // Nouveau format : géométries par leg → tracé par mode + numéros.
        val jl = j?.optJSONArray("legs")
        val jlg = j?.optJSONArray("legsGeo")
        if (jl != null && jlg != null && jlg.length() > 0) {
            val journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1L)
            val sejourId = intent.getLongExtra(EXTRA_SEJOUR_ID, -1L)
            fun proche(a: GeoPoint, b: GeoPoint) =
                Math.hypot(a.latitude - b.latitude, a.longitude - b.longitude) < 0.0005
            // Numérotation des étapes comme sur la carte journée (trajets non comptés).
            val etapesJ = if (journeeId > 0) db.etapes(journeeId) else emptyList()
            fun numeroEtape(g: GeoPoint): Int? {
                var n = 0
                for (ej in etapesJ) {
                    if (ej.trajetJson != null || ej.description.startsWith("≈")) continue
                    val la = ej.lat ?: continue
                    val lo = ej.lon ?: continue
                    n++
                    if (proche(GeoPoint(la, lo), g)) return n
                }
                return null
            }
            val hotel = if (sejourId > 0) db.documents(sejourId).firstOrNull {
                it.type == com.aurel.sejours.data.DocumentType.HOTEL &&
                    it.lat != null && it.lon != null
            } else null
            fun iconeHotel(g: GeoPoint) = Marker(map).apply {
                position = g
                setIcon(MiniCarte.iconeEmoji(this@TrajetDetailActivity, "🏨"))
                // Au-dessus du point, pour ne pas masquer un numéro.
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }

            // Géométries de chaque leg.
            val ptsLegs = ArrayList<List<GeoPoint>>()
            for (i in 0 until jl.length()) {
                ptsLegs.add(if (i < jlg.length()) {
                    val jp = jlg.getJSONArray(i)
                    (0 until jp.length()).map { k -> pt(jp.getJSONArray(k)) }
                } else emptyList())
            }
            val debut = ptsLegs.firstOrNull { it.isNotEmpty() }?.first()
            val fin = ptsLegs.lastOrNull { it.isNotEmpty() }?.last()

            val all = ArrayList<GeoPoint>()
            val polylignes = ArrayList<org.osmdroid.views.overlay.Polyline>()
            for (i in 0 until jl.length()) {
                val pts = ptsLegs[i]
                if (pts.size < 2) continue
                val leg = jl.getJSONObject(i)
                val pl = org.osmdroid.views.overlay.Polyline()
                pl.setPoints(pts)
                pl.outlinePaint.color = BilletViews.couleurMode(leg.optString("mode", ""))
                pl.outlinePaint.strokeWidth = 8f
                polylignes.add(pl)
                all.addAll(pts)
            }
            map.overlays.addAll(polylignes)

            // Pastilles numérotées par leg, sauf aux extrémités (gérées en dessous).
            val marqueurs = ArrayList<Marker>()
            for (i in 0 until jl.length()) {
                val p = ptsLegs[i].firstOrNull() ?: continue
                if (debut != null && proche(p, debut)) continue
                if (fin != null && proche(p, fin)) continue
                val leg = jl.getJSONObject(i)
                marqueurs.add(
                    MiniCarte.pastilleNumero(
                        map, p, i + 1,
                        BilletViews.couleurMode(leg.optString("mode", ""))
                    )
                )
            }
            map.overlays.addAll(marqueurs) // au-dessus des polylignes

            // Départ : icône correspondant à la carte journée (hôtel, numéro d'étape).
            val teal = 0xFF00796B.toInt()
            debut?.let { d ->
                val estHotel = hotel != null && proche(d, GeoPoint(hotel.lat!!, hotel.lon!!))
                val num = numeroEtape(d)
                val ajouts = ArrayList<Marker>()
                if (num == null && !estHotel) {
                    // Point inconnu : pastille numérotée du 1er leg.
                    val leg0 = jl.getJSONObject(0)
                    ajouts.add(
                        MiniCarte.pastilleNumero(
                            map, d, 1,
                            BilletViews.couleurMode(leg0.optString("mode", ""))
                        )
                    )
                } else {
                    if (num != null) ajouts.add(MiniCarte.pastilleNumero(map, d, num, teal))
                    if (estHotel) ajouts.add(iconeHotel(d))
                }
                map.overlays.addAll(ajouts)
            }
            // Arrivée : numéro d'étape (ou dernier leg) + icône hôtel le cas échéant.
            fin?.let { f ->
                val ajouts = ArrayList<Marker>()
                ajouts.add(MiniCarte.pastilleNumero(map, f, numeroEtape(f) ?: jl.length(), teal))
                if (hotel != null && proche(f, GeoPoint(hotel.lat!!, hotel.lon!!))) {
                    ajouts.add(iconeHotel(f))
                }
                map.overlays.addAll(ajouts)
            }
            if (all.size >= 2) MiniCarte.zoomApresMesure(map, all)
            return
        }

        var de: GeoPoint? = null
        var arr: GeoPoint? = null
        if (j != null) {
            try {
                if (j.has("de") && j.has("arr")) {
                    de = pt(j.getJSONArray("de"))
                    arr = pt(j.getJSONArray("arr"))
                }
            } catch (ex: Exception) {
                // ancienne étape sans extrémités
            }
        }
        if (de == null && e.lat != null && e.lon != null) {
            de = GeoPoint(e.lat, e.lon)
            arr = de
        }

        // Tracé mémorisé pour ce couple de points (journee.trace_json).
        var geo: List<GeoPoint>? = null
        val journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1L)
        val traceJson = if (journeeId > 0) db.journee(journeeId)?.traceJson else null
        DebugLog.i("CARTE", "dessinerCarte : de=$de arr=$arr journeeId=$journeeId trace=${traceJson != null}")
        if (de != null && arr != null && traceJson != null) {
            try {
                val ja = org.json.JSONArray(traceJson)
                fun egale(a: GeoPoint, b: GeoPoint) =
                    Math.abs(a.latitude - b.latitude) < 0.0005 &&
                        Math.abs(a.longitude - b.longitude) < 0.0005
                for (i in 0 until ja.length()) {
                    val jo = ja.getJSONObject(i)
                    val tde = pt(jo.getJSONArray("de"))
                    val tarr = pt(jo.getJSONArray("arr"))
                    val match = (egale(tde, de!!) && egale(tarr, arr!!)) ||
                        (egale(tde, arr!!) && egale(tarr, de!!))
                    if (match) {
                        val jp = jo.getJSONArray("pts")
                        val out = ArrayList<GeoPoint>()
                        for (k in 0 until jp.length()) out.add(pt(jp.getJSONArray(k)))
                        geo = out
                        break
                    }
                }
            } catch (ex: Exception) {
                DebugLog.e("CARTE", "tracé du détail illisible", ex)
            }
        }

        if (geo != null && geo!!.size >= 2) {
            MiniCarte.tracer(map, geo!!, de, arr)
            MiniCarte.zoomApresMesure(map, geo!!)
        } else if (de != null) {
            map.overlays.add(MiniCarte.pastille(map, de))
            MiniCarte.centreApresMesure(map, de)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------- plein écran de la carte

    private var pleinEcran = false

    /** La carte passe en pleine page (le billet défile masqué), ou revient. */
    private fun basculerPleinEcran() {
        pleinEcran = !pleinEcran
        val cadre = binding.map.parent as View
        val lp = cadre.layoutParams as android.widget.LinearLayout.LayoutParams
        if (pleinEcran) {
            binding.scroll.visibility = View.GONE
            binding.appBar.visibility = View.GONE
            lp.height = android.widget.LinearLayout.LayoutParams.MATCH_PARENT
            lp.weight = 1f
        } else {
            binding.scroll.visibility = View.VISIBLE
            binding.appBar.visibility = View.VISIBLE
            lp.height = dp(320)
            lp.weight = 0f
        }
        cadre.layoutParams = lp
        cadre.requestLayout()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (pleinEcran) {
            basculerPleinEcran()
            return
        }
        super.onBackPressed()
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
        binding.map.onDetach()
        super.onDestroy()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_form, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_supprimer && etapeId > 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Supprimer ce trajet ?")
                .setMessage("L'étape de trajet et son tracé sur la carte seront retirés.")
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
}