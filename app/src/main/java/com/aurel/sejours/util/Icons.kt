package com.aurel.sejours.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

/**
 * Icônes rondes numérotées partagées : implémentation unique utilisée par la
 * carte journée ([com.aurel.sejours.CarteJournee]), le sélecteur de carte
 * (MapPickerActivity) et la mini-carte (TrajetVues). Cercle teal, numéro
 * blanc centré.
 */
object Icons {

    private const val TEAL = 0xFF00796B.toInt()

    /** Icône ronde teal avec un numéro blanc centré ; `grosse` = variante
     *  agrandie pour un marqueur mis en avant. */
    fun numero(context: Context, n: Int, grosse: Boolean = false): Drawable {
        val d = context.resources.displayMetrics.density
        val size = ((if (grosse) 46 else 34) * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = TEAL
        c.drawCircle(size / 2f, size / 2f, size / 2f - d, p)
        p.color = Color.WHITE
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2 * d
        c.drawCircle(size / 2f, size / 2f, size / 2f - 2 * d, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.textSize = (if (grosse) 20 else 15) * d
        p.typeface = Typeface.DEFAULT_BOLD
        val ty = size / 2f - (p.descent() + p.ascent()) / 2
        c.drawText(n.toString(), size / 2f, ty, p)
        return BitmapDrawable(context.resources, bmp)
    }
}