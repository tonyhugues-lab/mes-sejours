package com.aurel.sejours

import android.content.Intent
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.DocumentType
import com.aurel.sejours.data.Etape
import com.aurel.sejours.databinding.DialogTrajetBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Dialogue « Trajet entre deux points », extrait de [JourneeActivity] :
 * construction des points (hôtel puis étapes numérotées), sélecteurs
 * départ/arrivée, heure de départ dérivée (aides pures dans
 * [TrajetPlanning]), calcul à pied (OSRM) ou transports (MOTIS) et
 * ouverture de la fenêtre de sélection d'itinéraire.
 *
 * Le comportement visible est strictement celui de l'ancienne
 * [JourneeActivity.ouvrirTrajets] ; seule la place change.
 */
class DialogueTrajets(
    private val activity: FragmentActivity,
    private val db: Db,
    private val sejourId: Long,
    private val journeeId: Long,
    private val dateJournee: String,
    private val etapes: List<Etape>,
    private val estTrajet: (Etape) -> Boolean,
    private val surFermeture: () -> Unit
) {

    /** Ouvre le dialogue et branche tous ses contrôles. */
    fun ouvrir() {
        val pts = ArrayList<Trajets.PointJournee>()
        val sources = ArrayList<Any?>() // étape ou document à l'origine de chaque point
        val docs = db.documents(sejourId)
        // L'hôtel apparaît en premier dans la liste des points.
        for (d in docs) {
            if (d.type == DocumentType.HOTEL &&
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
        val labels = pts.map { it.label }
        val b = DialogTrajetBinding.inflate(activity.layoutInflater)
        val adapt = ArrayAdapter(activity, android.R.layout.simple_list_item_1, labels.toTypedArray())
        b.actFrom.setAdapter(adapt)
        b.actFrom.setText(labels[0], false)
        // Par défaut, arrivée = l'étape 1 (première étape avec position).
        val etape1 = etapes.firstOrNull { e -> !estTrajet(e) && e.lat != null && e.lon != null }
        val ti = TrajetPlanning.idxArriveeDefaut(pts, etape1)
        b.actTo.setAdapter(adapt)
        b.actTo.setText(labels[ti], false)

        // Heure de départ : heure de FIN du point de départ ; s'il n'en a pas
        // (hôtel par exemple), heure du point d'arrivée moins 45 minutes.
        // Recalculée à chaque changement de point, initialisée à l'ouverture.
        var heureDep: String? = null
        var heureDepManuelle = false // posée par le sélecteur d'heure
        fun idxFrom() = TrajetPlanning.idx(labels, b.actFrom.text.toString())
        fun idxTo() = TrajetPlanning.idx(labels, b.actTo.text.toString())
        fun majHeureDep() {
            b.btnHeureDep.text = if (heureDep == null)
                "Heure de départ (facultatif)"
            else "Heure de départ : $heureDep"
        }
        fun calculeHeureDep() {
            heureDep = TrajetPlanning.heureDepartDerivee(sources, idxFrom(), idxTo())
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
            val picker = MaterialTimePicker.Builder()
                .setHour(h.coerceIn(0, 23)).setMinute(m)
                .setTimeFormat(if (android.text.format.DateFormat.is24HourFormat(activity))
                    TimeFormat.CLOCK_24H
                else TimeFormat.CLOCK_12H)
                .build()
            picker.addOnPositiveButtonClickListener {
                heureDep = String.format(java.util.Locale.ROOT, "%02d:%02d", picker.hour, picker.minute)
                heureDepManuelle = true
                majHeureDep()
            }
            picker.show(activity.supportFragmentManager, "heureDep")
        }

        b.btnCalculer.setOnClickListener {
            val fi = idxFrom()
            val ti2 = idxTo()
            if (fi == ti2) {
                b.tvResult.text = "Choisissez deux points différents."
                return@setOnClickListener
            }
            val p1 = pts[fi]
            val p2 = pts[ti2]
            b.tvResult.text = "Calcul en cours…"
            if (b.rbPied.isChecked) {
                // Calcul à pied (OSRM) dans une coroutine annulée à la
                // destruction de l'activité (lifecycleScope) : message et
                // géométrie en IO, puis mise à jour de l'UI sur le fil
                // principal.
                activity.lifecycleScope.launch {
                    val (msg, geoMin) = withContext(Dispatchers.IO) {
                        Trajets.piedMessage(p1.lat, p1.lon, p2.lat, p2.lon) to
                            Trajets.piedGeoSync(p1.lat, p1.lon, p2.lat, p2.lon)
                    }
                    b.tvResult.text = msg
                    val (geo, min) = geoMin ?: (emptyList<DoubleArray>() to 0)
                    if (geo.size >= 2) {
                        // Le trajet à pied passe par la fenêtre de sélection
                        // (« Choisir ce trajet ») comme bus/train.
                        // La trace n'est mémorisée qu'au CHOIX de l'itinéraire.
                        val debut = heureDep ?: Trajets.heureMaintenant()
                        val j = Trajets.jsonPied(
                            dateJournee, debut, if (min > 0) min else 1,
                            labels.getOrNull(fi) ?: "Départ", labels.getOrNull(ti2) ?: "Arrivée",
                            geo
                        )
                        val fPied = File(activity.filesDir, "trajet_pied.json")
                        fPied.writeText(j)
                        ouvrirPicker(fPied.absolutePath, p1, p2, heureDep)
                    }
                }
            } else {
                val etapeFrom = TrajetPlanning.proche(sources, p1.lat, p1.lon)
                val etapeTo = TrajetPlanning.proche(sources, p2.lat, p2.lon)
                // Le trajet peut débuter quand la dernière étape se termine ;
                // l'utilisateur peut imposer une heure de départ.
                val departSouhaitee = heureDep ?: (etapeFrom?.heureFin ?: etapeFrom?.heure)
                val arriveeSouhaitee = if (heureDepManuelle) null else etapeTo?.heure
                DebugLog.i("TRAJETS", "étapes liées : from=${etapeFrom?.heure}→${etapeFrom?.heureFin} " +
                    "to=${etapeTo?.heure} · depart=$departSouhaitee arrivee=$arriveeSouhaitee")
                // Plan MOTIS dans une coroutine annulée à la destruction de
                // l'activité (lifecycleScope) : calcul en IO, puis ouverture
                // de la fenêtre sur le fil principal.
                activity.lifecycleScope.launch {
                    val (raw, fallback) = withContext(Dispatchers.IO) {
                        Trajets.planTransportsSync(
                            p1.lat, p1.lon, p2.lat, p2.lon, dateJournee,
                            departSouhaitee, arriveeSouhaitee
                        )
                    }
                    if (raw == null) {
                        b.tvResult.text = fallback ?: "Aucun itinéraire trouvé."
                    } else {
                        DebugLog.i("TRAJETS", "ouverture fenêtre itinéraires")
                        b.tvResult.text = "Itinéraires ouverts dans la fenêtre dédiée."
                        // Le JSON brut MOTIS peut être très volumineux : on le passe
                        // par fichier (un Intent trop gros fait planer l'app).
                        val fRaw = File(activity.filesDir, "trajet_raw.json")
                        fRaw.writeText(raw)
                        ouvrirPicker(fRaw.absolutePath, p1, p2, departSouhaitee)
                    }
                }
            }
        }
        val dlg = MaterialAlertDialogBuilder(activity)
            .setTitle("Trajet entre deux points")
            .setView(b.root)
            .setPositiveButton("Fermer", null)
            .show()
        // Rafraîchit la journée quelle que soit la façon de fermer (Fermer ou retour).
        dlg.setOnDismissListener { surFermeture() }
    }

    /** Ouvre la fenêtre de sélection d'itinéraire avec le JSON brut passé par fichier. */
    private fun ouvrirPicker(
        rawFile: String,
        p1: Trajets.PointJournee,
        p2: Trajets.PointJournee,
        heureDep: String?
    ) {
        val i = Intent(activity, TrajetPickerActivity::class.java)
        i.putExtra(TrajetPickerActivity.EXTRA_RAW_FILE, rawFile)
        i.putExtra(TrajetPickerActivity.EXTRA_JOURNEE_ID, journeeId)
        i.putExtra(TrajetPickerActivity.EXTRA_TO_LAT, p2.lat)
        i.putExtra(TrajetPickerActivity.EXTRA_TO_LON, p2.lon)
        i.putExtra(TrajetPickerActivity.EXTRA_FROM_LAT, p1.lat)
        i.putExtra(TrajetPickerActivity.EXTRA_FROM_LON, p1.lon)
        i.putExtra(TrajetPickerActivity.EXTRA_FROM_HEURE, heureDep)
        i.putExtra(TrajetPickerActivity.EXTRA_FROM_LABEL, p1.label)
        i.putExtra(TrajetPickerActivity.EXTRA_TO_LABEL, p2.label)
        activity.startActivity(i)
    }

    private fun toast(msg: String) =
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
}