package com.aurel.sejours

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.tileprovider.IRegisterReceiver
import org.osmdroid.tileprovider.MapTileProviderArray
import org.osmdroid.tileprovider.modules.ArchiveFileFactory
import org.osmdroid.tileprovider.modules.MapTileFileArchiveProvider
import org.osmdroid.tileprovider.modules.MapTileDownloader
import org.osmdroid.views.MapView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Carte hors-ligne du séjour : téléchargement des tuiles OSM de la zone du séjour
 * dans un pack « mbtiles » (SQLite standard), lu en priorité par les cartes
 * (repli automatique sur internet quand une tuile manque).
 */
object OfflineCarte {

    private const val NOM_FICHIER = "carte-sejour.mbtiles"
    private const val TUILE_OCTETS_MOYENS = 18_000
    private const val TUILES_MAX = 2_500
    private const val ZOOM_MIN = 6
    private const val ZOOM_MAX = 16

    @Volatile
    var annule = false

    /**
     * Scope dédié : [OfflineCarte] est un objet process, sans activité à
     * surveiller — ni lifecycleScope, ni GlobalScope. L'annulation passe
     * toujours par le drapeau [annule] (vérifié à chaque tuile) ; [delay]
     * remplace Thread.sleep pour ne pas bloquer un fil.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private fun dossier(context: Context) = File(context.filesDir, "tuiles_hors_ligne")

    fun fichier(context: Context) = File(dossier(context), NOM_FICHIER)

    fun estPresent(context: Context) = fichier(context).let { it.exists() && it.length() > 0 }

    fun tailleOctets(context: Context): Long {
        var total = 0L
        dossier(context).walkTopDown().filter { it.isFile }.forEach { total += it.length() }
        return total
    }

    fun formatTaille(octets: Long): String =
        if (octets >= 1_000_000) "%.1f Mo".format(octets / 1_000_000.0) else "${octets / 1000} Ko"

    fun estimerOctets(nbTuiles: Int): Long = nbTuiles.toLong() * TUILE_OCTETS_MOYENS

    data class Zone(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double)

    /** Encadré minimal couvrant les points, avec une marge. */
    fun zoneDePoints(points: List<DoubleArray>, marge: Double = 0.06): Zone? {
        if (points.isEmpty()) return null
        return Zone(
            (points.minOf { it[0] } - marge).coerceIn(-90.0, 90.0),
            (points.minOf { it[1] } - marge).coerceIn(-180.0, 180.0),
            (points.maxOf { it[0] } + marge).coerceIn(-90.0, 90.0),
            (points.maxOf { it[1] } + marge).coerceIn(-180.0, 180.0)
        )
    }

    private fun tuileX(lon: Double, z: Int): Int =
        floor((lon + 180.0) / 360.0 * (1 shl z)).toInt()

    private fun tuileY(lat: Double, z: Int): Int {
        val rad = Math.toRadians(lat)
        return floor((1.0 - ln(tan(rad) + 1.0 / Math.cos(rad)) / Math.PI) / 2.0 * (1 shl z)).toInt()
    }

    /** Tuiles à télécharger : zooms 6→16 dans la zone, plafonnées à TUILES_MAX. */
    fun listeTuiles(zone: Zone): List<IntArray> {
        val tuiles = ArrayList<IntArray>()
        for (z in ZOOM_MIN..ZOOM_MAX) {
            val x0 = tuileX(zone.minLon, z).coerceAtLeast(0)
            val x1 = tuileX(zone.maxLon, z).coerceAtMost((1 shl z) - 1)
            val y0 = tuileY(zone.maxLat, z).coerceAtLeast(0)
            val y1 = tuileY(zone.minLat, z).coerceAtMost((1 shl z) - 1)
            for (x in x0..x1) for (y in y0..y1) tuiles.add(intArrayOf(z, x, y))
            if (tuiles.size >= TUILES_MAX) break
        }
        return if (tuiles.size > TUILES_MAX) tuiles.take(TUILES_MAX) else tuiles
    }

