package com.aurel.sejours

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.DocumentItem
import com.aurel.sejours.databinding.ActivityJourneeEditBinding
import com.aurel.sejours.util.Dates
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class JourneeEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SEJOUR_ID = "sejour_id"
        const val EXTRA_JOURNEE_ID = "journee_id"
    }

    private lateinit var db: Db
    private lateinit var binding: ActivityJourneeEditBinding
    private var sejourId: Long = -1
    private var journeeId: Long = -1
    private var date: String? = null
    private var dateOriginale: String? = null
    private var departNom: String? = null
    private var departLat: Double? = null
    private var departLon: Double? = null
    private var arriveeNom: String? = null
    private var arriveeLat: Double? = null
    private var arriveeLon: Double? = null
    private var couverture: String? = null

    private val pickCouverture =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri == null) return@registerForActivityResult
            try {
                val dir = java.io.File(filesDir, "couvertures").apply { mkdirs() }
                val nom = if (journeeId > 0) "jour_$journeeId.jpg" else "cov_${System.currentTimeMillis()}.jpg"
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

    private val pickDepart = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            departLat = res.data?.getDoubleExtra("lat", 0.0)
            departLon = res.data?.getDoubleExtra("lon", 0.0)
            departNom = res.data?.getStringExtra("nom")?.ifEmpty { null } ?: "Lieu choisi"
            majDepart()
        }
    }

    private val pickArrivee = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            arriveeLat = res.data?.getDoubleExtra("lat", 0.0)
            arriveeLon = res.data?.getDoubleExtra("lon", 0.0)
            arriveeNom = res.data?.getStringExtra("nom")?.ifEmpty { null } ?: "Lieu choisi"
            majArrivee()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityJourneeEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = Db.of(this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }

        sejourId = intent.getLongExtra(EXTRA_SEJOUR_ID, -1)
        journeeId = intent.getLongExtra(EXTRA_JOURNEE_ID, -1)
        val sejour = db.sejour(sejourId)
        if (sejour == null) {
            finish()
            return
        }

        if (journeeId > 0) {
            supportActionBar?.title = "Modifier la journée"
            db.journee(journeeId)?.let { j ->
                date = j.date
                dateOriginale = j.date
                binding.etNom.setText(j.nom)
                departNom = j.departNom
                departLat = j.departLat
                departLon = j.departLon
                arriveeNom = j.arriveeNom
                arriveeLat = j.arriveeLat
                arriveeLon = j.arriveeLon
                couverture = j.couverture
            }
        } else {
            supportActionBar?.title = "Nouvelle journée"
            date = dateSuggeree(sejour.dateDebut, sejour.dateFin)
        }
        majDate()
        majDepart()
        majArrivee()

        binding.btnDate.setOnClickListener { choisirDate() }
        binding.btnDepart.setOnClickListener { choisirDepart() }
        binding.btnArrivee.setOnClickListener { choisirArrivee() }
        binding.btnEnregistrer.setOnClickListener { enregistrer() }
        binding.btnCouverture.setOnClickListener { pickCouverture.launch("image/*") }
        binding.btnInternet.setOnClickListener {
            val i = Intent(this, CoverPickerActivity::class.java)
            i.putExtra(CoverPickerActivity.EXTRA_QUERY, requeteDefaut())
            i.putExtra(
                CoverPickerActivity.EXTRA_COVER_NAME,
                if (journeeId > 0) "jour_$journeeId.jpg"
                else "cov_${System.currentTimeMillis()}.jpg"
            )
            pickInternet.launch(i)
        }
        binding.btnRetirerCouverture.setOnClickListener {
            couverture?.let { java.io.File(it).delete() }
            couverture = null
            majCouverture()
        }
        majCouverture()

        // Création : si la journée tombe pendant un séjour à l'hôtel (avec position GPS),
        // proposer sa position comme départ et arrivée.
        if (journeeId == -1L) {
            binding.root.post { proposerHotel() }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_form, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_supprimer)?.isVisible = journeeId > 0
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_supprimer && journeeId > 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Supprimer cette journée ?")
                .setMessage("L'itinéraire de cette journée sera supprimé.")
                .setPositiveButton("Supprimer") { _, _ ->
                    db.deleteJournee(journeeId)
                    finish()
                }
                .setNegativeButton("Annuler", null)
                .show()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun hotelsAvecPosition() = db.documents(sejourId)
        .filter { it.type == com.aurel.sejours.data.DocumentType.HOTEL && it.lat != null && it.lon != null }

    /** Propose l'hôtel couvrant la journée comme départ et arrivée (facultatif). */
    private fun proposerHotel(apres: (() -> Unit)? = null) {
        val d = date ?: return
        if (departLat != null && arriveeLat != null) return
        val h = db.hotelAssocie(sejourId, d) ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle("Hôtel pendant cette journée")
            .setMessage("Le ${Dates.longFr(d)} vous êtes à l'hôtel « ${h.nom} ».\n" +
                "Utiliser sa position comme point de départ et d'arrivée ?")
            .setPositiveButton("Oui") { _, _ ->
                departNom = h.nom
                departLat = h.lat
                departLon = h.lon
                arriveeNom = h.nom
                arriveeLat = h.lat
                arriveeLon = h.lon
                majDepart()
                majArrivee()
                apres?.invoke()
            }
            .setNegativeButton("Non") { _, _ -> apres?.invoke() }
            .show()
    }

    private fun majDepart() {
        binding.btnDepart.text = "Point de départ : ${departNom ?: "aucun"}"
    }

    private fun majArrivee() {
        binding.btnArrivee.text = "Point d'arrivée : ${arriveeNom ?: "aucun"}"
    }

    private fun majCouverture() {
        val f = couverture?.let { java.io.File(it) }?.takeIf { it.isFile }
        binding.btnRetirerCouverture.visibility =
            if (f == null) android.view.View.GONE else android.view.View.VISIBLE
        if (f == null) {
            binding.imgCouverture.setImageDrawable(null)
            binding.imgCouverture.visibility = android.view.View.GONE
            return
        }
        try {
            binding.imgCouverture.setImageBitmap(decodeEchantillon(f.absolutePath, 800))
            binding.imgCouverture.visibility = android.view.View.VISIBLE
        } catch (e: Exception) {
            DebugLog.e("APP", "aperçu couverture illisible", e)
            binding.imgCouverture.setImageDrawable(null)
            binding.imgCouverture.visibility = android.view.View.GONE
        }
    }

    /** Décode une image en la sous-échantillonnant : un aperçu 160 dp n'a pas
     *  besoin d'un bitmap de 12 Mpx en mémoire. */
    private fun decodeEchantillon(path: String, maxPx: Int): android.graphics.Bitmap? {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2
        return android.graphics.BitmapFactory.decodeFile(
            path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }

    /** Recherche par défaut : le lieu de la première étape « normale »
     *  (les trajets enregistrés comme étape sont ignorés). */
    private fun requeteDefaut(): String {
        if (journeeId <= 0) return ""
        val etapes = db.etapes(journeeId)
        val e = etapes.firstOrNull { it.trajetJson == null } ?: etapes.firstOrNull()
        return e?.lieu?.trim().orEmpty()
    }

    private fun choisirDepart() = choisirPoint(true)

    private fun choisirArrivee() = choisirPoint(false)

    private fun choisirPoint(depart: Boolean) {
        val hotels = hotelsAvecPosition()
        val etapes = if (journeeId > 0)
            db.etapes(journeeId).filter { !it.lieu.isNullOrBlank() }
        else emptyList()
        val items = ArrayList<String>()
        items.add("Aucun")
        for (e in etapes) items.add("📍 " + (e.heure?.let { "$it — " } ?: "") + e.lieu)
        for (h in hotels) items.add("🏨 ${h.nom}")
        items.add("Rechercher un lieu sur la carte…")
        val titre = if (depart) "Point de départ" else "Point d'arrivée"
        MaterialAlertDialogBuilder(this)
            .setTitle(titre)
            .setItems(items.toTypedArray()) { _, which ->
                when {
                    which == 0 -> {
                        if (depart) {
                            departNom = null; departLat = null; departLon = null
                        } else {
                            arriveeNom = null; arriveeLat = null; arriveeLon = null
                        }
                    }
                    which <= etapes.size -> {
                        val e = etapes[which - 1]
                        if (depart) {
                            departNom = e.lieu; departLat = e.lat; departLon = e.lon
                        } else {
                            arriveeNom = e.lieu; arriveeLat = e.lat; arriveeLon = e.lon
                        }
                    }
                    which <= etapes.size + hotels.size -> {
                        val h = hotels[which - etapes.size - 1]
                        if (depart) {
                            departNom = h.nom; departLat = h.lat; departLon = h.lon
                        } else {
                            arriveeNom = h.nom; arriveeLat = h.lat; arriveeLon = h.lon
                        }
                    }
                    else -> {
                        val i = Intent(this, MapPickerActivity::class.java)
                        db.sejour(sejourId)?.let { s ->
                            if (s.lat != null && s.lon != null) {
                                i.putExtra("clat", s.lat)
                                i.putExtra("clon", s.lon)
                                s.zoom?.let { i.putExtra("czoom", it) }
                            }
                        }
                        if (depart) pickDepart.launch(i) else pickArrivee.launch(i)
                        return@setItems
                    }
                }
                if (depart) majDepart() else majArrivee()
            }
            .show()
    }

    private fun dateSuggeree(debut: String, fin: String): String {
        val existantes = db.journeeDates(sejourId)
        for (d in Dates.plage(debut, fin)) {
            if (!existantes.contains(d)) return d
        }
        return Dates.aujourdhui()
    }

    private fun majDate() {
        binding.btnDate.text =
            if (date == null) "Choisir une date" else "Date : ${Dates.longFr(date)}"
    }

    private fun choisirDate() {
        val sejour = db.sejour(sejourId)
        val builder = MaterialDatePicker.Builder.datePicker()
            .setTitleText("Choisir une date")
        if (sejour != null) {
            // La journée ne peut pas sortir du séjour : minimum = premier jour.
            builder.setCalendarConstraints(
                CalendarConstraints.Builder()
                    .setStart(Dates.isoVersUtcMillis(sejour.dateDebut))
                    .setEnd(Dates.isoVersUtcMillis(sejour.dateFin))
                    .build()
            )
        }
        val sel = date ?: sejour?.dateDebut
        if (sel != null) builder.setSelection(Dates.isoVersUtcMillis(sel))
        val picker = builder.build()
        picker.addOnPositiveButtonClickListener { millis ->
            date = Dates.utcMillisVersIso(millis)
            majDate()
            // La nouvelle date peut tomber pendant un séjour à l'hôtel : re-proposer.
            if (journeeId == -1L) proposerHotel()
        }
        picker.show(supportFragmentManager, "date")
    }

    private fun enregistrer() {
        val d = date
        if (!Dates.valide(d)) {
            toast("Choisissez une date")
            return
        }
        val nom = binding.etNom.text?.toString()?.trim().orEmpty().ifEmpty { null }
        if (journeeId > 0) {
            db.updateJournee(journeeId, d!!, nom, departNom, departLat, departLon, arriveeNom, arriveeLat, arriveeLon, couverture)
        } else {
            if (db.journeeDates(sejourId).contains(d)) {
                toast("Une journée existe déjà pour cette date")
                return
            }
            db.insertJournee(sejourId, d!!, nom, departNom, departLat, departLon, arriveeNom, arriveeLat, arriveeLon, couverture)
        }
        // La date a pu changer : l'hôtel ne doit rester que sur les journées
        // couvertes par son séjour.
        val (trajSuppr, _) = db.resynchroniserHotels(sejourId)
        if (trajSuppr > 0) {
            toast(
                if (trajSuppr == 1) "1 trajet lié à l'hôtel supprimé : la date ne correspond plus à son séjour."
                else "$trajSuppr trajets liés à l'hôtel supprimés : la date ne correspond plus à son séjour."
            )
        }
        // Journée MODIFIÉE et déplacée dans la période de l'hôtel sans départ
        // hôtelier : on propose de repositionner l'hôtel.
        if (journeeId > 0 && dateOriginale != date && departLat == null &&
            db.hotelAssocie(sejourId, d) != null
        ) {
            proposerHotel { finish() }
        } else {
            finish()
        }
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}