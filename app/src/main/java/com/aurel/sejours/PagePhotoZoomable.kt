package com.aurel.sejours

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import com.aurel.sejours.util.decoderEchantillonne

/**
 * Une page du slider horizontal de [ImageViewerActivity] : photo plein
 * écran avec les gestes classiques —
 *  - pinch in/out, clampé entre « tenir dans l'écran » (min) et ×8 (max) ;
 *  - double-tap : zoom ×2,5 au point touché, ou retour au fit si déjà zoomé ;
 *  - pan (déplacement) quand l'image est zoomée.
 *
 * Arbitrage du geste avec le RecyclerView parent :
 *  - page au « fit » : un drag horizontal doit changer de page (le
 *    RecyclerView intercepte) ;
 *  - page zoomée : la page réclame le geste via
 *    requestDisallowInterceptTouchEvent(true) pour que le drag devienne un
 *    pan ; la réclamation est relâchée quand l'image revient au fit
 *    (pincement descendant ou double-tap) et à la fin du geste.
 *
 * Le décodage est protégé (try/catch + downsampling) : une image illisible
 * laisse la page vide sans faire tomber l'écran — la barre du haut et le
 * bouton partager (gérés par l'activité) restent utilisables.
 */
class PagePhotoZoomable(context: Context) : AppCompatImageView(context) {

    // --- État du zoom ---------------------------------------------------------
    private val matrix = Matrix()
    private var scale = 1f
    private var minScale = 1f
    private var maxScale = 8f

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {

            override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
                // Un pincement commence : réclamer le geste au RecyclerView
                // pour qu'il ne le transforme pas en changement de page.
                demanderInterception()
                return true
            }

            override fun onScale(d: ScaleGestureDetector): Boolean {
                val nouveau = (scale * d.scaleFactor).coerceIn(minScale, maxScale)
                val reel = nouveau / scale
                scale = nouveau
                matrix.postScale(reel, reel, d.focusX, d.focusY)
                if (estAUFit()) {
                    // Retour au « fit » : recentrer (appliquerFit remet
                    // scale = fit) et relâcher le geste pour qu'un swipe
                    // puisse de nouveau changer de page.
                    appliquerFit()
                    relacherInterception()
                } else {
                    clampPan()
                    demanderInterception()
                }
                return true
            }
        })

    private val gesture = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (!estAUFit()) {
                    // Déjà zoomé : retour au fit, le geste est relâché.
                    ajusterAuCadre()
                    relacherInterception()
                } else {
                    // Au fit : zoom ×2,5 centré sur le point touché.
                    scale = minScale * 2.5f
                    matrix.postScale(2.5f, 2.5f, e.x, e.y)
                    clampPan()
                    demanderInterception()
                }
                return true
            }
        })

    private var lastX = 0f
    private var lastY = 0f

    init {
        scaleType = ImageView.ScaleType.MATRIX
        imageMatrix = matrix
    }

    // --- API publique pour l'adaptateur ----------------------------------------

    /**
     * Décode et affiche la photo [uri], puis recentre le zoom au fit.
     * Décodage sous protection (try/catch, downsampling borné à 2048 px) :
     * une image illisible ou absente laisse simplement la page vide.
     */
    fun chargerPhoto(uri: String) {
        val bmp = try {
            when {
                uri.startsWith("content://") -> context.contentResolver.openFileDescriptor(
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
            setImageDrawable(BitmapDrawable(resources, bmp))
        } else {
            // Image illisible : page vide, l'écran (✕, barre, partager)
            // reste utilisable — on ne ferme pas.
            setImageDrawable(null)
        }
        // Recentre le zoom au fit après que la nouvelle image est posée.
        post { ajusterAuCadre() }
    }

    /**
     * Réinitialise la page avant qu'un holder recyclé charge une nouvelle
     * photo : image vidée, matrice à l'identité, geste rendu au parent.
     */
    fun reinitialiser() {
        setImageDrawable(null)
        matrix.reset()
        imageMatrix = matrix
        scale = 1f
        minScale = 1f
        maxScale = 8f
        relacherInterception()
    }

    // --- Arbitrage du geste avec le RecyclerView --------------------------------

    /** Vrai si l'image est au « fit » (marge pour le bruit flottant). */
    private fun estAUFit(): Boolean = scale <= minScale * 1.01f

    /** Réclame le geste au parent : pan/pinch, pas de changement de page. */
    private fun demanderInterception() {
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    /** Rend le geste au parent : un swipe horizontal change de page. */
    private fun relacherInterception() {
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    // --- Géométrie du zoom --------------------------------------------------------

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Dans un RecyclerView, le bind précède la mesure : le fit posté par
        // chargerPhoto peut tourner tant que la page n'a pas de taille. Au
        // (premier) dimensionnement, (re)caler le fit — idempotent si déjà fait.
        if (w > 0 && h > 0) appliquerFit()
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

    // --- Touches --------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gesture.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                // Réclamer le geste au RecyclerView seulement si la page est
                // déjà zoomée ; au « fit », le swipe doit changer de page.
                if (estAUFit()) relacherInterception() else demanderInterception()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Second doigt : probable pincement — réclamer le geste tout
                // de suite, avant que le RecyclerView ne puisse intercepter.
                demanderInterception()
            }
            MotionEvent.ACTION_MOVE -> {
                // Pan manuel quand zoomé (ignoré pendant un pincement).
                if (!estAUFit() && !scaleDetector.isInProgress) {
                    matrix.postTranslate(event.x - lastX, event.y - lastY)
                    clampPan()
                }
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Fin de geste : le RecyclerView peut de nouveau intercepter.
                relacherInterception()
            }
        }
        return true
    }
}