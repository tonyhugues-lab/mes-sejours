package com.aurel.sejours

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aurel.sejours.data.Db
import com.aurel.sejours.data.Sejour
import com.aurel.sejours.databinding.ActivityMainBinding
import com.aurel.sejours.databinding.ItemSejourBinding
import com.aurel.sejours.util.Dates
import com.aurel.sejours.util.decoderEchantillonne
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var db: Db
    private lateinit var binding: ActivityMainBinding
    private val sejours = ArrayList<Sejour>()
    private lateinit var adapter: SejourAdapter

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importer(uri)
        }

    private fun importer(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()
                ?.use { it.readText() }
                ?: throw IllegalStateException("Lecture impossible")
            SejourJson.importJson(db, text, filesDir)
            toast("Séjour importé")
            refresh()
        } catch (e: Exception) {
            DebugLog.e("APP", "import JSON échoué", e)
            toast("Import impossible : ${e.message}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = Db.of(this)
        setSupportActionBar(binding.toolbar)
        UpdateChecker.verifier(this)

        adapter = SejourAdapter()
        binding.rvSejours.layoutManager = LinearLayoutManager(this)
        binding.rvSejours.adapter = adapter

        binding.fabAddSejour.setOnClickListener {
            startActivity(Intent(this, SejourEditActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_apropos -> {
                startActivity(Intent(this, AboutActivity::class.java))
                true
            }
            R.id.action_debug -> {
                startActivity(Intent(this, DebugActivity::class.java))
                true
            }
            R.id.action_importer -> {
                importLauncher.launch(arrayOf("*/*"))
                true
            }
            R.id.action_theme -> {
                choisirTheme()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun choisirTheme() {
        val options = arrayOf("Clair", "Sombre", "Système (suit le téléphone)")
        val idx = when (AppThemes.lire(this)) {
            "light" -> 0
            "dark" -> 1
            else -> 2
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Thème de l'app")
            .setSingleChoiceItems(options, idx) { d, which ->
                val nom = when (which) {
                    0 -> "light"
                    1 -> "dark"
                    else -> "system"
                }
                d.dismiss()
                AppThemes.appliquer(this, nom)
            }
            .show()
    }

    private fun refresh() {
        sejours.clear()
        sejours.addAll(db.sejours())
        adapter.notifyDataSetChanged()
        binding.empty.visibility = if (sejours.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun confirmerSuppression(sejour: Sejour) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Supprimer « ${sejour.nom} » ?")
            .setMessage("Les documents, journées et itinéraires de ce séjour seront supprimés.")
            .setPositiveButton("Supprimer") { _, _ ->
                db.deleteSejour(sejour.id)
                File(filesDir, "docs/${sejour.id}").deleteRecursively()
                File(filesDir, "couvertures/sejour_${sejour.id}.jpg").delete()
                refresh()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    inner class SejourAdapter : RecyclerView.Adapter<SejourAdapter.VH>() {

        inner class VH(val b: ItemSejourBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemSejourBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = sejours.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val s = sejours[position]
            val b = holder.b
            b.tvNom.text = s.nom
            b.tvDates.text = buildString {
                append("Du ${Dates.court(s.dateDebut)} au ${Dates.court(s.dateFin)}")
                s.pays?.let { append(" · $it") }
            }
            val nJours = Dates.dureeJours(s.dateDebut, s.dateFin)
            b.tvValJours.text = nJours.toString()
            b.tvValDocs.text = db.nbDocuments(s.id).toString()
            b.tvValJourn.text = db.nbJournees(s.id).toString()
            // Cover : image du séjour si présente, sinon dégradé de repli.
            val f = s.couverture?.let { java.io.File(it) }?.takeIf { it.exists() }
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
            b.root.setOnClickListener {
                val i = Intent(this@MainActivity, SejourActivity::class.java)
                i.putExtra(SejourActivity.EXTRA_SEJOUR_ID, s.id)
                startActivity(i)
            }
            // Appui long : menu Modifier / Supprimer (à la place des boutons).
            b.root.setOnLongClickListener {
                androidx.appcompat.widget.PopupMenu(this@MainActivity, b.root).apply {
                    menu.add(0, 1, 0, "Modifier")
                    menu.add(0, 2, 1, "Supprimer")
                    setOnMenuItemClickListener { item ->
                        when (item.itemId) {
                            1 -> {
                                val i = Intent(
                                    this@MainActivity,
                                    SejourEditActivity::class.java
                                )
                                i.putExtra(SejourEditActivity.EXTRA_SEJOUR_ID, s.id)
                                startActivity(i)
                            }
                            2 -> confirmerSuppression(s)
                        }
                        true
                    }
                    show()
                }
                true
            }
        }
    }
}