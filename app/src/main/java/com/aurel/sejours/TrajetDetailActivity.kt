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
import com.aurel.sejours.util.Icons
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

    // Point de départ de chaque leg + marqueur correspondant : le clic sur une
    // ligne du billet centre la carte sur ce point et ouvre la bulle du marqueur.
    private val pointsParLeg = ArrayList<GeoPoint>()
    private val marqueursParLeg = HashMap<Int, Marker>()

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
        MiniCarte.bulleSurClicVide(binding.map)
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
            binding.container.addView(
                BilletViews.construire(this, json, numeros = true, surLigne = { i ->
                    selectionnerLeg(i)
                })
            )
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

        // Aides partagées par les deux branches : numérotation des étapes et hôtel.
        val journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1L)
        val sejourId = intent.getLongExtra(EXTRA_SEJOUR_ID, -1L)
        fun proche(a: GeoPoint, b: GeoPoint) =
            Math.hypot(a.latitude - b.latitude, a.longitude - b.longitude) < 0.0005
        // Numérotation des étapes comme sur la carte journée (trajets non comptés).
        val etapesJ = if (journeeId > 0) db.etapes(journeeId) else emptyList()
        fun etapeNonTrajet(ej: com.aurel.sejours.data.Etape) =
            ej.trajetJson == null && !ej.description.startsWith("≈")
        fun numeroEtape(g: GeoPoint): Int? {
            var n = 0
            for (ej in etapesJ) {
                if (!etapeNonTrajet(ej)) continue
                val la = ej.lat ?: continue
                val lo = ej.lon ?: continue
                n++
                if (proche(GeoPoint(la, lo), g)) return n
            }
            return null
        }
        /** Étape réelle (lieu + horaires) au point donné, pour les bulles. */
        fun etapeProche(g: GeoPoint): com.aurel.sejours.data.Etape? {
            for (ej in etapesJ) {
                if (!etapeNonTrajet(ej)) continue
                val la = ej.lat ?: continue
                val lo = ej.lon ?: continue
                if (proche(GeoPoint(la, lo), g)) return ej
            }
            return null
        }
        /** Horaires d'une étape pour le snippet de sa bulle (« 09:30 → 11:00 »). */
        fun horairesEtape(e: com.aurel.sejours.data.Etape?): String {
            if (e == null) return ""
            return listOf(e.heure, e.heureFin).filter { !it.isNullOrEmpty() }
                .distinct().joinToString(" → ")
        }
        val hotel = if (sejourId > 0) db.documents(sejourId).firstOrNull {
            it.type == com.aurel.sejours.data.DocumentType.HOTEL &&
                it.lat != null && it.lon != null
        } else null
        fun estHotel(g: GeoPoint) =
            hotel != null && proche(g, GeoPoint(hotel.lat!!, hotel.lon!!))

        /** Ajoute les marqueurs d'une extrémité avec leur bulle d'info :
         *  icône de carte + nom réel (étape coordonnée, sinon libellé du trajet
         *  saved « depart »/« arrivee ») + horaires — maquette validée 01/2027.
         *  Les extrémités sont des arrêts MOTIS : le rapprochement par distance
         *  échoue souvent, d'où le libellé du trajet en second recours. */
        fun ajouterExtremites(
            g: GeoPoint, numDefaut: Int? = null, role: String = "",
            labelDefaut: String = "", snipDefaut: String = ""
        ): List<Marker> {
            val num = numeroEtape(g) ?: numDefaut
            val h = estHotel(g)
            val st = etapeProche(g)
            val icone: android.graphics.drawable.Drawable =
                if (h) Icons.hotel(map.context) else Icons.numero(map.context, num ?: 1)
            val titre = when {
                h -> hotel?.nom ?: "Hôtel"
                st?.lieu != null -> st.lieu
                labelDefaut.isNotBlank() -> labelDefaut
                else -> "Étape n°${num ?: 1}"
            }
            val snip = when {
                h -> role
                st != null -> horairesEtape(st)
                else -> snipDefaut
            }
            val ms = MiniCarte.marqueursExtremite(map, g, num, h).map { m ->
                MiniCarte.iconeBulle(map, m, icone)
                m.snippet = snip
                MiniCarte.avecBulle(map, m, titre)
            }
            map.overlays.addAll(ms)
            return ms
        }

        // Nouveau format : géométries par leg → tracé par mode + numéros.
        val jl = j?.optJSONArray("legs")
        val jlg = j?.optJSONArray("legsGeo")
        if (jl != null && jlg != null && jlg.length() > 0) {

            // Géométries de chaque leg.
            val ptsLegs = ArrayList<List<GeoPoint>>()
            for (i in 0 until jl.length()) {
                ptsLegs.add(if (i < jlg.length()) {
                    val jp = jlg.getJSONArray(i)
                    (0 until jp.length()).map { k -> pt(jp.getJSONArray(k)) }
                } else emptyList())
            }
            pointsParLeg.clear()
            marqueursParLeg.clear()
            for (pts in ptsLegs) pointsParLeg.add(pts.firstOrNull() ?: GeoPoint(0.0, 0.0))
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
            // Bulle au même format que les extrémités : icône + nom (étape, sinon
            // nom de l'arrêt du leg, sinon « Étape n°X ») + horaire teal du leg.
            val marqueurs = ArrayList<Marker>()
            for (i in 0 until jl.length()) {
                val p = ptsLegs[i].firstOrNull() ?: continue
                if (debut != null && proche(p, debut)) continue
                if (fin != null && proche(p, fin)) continue
                val num = numeroEtape(p) ?: (i + 1)
                val st = etapeProche(p)
                val leg = try {
                    jl.getJSONObject(i)
                } catch (ex: Exception) {
                    null
                }
                val horaireLeg = if (leg != null) {
                    listOf(leg.optString("debut"), leg.optString("fin"))
                        .filter { it.isNotEmpty() }.distinct().joinToString(" → ")
                } else ""
                // Nom de la bulle en français comme la ligne du billet : « Marche »
                // pour un leg à pied, nom de l'arrêt sinon (étape reconnue d'abord).
                val modeLeg = leg?.optString("mode").orEmpty()
                val deLeg = leg?.optString("de").orEmpty()
                val nom = st?.lieu
                    ?: if (modeLeg == "WALK") "Marche"
                    else deLeg.ifBlank { "Étape n°$num" }
                val m = MiniCarte.pastilleNumero(map, p, num)
                MiniCarte.iconeBulle(map, m, Icons.numero(map.context, num))
                m.snippet = if (st != null) horairesEtape(st) else horaireLeg
                marqueursParLeg[i] = m
                marqueurs.add(MiniCarte.avecBulle(map, m, nom))
            }
            map.overlays.addAll(marqueurs) // au-dessus des polylignes

            // Départ : icône correspondant à la carte journée (hôtel, numéro d'étape).
            // Nom de la bulle = étape reconnue, sinon libellé « depart » du trajet
            // saved ; horaires = premier leg. Même règle à l'arrivée (dernier leg).
            debut?.let { d ->
                val ms = ajouterExtremites(
                    d, role = "Départ du trajet",
                    labelDefaut = j?.optString("depart") ?: "",
                    snipDefaut = if (jl.length() > 0)
                        try {
                            jl.getJSONObject(0).optString("debut")
                        } catch (e: Exception) {
                            ""
                        }
                    else ""
                )
                // La ligne 1 du billet part du point de départ : pas de pastille
                // intermédiaire ici, le marqueur d'extrémité porte la sélection.
                if (jl.length() > 0) ms.firstOrNull()?.let { marqueursParLeg[0] = it }
            }
            fin?.let { f ->
                ajouterExtremites(
                    f, jl.length(), role = "Arrivée du trajet",
                    labelDefaut = j?.optString("arrivee") ?: "",
                    snipDefaut = if (jl.length() > 0)
                        try {
                            jl.getJSONObject(jl.length() - 1).optString("fin")
                        } catch (e: Exception) {
                            ""
                        }
                    else ""
                )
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
            MiniCarte.tracer(map, geo!!)
            de?.let { g -> ajouterExtremites(g) }
            arr?.let { g -> if (de == null || !proche(g, de!!)) ajouterExtremites(g) }
            MiniCarte.zoomApresMesure(map, geo!!)
        } else if (de != null) {
            ajouterExtremites(de!!)
            MiniCarte.centreApresMesure(map, de!!)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Clic sur une ligne du billet : centre la carte sur le point de départ
     *  du leg et ouvre la bulle du marqueur correspondant (« sélection »). */
    private fun selectionnerLeg(i: Int) {
        val p = pointsParLeg.getOrNull(i) ?: return
        if (p.latitude == 0.0 && p.longitude == 0.0) return
        val map = binding.map
        map.controller.animateTo(p, map.zoomLevelDouble, 450L)
        marqueursParLeg[i]?.showInfoWindow()
    }

    // ------------------------------------------- plein écran de la carte

    private var pleinEcran = false

    /** La carte passe en pleine page (le billet défile masqué), ou revient. */
    private fun basculerPleinEcran() {
        pleinEcran = !pleinEcran
        // L'enveloppe de boutons (MiniCarte.envelopper) se trouve entre la carte
        // et ce cadre : on pilote le cadre du XML, pas le parent immédiat.
        val cadre: View = binding.mapFrame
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