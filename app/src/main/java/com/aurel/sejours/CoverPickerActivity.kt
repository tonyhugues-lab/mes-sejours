package com.aurel.sejours

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aurel.sejours.databinding.ActivityCoverPickerBinding
import com.aurel.sejours.databinding.ItemCoverPickerBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Choix d'une image sur internet : recherche Openverse + défilement infini.
 *  L'image choisie est téléchargée dans « couvertures » et son chemin est
 *  renvoyé à l'écran d'édition (EXTRA_RESULT_PATH). */
class CoverPickerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_QUERY = "query"
        const val EXTRA_COVER_NAME = "cover_name"
        const val EXTRA_RESULT_PATH = "result_path"
    }

    private lateinit var binding: ActivityCoverPickerBinding
    private val urls = ArrayList<String>()
    private val bmps = HashMap<String, android.graphics.Bitmap?>()
    private var page = 0
    private var loading = false
    private var endReached = false
    private var coverName: String = "cov.jpg"
    private lateinit var adapter: ImgAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCoverPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }
        coverName = intent.getStringExtra(EXTRA_COVER_NAME)
            ?: "cov_${System.currentTimeMillis()}.jpg"
        binding.etQuery.setText(intent.getStringExtra(EXTRA_QUERY).orEmpty())
        binding.rvImages.layoutManager = GridLayoutManager(this, 2)
        adapter = ImgAdapter()
        binding.rvImages.adapter = adapter
        // Défilement infini : on charge la page suivante près de la fin.
        binding.rvImages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as GridLayoutManager
                if (lm.findLastVisibleItemPosition() >= urls.size - 6) chargerPage()
            }
        })
        binding.btnRechercher.setOnClickListener { lancerRecherche() }
        binding.etQuery.setOnEditorActionListener { _, _, _ ->
            lancerRecherche()
            true
        }
        chargerPage()
    }

    private fun lancerRecherche() {
        val q = binding.etQuery.text?.toString()?.trim().orEmpty()
        if (q.isEmpty()) {
            toast("Saisissez une recherche")
            return
        }
        urls.clear()
        bmps.clear()
        page = 0
        endReached = false
        adapter.notifyDataSetChanged()
        chargerPage()
    }

    private fun chargerPage() {
        if (loading || endReached) return
        val q = binding.etQuery.text?.toString()?.trim().orEmpty()
        if (q.isEmpty()) return
        loading = true
        binding.pbLoad.visibility = View.VISIBLE
        val p = page + 1
        // Recherche Openverse en IO (coroutine annulée à la destruction de
        // l'activité via lifecycleScope), puis mise à jour de la liste.
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { fetchUrls(q, p) }
            loading = false
            binding.pbLoad.visibility = View.GONE
            if (list.isNullOrEmpty()) {
                endReached = true
                binding.tvEmpty.visibility =
                    if (urls.isEmpty()) View.VISIBLE else View.GONE
            } else {
                endReached = false
                page = p
                val debut = urls.size
                urls.addAll(list)
                adapter.notifyItemRangeInserted(debut, list.size)
            }
        }
    }

    private fun fetchUrls(q: String, p: Int): List<String>? {
        return try {
            val enc = java.net.URLEncoder.encode(q, "utf-8")
            val u = URL("https://api.openverse.org/v1/images/?q=$enc&page_size=20&page=$p")
            val c = u.openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("User-Agent", "MesSejours/1.0 (application Android)")
            val text = c.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONObject(text).optJSONArray("results") ?: return null
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val url = arr.getJSONObject(i).optString("url")
                if (url.startsWith("http")) out.add(url)
            }
            out
        } catch (e: Exception) {
            DebugLog.e("COVERS", "recherche Openverse échouée", e)
            null
        }
    }

    /** Télécharge l'image choisie comme couverture et renvoie son chemin. */
    private fun choisir(url: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Utiliser cette image ?")
            .setMessage("L'image sera téléchargée et définie comme couverture.")
            .setPositiveButton("Télécharger") { _, _ ->
                val tv = android.widget.TextView(this).also {
                    it.setPadding(64, 40, 64, 8)
                    it.text = "Téléchargement…"
                }
                val dlg = MaterialAlertDialogBuilder(this)
                    .setTitle("Téléchargement")
                    .setView(tv)
                    .setCancelable(false)
                    .create()
                dlg.show()
                // Téléchargement en IO (coroutine annulée à la destruction de
                // l'activité via lifecycleScope), puis résultat sur le fil
                // principal.
                lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        try {
                            val c = URL(url).openConnection() as HttpURLConnection
                            c.connectTimeout = 15000
                            c.readTimeout = 30000
                            c.instanceFollowRedirects = true
                            val dir = java.io.File(filesDir, "couvertures").apply { mkdirs() }
                            val f = java.io.File(dir, coverName)
                            c.inputStream.use { input ->
                                f.outputStream().use { output -> input.copyTo(output) }
                            }
                            f.absolutePath
                        } catch (e: Exception) {
                            DebugLog.e("COVERS", "téléchargement échoué", e)
                            null
                        }
                    }
                    if (dlg.isShowing) dlg.dismiss()
                    if (ok == null) {
                        toast("Téléchargement impossible")
                    } else {
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(EXTRA_RESULT_PATH, ok)
                        )
                        finish()
                    }
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    inner class ImgAdapter : RecyclerView.Adapter<ImgAdapter.VH>() {

        inner class VH(val b: ItemCoverPickerBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemCoverPickerBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = urls.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val url = urls[position]
            val img = holder.b.img
            img.tag = url
            val cached = bmps[url]
            if (cached != null) {
                img.setImageBitmap(cached)
                return
            }
            img.setImageDrawable(null)
            // Décodeur d'image en IO (coroutine annulée à la destruction de
            // l'activité) ; le tag évite d'afficher une image obsolète si la
            // ligne a été recyclée entre-temps.
            lifecycleScope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    try {
                        val c = URL(url).openConnection() as HttpURLConnection
                        c.connectTimeout = 15000
                        c.readTimeout = 20000
                        c.instanceFollowRedirects = true
                        val opts = BitmapFactory.Options().apply { inSampleSize = 3 }
                        c.inputStream.use { BitmapFactory.decodeStream(it, null, opts) }
                    } catch (e: Exception) {
                        null
                    }
                }
                bmps[url] = bmp
                if (img.tag == url && bmp != null) img.setImageBitmap(bmp)
            }
            holder.b.root.setOnClickListener { choisir(url) }
        }
    }
}