package com.aurel.sejours

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * Tests unitaires de [Trajets] : polylines, parsing MOTIS, horaires et replis
 * zone non couverte. Le réseau est bouché par [Trajets.httpGet] (faux HTTP) :
 * aucun appel réel n'est émis.
 *
 * JVM pur (pas de Robolectric) : org.json vient de la dépendance de test et
 * android.util.Log renvoie ses valeurs par défaut — cela laisse JaCoCo
 * associer la couverture aux classes du build.
 */
class TrajetsTest {

    private lateinit var savedGet: (String) -> String

    @Before
    fun saveHttp() {
        savedGet = Trajets.httpGet
    }

    @After
    fun restoreHttp() {
        Trajets.httpGet = savedGet
    }

    // ------------------------------------------------------------- faux HTTP

    /** Géométries réelles (encodées) injectées dans les fixtures MOTIS. */
    private val geoBus = Trajets.encodePolyline(
        listOf(doubleArrayOf(45.9, 6.1), doubleArrayOf(45.91, 6.11), doubleArrayOf(45.93, 6.15))
    )
    private val geoSortie = Trajets.encodePolyline(
        listOf(doubleArrayOf(45.91, 6.11), doubleArrayOf(45.92, 6.13))
    )

    /** Réponse MOTIS minimale : un itinéraire marche + bus. */
    private val itinBus = """
        {"itineraries":[{"duration":1500,"startTime":"2026-12-28T10:00:00+01:00",
        "endTime":"2026-12-28T10:25:00+01:00","transfers":1,"legs":[
          {"mode":"WALK","displayName":"Marche","duration":300,
           "startTime":"2026-12-28T10:00:00+01:00","endTime":"2026-12-28T10:05:00+01:00",
           "from":{"name":"A","lat":45.9,"lon":6.1},"to":{"name":"arrêt","lat":45.91,"lon":6.11},
           "legGeometry":{"precision":6,"points":"$geoBus"},"intermediateStops":[]},
          {"mode":"BUS","routeShortName":"2","displayName":"2","duration":900,
           "startTime":"2026-12-28T10:05:00+01:00","endTime":"2026-12-28T10:20:00+01:00",
           "headsign":"PRINGY","agencyName":"SIBRA",
           "from":{"name":"arrêt","stopCode":"S1","lat":45.91,"lon":6.11},
           "to":{"name":"B","stopCode":"S2","lat":45.93,"lon":6.15},
           "legGeometry":{"precision":6,"points":"$geoBus"},
           "intermediateStops":[{"name":"x"},{"name":"y"}]}]}]}
    """.trimIndent()

    /** Réponse de point sondé : bus puis marche de sortie (forme attendue par
     *  l'hybride : un legs de transport avant la marche finale). */
    private val itinHybride = """
        {"itineraries":[{"duration":1200,"startTime":"2026-12-28T10:00:00+01:00",
        "endTime":"2026-12-28T10:20:00+01:00","transfers":0,"legs":[
          {"mode":"BUS","routeShortName":"2","displayName":"2","duration":900,
           "startTime":"2026-12-28T10:00:00+01:00","endTime":"2026-12-28T10:15:00+01:00",
           "from":{"name":"A","lat":45.9,"lon":6.1},"to":{"name":"ARRÊT SONDE","lat":45.91,"lon":6.11},
           "legGeometry":{"precision":6,"points":"$geoBus"}},
          {"mode":"WALK","displayName":"Marche","duration":300,
           "startTime":"2026-12-28T10:15:00+01:00","endTime":"2026-12-28T10:20:00+01:00",
           "from":{"name":"ARRÊT SONDE","lat":45.91,"lon":6.11},
           "to":{"name":"sonde","lat":45.92,"lon":6.13},
           "legGeometry":{"precision":6,"points":"$geoSortie"}}]}]}
    """.trimIndent()

    /** Réponse OSRM : une route de 20 min / 1 km. */
    private val osrmOk = """
        {"routes":[{"duration":1200,"distance":1000,
        "geometry":{"coordinates":[[6.1,45.9],[6.105,45.905],[6.11,45.91]]}}]}
    """.trimIndent()

    private fun fauxHttp(
        motis: (String) -> String = { itinBus },
        osrm: (String) -> String = { osrmOk }
    ) {
        Trajets.httpGet = { url ->
            when {
                url.contains("transitous") -> motis(url)
                url.contains("osrm") || url.contains("routed-foot") -> osrm(url)
                else -> throw IOException("faux http : URL inattendue $url")
            }
        }
    }

    // ------------------------------------------------------------- polyline

    @Test
    fun encodeDecodePolylineAllerRetour() {
        val coords = listOf(
            doubleArrayOf(45.919554, 6.11879),
            doubleArrayOf(45.925, 6.125),
            doubleArrayOf(45.93249, 6.15221)
        )
        val encoded = Trajets.encodePolyline(coords)
        val decoded = Trajets.decodePolyline(encoded, 6)
        assertEquals(3, decoded.size)
        for (i in coords.indices) {
            assertEquals(coords[i][0], decoded[i][0], 1e-6)
            assertEquals(coords[i][1], decoded[i][1], 1e-6)
        }
    }

