package com.aurel.sejours

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

/**
 * Marqueur de grappe (maquette « grappes » validée) : bulle numérotée teal
 * posée quand ≥ 2 points de la carte des journées tombent dans la même
 * cellule pixel de la grille de regroupement (voir [com.aurel.sejours.util.grouper]).
 *
 * Icône générée en code — aucune ressource image : cercle teal #00897B,
 * halo rgba(0,137,123,.25), nombre blanc gras centré ; taille
 * min(52, 30 + 3·n) dp × density, ancre centrée (0.5, 0.5).
 *
 * Clic = zoom +2 (plafonné 18) centré sur la grappe ; PAS de bulle d'info
 * (contrairement aux marqueurs simples, qui gardent leur bulle « étiquette »).
 */
class MarqueurGrappe(
    map: MapView,
    centre: GeoPoint,
    private val nombre: Int,
    titres: List<String>
) : Marker(map) {

    init {
        position = centre
        setIcon(iconeBulle(map, nombre))
        setAnchor(ANCHOR_CENTER, ANCHOR_CENTER)
        title = titres.filter { it.isNotBlank() }.joinToString(" · ")
        setOnMarkerClickListener { _, _ ->
            clicSurGrappe(map)
            true // tap consommé : aucune bulle d'info n'est ouverte
        }
    }

    /** Zoom +2 plafonné à 18, centré sur la grappe. Appelée par le clic du
     *  marqueur et par le repli de proximité de [MiniCarte.bulleSurClicVide]. */
    fun clicSurGrappe(map: MapView) {
        map.controller.setZoom(minOf(map.zoomLevelDouble + 2.0, 18.0))
        map.controller.setCenter(position)
    }

    /** Bulle teal numérotée dessinée en code (cercle + halo + nombre). */
    private fun iconeBulle(map: MapView, n: Int): Drawable {
        val d = map.context.resources.displayMetrics.density
        val diametreDp = minOf(52, 30 + 3 * n)
        val haloDp = 8f // marge autour de la bulle pour laisser place au halo
        val cote = ((diametreDp + 2 * haloDp) * d).toInt()
        val bmp = Bitmap.createBitmap(cote, cote, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = cote / 2f
        val rBulle = diametreDp * d / 2f
        // Halo rgba(0,137,123,.25) : disque translucide derrière la bulle.
        p.color = 0x4000897B.toInt() // alpha .25 × 255 ≈ 64 = 0x40
        cv.drawCircle(cx, cx, rBulle + 6f * d, p)
        // Cercle teal #00897B + liseré blanc (maquette).
        p.color = Color.parseColor("#00897B")
        cv.drawCircle(cx, cx, rBulle, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * d
        p.color = 0xE6FFFFFF.toInt() // blanc α .9
        cv.drawCircle(cx, cx, rBulle - 1.25f * d, p)
        // Nombre blanc gras, centré.
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        p.textSize = rBulle * 0.85f
        val ty = cx - (p.descent() + p.ascent()) / 2f
        cv.drawText(n.toString(), cx, ty, p)
        return BitmapDrawable(map.context.resources, bmp)
    }
}