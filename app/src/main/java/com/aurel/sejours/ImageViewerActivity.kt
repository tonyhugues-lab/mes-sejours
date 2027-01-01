package com.aurel.sejours

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.aurel.sejours.util.decoderEchantillonne
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Visionneuse plein écran d'une image jointe à un document :
 * zoom au pincement, déplacement quand zoomé, double-tap ×2,5, bouton ✕.
 *
 * Quand elle est ouverte depuis la galerie journalière ([PhotosJourneeActivity])
 * avec le contrat d'extras complet ([PhotosJourneeActivity.EXTRA_PATHS],
 * [PhotosJourneeActivity.EXTRA_INDEX], [PhotosJourneeActivity.EXTRA_NUMEROS],
 * [PhotosJourneeActivity.EXTRA_DATES]), elle affiche en plus :
 *  - une barre d'infos « Étape N · jj/mm/aaaa hh:mm » en haut ;
 *  - un bouton partager en bas ;
 *  - la navigation précédent/suivant par fling horizontal (image au fit).
 * Sans ces extras (galerie d'étape, documents joints...) le comportement
 * historique est conservé : simple visionneuse zoomable avec ✕.
 */
class ImageViewerActivity : AppCompatActivity() {

    // --- État de la planche (null = ouverture sans extras, mode historique) ---
    private var plancheUris: ArrayList<String>? = null
    private var numeros: IntArray? = null
    private var dates: LongArray? = null
    private var indexCourant = 0

    private lateinit var image: ZoomableImageView
    private lateinit var barreInfo: TextView

    // Format simple « jj/mm/aaaa hh:mm », fuseau de l'appareil.
    private val formateurDate = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        image = ZoomableImageView(this)
        root.addView(
            image, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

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

        // --- Lecture des extras ------------------------------------------------
        // Contrat productible par PhotosJourneeActivity ; absent côté galerie
        // d'étape / documents joints : on retombe sur EXTRA_PATH seul.
        val paths = intent.getStringArrayListExtra(PhotosJourneeActivity.EXTRA_PATHS)
        if (paths != null && paths.isNotEmpty()) {
            plancheUris = paths
            numeros = intent.getIntArrayExtra(PhotosJourneeActivity.EXTRA_NUMEROS)
            dates = intent.getLongArrayExtra(PhotosJourneeActivity.EXTRA_DATES)
            indexCourant = intent.getIntExtra(PhotosJourneeActivity.EXTRA_INDEX, 0)
                .coerceIn(0, paths.size - 1)
        }

        val uri = uriCourante()
        if (uri == null) {
            // Ni planche ni EXTRA_PATH : rien à afficher, on ferme.
            finish()
            return
        }
        chargerPhoto(uri)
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

    /** Uri de la photo affichée : planche (index courant) sinon EXTRA_PATH. */
    private fun uriCourante(): String? =
        plancheUris?.getOrNull(indexCourant) ?: intent.getStringExtra(EXTRA_PATH)

    /**
     * Décode et affiche la photo [uri], met à jour la barre d'infos et
     * recentre le zoom au fit. Une image illisible ne ferme PAS l'écran :
     * on vide simplement l'image (la barre reste à jour).
     * Réutilisée par [onCreate] et par le fling de navigation.
     */
    private fun chargerPhoto(uri: String) {
        // Downsampling : borné à 2048 px, le surplus de résolution ne sert à
        // rien à l'écran (le zoom peut toujours agrandir). Décodage sous
        // protection : une image MediaStore défectueuse ne fait pas tomber
        // le process.
        val bmp = try {
            when {
                uri.startsWith("content://") -> contentResolver.openFileDescriptor(
                    Uri.parse(uri), "r"
                )?.use { pfd ->
                    BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor)
                }
                else -> decoderEchantillonne(uri)
            }
        } catch (e: Exception) {
            null
        }
        if (bmp != null) {
            image.setImageDrawable(BitmapDrawable(resources, bmp))
        } else {
            // Image illisible : on vide l'image et on garde l'écran (✕ et
            // barre d' infos restent utilisables).
            image.setImageDrawable(null)
        }
        // Barre d'infos : n° d'étape + date de la photo courante.
        if (plancheUris != null) {
            barreInfo.text = texteBarre(
                numeros?.getOrNull(indexCourant) ?: 0,
                dates?.getOrNull(indexCourant) ?: 0L
            )
            barreInfo.visibility =
                if (barreInfo.text.isNotEmpty()) TextView.VISIBLE else TextView.GONE
        }
        // Recentre le zoom au fit après que la nouvelle image est posée.
        image.post { image.ajusterAuCadre() }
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

    /** Fling horizontal : photo précédente (dx > 0) / suivante (dx < 0). */
    private fun naviguer(delta: Int) {
        val paths = plancheUris ?: return
        val nouveau = (indexCourant + delta).coerceIn(0, paths.size - 1)
        if (nouveau == indexCourant) return // clamp aux bornes, pas de bouclage
        indexCourant = nouveau
        chargerPhoto(paths[nouveau])
    }

    /**
     * Partage de la photo courante : Intent ACTION_SEND de type image (MIME
     * image-star) avec le uri en data et lecture accordée. Si le uri n'est
     * pas content:// (chemin fichier), pas de FileProvider : on retombe sur
     * EXTRA_TEXT avec le chemin.
     * NB : ne pas écrire le littéral MIME complet (image, slash, étoile) dans
     * un commentaire de bloc ici — les commentaires Kotlin sont imbriqués,
     * un slash-étoile dans un KDoc ouvrirait un commentaire jamais refermé.
     */
    private fun partagerPhotoCourante() {
        val uri = uriCourante() ?: return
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

    /** Image zoomable : pincement, pan, double-tap, fling de navigation. */
    private inner class ZoomableImageView(context: Context) :
        androidx.appcompat.widget.AppCompatImageView(context) {

        private val matrix = Matrix()
        private var scale = 1f
        private var minScale = 1f
        private var maxScale = 8f

        private val scaleDetector = ScaleGestureDetector(context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(d: ScaleGestureDetector): Boolean {
                    val nouveau = (scale * d.scaleFactor).coerceIn(minScale, maxScale)
                    val reel = nouveau / scale
                    scale = nouveau
                    matrix.postScale(reel, reel, d.focusX, d.focusY)
                    if (scale == minScale) appliquerFit()
                    clampPan()
                    return true
                }
            })

        private val gesture = GestureDetector(context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (scale > minScale) {
                        ajusterAuCadre()
                    } else {
                        scale = minScale * 2.5f
                        matrix.postScale(2.5f, 2.5f, e.x, e.y)
                        clampPan()
                    }
                    return true
                }

                override fun onFling(
                    e1: MotionEvent?, e2: MotionEvent,
                    velocityX: Float, velocityY: Float
                ): Boolean {
                    // Navigation précédent/suivant UNIQUEMENT quand l'image
                    // est au fit (scale == minScale) et qu'aucun pincement
                    // n'est en cours : zoomé, le drag horizontal est le pan.
                    if (scale > minScale || scaleDetector.isInProgress) return false
                    if (e1 == null) return false
                    val dx = e2.x - e1.x
                    val dy = e2.y - e1.y
                    // Fling horizontal dominant seulement (vertical ignoré).
                    if (Math.abs(dx) <= Math.abs(dy)) return false
                    // Gauche (dx < 0) → photo suivante ; droite (dx > 0) → précédente.
                    naviguer(if (dx < 0f) 1 else -1)
                    return true
                }
            })

        private var lastX = 0f
        private var lastY = 0f

        init {
            scaleType = ImageView.ScaleType.MATRIX
            imageMatrix = matrix
        }

        /** Repasse l'image dans le cadre quand elle dépasse (ou recentre sinon). */
        private fun clampPan() {
            val d = drawable ?: return
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val dw = d.intrinsicWidth * scale
            val dh = d.intrinsicHeight * scale
            val vals = FloatArray(9)
            matrix.getValues(vals)
            val tx = vals[Matrix.MTRANS_X]
            val ty = vals[Matrix.MTRANS_Y]
            val dx = if (dw > w) tx.coerceIn(w - dw, 0f) - tx else (w - dw) / 2f - tx
            val dy = if (dh > h) ty.coerceIn(h - dh, 0f) - ty else (h - dh) / 2f - ty
            if (dx != 0f || dy != 0f) matrix.postTranslate(dx, dy)
            imageMatrix = matrix
        }

        /** Recentre l'image à l'échelle « tenir dans l'écran ». */
        fun ajusterAuCadre() = appliquerFit()

        /**
         * (Re)construit la matrice « tenir dans l'écran » : échelle fit centrée.
         * Utilisée par ajusterAuCadre et par le pincement qui redescend à minScale,
         * pour que l'image ne tombe jamais en taille intrinsèque (matrice identité).
         */
        private fun appliquerFit() {
            val d = drawable ?: return
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f || d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) return
            val fit = minOf(w / d.intrinsicWidth, h / d.intrinsicHeight)
            minScale = fit
            maxScale = fit * 8f
            scale = fit
            matrix.reset()
            matrix.postScale(fit, fit, 0f, 0f)
            val dw = d.intrinsicWidth * fit
            val dh = d.intrinsicHeight * fit
            matrix.postTranslate((w - dw) / 2f, (h - dh) / 2f)
            imageMatrix = matrix
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(event)
            gesture.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.x
                    lastY = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    // Pan manuel quand zoomé (ignoré pendant un pincement).
                    if (scale > minScale && !scaleDetector.isInProgress) {
                        matrix.postTranslate(event.x - lastX, event.y - lastY)
                        clampPan()
                    }
                    lastX = event.x
                    lastY = event.y
                }
            }
            return true
        }
    }
}