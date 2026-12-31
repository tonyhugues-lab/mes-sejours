package com.aurel.sejours.util

import java.util.Locale

/**
 * Liens Google Maps pour un point GPS.
 *
 * Logique pure JVM : aucune référence Android. Le format d'URL utilisé est
 * celui documenté par Google (« Maps URLs ») :
 * `https://www.google.com/maps/search/?api=1&query=lat,lon`.
 *
 * Les coordonnées sont formatées avec [Locale.US] et 6 décimales fixes :
 * le séparateur décimal doit rester un point `.` quel que soit le réglage
 * regional de l'appareil, sinon Google Maps interprète mal la requête.
 */
object GeoLinks {

    /** Nombre de décimales fixes émises pour chaque coordonnée. */
    const val DECIMALES = 6

    /**
     * URL Google Maps ouvrant un marqueur au point `(lat, lon)`.
     *
     * @param lat latitude en degrés décimaux (signe inclus).
     * @param lon longitude en degrés décimaux (signe inclus).
     * @return URL complète, séparateur décimal `.` et [DECIMALES] décimales.
     */
    fun lienGoogleMaps(lat: Double, lon: Double): String {
        val la = String.format(Locale.US, "%.6f", lat)
        val lo = String.format(Locale.US, "%.6f", lon)
        return "https://www.google.com/maps/search/?api=1&query=$la,$lo"
    }
}