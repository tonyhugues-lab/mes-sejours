package com.aurel.sejours

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.ListePays
import com.aurel.sejours.databinding.ActivitySejourEditBinding
import com.aurel.sejours.util.Dates

class SejourEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SEJOUR_ID = "sejour_id"
    }

    private lateinit var db: Db
    private lateinit var binding: ActivitySejourEditBinding
    private var sejourId: Long = -1
    private var dateDebut: String? = null
    private var dateFin: String? = null
    private var couverture: String? = null
    private var sejourNom: String? = null

    private val pickCouverture =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri == null) return@registerForActivityResult
            try {
                val dir = java.io.File(filesDir, "couvertures").apply { mkdirs() }
                val nom = if (sejourId > 0) "sejour_$sejourId.jpg"
                else "cov_${System.currentTimeMillis()}.jpg"
                val f = java.io.File(dir, nom)
                contentResolver.openInputStream(uri)?.use { input ->
                    f.outputStream().use { output -> input.copyTo(output) }
                } ?: return@registerForActivityResult
                couverture = f.absolutePath
                majCouverture()
            } catch (e: Exception) {
                DebugLog.e("APP", "copie couverture échouée", e)
                toast("Image illisible")
            }
        }

    private val pickInternet =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == RESULT_OK) {
                couverture = res.data?.getStringExtra(CoverPickerActivity.EXTRA_RESULT_PATH)
                majCouverture()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySejourEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = Db.of(this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.actPays.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, ListePays.noms)
        )
        binding.actPays.setOnClickListener { binding.actPays.showDropDown() }

        sejourId = intent.getLongExtra(EXTRA_SEJOUR_ID, -1)
        if (sejourId > 0) {
            supportActionBar?.title = "Modifier le séjour"
            db.sejour(sejourId)?.let { s ->
                binding.etNom.setText(s.nom)
                binding.actPays.setText(s.pays)
                dateDebut = s.dateDebut
                dateFin = s.dateFin
                couverture = s.couverture
                sejourNom = s.nom
            }
        } else {
            supportActionBar?.title = "Nouveau séjour"
        }
        majPeriode()
        majCouverture()

        binding.btnPeriode.setOnClickListener {
            RangePickerDialog.show(this, "Période du séjour", dateDebut, dateFin) { d1, d2 ->
                dateDebut = d1
                dateFin = d2
                majPeriode()
            }
        }
        binding.btnCouverture.setOnClickListener { pickCouverture.launch("image/*") }
        binding.btnInternet.setOnClickListener {
            val i = Intent(this, CoverPickerActivity::class.java)
            i.putExtra(
                CoverPickerActivity.EXTRA_QUERY,
                binding.actPays.text?.toString()?.trim().orEmpty()
            )
            i.putExtra(
                CoverPickerActivity.EXTRA_COVER_NAME,
                if (sejourId > 0) "sejour_$sejourId.jpg"
                else "cov_${System.currentTimeMillis()}.jpg"
            )
            pickInternet.launch(i)
        }
        binding.btnRetirerCouverture.setOnClickListener {
            couverture?.let { java.io.File(it).delete() }
            couverture = null
            majCouverture()
        }
        majBoutonCarteHorsLigne()
        binding.btnCarteHorsLigne.setOnClickListener { clicCarteHorsLigne() }
        // Bouton rouge « Supprimer ce séjour » en fin de formulaire (édition).
        if (sejourId > 0) {
            binding.btnSupprimerSejour.visibility = android.view.View.VISIBLE
            binding.btnSupprimerSejour.setOnClickListener { confirmerSuppressionSejour() }
        }
        binding.btnEnregistrer.setOnClickListener { enregistrer() }
    }

    private fun majCouverture() {
        binding.btnRetirerCouverture.visibility =
            if (couverture == null) android.view.View.GONE else android.view.View.VISIBLE
    }

    private fun majPeriode() {
        val d1 = dateDebut
        val d2 = dateFin
        binding.btnPeriode.text = if (d1 == null || d2 == null) {
            "Choisir la période"
        } else {
            val n = Dates.dureeJours(d1, d2)
            "Du ${Dates.court(d1)} au ${Dates.court(d2)} · ${Dates.joursTexte(n)}"
        }
    }

    private fun enregistrer() {
        val nom = binding.etNom.text?.toString()?.trim().orEmpty()
        if (nom.isEmpty()) {
            binding.tilNom.error = "Nom obligatoire"
            return
        }
        binding.tilNom.error = null
        val d1 = dateDebut
        val d2 = dateFin
        if (d1 == null || d2 == null || !Dates.valide(d1) || !Dates.valide(d2)) {
            toast("Choisissez la période du séjour")
            return
        }
        val saisie = binding.actPays.text?.toString()?.trim().orEmpty()
        val p = ListePays.parNom(saisie)
        val pays = p?.nom ?: saisie.ifEmpty { null }
        if (sejourId > 0) {
            db.updateSejour(sejourId, nom, d1, d2, pays, p?.lat, p?.lon, p?.zoom, couverture)
        } else {
            db.insertSejour(nom, d1, d2, pays, p?.lat, p?.lon, p?.zoom, couverture)
        }
        finish()
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun confirmerSuppressionSejour() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Supprimer « ${sejourNom.orEmpty()} » ?")
            .setMessage("Tous les documents, journées et itinéraires seront supprimés.")
            .setPositiveButton("Supprimer") { _, _ ->
                db.deleteSejour(sejourId)
                java.io.File(filesDir, "docs/$sejourId").deleteRecursively()
                java.io.File(filesDir, "couvertures/sejour_$sejourId.jpg").delete()
                finish()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    // ---------- Carte hors ligne : téléchargement / suppression ----------

    private var telechargementEnCours = false

    private fun majBoutonCarteHorsLigne() {
        binding.btnCarteHorsLigne.text = if (OfflineCarte.estPresent(this)) {
            "Supprimer la carte hors ligne (${OfflineCarte.formatTaille(OfflineCarte.tailleOctets(this))})"
        } else {
            "Télécharger la carte hors ligne"
        }
    }

    private fun clicCarteHorsLigne() {
        if (OfflineCarte.estPresent(this)) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Supprimer la carte hors ligne")
                .setMessage(
                    "Le pack (${OfflineCarte.formatTaille(OfflineCarte.tailleOctets(this))}) sera supprimé ; " +
                        "la carte redeviendra dépendante d'internet."
                )
                .setPositiveButton("Supprimer") { _, _ ->
                    OfflineCarte.supprimer(this)
                    majBoutonCarteHorsLigne()
                    toast("Carte hors ligne supprimée")
                }
                .setNegativeButton("Annuler", null)
                .show()
            return
        }
        val zone = OfflineCarte.zoneDePoints(Db.of(this).pointsDuSejour(sejourId))
        if (zone == null) {
            toast("Aucun point GPS dans ce séjour : zone à télécharger impossible à calculer")
            return
        }
        val tuiles = OfflineCarte.listeTuiles(zone)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Carte hors ligne")
            .setMessage(
                "Télécharger les tuiles de la zone du séjour :\n\n" +
                    "≈ ${tuiles.size} tuiles (≈ ${OfflineCarte.formatTaille(OfflineCarte.estimerOctets(tuiles.size))}), " +
                    "du zoom 6 au zoom 16 dans la limite.\n\n" +
                    "La carte s'affichera alors sans internet."
            )
            .setPositiveButton("Télécharger") { _, _ -> lancerTelechargement(zone) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun lancerTelechargement(zone: OfflineCarte.Zone) {
        if (telechargementEnCours) return
        telechargementEnCours = true
        binding.btnCarteHorsLigne.isEnabled = false
        val tv = android.widget.TextView(this).also {
            it.setPadding(64, 40, 64, 8)
            it.text = "Préparation…"
        }
        val dlg = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Téléchargement de la carte")
            .setView(tv)
            .setCancelable(false)
            .setNeutralButton("Annuler") { _, _ -> OfflineCarte.annule = true }
            .create()
        dlg.show()
        OfflineCarte.telecharger(
            this, zone,
            surProg = { fait, total -> tv.text = "Téléchargement… $fait/$total tuiles" },
            surFin = { ok, ko, _ ->
                telechargementEnCours = false
                binding.btnCarteHorsLigne.isEnabled = true
                if (dlg.isShowing) dlg.dismiss()
                when {
                    OfflineCarte.annule -> toast("Téléchargement annulé")
                    ok == 0 -> toast("Aucune tuile téléchargée (internet ?)")
                    else -> toast(
                        ("Carte hors ligne prête : ${OfflineCarte.formatTaille(OfflineCarte.tailleOctets(this))}") +
                            if (ko > 0) " ($ko tuiles en échec)" else ""
                    )
                }
                majBoutonCarteHorsLigne()
            }
        )
    }
}