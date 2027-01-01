package com.aurel.sejours

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.DocumentItem
import com.aurel.sejours.data.Journee
import com.aurel.sejours.data.Sejour
import com.aurel.sejours.databinding.ActivitySejourBinding
import com.aurel.sejours.databinding.ItemDocumentBinding
import com.aurel.sejours.databinding.ItemJourneeBinding
import com.aurel.sejours.util.Dates
import com.aurel.sejours.util.decoderEchantillonne
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SejourActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SEJOUR_ID = "sejour_id"
    }

    private lateinit var db: Db
    private lateinit var binding: ActivitySejourBinding
    private var sejourId: Long = -1
    private lateinit var sejour: Sejour
    private val documents = ArrayList<DocumentItem>()
    private val journees = ArrayList<Journee>()
    private var ongletCourant = 0

    private lateinit var docsAdapter: DocumentAdapter
    private lateinit var joursAdapter: JourneeAdapter

    private var exportEnAttente: String? = null
    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val uri = r.data?.data
            val json = exportEnAttente
            exportEnAttente = null
            if (uri != null && json != null) {
                try {
                    contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                    toast("Séjour exporté")
                } catch (e: Exception) {
                    DebugLog.e("APP", "export JSON échoué", e)
                    toast("Export impossible : ${e.message}")
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySejourBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = Db.of(this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }
        sejourId = intent.getLongExtra(EXTRA_SEJOUR_ID, -1)

        docsAdapter = DocumentAdapter()
        binding.rvDocuments.layoutManager = LinearLayoutManager(this)
        binding.rvDocuments.adapter = docsAdapter

        joursAdapter = JourneeAdapter()
        binding.rvJournees.layoutManager = LinearLayoutManager(this)
        binding.rvJournees.adapter = joursAdapter
        attacherDragJournees()

        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = basculerOnglet(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        basculerOnglet(0)

        binding.fab.setOnClickListener {
            if (ongletCourant == 0) {
                val i = Intent(this, JourneeEditActivity::class.java)
                i.putExtra(JourneeEditActivity.EXTRA_SEJOUR_ID, sejourId)
                startActivity(i)
            } else {
                val i = Intent(this, DocumentEditActivity::class.java)
                i.putExtra(DocumentEditActivity.EXTRA_SEJOUR_ID, sejourId)
                startActivity(i)
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_sejour, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_modifier -> {
                val i = Intent(this, SejourEditActivity::class.java)
                i.putExtra(SejourEditActivity.EXTRA_SEJOUR_ID, sejourId)
                startActivity(i)
                true
            }
            R.id.action_exporter -> {
                exporterSejour()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun basculerOnglet(position: Int) {
        ongletCourant = position
        binding.rvJournees.visibility = if (position == 0) View.VISIBLE else View.GONE
        binding.containerJournees.visibility = if (position == 0) View.VISIBLE else View.GONE
        binding.rvDocuments.visibility = if (position == 1) View.VISIBLE else View.GONE
        majVides()
        invalidateOptionsMenu()
    }

    /** Le texte « vide » n'apparaît que sur l'onglet concerné. */
    private fun majVides() {
        binding.emptyDocs.visibility =
            if (ongletCourant == 1 && documents.isEmpty()) View.VISIBLE else View.GONE
        binding.emptyJours.visibility =
            if (ongletCourant == 0 && journees.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    /** Glisser-déposer des journées : appui long puis déplacement ; à la
     *  libération, les dates sont redistribuées selon la nouvelle position. */
    private fun attacherDragJournees() {
        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or
                ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0
        ) {
            override fun onMove(
                rv: RecyclerView,
                source: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = source.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from < 0 || to < 0 || from == to) return false
                val tmp = journees.removeAt(from)
                journees.add(to, tmp)
                joursAdapter.notifyItemMoved(from, to)
                return true
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}

            override fun isLongPressDragEnabled() = true

            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, state: Int) {
                super.onSelectedChanged(vh, state)
                vh?.itemView?.alpha = if (state == ItemTouchHelper.ACTION_STATE_IDLE) 1f else 0.6f
            }

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                vh.itemView.alpha = 1f
                persisterOrdre()
            }
        }
        ItemTouchHelper(callback).attachToRecyclerView(binding.rvJournees)
    }

    /** Après un déplacement : la journée en position i reçoit la date qui
     *  était en position i (ordre chronologique conservé). */
    private var ordreAvant: Map<Long, String>? = null

    private fun persisterOrdre() {
        val dates = db.journees(sejourId).map { it.date }
        val deplaces = journees.indices.filter { i ->
            i < dates.size && journees[i].date != dates[i]
        }
        if (deplaces.isEmpty()) return
        ordreAvant = db.journees(sejourId).associate { it.id to it.date }
        for (i in deplaces) {
            val j = journees[i]
            db.updateJournee(
                j.id, dates[i], j.nom,
                j.departNom, j.departLat, j.departLon,
                j.arriveeNom, j.arriveeLat, j.arriveeLon,
                j.couverture, j.traceJson
            )
        }
        // Les journées ont changé de date : l'hôtel doit suivre.
        val (tOrdre, _) = db.resynchroniserHotels(sejourId)
        if (tOrdre > 0) {
            toast(
                if (tOrdre == 1) "1 trajet lié à l'hôtel supprimé : la journée est sortie de son séjour hôtelier."
                else "$tOrdre trajets liés à l'hôtel supprimés : la journée est sortie de son séjour hôtelier."
            )
        }
        refresh()
        controlerTrajetsApresOrdre()
    }

    /** Contrôle en tâche de fond que les trajets des journées déplacées
     *  restent disponibles à leur nouvelle date (MOTIS). En cas de problème,
     *  une fenêtre de récap propose d'annuler le déplacement. */
    private fun controlerTrajetsApresOrdre() {
        val avant = ordreAvant ?: return
        val taches = ArrayList<Triple<String, String, org.json.JSONArray>>()
        for (j in db.journees(sejourId)) {
            val ancienneDate = avant[j.id] ?: continue
            if (ancienneDate == j.date) continue // journée non déplacée
            for (e in db.etapes(j.id)) {
                val tj = e.trajetJson ?: continue
                try {
                    val o = org.json.JSONObject(tj)
                    val de = o.optJSONArray("de") ?: continue
                    val arr = o.optJSONArray("arr") ?: continue
                    var heure = e.heure
                    if (heure.isNullOrBlank()) {
                        val legs = o.optJSONArray("legs")
                        val d0 = legs?.optJSONObject(0)?.optString("debut")
                        heure = d0?.ifBlank { null }
                    }
                    taches.add(Triple(j.date, e.lieu ?: "trajet", org.json.JSONArray().put(de).put(arr).put(heure ?: "09:00")))
                } catch (ex: Exception) {
                    DebugLog.e("APP", "trajet illisible pour contrôle", ex)
                }
            }
        }
        if (taches.isEmpty()) return
        // Contrôle MOTIS en IO (coroutine annulée à la destruction de
        // l'activité via lifecycleScope), puis alerte sur le fil principal.
        lifecycleScope.launch {
            val problemes = withContext(Dispatchers.IO) {
                val problemes = ArrayList<String>()
                for ((date, label, t) in taches) {
                    val de = t.getJSONArray(0)
                    val arr = t.getJSONArray(1)
                    val heure = t.getString(2)
                    val v = try {
                        Trajets.verifierPlan(
                            de.getDouble(0), de.getDouble(1), arr.getDouble(0), arr.getDouble(1),
                            date, heure, com.aurel.sejours.data.ListePays.zoneDe(sejour.pays)
                        )
                    } catch (e: Exception) {
                        continue
                    }
                    when {
                        v.window || v.itineraries < 0 -> Unit // non vérifiable : on n'alarme pas
                        v.itineraries == 0 -> problemes.add(
                            "· ${Dates.court(date)} — $label : aucune ligne ne dessert ce trajet (zone non couverte)."
                        )
                        else -> {
                            val m1 = Trajets.hhmmToMin(heure)
                            val m2 = Trajets.hhmmToMin(v.firstDepart?.take(5))
                            if (m1 != null && m2 != null && Math.abs(m1 - m2) > 15) {
                                problemes.add(
                                    "· ${Dates.court(date)} — $label : horaires différents " +
                                        "(enregistré $heure, proposé ${v.firstDepart})."
                                )
                            }
                        }
                    }
                }
                problemes
            }
            if (problemes.isNotEmpty()) dialogProblemesTrajets(problemes)
        }
    }

    private fun dialogProblemesTrajets(problemes: List<String>) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Trajets à vérifier")
            .setMessage(
                "Après le déplacement des journées, le contrôle des trajets a détecté : \n\n" +
                    problemes.joinToString("\n") +
                    "\n\nAnnuler le nouvel ordre des journées ?"
            )
            .setPositiveButton("Annuler le déplacement") { _, _ -> annulerDeplacement() }
            .setNegativeButton("Garder le nouvel ordre", null)
            .show()
    }

    private fun annulerDeplacement() {
        val avant = ordreAvant ?: return
        ordreAvant = null
        for ((id, d) in avant) {
            val j = db.journee(id) ?: continue
            db.updateJournee(
                id, d, j.nom,
                j.departNom, j.departLat, j.departLon,
                j.arriveeNom, j.arriveeLat, j.arriveeLon,
                j.couverture, j.traceJson
            )
        }
        db.resynchroniserHotels(sejourId)
        refresh()
        toast("Ordre des journées restauré")
    }

    private fun refresh() {
        val s = db.sejour(sejourId)
        if (s == null) {
            finish()
            return
        }
        sejour = s
        supportActionBar?.title = s.nom
        supportActionBar?.subtitle = buildString {
            append("Du ${Dates.court(s.dateDebut)} au ${Dates.court(s.dateFin)}")
            s.pays?.let { append(" · $it") }
        }

        documents.clear()
        documents.addAll(db.documents(sejourId))
        docsAdapter.notifyDataSetChanged()

        journees.clear()
        journees.addAll(db.journees(sejourId))
        joursAdapter.notifyDataSetChanged()
        majVides()
    }

    private fun exporterSejour() {
        val json = try {
            SejourJson.exportJson(db, sejourId, filesDir)
        } catch (e: Exception) {
            DebugLog.e("APP", "export JSON échoué", e)
            toast("Export impossible : ${e.message}")
            return
        }
        exportEnAttente = json
        val nomFichier = "sejour-" + sejour.nom.replace(Regex("[^A-Za-z0-9À-ÿ._-]+"), "_") + ".json"
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_TITLE, nomFichier)
        exportLauncher.launch(i)
    }

    private fun ouvrirFichier(d: DocumentItem) {
        val path = d.fichier ?: return
        val f = File(path)
        if (!f.exists()) {
            toast("Fichier introuvable")
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            val nom = f.name.lowercase()
            val mime = when {
                nom.endsWith(".pdf") -> "application/pdf"
                nom.endsWith(".png") || nom.endsWith(".jpg") || nom.endsWith(".jpeg") -> "image/*"
                else -> contentResolver.getType(uri) ?: "*/*"
            }
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, mime)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        } catch (e: Exception) {
            toast("Aucune application pour ouvrir ce fichier")
        }
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    inner class DocumentAdapter : RecyclerView.Adapter<DocumentAdapter.VH>() {

        inner class VH(val b: ItemDocumentBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemDocumentBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = documents.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val d = documents[position]
            val b = holder.b
            b.tvEmoji.text = d.type.emoji
            b.tvNom.text = d.nom
            val dateTxt = Dates.court(d.date)
            b.tvDateHeure.text = buildString {
                if (dateTxt != null) append(dateTxt)
                if (d.heure != null) {
                    if (dateTxt != null) append(" ")
                    append(d.heure)
                }
                d.dateFin?.let { ef ->
                    val efTxt = Dates.court(ef)
                    if (efTxt != null) {
                        if (isNotEmpty()) append(" → ")
                        append(efTxt)
                        d.heureFin?.let { append(" à $it") }
                    }
                }
                if (isEmpty()) append("Date non précisée")
            }
            b.tvFichier.text = d.fichier?.let { File(it).name }
            b.tvFichier.visibility = if (d.fichier != null) View.VISIBLE else View.GONE
            b.btnOuvrir.visibility = if (d.fichier != null) View.VISIBLE else View.GONE
            b.btnOuvrir.setOnClickListener { ouvrirFichier(d) }
            b.root.setOnClickListener {
                val i = Intent(this@SejourActivity, DocumentEditActivity::class.java)
                i.putExtra(DocumentEditActivity.EXTRA_SEJOUR_ID, sejourId)
                i.putExtra(DocumentEditActivity.EXTRA_DOC_ID, d.id)
                startActivity(i)
            }
        }
    }

    inner class JourneeAdapter : RecyclerView.Adapter<JourneeAdapter.VH>() {

        inner class VH(val b: ItemJourneeBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemJourneeBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = journees.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val j = journees[position]
            val b = holder.b
            b.tvTitre.text = j.nom ?: "Journée du ${Dates.court(j.date)}"
            b.tvDate.text = Dates.court(j.date)
            // Cover : uniquement celle de la journée, sinon dégradé.
            // (la cover du séjour ne sert PAS aux journées)
            val f = j.couverture?.let { File(it) }?.takeIf { it.exists() }
            if (f != null) {
                // Downsampling : vignette de carte, la pleine résolution
                // n'apporte rien à l'affichage.
                b.imgCouverture.setImageBitmap(decoderEchantillonne(f.absolutePath))
                b.imgCouverture.visibility = View.VISIBLE
                b.viewFallback.visibility = View.GONE
            } else {
                b.imgCouverture.visibility = View.GONE
                b.viewFallback.visibility = View.VISIBLE
            }
            val nbEt = db.nbEtapesVisibles(j.id, sejour.id, j.date)
            b.chipEtapes.text = if (nbEt == 1) "1 étape" else "$nbEt étapes"
            val km = db.distanceJournee(j.id)
            b.chipKm.visibility = if (km >= 0.05) View.VISIBLE else View.GONE
            if (km >= 0.05) {
                b.chipKm.text = String.format(java.util.Locale.FRANCE, "%.1f km", km)
            }
            b.chipDepart.visibility = if (j.departNom != null) View.VISIBLE else View.GONE
            b.chipDepart.text = j.departNom ?: ""
            b.chipArrivee.visibility = if (j.arriveeNom != null) View.VISIBLE else View.GONE
            b.chipArrivee.text = j.arriveeNom ?: ""
            b.root.setOnClickListener {
                val i = Intent(this@SejourActivity, JourneeActivity::class.java)
                i.putExtra(JourneeActivity.EXTRA_JOURNEE_ID, j.id)
                i.putExtra(JourneeActivity.EXTRA_SEJOUR_ID, sejourId)
                startActivity(i)
            }
        }
    }
}