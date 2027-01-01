package com.aurel.sejours

import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.aurel.sejours.data.Db
import com.aurel.sejours.util.haversineKm
import com.aurel.sejours.util.libelleDistanceBrute
import com.aurel.sejours.databinding.ActivityTrajetPickerBinding
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

/**
 * Fenêtre listant tous les itinéraires bus/train/tram retournés par MOTIS,
 * présentés en billets (« maquette 3 ») avec une carte du tracé en dessous.
 * « Choisir ce trajet » enregistre le trajet choisi comme étape de la journée.
 */
class TrajetPickerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_RAW_FILE = "rawFile"
        const val EXTRA_JOURNEE_ID = "journeeId"
        const val EXTRA_TO_LAT = "toLat"
        const val EXTRA_TO_LON = "toLon"
        const val EXTRA_FROM_LAT = "fromLat"
        const val EXTRA_FROM_LON = "fromLon"
        const val EXTRA_FROM_HEURE = "fromHeure"
        const val EXTRA_FROM_LABEL = "fromLabel"
        const val EXTRA_TO_LABEL = "toLabel"
        const val EXTRA_TRACE_ID = "traceId"
        const val EXTRA_ZONE = "zone"
    }

    private lateinit var binding: ActivityTrajetPickerBinding
    private lateinit var db: Db
    private var fromHeure: String? = null
    private var fromLat = 0.0
    private var fromLon = 0.0
    private var toLat = 0.0
    private var toLon = 0.0
    private var fromLabel: String? = null
    private var toLabel: String? = null
    private val maps = ArrayList<MapView>()

    private val mutedColor by lazy { couleur(android.R.attr.textColorSecondary) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTrajetPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }
        db = Db.of(this)

        val rawFile = intent.getStringExtra(EXTRA_RAW_FILE)
        val journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1L)
        toLat = intent.getDoubleExtra(EXTRA_TO_LAT, 0.0)
        toLon = intent.getDoubleExtra(EXTRA_TO_LON, 0.0)
        fromHeure = intent.getStringExtra(EXTRA_FROM_HEURE)
        fromLat = intent.getDoubleExtra(EXTRA_FROM_LAT, 0.0)
        fromLon = intent.getDoubleExtra(EXTRA_FROM_LON, 0.0)
        fromLabel = intent.getStringExtra(EXTRA_FROM_LABEL)
        toLabel = intent.getStringExtra(EXTRA_TO_LABEL)
        val raw = rawFile?.let { f ->
            try {
                java.io.File(f).takeIf { it.exists() }?.readText()
            } catch (e: Exception) {
                DebugLog.e("TRAJETS", "lecture trajet_raw.json échouée", e)
                null
            }
        }
        val itins = if (raw != null) {
            // Fuseau du pays du séjour passé par la modal : les horaires
            // s'affichent dans le fuseau du voyage, pas de l'appareil.
            val zone = intent.getStringExtra(EXTRA_ZONE)?.let { z ->
                try {
                    java.time.ZoneId.of(z)
                } catch (e: Exception) {
                    java.time.ZoneId.systemDefault()
                }
            } ?: java.time.ZoneId.systemDefault()
            Trajets.parseItineraires(raw, zone)
        } else emptyList()
        DebugLog.i("TRAJETS", "fenêtre itinéraires : ${if (itins.size == 1) "1 proposition" else "${itins.size} propositions"}")

        if (itins.isEmpty()) {
            binding.container.addView(note("Aucun itinéraire trouvé.", 15f))
            return
        }
        binding.container.addView(
            note("Choisis un itinéraire : il sera enregistré comme étape de la journée.", 13f)
        )
        for ((k, it) in itins.withIndex()) {
            binding.container.addView(carte(k, it, raw, journeeId))
        }
        binding.container.addView(
            note("\nDonnées : Transitous.org + OpenStreetMap", 11f)
        )
    }

    private fun couleur(attr: Int): Int {
        val ta = obtainStyledAttributes(intArrayOf(attr))
        val c = ta.getColor(0, 0x757575)
        ta.recycle()
        return c
    }

    /** Sérialise l'itinéraire choisi pour l'afficher dans le détail de trajet. */
    private fun itinToJson(
        itin: Trajets.ItineraireTrajet, traceId: Long = -1L,
        geoLegs: List<List<DoubleArray>> = emptyList()
    ): String {
        val j = org.json.JSONObject()
        j.put("dureeMin", itin.dureeMin)
        j.put("depart", itin.depart)
        j.put("arrivee", itin.arrivee)
        j.put("transfers", itin.transfers)
        // Extrémités + id du tracé : pour la carte du détail et le nettoyage.
        j.put("de", org.json.JSONArray().put(fromLat).put(fromLon))
        j.put("arr", org.json.JSONArray().put(toLat).put(toLon))
        if (traceId > 0) j.put("traceId", traceId)
        // Géométries par leg : pour un tracé par mode sur la carte du détail.
        if (geoLegs.isNotEmpty()) {
            val jlg = org.json.JSONArray()
            for (lg in geoLegs) {
                val jp = org.json.JSONArray()
                for (p in lg) jp.put(org.json.JSONArray().put(p[0]).put(p[1]))
                jlg.put(jp)
            }
            j.put("legsGeo", jlg)
        }
        val jl = org.json.JSONArray()
        for (l in itin.legs) {
            val o = org.json.JSONObject()
            o.put("mode", l.mode)
            o.put("ligne", l.ligne)
            o.put("de", l.de)
            o.put("a", l.a)
            o.put("dureeMin", l.dureeMin)
            o.put("debut", l.debut)
            o.put("fin", l.fin)
            o.put("direction", l.direction)
            o.put("operateur", l.operateur)
            o.put("codeDe", l.codeDe)
            o.put("codeA", l.codeA)
            o.put("nbArrets", l.nbArrets)
            jl.put(o)
        }
        j.put("legs", jl)
        return j.toString()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Numéro d'étape lu dans le libellé du point (« 3. Nom »), sinon null. */
    private fun numLabel(label: String?): Int? =
        label?.let { Regex("^\\s*(\\d+)\\s*\\.").find(it)?.groupValues?.get(1)?.toIntOrNull() }

    /** Le libellé du point commence par l'emoji hôtel. */
    private fun estHotelLabel(label: String?) = label?.trim()?.startsWith("🏨") == true

    /** Nom du point sans préfixe (emoji hôtel ni « 3. ») : contenu des bulles. */
    private fun nomPoint(label: String?): String =
        label?.trim()
            ?.replaceFirst(Regex("^\\p{So}+\\s*"), "")
            ?.replaceFirst(Regex("^\\d+\\.\\s*"), "")
            ?.trim()
            .orEmpty()

    private fun note(t: String, size: Float): TextView = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(mutedColor)
        setPadding(0, dp(10), 0, dp(4))
    }

    /** Maquette 1 : billet + carte du tracé + bouton, dans un seul bloc. */
    private fun carte(
        k: Int, itin: Trajets.ItineraireTrajet, raw: String?, journeeId: Long
    ): LinearLayout {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_ticket)
            setPadding(dp(18), dp(16), dp(18), dp(14))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            layoutParams = lp
        }

        // Billet maquette 3 (contenu sans décor : le bloc le fournit).
        val j = org.json.JSONObject(itinToJson(itin))
        block.addView(BilletViews.contenu(this, j, footer = false))

        // Carte du tracé encaissée dans le bloc, coins arrondis.
        val geo = Trajets.geoItineraire(raw, k).map { GeoPoint(it[0], it[1]) }
        val de = GeoPoint(fromLat, fromLon)
        val arr = GeoPoint(toLat, toLon)
        // Contenu des bulles d'extrémité : numéro d'étape ou hôtel (jamais vide).
        val numFrom = numLabel(fromLabel)
        val hotelFrom = estHotelLabel(fromLabel)
        val numTo = numLabel(toLabel)
        val hotelTo = estHotelLabel(toLabel)

        fun bullesExtremites(
            carte: org.osmdroid.views.MapView, g: GeoPoint, num: Int?, hotel: Boolean,
            titre: String
        ) {
            carte.overlays.addAll(
                MiniCarte.marqueursExtremite(carte, g, num, hotel).map {
                    MiniCarte.avecBulle(carte, it, titre)
                }
            )
        }

        // Titre des bulles : le nom du point lui-même.
        val titreFrom = nomPoint(fromLabel)
            .ifEmpty { if (hotelFrom) "Hôtel" else "Étape n°${numFrom ?: 1}" }
        val titreTo = nomPoint(toLabel)
            .ifEmpty { if (hotelTo) "Hôtel" else "Étape n°${numTo ?: 1}" }
        val holder = com.google.android.material.card.MaterialCardView(this).apply {
            radius = dp(12).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            layoutParams = lp
        }
        val (cadreCarte, map) = MiniCarte.nouvelle(this, 170, surPleinEcran = {
            MiniCarte.pleinEcran(this, "Itinéraire n°${k + 1}") { m ->
                MiniCarte.tracer(m, geo)
                bullesExtremites(m, de, numFrom, hotelFrom, titreFrom)
                bullesExtremites(m, arr, numTo, hotelTo, titreTo)
                if (geo.size >= 2) MiniCarte.zoomApresMesure(m, geo)
                else MiniCarte.centreApresMesure(m, de)
            }
        })
        holder.addView(cadreCarte)
        block.addView(holder)
        maps.add(map)
        MiniCarte.tracer(map, geo)
        bullesExtremites(map, de, numFrom, hotelFrom, titreFrom)
        bullesExtremites(map, arr, numTo, hotelTo, titreTo)
        if (geo.size >= 2) MiniCarte.zoomApresMesure(map, geo)
        else MiniCarte.centreApresMesure(map, de)

        val btn = MaterialButton(this).apply {
            text = "Choisir ce trajet"
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            layoutParams = lp
        }
        btn.setOnClickListener { enregistrer(k, itin, raw) }
        block.addView(btn)
        return block
    }

    private fun enregistrer(
        k: Int, itin: Trajets.ItineraireTrajet, raw: String?
    ) {
        val journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1L)
        // La trace n'est mémorisée qu'au moment du CHOIX de l'itinéraire.
        val geo = Trajets.geoItineraire(raw, k)
        val traceId = if (geo.size >= 2) {
            db.memoriserTrace(journeeId, fromLat, fromLon, toLat, toLon, geo)
        } else -1L
        DebugLog.i("TRAJETS", "trajet n°${k + 1} choisi, trace=$traceId (${geo.size} points)")
        val premier = itin.legs.firstOrNull { l -> l.mode != "WALK" }
        // Le trajet démarre quand la dernière étape se termine (si fournie).
        val heure = fromHeure ?: itin.depart.ifEmpty { null }
        val modes = itin.legs.map { l -> Trajets.emojiMode(l.mode) }.distinct().joinToString(" ")
        val lieu = if (premier != null) {
            "${Trajets.emojiMode(premier.mode)} ${premier.ligne} · ${premier.de} → ${premier.a}"
        } else {
            "Trajet à pied ≈ ${itin.dureeMin} min"
        }
        // Résumé court pour la liste des étapes (pas le détail complet) :
        // un trajet 100 % à pied affiche sa distance, pas des correspondances.
        val pied = itin.legs.isNotEmpty() && itin.legs.all { it.mode.equals("WALK", true) }
        val milieu = if (pied) {
            libelleDistanceBrute(haversineKm(fromLat, fromLon, toLat, toLon)) ?: ""
        } else if (itin.transfers == 0) "0 correspondance"
        else if (itin.transfers == 1) "1 correspondance"
        else "${itin.transfers} correspondances"
        val resume = "≈ ${itin.dureeMin} min · ${itin.depart} → ${itin.arrivee} · " +
            "$milieu · $modes"
        // Le trajet doit apparaître juste avant l'étape d'arrivée (si on la reconnaît).
        val etapeArrivee = db.etapes(journeeId).firstOrNull { e ->
            e.lat != null && e.lon != null &&
                Math.hypot(e.lat - toLat, e.lon - toLon) < 0.0005
        }
        val rang = etapeArrivee?.heure?.let { h ->
            val m = Trajets.hhmmToMin(h)
            if (m != null) m - 1.0 else null
        }

        fun enregistrer(modifierHeureEtape: Boolean) {
            if (modifierHeureEtape && etapeArrivee != null) {
                db.updateEtape(
                    etapeArrivee.id, itin.arrivee, etapeArrivee.lieu,
                    etapeArrivee.description, etapeArrivee.lat, etapeArrivee.lon,
                    etapeArrivee.documentId, etapeArrivee.heureFin, etapeArrivee.rang
                )
                DebugLog.i("TRAJETS", "heure de l'étape ${etapeArrivee.id} ajustée à ${itin.arrivee}")
            }
            db.insertEtape(journeeId, heure, lieu, resume, toLat, toLon, null, null, rang,
                etapeArrivee?.ordre?.minus(0.5), itinToJson(itin, traceId, Trajets.legsGeo(raw, k)))
            DebugLog.i("TRAJETS", "trajet n°${k + 1} enregistré comme étape (journée $journeeId, rang=$rang)")
            Toast.makeText(this, "Trajet enregistré dans la journée", Toast.LENGTH_SHORT).show()
            // Résultat positif : la modal de recherche de trajet (côté journée)
            // se ferme quand l'utilisateur revient.
            setResult(RESULT_OK)
            finish()
        }

        // Si l'arrivée du trajet dépasse l'heure prévue de l'étape d'arrivée,
        // on prévient et on propose d'ajuster cette heure.
        val minArr = Trajets.hhmmToMin(itin.arrivee)
        val minDest = Trajets.hhmmToMin(etapeArrivee?.heure)
        if (minArr != null && minDest != null && minArr > minDest) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Arrivée tardive")
                .setMessage(
                    "Le trajet arrive à ${itin.arrivee}, mais " +
                        "« ${etapeArrivee?.lieu ?: "l'étape"} » est prévue à ${etapeArrivee?.heure}.\n\n" +
                        "Modifier le début de cette étape à ${itin.arrivee} ?"
                )
                .setPositiveButton("Confirmer") { _, _ -> enregistrer(true) }
                .setNegativeButton("Garder l'heure") { _, _ -> enregistrer(false) }
                .show()
        } else {
            enregistrer(false)
        }
    }

    override fun onResume() {
        super.onResume()
        maps.forEach { it.onResume() }
    }

    override fun onPause() {
        super.onPause()
        maps.forEach { it.onPause() }
    }

    override fun onDestroy() {
        maps.forEach { it.onDetach() }
        super.onDestroy()
    }
}