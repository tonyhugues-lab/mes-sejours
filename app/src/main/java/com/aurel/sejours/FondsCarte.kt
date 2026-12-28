package com.aurel.sejours

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AlertDialog
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import java.util.Locale

/**
 * Fond de carte (source de tuiles) choisi par l'utilisateur : mémorisé dans les
 * préférences et appliqué à toutes les cartes quand elles sont branchées
 * (OfflineCarte.brancher). Le pack hors-ligne, lu par coordonnées de tuiles,
 * reste compatible quel que soit le fond choisi.
 */
object FondsCarte {

    private const val PREFS = "carte"
    private const val CLE_FOND = "fond"

    private val tuilesOsmFr: ITileSource = object : OnlineTileSourceBase(
        "osm-fr", 0, 19, 256, ".png",
        arrayOf("https://a.tile.openstreetmap.fr/osmfr/")
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String =
            "$baseUrl${MapTileIndex.getZoom(pMapTileIndex)}/" +
                "${MapTileIndex.getX(pMapTileIndex)}/${MapTileIndex.getY(pMapTileIndex)}.png"
    }

    /** Fonds proposés : libellé + source de tuiles. */
    val liste: List<Pair<String, ITileSource>> = listOf(
        "OpenStreetMap (France)" to tuilesOsmFr,
        "OpenStreetMap (international)" to TileSourceFactory.MAPNIK,
        "OpenTopoMap (topographique)" to TileSourceFactory.OpenTopo,
        "Hike & Bike map (rando/vélo)" to TileSourceFactory.HIKEBIKEMAP
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Index du fonds mémorisé (défaut : OSM France si téléphone en français). */
    private fun index(context: Context): Int =
        prefs(context).getInt(CLE_FOND, if (Locale.getDefault().language == "fr") 0 else 1)

    /** Source de tuiles du fonds mémorisé. */
    fun source(context: Context): ITileSource =
        liste.getOrElse(index(context)) { liste[0] }.second

    fun nom(context: Context): String =
        liste.getOrElse(index(context)) { liste[0] }.first

    /** Dialogue de choix : mémorise le fond et rebranche la carte affichée. */
    fun choisir(activity: Activity, map: MapView) {
        AlertDialog.Builder(activity)
            .setTitle("Fond de carte")
            .setSingleChoiceItems(liste.map { it.first }.toTypedArray(), index(activity)) { dlg, i ->
                prefs(activity).edit().putInt(CLE_FOND, i).apply()
                dlg.dismiss()
                OfflineCarte.brancher(activity, map)
                map.invalidate()
                DebugLog.i("Carte", "fond de carte changé : ${liste[i].first}")
            }
            .setNegativeButton("Annuler", null)
            .show()
    }
}