    @Test
    fun decodePolylineTronconneNeLancePas() {
        val encoded = Trajets.encodePolyline(
            listOf(doubleArrayOf(45.9, 6.1), doubleArrayOf(45.95, 6.15))
        )
        // Coupe au milieu d'un chunk : doit renvoyer au plus ce qui est décodable.
        val tronque = encoded.substring(0, encoded.length - 2)
        val decoded = Trajets.decodePolyline(tronque, 6)
        assertTrue(decoded.size <= 2)
        if (decoded.isNotEmpty()) {
            assertEquals(45.9, decoded[0][0], 1e-6)
            assertEquals(6.1, decoded[0][1], 1e-6)
        }
    }

    @Test
    fun decodePolylineVideRenvoieVide() {
        assertEquals(0, Trajets.decodePolyline("", 6).size)
    }

    // ------------------------------------------------------------- horaires

    @Test
    fun hhmmToMinValideEtInvalide() {
        assertEquals(640, Trajets.hhmmToMin("10:40"))
        assertEquals(0, Trajets.hhmmToMin("00:00"))
        assertEquals(null, Trajets.hhmmToMin("ab"))
        assertEquals(null, Trajets.hhmmToMin(null))
        assertEquals(null, Trajets.hhmmToMin("10"))
    }

    @Test
    fun hhmmAddFrangeEtMinuit() {
        assertEquals("00:30", Trajets.hhmmAdd("23:30", 60))
        assertEquals("09:30", Trajets.hhmmAdd("10:00", -30))
        assertEquals("10:00", Trajets.hhmmAdd("10:00", 0))
    }

    @Test
    fun emojiModeToujoursNonVide() {
        for (mode in listOf(null, "WALK", "BUS", "RAIL", "SUBWAY", "inconnu")) {
            assertTrue("emoji vide pour $mode", Trajets.emojiMode(mode).isNotBlank())
        }
    }

    // ------------------------------------------------------------- parsing MOTIS

    @Test
    fun parseItinerairesComplet() {
        val itins = Trajets.parseItineraires(itinBus)
        assertEquals(1, itins.size)
        val it = itins[0]
        assertEquals(25, it.dureeMin)
        assertEquals("10:00", it.depart)
        assertEquals("10:25", it.arrivee)
        assertEquals(1, it.transfers)
        assertEquals(2, it.legs.size)
        val marche = it.legs[0]
        assertEquals("WALK", marche.mode)
        assertEquals("A", marche.de)
        assertEquals(5, marche.dureeMin)
        val bus = it.legs[1]
        assertEquals("2", bus.ligne)
        assertEquals("PRINGY", bus.direction)
        assertEquals("SIBRA", bus.operateur)
        assertEquals(3, bus.nbArrets) // 2 arrêts intermédiaires + arrivée
        assertEquals("S1", bus.codeDe)
    }

    @Test
    fun parseItinerairesJsonCasseRenvoieVide() {
        assertEquals(0, Trajets.parseItineraires("pas du json").size)
        assertEquals(0, Trajets.parseItineraires("""{"autre":1}""").size)
        assertEquals(0, Trajets.parseItineraires("""{"itineraries":"non"}""").size)
    }

    // ------------------------------------------------------------- verifierPlan

    @Test
    fun verifierPlanCompteLesItineraires() {
        fauxHttp()
        val v = Trajets.verifierPlan(45.9, 6.1, 45.93, 6.15, "2026-12-28", "10:00")
        assertEquals(false, v.window)
        assertEquals(1, v.itineraries)
    }

    @Test
    fun verifierPlanFenetreGtfs() {
        Trajets.httpGet = {
            throw IOException("outside of loaded timetable window: ...")
        }
        val v = Trajets.verifierPlan(45.9, 6.1, 45.93, 6.15, "2027-05-08", "10:00")
        assertTrue(v.window)
        assertEquals(0, v.itineraries)
    }

    @Test
    fun verifierPlanAutreErreurNonVerifiable() {
        Trajets.httpGet = { throw IOException("boom réseau") }
        val v = Trajets.verifierPlan(45.9, 6.1, 45.93, 6.15, "2026-12-28", "10:00")
        assertEquals(false, v.window)
        assertEquals(-1, v.itineraries)
    }

    // ------------------------------------------------------------- pied (OSRM)

    @Test
    fun piedMessageAvecOsrm() {
        fauxHttp()
        // Version synchrone : appel direct avec le faux HTTP, plus de latch.
        val msg = Trajets.piedMessage(45.9, 6.1, 45.93, 6.15)
        assertTrue(msg.startsWith("🚶 À pied : ≈ 20 min"))
        assertTrue(msg.contains("1.0 km"))
    }

    @Test
    fun piedIndisponibleSiOsrmHorsService() {
        Trajets.httpGet = { throw IOException("503") }
        val msg = Trajets.piedMessage(45.9, 6.1, 45.93, 6.15)
        assertTrue(msg.contains("calcul indisponible"))
    }

