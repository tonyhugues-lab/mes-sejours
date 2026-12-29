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

    /** Ancre relative de la pointe de la goutte (espace 64, pointe en y=44). */
    const val GOUTTE_ANCHOR_Y = 44f / 64f

    /** Icône marqueur hôtel (maquette 5) : cercle teal plein, « H » serif blanc
     *  centré optiquement (la baseline seule le ferait paraître trop haut) :
     *  centre des capitales = ty - capHeight/2 = milieu du cercle. */
    fun hotel(context: Context): Drawable {
        val d = context.resources.displayMetrics.density
        val size = (34 * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = TEAL
        c.drawCircle(size / 2f, size / 2f, size / 2f - d, p)
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.textSize = 19 * d
        p.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        // centrage vérifié au pixel sur l'appareil (écart 0,0 px) : 0,35 em.
        val ty = size / 2f + 0.35f * p.textSize
        c.drawText("H", size / 2f, ty, p)
        return BitmapDrawable(context.resources, bmp)
    }

    /** Icône marqueur « Goutte teal » (maquette 1) : goutte teal pleine, anneau
     *  blanc et point teal au centre. Remplace l'icône par défaut d'osmdroid
     *  (épinglene « pouce » jugée laide) sur tous les marqueurs sans numéro. */
    fun goutte(context: Context): Drawable {
        val d = context.resources.displayMetrics.density
        val size = (40 * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val k = size / 64f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = TEAL
        val path = android.graphics.Path().apply {
            moveTo(32f * k, 4f * k)
            cubicTo(23f * k, 4f * k, 16f * k, 11f * k, 16f * k, 20f * k)
            cubicTo(16f * k, 30f * k, 32f * k, 44f * k, 32f * k, 44f * k)
            cubicTo(32f * k, 44f * k, 48f * k, 30f * k, 48f * k, 20f * k)
            cubicTo(48f * k, 11f * k, 41f * k, 4f * k, 32f * k, 4f * k)
            close()
        }
        c.drawPath(path, p)
        p.color = Color.WHITE
        c.drawCircle(32f * k, 21f * k, 7f * k, p)
        p.color = TEAL
        c.drawCircle(32f * k, 21f * k, 3.4f * k, p)
        return BitmapDrawable(context.resources, bmp)
    }
}