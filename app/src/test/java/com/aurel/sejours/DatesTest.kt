package com.aurel.sejours

import com.aurel.sejours.util.Dates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests unitaires de [Dates] : parsing ISO, formats français, durées et
 * conversions UTC (MaterialDatePicker). JVM pur.
 */
class DatesTest {

    @Test
    fun parseValideEtInvalide() {
        assertTrue(Dates.valide("2026-12-28"))
        assertFalse(Dates.valide("28/12/2026"))
        assertFalse(Dates.valide(""))
        assertFalse(Dates.valide(null))
        assertFalse(Dates.valide("rien"))
        // SimpleDateFormat est laxiste : « 2026-13-45 » décale au lieu d'échouer.
        assertTrue(Dates.valide("2026-13-45"))
        assertTrue(Dates.parse("2026-12-28") != null)
        assertNull(Dates.parse("rien"))
    }

    @Test
    fun formatsFrancais() {
        assertEquals("28/12/2026", Dates.court("2026-12-28"))
        assertEquals("lundi 28 décembre 2026", Dates.longFr("2026-12-28"))
        assertNull(Dates.court(null))
        assertNull(Dates.longFr("invalide"))
    }

    @Test
    fun comparerEtDuree() {
        assertTrue(Dates.comparer("2026-01-02", "2026-01-01") > 0)
        assertEquals(0, Dates.comparer("2026-01-01", "2026-01-01"))
        assertEquals(0, Dates.comparer("pas une date", "2026-01-01"))
        assertEquals(4, Dates.dureeJours("2026-01-01", "2026-01-04")) // inclusifs
        assertEquals(0, Dates.dureeJours("2026-01-04", "2026-01-01"))
        assertEquals(0, Dates.dureeJours(null, "2026-01-01"))
    }

    @Test
    fun joursTextePluriel() {
        assertEquals("1 jour", Dates.joursTexte(1))
        assertEquals("3 jours", Dates.joursTexte(3))
    }

    @Test
    fun ajouterJoursEtPlage() {
        assertEquals("2026-01-02", Dates.ajouterJours("2026-01-01", 1))
        assertEquals("2026-02-01", Dates.ajouterJours("2026-01-31", 1))
        assertEquals(
            listOf("2026-01-30", "2026-01-31", "2026-02-01", "2026-02-02"),
            Dates.plage("2026-01-30", "2026-02-02")
        )
    }

    @Test
    fun allerRetourUtcMillis() {
        assertEquals("2026-06-15", Dates.utcMillisVersIso(Dates.isoVersUtcMillis("2026-06-15")))
        assertEquals("2026-01-01", Dates.utcMillisVersIso(Dates.isoVersUtcMillis("2026-01-01")))
    }

    @Test
    fun memeJour() {
        val a = Dates.calOf(Dates.parse("2026-12-28")!!)
        val b = Dates.calOf(Dates.parse("2026-12-28")!!)
        val c = Dates.calOf(Dates.parse("2026-12-29")!!)
        assertTrue(Dates.memeJour(a, b))
        assertFalse(Dates.memeJour(a, c))
    }
}