    @Test
    fun piedMessageReplieSurLeSecondHoteOsrm() {
        // Premier hôte OSRM en panne : le repli sur router.project-osrm.org
        // doit produire le message « À pied » normal.
        Trajets.httpGet = { url ->
            when {
                url.contains("routing.openstreetmap.de") -> throw IOException("503 hôte 1")
                url.contains("router.project-osrm.org") -> osrmOk
                else -> throw IOException("faux http : URL inattendue $url")
            }
        }
        val msg = Trajets.piedMessage(45.9, 6.1, 45.93, 6.15)
        assertTrue(msg.startsWith("🚶 À pied : ≈ 20 min"))
        assertTrue(msg.contains("1.0 km"))
    }

    @Test
    fun piedMessageIndisponibleSiLesDeuxHotesEchouent() {
        // Les deux hôtes OSRM tombent en panne : message d'indisponibilité.
        Trajets.httpGet = { url ->
            if (url.contains("routing.openstreetmap.de") ||
                url.contains("router.project-osrm.org")
            ) throw IOException("503")
            throw IOException("faux http : URL inattendue $url")
        }
        val msg = Trajets.piedMessage(45.9, 6.1, 45.93, 6.15)
        assertTrue(msg.contains("calcul indisponible"))
    }

    // ------------------------------------------------------------- repli zone non couverte

    @Test
    fun planTransportsSyncZoneCouverte() {
        fauxHttp() // MOTIS trouve directement un itinéraire.
        val (raw, fallback) = Trajets.planTransportsSync(
            45.9, 6.1, 45.93, 6.15, "2026-12-28", "10:00", null
        )
        assertNotNull("itinéraire attendu", raw)
        assertEquals(null, fallback)
        val itins = Trajets.parseItineraires(raw!!)
        assertEquals(1, itins.size)
        assertEquals(2, itins[0].legs.size)
    }

    @Test
    fun planTransportsSyncZoneNonCouverteProposePiedEtHybrides() {
        // Destination exacte : MOTIS ne trouve rien (zone non couverte).
        // Points sondés de l'anneau : un itinéraire existe (arrêt desservi).
        fauxHttp(motis = { url ->
            if (url.contains("toPlace=45.93,6.15")) """{"itineraries":[]}""" else itinHybride
        })
        val (raw, fallback) = Trajets.planTransportsSync(
            45.9, 6.1, 45.93, 6.15, "2026-12-28", "10:00", null
        )
        assertNotNull("aucun itinéraire renvoyé", raw)
        assertEquals(null, fallback)
        val itins = Trajets.parseItineraires(raw!!)
        assertTrue("attendu pied + au moins un hybride, eu ${itins.size}", itins.size >= 2)
        assertEquals("WALK", itins[0].legs[0].mode)
    }

    @Test
    fun planTransportsSyncZoneNonCouverteSansProposition() {
        // MOTIS ne trouve rien partout et OSRM est hors service : aucun
        // itinéraire possible, message de repli (estimation à pied incluse).
        fauxHttp(
            motis = { """{"itineraries":[]}""" },
            osrm = { throw IOException("503") }
        )
        val (raw, fallback) = Trajets.planTransportsSync(
            45.9, 6.1, 45.93, 6.15, "2026-12-28", "10:00", null
        )
        assertEquals(null, raw)
        assertNotNull("un message de repli attendu", fallback)
        assertTrue(fallback!!.contains("zone non couverte"))
        assertTrue(fallback.contains("À pied"))
    }

    // ------------------------------------------------------------- géométries

    @Test
    fun jsonPiedStructureEtGeometrie() {
        val json = Trajets.jsonPied(
            "2026-12-28", "10:00", 45, "Départ", "Arrivée",
            listOf(doubleArrayOf(45.9, 6.1), doubleArrayOf(45.95, 6.15))
        )
        val o = org.json.JSONObject(json).getJSONArray("itineraries").getJSONObject(0)
        assertEquals(45 * 60.0, o.getDouble("duration"), 0.001)
        val leg = o.getJSONArray("legs").getJSONObject(0)
        assertEquals("WALK", leg.getString("mode"))
        assertEquals("Départ", leg.getJSONObject("from").getString("name"))
        assertEquals(2, o.getJSONArray("geo").length())
    }

    @Test
    fun geoItineraireEtLegsGeoDepuisRaw() {
        val geo = Trajets.geoItineraire(itinBus, 0)
        assertTrue(geo.isNotEmpty())
        val legs = Trajets.legsGeo(itinBus, 0)
        assertEquals(2, legs.size)
        assertTrue(legs[1].isNotEmpty())
        val transport = Trajets.geoTransport(itinBus)
        assertTrue(transport.isNotEmpty())
    }

    @Test
    fun geoFonctionsTolérantesAuVide() {
        assertEquals(0, Trajets.geoItineraire(null, 0).size)
        assertEquals(0, Trajets.geoItineraire("{}", 3).size)
        assertEquals(0, Trajets.legsGeo(null, 0).size)
        assertEquals(0, Trajets.geoTransport(null).size)
    }
}