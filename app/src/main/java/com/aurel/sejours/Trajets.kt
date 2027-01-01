package com.aurel.sejours

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Calcul de trajets entre deux points d'une journée :
 * - à pied : OSRM (OpenStreetMap) ;
 * - bus / train / tram : API MOTIS de Transitous (https://transitous.org),
 *   gratuite et non commerciale, avec attribution dans les résultats.
 * Si les transports en commun ne sont pas couverts (zone ou horaires hors
 * période), on retombe automatiquement sur l'estimation à pied.
 */
object Trajets {

    private const val UA = "MesSejours/1.0 (application personnelle, non commerciale)"

    data class PointJournee(val label: String, val lat: Double, val lon: Double)

    private fun emoji(mode: String?): String = when (mode) {
        "WALK" -> "🚶"
        "SUBWAY", "METRO" -> "🚇"
        "RAIL", "TRAIN" -> "🚆"
        "BUS" -> "🚌"
        "TRAM" -> "🚊"
        "FERRY" -> "⛴️"
        "CABLE_CAR", "CABLEWAY" -> "🚡"
        else -> "🚏"
    }

    /** Point d'entrée HTTP. Les tests unitaires le remplacent par un faux
     *  (voir TrajetsTest) : aucune requête réseau n'est émise pendant les tests. */
    internal var httpGet: (String) -> String = ::getJsonReal

    private fun getJsonReal(u: String): String {
        val conn = URL(u).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", UA)
        conn.connectTimeout = 12000
        conn.readTimeout = 12000
        conn.connect()
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val texte = stream?.bufferedReader()?.use { it.readText() } ?: ""
        DebugLog.i("NET", "HTTP $code ← $u")
        DebugLog.i("NET", "réponse (${texte.length} car.) : ${texte.take(200)}")
        if (code !in 200..299) throw RuntimeException("HTTP $code : ${texte.take(220)}")
        return texte
    }

    /** 2027-03-17 → 17/03/2027 (pour les messages à l'utilisateur). */
    private fun frDate(iso: String): String =
        "%s/%s/%s".format(iso.substring(8, 10), iso.substring(5, 7), iso.substring(0, 4))

    /** Résultat d'une vérification simple : date hors fenêtre GTFS, nombre
     *  d'itinéraires, heure de départ du premier itinéraire. */
    data class VerifPlan(val window: Boolean, val itineraries: Int, val firstDepart: String?)

    /** Vérifie qu'un trajet reste « disponible » à une date/heure données
     *  (MOTIS). Les erreurs de fenêtre d'horaires ne lancent pas : flag window. */
    fun verifierPlan(
        flat: Double, flon: Double, tlat: Double, tlon: Double,
        dateIso: String, heure: String,
        zone: ZoneId = ZoneId.systemDefault()
    ): VerifPlan = try {
        val off = offsetPour(zone, dateIso)
        val t = URLEncoder.encode("${dateIso}T${heure}:00$off", "UTF-8")
        val raw = httpGet(
            "https://api.transitous.org/api/v6/plan?fromPlace=$flat,$flon&toPlace=$tlat,$tlon&time=$t"
        )
        val o = JSONObject(raw)
        val arr = o.optJSONArray("itineraries")
        VerifPlan(false, arr?.length() ?: 0, arr?.optJSONObject(0)?.optString("depart"))
    } catch (e: Exception) {
        // Fenêtre GTFS : trajets non vérifiables pour cette date.
        // Autre erreur (réseau…) : non vérifiable aussi, sans alerter.
        if (e.message?.contains("outside of loaded timetable window") == true)
            VerifPlan(true, 0, null)
        else VerifPlan(false, -1, null)
    }

    /** Offset ISO ±HH:MM d'un offset de fuseau. */
    private fun formatOffset(offSec: Int): String {
        val sign = if (offSec >= 0) "+" else "-"
        val abs = Math.abs(offSec)
        return "$sign%02d:%02d".format(abs / 3600, (abs % 3600) / 60)
    }

    /** Offset de la zone de l'APPAREIL (repli pays inconnu). */
    private fun offsetDz(): String =
        formatOffset(Instant.now().atZone(ZoneId.systemDefault()).offset.totalSeconds)

    /** Offset ISO ±HH:MM de la zone de DÉPART du voyage à la date donnée :
     *  MOTIS interprète `time` avec cet offset. Utiliser l'offset de l'appareil
     *  (Paris) pour un séjour Tokyo décale la requête de plusieurs heures —
     *  bug « heure de départ 6h00 → premiers itinéraires seulement à 7h15 ».
     *  Conscient de l'heure d'été (offset pris à midi solaire de la date). */
    fun offsetPour(zone: ZoneId, dateIso: String): String = formatOffset(
        try {
            java.time.ZonedDateTime
                .of(java.time.LocalDate.parse(dateIso), java.time.LocalTime.of(12, 0), zone)
                .offset.totalSeconds
        } catch (e: Exception) {
            0
        }
    )

    private fun queryMotis(flat: Double, flon: Double, tlat: Double, tlon: Double, time: String): JSONObject {
        val t = URLEncoder.encode(time, "UTF-8")
        val u = "https://api.transitous.org/api/v6/plan?fromPlace=$flat,$flon&toPlace=$tlat,$tlon&time=$t"
        return JSONObject(httpGet(u))
    }

    // ------------------------------------------- zone non couverte : hybrides

    /** Encode une polyline (algorithme Google), précision donnée. */
    fun encodePolyline(coords: List<DoubleArray>, precision: Int = 6): String {
        val factor = Math.pow(10.0, precision.toDouble())
        val sb = StringBuilder()
        var prevLat = 0
        var prevLon = 0
        for (c in coords) {
            val lat = Math.round(c[0] * factor).toInt()
            val lon = Math.round(c[1] * factor).toInt()
            sb.append(encodeChunk(lat - prevLat)).append(encodeChunk(lon - prevLon))
            prevLat = lat
            prevLon = lon
        }
        return sb.toString()
    }

    private fun encodeChunk(v0: Int): String {
        var v = v0
        if (v < 0) v = v.inv()
        v = v shl 1
        val sb = StringBuilder()
        while (v >= 0x20) {
            sb.append((((0x20 or (v and 0x1F)) + 63).toChar()))
            v = v shr 5
        }
        sb.append((v + 63).toChar())
        return sb.toString()
    }

    /** Hôtes OSRM essayés dans l'ordre pour les trajets à pied. */
    private val osrmHosts = listOf(
        "https://routing.openstreetmap.de/routed-foot/route/v1/foot",
        "https://router.project-osrm.org/route/v1/foot"
    )

    /** Nom simple de la dernière erreur OSRM rencontrée (pour le message
     *  d'indisponibilité de [piedMessage], qui cite la cause). */
    private var derniereErreurOsrm = "inconnue"

    /**
     * Requête OSRM unique : boucle sur [osrmHosts] et renvoie le premier
     * « routes[0] » lisible en JSON, ou null si tous les hôtes échouent.
     * `overview=true` demande la géométrie complète (geojson), false
     * uniquement durée/distance.
     */
    private fun osrmRoute(
        flat: Double, flon: Double, tlat: Double, tlon: Double,
        overview: Boolean
    ): JSONObject? {
        val ov = if (overview) "full&geometries=geojson" else "false"
        for (h in osrmHosts) {
            try {
                val u = "$h/$flon,$flat;$tlon,$tlat?overview=$ov"
                val j = JSONObject(httpGet(u))
                return j.getJSONArray("routes").getJSONObject(0)
            } catch (e: Exception) {
                derniereErreurOsrm = e.javaClass.simpleName
                DebugLog.e("TRAJETS", "osrmRoute via $h échoué", e)
            }
        }
        return null
    }

    /** Itinéraire à pied OSRM (géométrie + minutes), null si indisponible. */
    private fun osrmFootSync(
        flat: Double, flon: Double, tlat: Double, tlon: Double
    ): Pair<List<DoubleArray>, Int>? {
        val route = osrmRoute(flat, flon, tlat, tlon, overview = true) ?: return null
        return try {
            val min = (route.getDouble("duration") / 60).toInt()
            val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
            val geo = ArrayList<DoubleArray>()
            for (i in 0 until coords.length()) {
                val c = coords.getJSONArray(i)
                geo.add(doubleArrayOf(c.getDouble(1), c.getDouble(0)))
            }
            if (geo.isNotEmpty()) geo to min else null
        } catch (ex: Exception) {
            DebugLog.e("TRAJETS", "osrmFootSync : réponse OSRM illisible", ex)
            null
        }
    }

    /** Distance à pied (km) via OSRM (`overview=false` : durée/distance
     *  seulement), null si indisponible. Sert à affiner les segments entre
     *  étapes consécutives (vrai tracé plutôt qu'à vol d'oiseau). */
    fun distancePiedKm(
        flat: Double, flon: Double, tlat: Double, tlon: Double
    ): Double? = try {
        osrmRoute(flat, flon, tlat, tlon, overview = false)?.getDouble("distance")?.div(1000.0)
    } catch (ex: Exception) {
        DebugLog.e("TRAJETS", "distancePiedKm : réponse OSRM illisible", ex)
        null
    }

    /** Appel OSRM piéton unique (`overview=full&geometries=geojson`) : km
     *  réels + géométrie du chemin (couples [lat, lon], conversion lon/lat
     *  du geojson déjà faite), ou null si les deux hôtes échouent. Utilisé
     *  par [com.aurel.sejours.util.DistancesPied] pour mettre km et tracé
     *  en cache ensemble (un seul appel réseau par paire de points). */
    fun piedRouteSync(
        flat: Double, flon: Double, tlat: Double, tlon: Double
    ): Pair<Double, List<DoubleArray>>? {
        val route = osrmRoute(flat, flon, tlat, tlon, overview = true) ?: return null
        return try {
            val km = route.getDouble("distance") / 1000.0
            val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
            val geo = ArrayList<DoubleArray>()
            for (i in 0 until coords.length()) {
                val c = coords.getJSONArray(i)
                geo.add(doubleArrayOf(c.getDouble(1), c.getDouble(0)))
            }
            if (geo.isEmpty()) null else km to geo
        } catch (ex: Exception) {
            DebugLog.e("TRAJETS", "piedRouteSync : réponse OSRM illisible", ex)
            null
        }
    }

    private fun isoLocal(dateIso: String, hhmm: String, offset: String): String =
        "${dateIso}T$hhmm:00$offset"

    /** Décale un ISO "AAAA-MM-JJTHH:mm:ss±ZZ:ZZ" de `min` minutes. */
    private fun isoApres(iso: String, min: Int): String = try {
        val h = iso.substring(11, 13).toInt()
        val m = iso.substring(14, 16).toInt()
        val t = (((h * 60 + m + min) % 1440) + 1440) % 1440
        "${iso.substring(0, 11)}%02d:%02d:00%s".format(t / 60, t % 60, iso.substring(19))
    } catch (ex: Exception) {
        iso
    }

    private fun diffMin(isoA: String, isoB: String): Int = try {
        val a = isoA.substring(11, 13).toInt() * 60 + isoA.substring(14, 16).toInt()
        val b = isoB.substring(11, 13).toInt() * 60 + isoB.substring(14, 16).toInt()
        b - a
    } catch (ex: Exception) {
        0
    }

    /**
     * Quand l'arrivée n'est desservie par aucune ligne GTFS chargée (0 itinéraire
     * MOTIS) : propose un trajet à pied complet (OSRM) puis des hybrides
     * marche + bus/train jusqu'à un arrêt desservi proche de l'arrivée, la
     * dernière marche étant recalculée à pied de cet arrêt au point.
     * Renvoie un JSON « itineraries » au format MOTIS, ou null si rien à proposer.
     */
    private fun proposerCouverture(
        flat: Double, flon: Double, tlat: Double, tlon: Double,
        dateIso: String, deps: String, offset: String
    ): String? {
        val itins = ArrayList<JSONObject>()
        // 1) trajet à pied complet.
        val pied = osrmFootSync(flat, flon, tlat, tlon)
        if (pied != null) {
            val (geo, min) = pied
            val debut = isoLocal(dateIso, deps, offset)
            val leg = JSONObject()
                .put("mode", "WALK")
                .put("displayName", "Marche")
                .put("from", JSONObject().put("name", "Point de départ"))
                .put("to", JSONObject().put("name", "Point d'arrivée"))
                .put("duration", min * 60.0)
                .put("startTime", debut)
                .put("endTime", isoApres(debut, min))
                .put(
                    "legGeometry", JSONObject()
                        .put("precision", 6)
                        .put("points", encodePolyline(geo))
                )
            itins.add(
                JSONObject()
                    .put("duration", min * 60.0)
                    .put("startTime", debut)
                    .put("endTime", isoApres(debut, min))
                    .put("transfers", 0)
                    .put("legs", org.json.JSONArray().put(leg))
            )
        }
        // 2) hybrides : anneau de points sondés autour de l'arrivée ; un point
        //    sondé qui renvoie un itinéraire révèle un arrêt desservis proche.
        val m = 111320.0
        val cosLat = Math.cos(Math.toRadians(tlat))
        outer@ for (rayon in intArrayOf(600, 1200)) {
            for (k in 0 until 8) {
                val th = Math.toRadians(k * 45.0)
                val plat = tlat + rayon * Math.cos(th) / m
                val plon = tlon + rayon * Math.sin(th) / (m * cosLat)
                val o = try {
                    queryMotis(flat, flon, plat, plon, isoLocal(dateIso, deps, offset))
                } catch (ex: Exception) {
                    continue
                }
                val it0 = o.optJSONArray("itineraries")?.optJSONObject(0) ?: continue
                val legs = it0.optJSONArray("legs") ?: continue
                var idxEg = -1
                for (i in legs.length() - 1 downTo 0) {
                    if (legs.getJSONObject(i).optString("mode") == "WALK") {
                        idxEg = i
                        break
                    }
                }
                // Il faut un legs de transport avant la marche de sortie.
                if (idxEg < 1) continue
                val eg = legs.getJSONObject(idxEg)
                val lg = eg.optJSONObject("legGeometry") ?: continue
                val pts = try {
                    decodePolyline(lg.getString("points"), lg.optInt("precision", 6))
                } catch (ex: Exception) {
                    continue
                }
                if (pts.isEmpty()) continue
                val s2 = pts[0] // début de la marche de sortie = arrêt desservi
                val eg2 = osrmFootSync(s2[0], s2[1], tlat, tlon) ?: continue
                val (geoEg, minEg) = eg2
                val startEg = legs.getJSONObject(idxEg - 1).optString("endTime", "")
                if (startEg.isEmpty()) continue
                val nomArret = eg.optJSONObject("from")?.optString("name", "")
                    ?.ifEmpty { "arrêt" } ?: "arrêt"
                val legEg = JSONObject()
                    .put("mode", "WALK")
                    .put("displayName", "Marche")
                    .put("from", JSONObject().put("name", nomArret))
                    .put("to", JSONObject().put("name", "Point d'arrivée"))
                    .put("duration", minEg * 60.0)
                    .put("startTime", startEg)
                    .put("endTime", isoApres(startEg, minEg))
                    .put(
                        "legGeometry", JSONObject()
                            .put("precision", 6)
                            .put("points", encodePolyline(geoEg))
                    )
                val nl = org.json.JSONArray()
                for (i in 0 until legs.length()) if (i != idxEg) nl.put(legs.getJSONObject(i))
                nl.put(legEg)
                it0.put("legs", nl)
                it0.put("endTime", isoApres(startEg, minEg))
                val dmin = diffMin(it0.optString("startTime", ""), it0.optString("endTime", ""))
                if (dmin > 0) it0.put("duration", dmin * 60.0)
                DebugLog.i(
                    "TRAJETS",
                    "hybride : arrêt « $nomArret » à $rayon m, marche finale ≈ $minEg min"
                )
                itins.add(it0)
                if (itins.size >= 4) break@outer
            }
        }
        if (itins.isEmpty()) return null
        val ja = org.json.JSONArray()
        itins.forEach { ja.put(it) }
        return JSONObject().put("itineraries", ja).toString()
    }

    fun emojiMode(mode: String?): String = emoji(mode)

    /** Heure courante du système au format HH:mm (défaut des pickers). */
    fun heureMaintenant(): String =
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date())

    /** Décale une heure HH:mm de `min` minutes. */
    fun hhmmAdd(base: String, min: Int): String = minToHhmm((hhmmToMin(base) ?: 0) + min)

    private fun hhmm(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String =
        if (iso.isNullOrEmpty()) "" else try {
            Instant.parse(iso).atZone(zone)
                .format(DateTimeFormatter.ofPattern("HH:mm"))
        } catch (e: Exception) {
            ""
        }

    data class LegTrajet(
        val mode: String, val ligne: String, val de: String, val a: String,
        val dureeMin: Int, val debut: String, val fin: String,
        val direction: String = "", val operateur: String = "",
        val codeDe: String = "", val codeA: String = "", val nbArrets: Int = 0
    )

    data class ItineraireTrajet(
        val dureeMin: Int, val depart: String, val arrivee: String,
        val transfers: Int, val legs: List<LegTrajet>
    )

    /** Convertit la réponse brute MOTIS en liste d'itinéraires structurés. */
    fun parseItineraires(
        json: String, zone: ZoneId = ZoneId.systemDefault()
    ): List<ItineraireTrajet> {
        val out = ArrayList<ItineraireTrajet>()
        try {
            val itins = JSONObject(json).getJSONArray("itineraries")
            for (k in 0 until itins.length()) {
                val it = itins.getJSONObject(k)
                val legs = ArrayList<LegTrajet>()
                val jl = it.getJSONArray("legs")
                for (i in 0 until jl.length()) {
                    val leg = jl.getJSONObject(i)
                    val f = leg.getJSONObject("from")
                    val t = leg.getJSONObject("to")
                    val inter = leg.optJSONArray("intermediateStops")
                    legs.add(
                        LegTrajet(
                            mode = leg.getString("mode"),
                            ligne = leg.optString("routeShortName", "")
                                .ifEmpty { leg.optString("displayName", "") },
                            de = f.optString("name", ""),
                            a = t.optString("name", ""),
                            dureeMin = leg.optDouble("duration", 0.0).toInt() / 60,
                            debut = hhmm(leg.optString("startTime"), zone),
                            fin = hhmm(leg.optString("endTime"), zone),
                            direction = leg.optString("headsign", ""),
                            operateur = leg.optString("agencyName", ""),
                            codeDe = f.optString("stopCode", ""),
                            codeA = t.optString("stopCode", ""),
                            nbArrets = if (inter != null) inter.length() + 1 else 0
                        )
                    )
                }
                out.add(
                    ItineraireTrajet(
                        dureeMin = it.optDouble("duration", 0.0).toInt() / 60,
                        depart = hhmm(it.optString("startTime"), zone),
                        arrivee = hhmm(it.optString("endTime"), zone),
                        transfers = it.optInt("transfers", 0),
                        legs = legs
                    )
                )
            }
        } catch (e: Exception) {
            DebugLog.e("TRAJETS", "parse itinéraires échoué", e)
        }
        return out
    }

    /**
     * Message « à pied » (OSRM) : durée et distance approximatives du trajet,
     * ou message d'indisponibilité si les deux serveurs OSRM échouent.
     * Version SYNCHRONE : à appeler depuis une coroutine sur Dispatchers.IO
     * (les activités passent par lifecycleScope) ; les tests unitaires
     * l'appellent directement avec le faux HTTP [httpGet].
     */
    fun piedMessage(flat: Double, flon: Double, tlat: Double, tlon: Double): String {
        val route = osrmRoute(flat, flon, tlat, tlon, overview = false)
            ?: return "🚶 À pied : calcul indisponible ($derniereErreurOsrm)"
        return try {
            val min = (route.getDouble("duration") / 60).toInt()
            val km = route.getDouble("distance") / 1000
            "🚶 À pied : ≈ $min min · " + String.format(Locale.ROOT, "%.1f", km) + " km"
        } catch (e: Exception) {
            DebugLog.e("TRAJETS", "pied : réponse OSRM illisible", e)
            "🚶 À pied : calcul indisponible (${e.javaClass.simpleName})"
        }
    }

    /** Convertit "HH:mm" en minutes ; null si invalide. */
    fun hhmmToMin(s: String?): Int? {
        val p = s?.split(":")
        if (p == null || p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        return h * 60 + m
    }

    private fun minToHhmm(min: Int): String {
        val m = ((min % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }

    /** Décode une polyline encodée (algorithme Google) en liste de [lat, lon]. */
    fun decodePolyline(s: String, precision: Int): List<DoubleArray> {
        val factor = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<DoubleArray>()
        var index = 0; var lat = 0; var lon = 0
        while (index < s.length) {
            var result = 0; var shift = 0; var b: Int
            do {
                if (index >= s.length) return out // chunk tronqué : on s'arrête proprement
                b = s[index++].code - 63; result = result or ((b and 0x1F) shl shift); shift += 5
            } while (b >= 0x20)
            val dlat = if (result and 1 != 0) (result shr 1).inv() else result shr 1
            lat += dlat
            result = 0; shift = 0
            do {
                if (index >= s.length) return out
                b = s[index++].code - 63; result = result or ((b and 0x1F) shl shift); shift += 5
            } while (b >= 0x20)
            val dlon = if (result and 1 != 0) (result shr 1).inv() else result shr 1
            lon += dlon
            out.add(doubleArrayOf(lat / factor, lon / factor))
        }
        return out
    }

    /** Géométrie du trajet réel : première itinéraire MOTIS, tous legs confondus. */
    fun geoTransport(raw: String?): List<DoubleArray> {
        if (raw == null) return emptyList()
        return try {
            val legs = JSONObject(raw).getJSONArray("itineraries").getJSONObject(0).getJSONArray("legs")
            val out = ArrayList<DoubleArray>()
            for (i in 0 until legs.length()) {
                val lg = legs.getJSONObject(i).optJSONObject("legGeometry") ?: continue
                out.addAll(decodePolyline(lg.getString("points"), lg.optInt("precision", 6)))
            }
            out
        } catch (e: Exception) {
            DebugLog.e("TRAJETS", "géométrie MOTIS illisible", e)
            emptyList()
        }
    }

    /**
     * Géométrie d'un itinéraire donné (index dans « itineraries ») :
     * legs décodés, ou tableau « geo » fourni pour les trajets à pied.
     */
    fun geoItineraire(raw: String?, index: Int): List<DoubleArray> {
        if (raw == null) return emptyList()
        return try {
            val it = JSONObject(raw).getJSONArray("itineraries").getJSONObject(index)
            val ja = it.optJSONArray("geo")
            if (ja != null) {
                val out = ArrayList<DoubleArray>()
                for (i in 0 until ja.length()) {
                    val c = ja.getJSONArray(i)
                    out.add(doubleArrayOf(c.getDouble(0), c.getDouble(1)))
                }
                return out
            }
            val legs = it.getJSONArray("legs")
            val out = ArrayList<DoubleArray>()
            for (i in 0 until legs.length()) {
                val lg = legs.getJSONObject(i).optJSONObject("legGeometry") ?: continue
                out.addAll(decodePolyline(lg.getString("points"), lg.optInt("precision", 6)))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Géométries séparées de chaque leg d'un itinéraire (marche, métro, train…),
     * pour un tracé par mode sur la carte. Pied : tout le tracé sur le 1er leg.
     */
    fun legsGeo(raw: String?, index: Int): List<List<DoubleArray>> {
        if (raw == null) return emptyList()
        return try {
            val it = JSONObject(raw).getJSONArray("itineraries").getJSONObject(index)
            val legs = it.getJSONArray("legs")
            val out = ArrayList<List<DoubleArray>>()
            val ja = it.optJSONArray("geo")
            if (ja != null) {
                val all = ArrayList<DoubleArray>()
                for (i in 0 until ja.length()) {
                    val c = ja.getJSONArray(i)
                    all.add(doubleArrayOf(c.getDouble(0), c.getDouble(1)))
                }
                for (i in 0 until legs.length()) out.add(if (i == 0) all else emptyList())
                return out
            }
            for (i in 0 until legs.length()) {
                val lg = legs.getJSONObject(i).optJSONObject("legGeometry")
                out.add(
                    if (lg != null) decodePolyline(lg.getString("points"), lg.optInt("precision", 6))
                    else emptyList()
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Géométrie du trajet à pied via OSRM (overview=full) + durée en minutes,
     * ou null si les deux serveurs échouent. Version SYNCHRONE : à appeler
     * depuis une coroutine sur Dispatchers.IO (voir DialogueTrajets).
     */
    fun piedGeoSync(
        flat: Double, flon: Double, tlat: Double, tlon: Double
    ): Pair<List<DoubleArray>, Int>? = osrmFootSync(flat, flon, tlat, tlon)

    /**
     * Construit un JSON au format MOTIS pour un trajet à pied, afin qu'il passe
     * par la même fenêtre de sélection (« Choisir ce trajet ») que bus/train.
     */
    fun jsonPied(
        dateIso: String, debut: String, min: Int,
        fromLabel: String, toLabel: String,
        geo: List<DoubleArray> = emptyList(),
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val off = offsetPour(zone, dateIso)
        val fin = hhmmAdd(debut, min)
        val isoDebut = "${dateIso}T${debut}:00$off"
        val isoFin = "${dateIso}T${fin}:00$off"
        val dur = min * 60.0
        val leg = JSONObject()
            .put("mode", "WALK")
            .put("displayName", "Marche")
            .put("from", JSONObject().put("name", fromLabel))
            .put("to", JSONObject().put("name", toLabel))
            .put("duration", dur)
            .put("startTime", isoDebut)
            .put("endTime", isoFin)
        val itin = JSONObject()
            .put("duration", dur)
            .put("startTime", isoDebut)
            .put("endTime", isoFin)
            .put("transfers", 0)
            .put("legs", org.json.JSONArray().put(leg))
        if (geo.isNotEmpty()) {
            val jg = org.json.JSONArray()
            for (p in geo) jg.put(org.json.JSONArray().put(p[0]).put(p[1]))
            itin.put("geo", jg)
        }
        return JSONObject().put("itineraries", org.json.JSONArray().put(itin)).toString()
    }

    private fun heureArriveeMotis(raw: String?): String? {
        if (raw == null) return null
        return try {
            val it = JSONObject(raw).getJSONArray("itineraries").getJSONObject(0)
            hhmm(it.optString("endTime"))
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Version SYNCHRONE du plan de transports : renvoie un Pair
     * « itinéraire brut MOTIS, message de repli » — l'un des deux est null.
     * La fenêtre de sélection affiche les itinéraires. À appeler depuis une
     * coroutine sur Dispatchers.IO (les activités passent par lifecycleScope) ;
     * les tests unitaires l'appellent directement avec le faux HTTP [httpGet].
     *
     * @param departSouhaitee heure "HH:mm" à laquelle le trajet peut débuter
     *        (fin de l'étape précédente), sinon 09:00 par défaut.
     * @param arriveeSouhaitee heure "HH:mm" visée pour l'arrivée (heure de
     *        l'étape d'arrivée) : la requête est décalée pour y parvenir.
     */
    fun planTransportsSync(
        flat: Double, flon: Double, tlat: Double, tlon: Double,
        dateIso: String,
        departSouhaitee: String?,
        arriveeSouhaitee: String?,
        zone: ZoneId = ZoneId.systemDefault()
    ): Pair<String?, String?> {
        return try {
            val offset = offsetPour(zone, dateIso)
            DebugLog.i("TRAJETS", "plan transports $flat,$flon → $tlat,$tlon · date=$dateIso · " +
                "depart=$departSouhaitee arrivee=$arriveeSouhaitee")

            fun urlMotis(date: String, time: String): String {
                val t = URLEncoder.encode("${date}T${time}:00$offset", "UTF-8")
                return "https://api.transitous.org/api/v6/plan?" +
                    "fromPlace=$flat,$flon&toPlace=$tlat,$tlon&time=$t"
            }

            var windowErr: String? = null
            fun safeQuery(date: String, time: String): String? = try {
                httpGet(urlMotis(date, time))
            } catch (e: Exception) {
                DebugLog.e("TRAJETS", "plan : requête $time échouée", e)
                if (windowErr == null &&
                    e.message?.contains("outside of loaded timetable window") == true
                ) windowErr = e.message
                null
            }

            fun valide(o: JSONObject?): Boolean =
                o != null && !o.has("error") &&
                    o.optJSONArray("itineraries") != null &&
                    o.getJSONArray("itineraries").length() > 0

            // Heures candidates : si une heure de départ est imposée (fin de
            // l'étape précédente), on l'utilise telle quelle ; sinon on ajuste
            // la requête pour viser l'heure d'arrivée de l'étape suivante.
            val times = ArrayList<String>()
            val target = if (departSouhaitee == null) hhmmToMin(arriveeSouhaitee) else null
            if (target != null) {
                var d = 8 * 60
                for (pass in 0 until 3) {
                    times.add(minToHhmm(d))
                    val arr = hhmmToMin(heureArriveeMotis(safeQuery(dateIso, times.last())))
                        ?: break
                    val diff = arr - target
                    if (Math.abs(diff) <= 2) break
                    d -= diff
                }
            } else {
                times.add(departSouhaitee ?: heureMaintenant())
            }

            var raw: String? = null
            for (t in times.asReversed()) {
                val r = safeQuery(dateIso, t)
                if (valide(JSONObject(r ?: "{}"))) {
                    raw = r
                    break
                }
            }
            if (raw == null) {
                // La date du séjour peut être hors de la fenêtre d'horaires :
                // on réessaie avec la date du jour.
                DebugLog.i("TRAJETS", "plan : repli sur la date du jour")
                for (t in times) {
                    val r = safeQuery(LocalDate.now().toString(), t)
                    if (valide(JSONObject(r ?: "{}"))) {
                        raw = r
                        break
                    }
                }
            }
            if (raw == null && windowErr == null) {
                // Zone non couverte par les GTFS : pied complet + hybrides.
                val deps = departSouhaitee ?: heureMaintenant()
                val comb = proposerCouverture(flat, flon, tlat, tlon, dateIso, deps, offset)
                if (comb != null) {
                    DebugLog.i("TRAJETS", "zone non couverte : pied complet + hybrides proposés")
                    return comb to null
                }
            }
            if (raw == null) {
                // Message distinct selon la cause constatée :
                // 1) date du séjour hors de la fenêtre d'horaires GTFS ;
                // 2) requête valide mais aucune ligne ne dessert ces points.
                val wErr = windowErr
                val msg = if (wErr != null) {
                    val fin = Regex("""(\d{4}-\d{2}-\d{2}) 00:00\[""")
                        .find(wErr)?.groupValues?.get(1)
                    val debut = Regex("""\[(\d{4}-\d{2}-\d{2})""")
                        .find(wErr)?.groupValues?.get(1)
                    "Les horaires bus/train/tram ne sont pas encore chargés jusqu'au " +
                        frDate(dateIso) + "." +
                        (if (fin != null && debut != null)
                            " Les données GTFS disponibles couvrent le " +
                            frDate(debut) + " au " + frDate(fin) + "."
                        else "") +
                        " Pour cette date, aucun itinéraire en transports n'est possible."
                } else {
                    "Aucune ligne de bus/train/tram ne dessert ces points dans les " +
                        "données GTFS chargées (zone non couverte)."
                }
                return null to (msg + "\n\n" + piedMessage(flat, flon, tlat, tlon))
            }
            raw to null
        } catch (e: Exception) {
            null to ("Bus/train/tram indisponibles " +
                "( ${(e.message ?: e.javaClass.simpleName).take(120)} ).\n\n" +
                piedMessage(flat, flon, tlat, tlon))
        }
    }
}