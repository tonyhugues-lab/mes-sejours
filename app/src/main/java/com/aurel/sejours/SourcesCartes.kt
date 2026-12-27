package com.aurel.sejours

import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
import java.util.Locale

/**
 * Source de tuiles adaptée à la langue du téléphone.
 * - français : tuiles OSM France (openstreetmap.fr), étiquettes traduites en français ;
 * - autre langue : tuiles OpenStreetMap standard (noms locaux).
 */
object SourcesCartes {

    fun sourceTuiles(): ITileSource =
        if (Locale.getDefault().language == "fr") {
            object : OnlineTileSourceBase(
                "osm-fr", 0, 19, 256, ".png",
                arrayOf("https://a.tile.openstreetmap.fr/osmfr/")
            ) {
                override fun getTileURLString(pMapTileIndex: Long): String =
                    "$baseUrl${MapTileIndex.getZoom(pMapTileIndex)}/" +
                        "${MapTileIndex.getX(pMapTileIndex)}/${MapTileIndex.getY(pMapTileIndex)}.png"
            }
        } else {
            TileSourceFactory.MAPNIK
        }

    /** URL d'une tuile pour le téléchargement hors-ligne (même serveur que l'affichage). */
    fun urlTuile(z: Int, x: Int, y: Int): String =
        if (Locale.getDefault().language == "fr") {
            "https://a.tile.openstreetmap.fr/osmfr/$z/$x/$y.png"
        } else {
            "https://tile.openstreetmap.org/$z/$x/$y.png"
        }

    /** Code de langue pour Nominatim (ex : « fr-FR »). */
    fun tagLangue(): String {
        val l = Locale.getDefault()
        return if (l.country.isBlank()) l.language else "${l.language}-${l.country}"
    }
}