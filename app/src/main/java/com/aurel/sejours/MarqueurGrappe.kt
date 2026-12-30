package com.aurel.sejours

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

/**
 * Marqueur de grappe : hexagone teal foncé numéroté posé quand ≥ 2 points de la
 * carte des journées tombent dans la même cellule pixel de la grille de
 * regroupement (voir [com.aurel.sejours.util.grouper]).
 *
 * Icône générée en code — aucune ressource image : halo translucide, hexagone
 * « pointu en haut » #00695C à contour blanc 2.5 dp, nombre blanc gras centré ;
 * rayon du hexagone = 15 + min(6, n) dp, ancre centrée (0.5, 0.5).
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
        setIcon(iconeHexagone(map, nombre))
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

    /** Hexagone « teal foncé » numéroté dessiné en code : variante choisie par le
     *  propriétaire (« hexagone teal foncé », maquettes-grappes-icones.html carte 1).
     *  Halo + hexagone pointu en haut #00695C à contour blanc + nombre blanc gras. */
    private fun iconeHexagone(map: MapView, n: Int): Drawable {
        val d = map.context.resources.displayMetrics.density
        val rDp = 15f + minOf(6, n) // rayon du hexagone, proportionnel au compteur
        val margeDp = 2f // petite marge de sécurité autour du halo
        val coteDp = 2f * (rDp + 4f) + margeDp
        val cote = (coteDp * d).toInt()
        val bmp = Bitmap.createBitmap(cote, cote, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = cote / 2f
        val cy = cote / 2f
        val r = rDp * d
        // Halo rgba(0,105,92,.18) : disque plein translucide derrière le hexagone.
        p.color = 0x2E00695C.toInt() // alpha .18 × 255 ≈ 46 = 0x2E
        cv.drawCircle(cx, cy, r + 4f * d, p)
        // Hexagone « pointu en haut » : sommets (0,-r), (±.87r,±.5r), (0,r).
        val hex = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + 0.87f * r, cy - 0.5f * r)
            lineTo(cx + 0.87f * r, cy + 0.5f * r)
            lineTo(cx, cy + r)
            lineTo(cx - 0.87f * r, cy + 0.5f * r)
            lineTo(cx - 0.87f * r, cy - 0.5f * r)
            close()
        }
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#00695C")
        cv.drawPath(hex, p)
        // Contour blanc 2.5 dp.
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * d
        p.color = Color.WHITE
        cv.drawPath(hex, p)
        // Nombre blanc gras centré (baseline recalée pour un centrage vertical).
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        p.textSize = (if (n > 9) 13 else 15) * d
        val ty = cy - (p.descent() + p.ascent()) / 2f
        cv.drawText(n.toString(), cx, ty, p)
        return BitmapDrawable(map.context.resources, bmp)
    }
}