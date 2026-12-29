package com.aurel.sejours

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.util.Locale

/** Barre d'échelle en bas à gauche des cartes : distance ronde (1, 2 ou 5 ×
 *  10^k m) tenant sur 30 % de la LARGEUR de la carte elle-même (et non de
 *  l'écran), pour qu'elle tienne aussi sur les mini-cartes. Étiquette en
 *  contour blanc + remplissage sombre pour rester lisible sur les tuiles.
 *  Ajoutée à toute carte par [OfflineCarte.brancher]. */
class BarreEchelle : Overlay() {

    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00695C")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val contour = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        textSize = 30f
    }
    private val texte = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#004D40")
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        textSize = 30f
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val proj = mapView.projection ?: return
        val centre = proj.currentCenter
        // Pixels par mètre au centre courant (Mercator, tuiles 256 px) : le
        // metersToPixels d'osmdroid renvoie des valeurs aberrantes ici.
        val zoom = proj.zoomLevel
        val pxParMetre = (256.0 * Math.pow(2.0, zoom) /
            (40075016.686 * Math.cos(Math.toRadians(centre.latitude)))).toFloat()
        if (pxParMetre <= 0f) return
        val d = mapView.resources.displayMetrics.density
        val maxPx = canvas.width * 0.30f
        // Plus grande distance ronde (1, 2 ou 5 × 10^k) tenant sur maxPx.
        var choix = 1.0
        var puissance = 7
        while (puissance >= 0) {
            var trouve = false
            for (base in intArrayOf(5, 2, 1)) {
                val v = base * Math.pow(10.0, puissance.toDouble())
                if (v * pxParMetre <= maxPx) {
                    choix = v
                    trouve = true
                    break
                }
            }
            if (trouve) break
            puissance--
        }
        val px = (choix * pxParMetre).toFloat()
        val pad = 10f * d
        val y = canvas.height - pad - 3f * d
        val x0 = pad
        val x1 = pad + px
        val tiret = 6f * d
        halo.strokeWidth = 7f * d
        trait.strokeWidth = 2.5f * d
        contour.textSize = 11f * d
        contour.strokeWidth = 3f * d
        texte.textSize = 11f * d
        val libelle = if (choix >= 1000.0) {
            val km = choix / 1000.0
            if (km == Math.floor(km)) String.format(Locale.FRANCE, "%.0f km", km)
            else String.format(Locale.FRANCE, "%.1f km", km)
        } else {
            "${choix.toInt()} m"
        }
        val chemin = android.graphics.Path().apply {
            moveTo(x0, y)
            lineTo(x1, y)
            moveTo(x0, y - tiret)
            lineTo(x0, y)
            lineTo(x1, y)
            lineTo(x1, y - tiret)
        }
        canvas.drawPath(chemin, halo)
        canvas.drawPath(chemin, trait)
        canvas.drawText(libelle, (x0 + x1) / 2, y - 6f * d, contour)
        canvas.drawText(libelle, (x0 + x1) / 2, y - 6f * d, texte)
    }
}