package com.aurel.sejours

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Régression du bug « heure de départ 6h00 → premiers itinéraires MOTIS
 * seulement à 7h15 » : la requête MOTIS et l'affichage des horaires doivent
 * utiliser le fuseau du PAYS du séjour (Asia/Tokyo ici), jamais celui de
 * l'appareil (Paris) — preuves : requêtes réelles api.transitous.org,
 * premier départ 06:07 JST avec +09:00 contre 14:00 JST avec +01:00.
 */
class TrajetsTimezoneTest {

    /** Réponse MOTIS minimale : un itinéraire partant à 21:07Z = 06:07 JST. */
    private val jsonUnItin = """
        {"itineraries":[{"duration":1440,"startTime":"2027-03-16T21:07:00Z",
         "endTime":"2027-03-16T21:31:00Z","transfers":0,
         "legs":[{"mode":"WALK","duration":600,"startTime":"2027-03-16T21:07:00Z",
          "endTime":"2027-03-16T21:17:00Z","from":{"name":"A"},"to":{"name":"B"}}]}]}
    """.trimIndent()

    private val urls = ArrayList<String>()

    private fun capturer() {
        urls.clear()
        Trajets.httpGet = { u -> urls.add(u); jsonUnItin }
    }

    @Test
    fun requeteMotisUtiliseLeFuseauDuPaysPasCeluiDeAppareil() {
        capturer()
        Trajets.planTransportsSync(
            35.68, 139.76, 35.67, 139.70, "2027-03-17", "06:00", null,
            ZoneId.of("Asia/Tokyo")
        )
        // Encodage URL : '+' → %2B. L'offset de la requête doit être +09:00.
        assertTrue(
            "URL MOTIS sans offset JST : ${urls[0]}",
            urls[0].contains("2027-03-17T06%3A00%3A00%2B09%3A00")
        )
    }

    @Test
    fun offsetParDefautResteCeluiDeAppareil() {
        capturer()
        Trajets.planTransportsSync(35.68, 139.76, 35.67, 139.70, "2027-03-17", "06:00", null)
        val attendu = Trajets.offsetPour(ZoneId.systemDefault(), "2027-03-17")
            .replace("+", "%2B").replace(":", "%3A")
        assertTrue(
            "URL MOTIS sans offset appareil : ${urls[0]}",
            urls[0].contains("2027-03-17T06%3A00%3A00$attendu")
        )
    }

    @Test
    fun affichageHeuresDansLeFuseauDuVoyage() {
        // 21:07Z = 06:07 à Tokyo ; dans le fuseau appareil (JVM de test)
        // l'affichage doit suivre la zone passée, pas systemDefault.
        val itinsTokyo = Trajets.parseItineraires(jsonUnItin, ZoneId.of("Asia/Tokyo"))
        assertEquals("06:07", itinsTokyo[0].depart)
        assertEquals("06:31", itinsTokyo[0].arrivee)
        val attenduAppareil = Instant.parse("2027-03-16T21:07:00Z")
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("HH:mm"))
        assertEquals(attenduAppareil, Trajets.parseItineraires(jsonUnItin)[0].depart)
    }

    @Test
    fun offsetPourConscientHeureEtee() {
        // Paris : +01:00 en hiver, +02:00 en été (heure d'été européenne).
        assertEquals("+01:00", Trajets.offsetPour(ZoneId.of("Europe/Paris"), "2027-01-15"))
        assertEquals("+02:00", Trajets.offsetPour(ZoneId.of("Europe/Paris"), "2027-07-15"))
        // Japon : pas d'heure d'été.
        assertEquals("+09:00", Trajets.offsetPour(ZoneId.of("Asia/Tokyo"), "2027-01-15"))
        assertEquals("+09:00", Trajets.offsetPour(ZoneId.of("Asia/Tokyo"), "2027-07-15"))
    }
}