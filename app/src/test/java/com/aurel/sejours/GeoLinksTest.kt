package com.aurel.sejours

import com.aurel.sejours.util.GeoLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests unitaires de [GeoLinks] : format de l'URL Google Maps, séparateur
 * décimal forcé en `.` (Locale.US) et 6 décimales fixes. JVM pur.
 */
class GeoLinksTest {

    @Test
    fun formatUrlDeBase() {
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=48.858093,2.294694",
            GeoLinks.lienGoogleMaps(48.858093, 2.294694)
        )
    }

    @Test
    fun separateurDecimalToujoursUnPoint() {
        // Formatage indépendant de la locale : le point est obligatoire,
        // la virgule casserait l'interprétation de la requête par Google.
        val url = GeoLinks.lienGoogleMaps(43.5, 1.5)
        assertTrue(url.endsWith("43.500000,1.500000"))
        // Le séparateur décimal ne doit jamais être une virgule.
        assertFalse(url.substringAfter("query=").contains("43,5"))
    }

    @Test
    fun sixDecimalesFixes() {
        val url = GeoLinks.lienGoogleMaps(1.0, -3.25)
        val query = url.substringAfter("query=")
        val (la, lo) = query.split(",")
        assertEquals(6, la.substringAfter(".").length)
        assertEquals(6, lo.substringAfter(".").length)
        assertEquals("1.000000", la)
        assertEquals("-3.250000", lo)
    }

    @Test
    fun virguleEntreLatitudeEtLongitude() {
        val query = GeoLinks.lienGoogleMaps(10.123456, -20.654321).substringAfter("query=")
        assertEquals(1, query.count { it == ',' })
        val (la, lo) = query.split(",")
        assertEquals("10.123456", la)
        assertEquals("-20.654321", lo)
    }

    @Test
    fun coordonneesNegativesEtZero() {
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=-0.500000,0.000000",
            GeoLinks.lienGoogleMaps(-0.5, 0.0)
        )
    }
}