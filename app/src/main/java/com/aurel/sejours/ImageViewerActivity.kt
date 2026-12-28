package com.aurel.sejours

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.aurel.sejours.util.decoderEchantillonne

/**
 * Visionneuse plein écran d'une image jointe à un document :
 * zoom au pincement, déplacement quand zoomé, double-tap ×2,5, bouton ✕.
 */
class ImageViewerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        val image = ZoomableImageView(this)
        root.addView(
            image, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val fermer = TextView(this).apply {
            text = "✕"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 22f
            setPadding(48, 24, 48, 24)
            x = resources.displayMetrics.widthPixels - 160f
            setOnClickListener { finish() }
        }
        root.addView(fermer)
        setContentView(root)

        val path = intent.getStringExtra(EXTRA_PATH)
        val bmp = when {
            path == null -> null
            path.startsWith("content://") -> contentResolver.openFileDescriptor(
                android.net.Uri.parse(path), "r"
            )?.use { pfd ->
                BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor)
            }
            // Downsampling : borné à 2048 px, le surplus de résolution ne
            // sert à rien à l'écran (le zoom peut toujours agrandir).
            else -> decoderEchantillonne(path)
        }
        if (bmp == null) {
            finish()
            return
        }
        image.setImageDrawable(BitmapDrawable(resources, bmp))
        // Ajuste l'image à l'écran dès le premier passage en layout.
        image.post { image.ajusterAuCadre() }
    }

    companion object {
        const val EXTRA_PATH = "path"
    }

    /** Image zoomable : pincement, pan, double-tap. */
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
                    if (scale == minScale) matrix.reset()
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
        fun ajusterAuCadre() {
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