    /** Téléchargement en tâche de fond ; callbacks sur le fil principal. */
    fun telecharger(
        context: Context,
        zone: Zone,
        surProg: (fait: Int, total: Int) -> Unit,
        surFin: (ok: Int, ko: Int, octets: Long) -> Unit,
    ) {
        annule = false
        val app = context.applicationContext
        scope.launch {
            val (ok, ko, octets) = withContext(Dispatchers.IO) {
                val f = fichier(app)
                f.parentFile?.mkdirs()
                f.delete() // pack neuf
                var db: SQLiteDatabase? = null
                var nbOk = 0
                var nbKo = 0
                var nbOctets = 0L
                try {
                    db = SQLiteDatabase.openOrCreateDatabase(f, null)
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS tiles (zoom_level INTEGER, tile_column INTEGER, " +
                            "tile_row INTEGER, tile_data BLOB)"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS idx_tiles ON tiles (zoom_level, tile_column, tile_row)")
                    val tuiles = listeTuiles(zone)
                    val total = tuiles.size
                    var i = 0
                    for (t in tuiles) {
                        if (annule) break
                        val z = t[0]
                        val x = t[1]
                        val y = t[2]
                        try {
                            val conn = (URL(SourcesCartes.urlTuile(z, x, y)).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 15_000
                                readTimeout = 20_000
                                instanceFollowRedirects = true
                                // les serveurs OSM rejettent les requêtes sans User-Agent.
                                setRequestProperty("User-Agent", "MesSejours/1.0 (Android)")
                            }
                            if (conn.responseCode == 200) {
                                val bytes = conn.inputStream.readBytes()
                                // mbtiles stocke les rangées en TMS (y inversé).
                                val cv = ContentValues().apply {
                                    put("zoom_level", z)
                                    put("tile_column", x)
                                    put("tile_row", (1 shl z) - 1 - y)
                                    put("tile_data", bytes)
                                }
                                db.insert("tiles", null, cv)
                                nbOk++
                                nbOctets += bytes.size
                            } else {
                                nbKo++
                            }
                            conn.disconnect()
                        } catch (e: Exception) {
                            nbKo++
                        }
                        i++
                        if (i % 5 == 0) {
                            val fait = i
                            withContext(Dispatchers.Main) { surProg(fait, total) }
                        }
                        delay(30) // pause entre tuiles, sans bloquer un fil
                    }
                } catch (e: Exception) {
                    DebugLog.e("OfflineCarte", "téléchargement : $e")
                } finally {
                    db?.close()
                    if (annule) f.delete() // pack incomplet supprimé
                }
                Triple(nbOk, nbKo, nbOctets)
            }
            surFin(ok, ko, octets)
        }
    }

    fun supprimer(context: Context) {
        annule = true
        dossier(context.applicationContext).deleteRecursively()
    }

    private class RegisterAct(private val act: Activity) : IRegisterReceiver {
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? =
            act.registerReceiver(receiver, filter)

        override fun unregisterReceiver(receiver: BroadcastReceiver?) {
            act.unregisterReceiver(receiver)
        }

        override fun destroy() {}
    }

    /**
     * Configure une carte : si le pack hors-ligne existe, il est lu en premier
     * (repli internet ensuite) ; sinon source en ligne classique. Ajoute aussi
     * la barre d'échelle en bas à gauche.
     */
    fun brancher(context: Context, map: MapView) {
        brancherTuiles(context, map)
        map.overlays.removeAll { it is BarreEchelle }
        map.overlays.add(BarreEchelle())
    }

    private fun brancherTuiles(context: Context, map: MapView) {
        val f = fichier(context)
        val act = context as? Activity
        if (estPresent(context) && act != null) {
            try {
                val archive = ArchiveFileFactory.getArchiveFile(f)
                if (archive != null) {
                    archive.init(f) // ouvre la base mbtiles en lecture seule
                    val reg = RegisterAct(act)
                    val online = SourcesCartes.sourceTuiles()
                    val chain = MapTileProviderArray(
                        online, reg,
                        arrayOf(
                            MapTileFileArchiveProvider(reg, online, arrayOf(archive)),
                            MapTileDownloader(online)
                        )
                    )
                    map.setTileProvider(chain)
                    return
                }
            } catch (e: Exception) {
                DebugLog.e("OfflineCarte", "branchement : $e")
            }
        }
        map.setTileSource(SourcesCartes.sourceTuiles())
    }
}