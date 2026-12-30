package com.aurel.sejours

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.DocumentItem
import com.aurel.sejours.data.DocumentType
import com.aurel.sejours.databinding.ActivityDocumentEditBinding
import com.aurel.sejours.util.Dates
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class DocumentEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SEJOUR_ID = "sejour_id"
        const val EXTRA_DOC_ID = "doc_id"
        const val EXTRA_DOC_ID_RESULT = "doc_id_result"
    }

    private lateinit var db: Db
    private lateinit var binding: ActivityDocumentEditBinding
    private var sejourId: Long = -1
    private var docId: Long = -1
    private var typeChoisi = DocumentType.AVION
    private var date: String? = null
    private var heure: String? = null
    private var dateFin: String? = null
    private var heureFin: String? = null
    private var fichier: String? = null
    private var fichierOriginal: String? = null
    private var lat: Double? = null
    private var lon: Double? = null

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) copierFichier(uri)
    }

    private val pickPos = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            lat = res.data?.getDoubleExtra("lat", 0.0)
            lon = res.data?.getDoubleExtra("lon", 0.0)
            majPos()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDocumentEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = Db.of(this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }

        sejourId = intent.getLongExtra(EXTRA_SEJOUR_ID, -1)
        docId = intent.getLongExtra(EXTRA_DOC_ID, -1)
        if (sejourId <= 0) {
            finish()
            return
        }

        val types = DocumentType.values().sortedBy { it.label.lowercase() }
        val labels = types.map { it.label }
        binding.actType.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, labels))
        binding.actType.setOnItemClickListener { _, _, position, _ ->
            typeChoisi = types[position]
            majFinVis()
        }
        binding.actType.setOnClickListener { binding.actType.showDropDown() }

        if (docId > 0) {
            supportActionBar?.title = "Modifier le document"
            db.document(docId)?.let { d ->
                binding.etNom.setText(d.nom)
                typeChoisi = d.type
                binding.actType.setText(d.type.label, false)
                date = d.date
                heure = d.heure
                dateFin = d.dateFin
                heureFin = d.heureFin
                fichier = d.fichier
                fichierOriginal = d.fichier
                binding.etNotes.setText(d.notes)
                lat = d.lat
                lon = d.lon
            }
        } else {
            supportActionBar?.title = "Nouveau document"
        }

        majDateHeure()
        majFichier()
        majPos()
        majFin()
        majFinVis()

        binding.btnDate.setOnClickListener { choisirDate() }
        binding.btnHeure.setOnClickListener { choisirHeure() }
        binding.btnDateFin.setOnClickListener { choisirDateFin() }
        binding.btnHeureFin.setOnClickListener { choisirHeureFin() }
        binding.btnChooseFile.setOnClickListener { pickFile.launch(arrayOf("*/*")) }
        binding.btnOpenFile.setOnClickListener { fichier?.let { ouvrir(it) } }
        binding.btnRemoveFile.setOnClickListener {
            fichier = null
            majFichier()
        }
        binding.btnPickPos.setOnClickListener { choisirPos() }
        binding.btnClearPos.setOnClickListener {
            lat = null
            lon = null
            majPos()
        }
        binding.btnEnregistrer.setOnClickListener { enregistrer() }
    }

    private fun majPos() {
        binding.tvPos.text = if (lat != null && lon != null) {
            String.format(Locale.ROOT, "Position : %.5f, %.5f", lat, lon)
        } else {
            "Position non définie"
        }
        binding.btnClearPos.visibility = if (lat != null && lon != null) View.VISIBLE else View.GONE
    }

    private fun choisirPos() {
        val i = Intent(this, MapPickerActivity::class.java)
        // Position actuelle du document : le picker la centre et la dessine
        // avec le marqueur « goutte » au premier plan (même comportement que
        // l'écran d'édition d'étape).
        if (lat != null && lon != null) {
            i.putExtra("lat", lat)
            i.putExtra("lon", lon)
        }
        // Nom du document en cours : préremplit la recherche et sert de titre
        // au marqueur (même clé « nom » que pour une étape).
        binding.etNom.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            i.putExtra("nom", it)
        }
        db.sejour(sejourId)?.let { s ->
            if (s.lat != null && s.lon != null) {
                i.putExtra("clat", s.lat)
                i.putExtra("clon", s.lon)
                s.zoom?.let { i.putExtra("czoom", it) }
            }
        }
        pickPos.launch(i)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_form, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_supprimer)?.isVisible = docId > 0
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_supprimer && docId > 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Supprimer ce document ?")
                .setPositiveButton("Supprimer") { _, _ ->
                    db.deleteDocument(docId)
                    if (fichierOriginal != null) File(fichierOriginal!!).delete()
                    setResult(RESULT_OK)
                    finish()
                }
                .setNegativeButton("Annuler", null)
                .show()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun majDateHeure() {
        binding.btnDate.text =
            if (date == null) "Date (facultatif)" else "Date : ${Dates.court(date)}"
        binding.btnHeure.text =
            if (heure == null) "Heure (facultatif)" else "Heure : $heure"
    }

    private fun majFin() {
        binding.btnDateFin.text =
            if (dateFin == null) "Date de fin (facultatif)" else "Date de fin : ${Dates.court(dateFin)}"
        binding.btnHeureFin.text =
            if (heureFin == null) "Heure de fin (facultatif)" else "Heure de fin : $heureFin"
    }

    private fun majFinVis() {
        val v = if (typeChoisi == DocumentType.HOTEL || typeChoisi == DocumentType.AVION) View.VISIBLE else View.GONE
        binding.btnDateFin.visibility = v
        binding.btnHeureFin.visibility = v
    }

    private fun choisirDateFin() {
        val sel = dateFin ?: date ?: db.sejour(sejourId)?.dateDebut
        val picker = MaterialDatePicker.Builder.datePicker()
            .setSelection(Dates.isoVersUtcMillis(sel))
            .setTitleText("Date de fin (check-out)")
            .build()
        picker.addOnPositiveButtonClickListener { millis ->
            dateFin = Dates.utcMillisVersIso(millis)
            majFin()
        }
        picker.show(supportFragmentManager, "datefin")
    }

    private fun choisirHeureFin() {
        val nowH = Trajets.heureMaintenant().substringBefore(":").toIntOrNull() ?: 9
        val h = heureFin?.substringBefore(":")?.toIntOrNull() ?: nowH
        val m = heureFin?.substringAfter(":", "")?.toIntOrNull() ?: 0
        val picker = MaterialTimePicker.Builder().setHour(h).setMinute(m)
            .setTimeFormat(if (android.text.format.DateFormat.is24HourFormat(this))
                com.google.android.material.timepicker.TimeFormat.CLOCK_24H
            else com.google.android.material.timepicker.TimeFormat.CLOCK_12H).build()
        picker.addOnPositiveButtonClickListener {
            heureFin = String.format(Locale.ROOT, "%02d:%02d", picker.hour, picker.minute)
            majFin()
        }
        picker.show(supportFragmentManager, "heurefin")
    }

    private fun majFichier() {
        binding.tvFichier.text =
            fichier?.let { "Fichier : ${File(it).name}" } ?: "Aucun fichier choisi"
        binding.btnOpenFile.visibility = if (fichier != null) View.VISIBLE else View.GONE
        binding.btnRemoveFile.visibility = if (fichier != null) View.VISIBLE else View.GONE
    }

    private fun choisirDate() {
        val sel = date ?: db.sejour(sejourId)?.dateDebut
        val picker = MaterialDatePicker.Builder.datePicker()
            .setSelection(Dates.isoVersUtcMillis(sel))
            .setTitleText("Choisir une date")
            .build()
        picker.addOnPositiveButtonClickListener { millis ->
            date = Dates.utcMillisVersIso(millis)
            majDateHeure()
        }
        picker.show(supportFragmentManager, "date")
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
            majDateHeure()
        }
        picker.show(supportFragmentManager, "heure")
    }

    private fun copierFichier(uri: Uri) {
        try {
            var nomOrigine: String? = null
            val c = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (c != null) {
                try {
                    if (c.moveToFirst()) nomOrigine = c.getString(0)
                } finally {
                    c.close()
                }
            }
            val nettoye = (nomOrigine ?: "fichier").replace(Regex("[^A-Za-z0-9._-]"), "_")
            val dir = File(File(filesDir, "docs"), sejourId.toString())
            dir.mkdirs()
            val cible = File(dir, "${System.currentTimeMillis()}_$nettoye")
            val entree = contentResolver.openInputStream(uri)
            if (entree == null) {
                toast("Fichier illisible")
                return
            }
            entree.use { e ->
                FileOutputStream(cible).use { sortie -> e.copyTo(sortie) }
            }
            fichier = cible.absolutePath
            majFichier()
        } catch (e: Exception) {
            toast("Impossible de copier le fichier")
        }
    }

    private fun ouvrir(path: String) {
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

    private fun enregistrer() {
        val nom = binding.etNom.text?.toString()?.trim().orEmpty()
        if (nom.isEmpty()) {
            binding.tilNom.error = "Nom obligatoire"
            return
        }
        binding.tilNom.error = null
        val notes = binding.etNotes.text?.toString()?.trim().orEmpty().ifEmpty { null }
        val id: Long
        if (docId > 0) {
            db.updateDocument(docId, nom, typeChoisi, date, heure, fichier, notes, lat, lon, dateFin, heureFin)
            if (fichierOriginal != null && fichierOriginal != fichier) {
                File(fichierOriginal!!).delete()
            }
            id = docId
        } else {
            id = db.insertDocument(sejourId, nom, typeChoisi, date, heure, fichier, notes, lat, lon, dateFin, heureFin)
        }
        // Dates de l'hôtel modifiées : les journées doivent suivre.
        if (typeChoisi == DocumentType.HOTEL) {
            val (t, _) = db.resynchroniserHotels(sejourId)
            if (t > 0) {
                toast(
                    if (t == 1) "1 trajet lié à l'hôtel supprimé : la date ne correspond plus à son séjour."
                    else "$t trajets liés à l'hôtel supprimés : la date ne correspond plus à son séjour."
                )
            }
        }
        setResult(RESULT_OK, Intent().putExtra(EXTRA_DOC_ID_RESULT, id))
        finish()
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}