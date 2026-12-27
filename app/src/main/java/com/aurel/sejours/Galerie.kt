package com.aurel.sejours

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.util.Calendar

/** Photo de la galerie : URI MediaStore + GPS + nom. */
data class PhotoGalerie(val uri: String, val lat: Double, val lon: Double, val nom: String)

/**
 * Recherche dans la galerie (MediaStore) les photos correspondant à une étape :
 * prises le jour de la journée et dont le GPS est dans un rayon donné.
 * Rien n'est stocké en base : ces photos ne sont jamais exportées dans le JSON.
 */
object Galerie {

    /** Rayon (m) autour d'une étape pour qu'une photo soit considérée comme correspondante. */
    const val RAYON_M = 1000.0

    fun permission(context: Context): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun permissionAccordee(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, permission(context)) ==
            PackageManager.PERMISSION_GRANTED

    /** Photos du jour [journeeDate] (yyyy-MM-dd, heure locale), avec GPS. */
    fun photosDuJour(context: Context, journeeDate: String): List<PhotoGalerie> {
        if (!permissionAccordee(context)) return emptyList()
        val (debut, fin) = bornesJour(journeeDate)
        val out = ArrayList<PhotoGalerie>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.LATITUDE,
            MediaStore.Images.Media.LONGITUDE
        )
        val selection = "(${MediaStore.Images.Media.DATE_TAKEN} >= ? AND " +
            "${MediaStore.Images.Media.DATE_TAKEN} <= ?) OR " +
            "(${MediaStore.Images.Media.DATE_TAKEN} IS NULL AND " +
            "${MediaStore.Images.Media.DATE_MODIFIED} >= ? AND " +
            "${MediaStore.Images.Media.DATE_MODIFIED} <= ?) AND " +
            "${MediaStore.Images.Media.LATITUDE} IS NOT NULL AND " +
            "${MediaStore.Images.Media.LONGITUDE} IS NOT NULL"
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection, selection,
            arrayOf(debut.toString(), fin.toString(), debut.toString(), fin.toString()),
            "${MediaStore.Images.Media.DATE_TAKEN} ASC"
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iNom = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val iLat = c.getColumnIndexOrThrow(MediaStore.Images.Media.LATITUDE)
            val iLon = c.getColumnIndexOrThrow(MediaStore.Images.Media.LONGITUDE)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val uri = Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString()
                ).toString()
                out.add(
                    PhotoGalerie(
                        uri, c.getDouble(iLat), c.getDouble(iLon),
                        c.getString(iNom) ?: "photo"
                    )
                )
            }
        }
        return out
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
        if (lat == null || lon == null) return emptyList()
        return photos.filter { distanceM(it.lat, it.lon, lat, lon) <= RAYON_M }
    }
}