package com.aurel.sejours

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Collections
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Photo de la galerie : URI MediaStore + GPS + nom. */
data class PhotoGalerie(val uri: String, val lat: Double, val lon: Double, val nom: String)

/**
 * Recherche dans la galerie (MediaStore) les photos correspondant à une étape :
 * prises le jour de la journée et dont le GPS est dans un rayon donné.
 * Rien n'est stocké en base : ces photos ne sont jamais exportées dans le JSON.
 */
object Galerie {

    private const val TAG = "Galerie"

    /** Cache EXIF de la session : URI → GPS (null = EXIF sans GPS). */
    private const val CACHE_MAX = 500

    /**
     * Cache LRU : au-delà de [CACHE_MAX] entrées, la moins récemment utilisée est
     * évacuée. En mémoire uniquement (disparaît avec le processus), jamais sur disque :
     * 500 entrées ≈ 150 Ko au pire. Les « pas de GPS » sont mis en cache aussi
     * (évite de relire l'EXIF à chaque passe) mais seulement quand la permission
     * de localisation est accordée, pour ne pas empoisonner le cache d'un null
     * qui deviendrait lisible après accord.
     */
    private val cacheExif: MutableMap<String, DoubleArray?> =
        Collections.synchronizedMap(object : LinkedHashMap<String, DoubleArray?>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DoubleArray?>): Boolean =
                size > CACHE_MAX
        })

    /** Rayon (m) autour d'une étape pour qu'une photo soit considérée comme correspondante. */
    const val RAYON_M = 1000.0

    /** Permission nécessaire pour lire le GPS EXIF des photos (Android 10+). */
    const val PERM_LOCATION = Manifest.permission.ACCESS_MEDIA_LOCATION

    /** GPS EXIF lisible : pas de redaction avant Android 10, sinon ACCESS_MEDIA_LOCATION requis. */
    fun locationAccordee(context: Context): Boolean =
        Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(context, PERM_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun permission(context: Context): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun permissionAccordee(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, permission(context)) ==
            PackageManager.PERMISSION_GRANTED

    /** Photos du jour [journeeDate] (yyyy-MM-dd, heure locale), avec GPS. */
    fun photosDuJour(context: Context, journeeDate: String): List<PhotoGalerie> {
        val (debut, fin) = bornesJour(journeeDate)
        if (!permissionAccordee(context)) {
            DebugLog.i(TAG, "journée $journeeDate : permission photos refusée → pas de recherche")
            return emptyList()
        }
        DebugLog.i(TAG, "journée $journeeDate : requête MediaStore du ${fmtMs(debut)} au ${fmtMs(fin)}")
        val out = ArrayList<PhotoGalerie>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.LATITUDE,
            MediaStore.Images.Media.LONGITUDE
        )
        val selection = "(${MediaStore.Images.Media.DATE_TAKEN} >= ? AND " +
            "${MediaStore.Images.Media.DATE_TAKEN} <= ?) OR " +
            "(${MediaStore.Images.Media.DATE_TAKEN} IS NULL AND " +
            "${MediaStore.Images.Media.DATE_MODIFIED} >= ? AND " +
            "${MediaStore.Images.Media.DATE_MODIFIED} <= ?)"
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection, selection,
            arrayOf(debut.toString(), fin.toString(), debut.toString(), fin.toString()),
            "${MediaStore.Images.Media.DATE_TAKEN} ASC"
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iNom = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val iDate = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val iLat = c.getColumnIndexOrThrow(MediaStore.Images.Media.LATITUDE)
            val iLon = c.getColumnIndexOrThrow(MediaStore.Images.Media.LONGITUDE)
            var scanned = 0
            while (c.moveToNext()) {
                scanned++
                val id = c.getLong(iId)
                val nom = c.getString(iNom) ?: "photo"
                val date = if (c.isNull(iDate)) "date inconnue" else fmtMs(c.getLong(iDate))
                val uriStr = Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString()
                ).toString()
                // Les colonnes MediaStore sont vides sur Android 10+ : repli sur le GPS EXIF.
                var lat = if (c.isNull(iLat)) null else c.getDouble(iLat)
                var lon = if (c.isNull(iLon)) null else c.getDouble(iLon)
                if (lat != null && lon != null) {
                    DebugLog.i(TAG, "$nom (#$id, $date) : GPS des colonnes MediaStore $lat,$lon")
                } else {
                    DebugLog.i(TAG, "$nom (#$id, $date) : colonnes GPS vides → lecture du GPS EXIF")
                    val gps = gpsExif(context, Uri.parse(uriStr), nom)
                    if (gps == null) {
                        DebugLog.i(TAG, "$nom (#$id) : aucun GPS lisible → photo ignorée")
                        continue
                    }
                    lat = gps[0]
                    lon = gps[1]
                    DebugLog.i(TAG, "$nom (#$id) : GPS EXIF $lat,$lon retenu")
                }
                out.add(PhotoGalerie(uriStr, lat, lon, nom))
            }
            DebugLog.i(TAG, "journée $journeeDate : $scanned photo(s) du jour, ${out.size} avec GPS retenue(s)")
        } ?: DebugLog.e(TAG, "journée $journeeDate : requête MediaStore nulle")
        return out
    }

    /** GPS EXIF d'une photo via son URI MediaStore (Android 10+ : ACCESS_MEDIA_LOCATION requis). */
    private fun gpsExif(context: Context, uri: Uri, nom: String): DoubleArray? {
        if (!locationAccordee(context)) {
            DebugLog.i(TAG, "$nom : ACCESS_MEDIA_LOCATION non accordée → GPS EXIF masqué par Android")
            return null
        }
        val cle = uri.toString()
        synchronized(cacheExif) {
            if (cacheExif.containsKey(cle)) {
                val memoire = cacheExif[cle]
                DebugLog.i(
                    TAG,
                    "$nom : GPS EXIF " +
                        (if (memoire == null) "absent (cache)" else "depuis le cache ${memoire[0]},${memoire[1]}")
                )
                return memoire
            }
        }
        var gps: DoubleArray? = null
        var complet = false
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                val out = FloatArray(2)
                val ok = exif.getLatLong(out)
                complet = true
                if (ok) {
                    gps = doubleArrayOf(out[0].toDouble(), out[1].toDouble())
                } else {
                    DebugLog.i(TAG, "$nom : EXIF sans coordonnée GPS")
                }
            } ?: DebugLog.i(TAG, "$nom : flux de la photo illisible (openInputStream nul)")
        } catch (e: Exception) {
            DebugLog.e(TAG, "$nom : lecture EXIF impossible", e)
        }
        // On ne met en cache qu'une lecture EXIF complète : pas les erreurs d'ouverture.
        if (complet) memorise(cle, gps)
        return gps
    }

    private fun memorise(cle: String, gps: DoubleArray?) {
        synchronized(cacheExif) { cacheExif[cle] = gps }
    }

    /** [debut, fin] en millisecondes (epoch) pour une date yyyy-MM-dd locale. */
    fun bornesJour(journeeDate: String): Pair<Long, Long> {
        val cal = Calendar.getInstance()
        val p = journeeDate.split("-")
        if (p.size == 3) {
            cal.clear()
            cal.set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt(), 0, 0, 0)
        }
        val debut = cal.timeInMillis
        cal.add(Calendar.DAY_OF_MONTH, 1)
        return Pair(debut, cal.timeInMillis - 1)
    }

    /** Distance en mètres entre deux points GPS (haversine). */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLon / 2) * Math.sin(dLon / 2)
        return 2 * r * Math.asin(Math.sqrt(a))
    }

    /** Photos (liste) correspondant à une étape : même journée + GPS dans le rayon. */
    fun photosEtape(photos: List<PhotoGalerie>, lat: Double?, lon: Double?): List<PhotoGalerie> {
        if (lat == null || lon == null) {
            DebugLog.i(TAG, "étape sans coordonnées GPS ($lat/$lon) → aucune photo associable")
            return emptyList()
        }
        val retenues = ArrayList<PhotoGalerie>()
        for (p in photos) {
            val d = distanceM(p.lat, p.lon, lat, lon)
            val ok = d <= RAYON_M
            DebugLog.i(
                TAG,
                "  ${p.nom} : ${d.roundToInt()} m de l'étape ($lat,$lon) → " +
                    (if (ok) "retenue" else "hors rayon de ${RAYON_M.toInt()} m")
            )
            if (ok) retenues.add(p)
        }
        return retenues
    }

    private val fmtDates = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.FRANCE)

    private fun fmtMs(ms: Long): String = fmtDates.format(Date(ms))
}