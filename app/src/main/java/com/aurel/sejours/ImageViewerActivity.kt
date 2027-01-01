package com.aurel.sejours

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Visionneuse plein écran : un SLIDER HORIZONTAL (RecyclerView +
 * [LinearSnapHelper]) avec une page [PagePhotoZoomable] par photo de la
 * journée — photo cliquée en pleine écran, zoom au pincement, double-tap,
 * pan quand zoomé ; un swipe horizontal (image au fit) affiche la photo
 * suivante/précédente (snap, clamp aux extrémités, pas de bouclage) et la
 * barre du haut se met à jour.
 *
 * Quand elle est ouverte depuis la galerie journalière ([PhotosJourneeActivity])
 * avec le contrat d'extras complet ([PhotosJourneeActivity.EXTRA_PATHS],
 * [PhotosJourneeActivity.EXTRA_INDEX], [PhotosJourneeActivity.EXTRA_NUMEROS],
 * [PhotosJourneeActivity.EXTRA_DATES]), elle affiche en plus :
 *  - une barre d'infos « Étape N · jj/mm/aaaa hh:mm » en haut, mise à jour
 *    à chaque changement de page ;
 *  - un bouton partager en bas, sur la photo courante.
 * Sans ces extras (galerie d'étape, documents joints...) le comportement
 * historique est conservé : slider d'UNE page (EXTRA_PATH seul), barre
 * masquée, bouton partager visible, zoom/pan OK.
 */
class ImageViewerActivity : AppCompatActivity() {

    // --- État du slider ---------------------------------------------------------
    // Uris des photos à faire défiler : la planche complète, ou une seule
    // uri en mode legacy ([EXTRA_PATH]).
    private lateinit var chemins: List<String>

    // Parallèles à [chemins] : n° d'étape et date (ms) de chaque photo.
    // Null en mode legacy → barre masquée.
    private var numeros: IntArray? = null
    private var dates: LongArray? = null

    // Index de la photo cliquée / de la page courante, mis à jour au snap.
    private var indexCourant = 0

    private lateinit var slider: RecyclerView
    private lateinit var barreInfo: TextView

    // Un seul snap helper, partagé entre l'attache au slider et la
    // résolution de la page snapée (même calcul, même instance).
    // Borne à ±1 page par geste : un slide, même violent, ne saute jamais
    // plusieurs photos.
    private val snapHelper = PageSnapHelper { indexCourant }

    // Format simple « jj/mm/aaaa hh:mm », fuseau de l'appareil.
    private val formateurDate = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // --- Lecture des extras ------------------------------------------------
        // Contrat productible par PhotosJourneeActivity ; absent côté galerie
        // d'étape / documents joints : on retombe sur EXTRA_PATH seul.
        val paths = intent.getStringArrayListExtra(PhotosJourneeActivity.EXTRA_PATHS)
        if (paths != null && paths.isNotEmpty()) {
            chemins = paths
            numeros = intent.getIntArrayExtra(PhotosJourneeActivity.EXTRA_NUMEROS)
            dates = intent.getLongArrayExtra(PhotosJourneeActivity.EXTRA_DATES)
            indexCourant = intent.getIntExtra(PhotosJourneeActivity.EXTRA_INDEX, 0)
                .coerceIn(0, paths.size - 1)
        } else {
            val legacy = intent.getStringExtra(EXTRA_PATH)
            if (legacy == null) {
                // Ni planche ni EXTRA_PATH : rien à afficher, on ferme.
                finish()
                return
            }
            chemins = listOf(legacy)
            indexCourant = 0
        }

        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }

        // --- Le slider : une page pleine écran par photo ----------------------
        slider = SliderRecyclerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            // Défilement horizontal, une page à la fois.
            layoutManager = LinearLayoutManager(
                this@ImageViewerActivity, LinearLayoutManager.HORIZONTAL, false
            )
            adapter = AdaptateurSliderPhotos(chemins)
            // Snap page par page : le glisser se resserre toujours sur la
            // page la plus proche, clampé aux extrémités (pas de bouclage).
            snapHelper.attachToRecyclerView(this)
            // La barre d'infos suit la page snapée.
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_IDLE) mettreAJourBarre()
                }
            })
        }
        root.addView(slider)

        // Bouton ✕ en haut à droite (conservé tel quel, tous modes).
        val fermer = TextView(this).apply {
            text = "✕"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 22f
            setPadding(48, 24, 48, 24)
            x = resources.displayMetrics.widthPixels - 160f
            setOnClickListener { finish() }
        }
        root.addView(fermer)

        // Barre d'infos : puce sombre translucide centrée en haut, sous la
        // status bar. Masquée par défaut ; affichée uniquement si les extras
        // de planche sont présents.
        barreInfo = TextView(this).apply {
            setBackgroundResource(R.drawable.bg_label_fab)
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            setPadding(32, 12, 32, 12)
            visibility = TextView.GONE
        }
        val margeStatusBar = hauteurStatusBar() + dp(16)
        root.addView(
            barreInfo, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = margeStatusBar
            }
        )

        // Bouton partager (icône système) : puce sombre centrée en bas,
        // marge 24dp. Visible dans tous les modes.
        val partager = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_share)
            // L'icône système est foncée : on la teint en blanc pour rester
            // lisible sur la puce sombre.
            setColorFilter(0xFFFFFFFF.toInt())
            setBackgroundResource(R.drawable.bg_label_fab)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            contentDescription = "Partager"
            setOnClickListener { partagerPhotoCourante() }
        }
        root.addView(
            partager, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(24)
            }
        )

        setContentView(root)

        // Ouvrir directement sur la photo cliquée, puis poser la barre.
        // Le post est nécessaire : la position de snap n'est résolue qu'après
        // la première mesure/layout du RecyclerView.
        slider.scrollToPosition(indexCourant)
        slider.post { mettreAJourBarre() }
    }

    // --- Helpers ---------------------------------------------------------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** Hauteur de la status bar (fallback 24dp si la ressource est introuvable). */
    private fun hauteurStatusBar(): Int = try {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
    } catch (e: Exception) {
        dp(24)
    }

    /** Index de la page snapée actuellement (0 si le layout n'est pas prêt). */
    private fun pageSnappee(): Int {
        val lm = slider.layoutManager as? LinearLayoutManager ?: return indexCourant
        val vueSnap = snapHelper.findSnapView(lm) ?: return indexCourant
        val pos = slider.getChildAdapterPosition(vueSnap)
        return if (pos == RecyclerView.NO_POSITION) indexCourant else pos
    }

    /**
     * Met à jour la barre d'infos et [indexCourant] depuis la page snapée :
     * n° d'étape + date de la photo courante. Mode legacy (pas de planche) :
     * barre masquée, [indexCourant] reste à 0.
     */
    private fun mettreAJourBarre() {
        val nouveau = pageSnappee()
        if (nouveau != indexCourant) indexCourant = nouveau
        val num = numeros ?: return // legacy : barre masquée
        barreInfo.text = texteBarre(
            num.getOrNull(indexCourant) ?: 0,
            dates?.getOrNull(indexCourant) ?: 0L
        )
        barreInfo.visibility =
            if (barreInfo.text.isNotEmpty()) TextView.VISIBLE else TextView.GONE
    }

    /**
     * Texte de la barre : « Étape N · jj/mm/aaaa hh:mm ». Si n° d'étape = 0,
     * on omet « Étape N · » (date seule). Si ni étape ni date (0L), chaîne
     * vide → barre masquée.
     */
    private fun texteBarre(numero: Int, dateMillis: Long): String {
        val parties = mutableListOf<String>()
        if (numero > 0) parties.add("Étape $numero")
        if (dateMillis > 0L) parties.add(formateurDate.format(Date(dateMillis)))
        return parties.joinToString(" · ")
    }

    /**
     * Partage de la photo courante (page snapée) : Intent ACTION_SEND de type
     * image (MIME image-star) avec le uri en data et lecture accordée. Si le
     * uri n'est pas content:// (chemin fichier), pas de FileProvider : on
     * retombe sur EXTRA_TEXT avec le chemin.
     * NB : ne pas écrire le littéral MIME complet (image, slash, étoile) dans
     * un commentaire de bloc ici — les commentaires Kotlin sont imbriqués,
     * un slash-étoile dans un KDoc ouvrirait un commentaire jamais refermé.
     */
    private fun partagerPhotoCourante() {
        val uri = chemins.getOrNull(indexCourant) ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (uri.startsWith("content://")) {
                setData(Uri.parse(uri))
            } else {
                putExtra(Intent.EXTRA_TEXT, uri)
            }
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // Aucune app pour gérer le partage : on ignore silencieusement.
        }
    }

    companion object {
        const val EXTRA_PATH = "path"
    }
}

/**
 * Slider horizontal de la visionneuse : bride la vélocité de fling pour
 * qu'un slide même violent ne puisse faire défiler plus qu'une page
 * (le [PageSnapHelper] borne ensuite la cible snapée à ±1 page).
 */
class SliderRecyclerView(context: Context) : RecyclerView(context) {
    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        return super.fling(velocityX.coerceIn(-V_MAX_FLING, V_MAX_FLING), velocityY)
    }

    private companion object {
        /** Vélocité calibrée : ≈ une page avec le snap helper. */
        const val V_MAX_FLING = 4000
    }
}

/**
 * Snap helper limité à une page par geste : quelle que soit la vélocité du
 * fling ou la distance du glisser, la page cible ne dépasse jamais ±1 par
 * rapport à la page courante (clamp aux extrémités naturel du snap).
 */
class PageSnapHelper(private val pageCourante: () -> Int) : LinearSnapHelper() {
    override fun findTargetSnapPosition(
        layoutManager: RecyclerView.LayoutManager,
        velocityX: Int,
        velocityY: Int
    ): Int {
        val cible = super.findTargetSnapPosition(layoutManager, velocityX, velocityY)
        val courante = pageCourante()
        return cible.coerceIn(courante - 1, courante + 1)
    }
}