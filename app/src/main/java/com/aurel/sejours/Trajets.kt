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

    private fun getJson(u: String): String {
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
        dateIso: String, heure: String
    ): VerifPlan = try {
        val off = offsetDz()
        val t = URLEncoder.encode("${dateIso}T${heure}:00$off", "UTF-8")
        val raw = getJson(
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

    private fun offsetDz(): String {
        val offSec = Instant.now().atZone(ZoneId.systemDefault()).offset.totalSeconds
        val sign = if (offSec >= 0) "+" else "-"
        val abs = Math.abs(offSec)
        return "$sign%02d:%02d".format(abs / 3600, (abs % 3600) / 60)
    }

    private fun queryMotis(flat: Double, flon: Double, tlat: Double, tlon: Double, time: String): JSONObject {
        val t = URLEncoder.encode(time, "UTF-8")
        val u = "https://api.transitous.org/api/v6/plan?fromPlace=$flat,$flon&toPlace=$tlat,$tlon&time=$t"
        return JSONObject(getJson(u))
    }

    fun emojiMode(mode: String?): String = emoji(mode)

    /** Heure courante du système au format HH:mm (défaut des pickers). */
    fun heureMaintenant(): String =
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date())

    /** Décale une heure HH:mm de `min` minutes. */
    fun hhmmAdd(base: String, min: Int): String = minToHhmm((hhmmToMin(base) ?: 0) + min)

    private fun hhmm(iso: String?): String =
        if (iso.isNullOrEmpty()) "" else try {
            Instant.parse(iso).atZone(ZoneId.systemDefault())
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
    fun parseItineraires(json: String): List<ItineraireTrajet> {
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
                            debut = hhmm(leg.optString("startTime")),
                            fin = hhmm(leg.optString("endTime")),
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
                        depart = hhmm(it.optString("startTime")),
                        arrivee = hhmm(it.optString("endTime")),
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

    private fun piedSync(flat: Double, flon: Double, tlat: Double, tlon: Double): String {
        val hosts = listOf(
            "https://routing.openstreetmap.de/routed-foot/route/v1/foot/",
            "https://router.project-osrm.org/route/v1/foot/"
        )
        var derniere = "inconnue"
        for (h in hosts) {
            try {
                DebugLog.i("TRAJETS", "pied : essai via $h")
                val u = h + "$flon,$flat;$tlon,$tlat?overview=false"
                val j = JSONObject(getJson(u))
                val r = j.getJSONArray("routes").getJSONObject(0)
                val min = (r.getDouble("duration") / 60).toInt()
                val km = r.getDouble("distance") / 1000
                return "🚶 À pied : ≈ $min min · " + String.format(Locale.ROOT, "%.1f", km) + " km"
            } catch (e: Exception) {
                derniere = e.javaClass.simpleName
                DebugLog.e("TRAJETS", "pied : échec via $h", e)
            }
        }
        return "🚶 À pied : calcul indisponible ($derniere)"
    }

    fun pied(flat: Double, flon: Double, tlat: Double, tlon: Double, cb: (String) -> Unit) {
        Thread { cb(piedSync(flat, flon, tlat, tlon)) }.start()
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
            do { b = s[index++].code - 63; result = result or ((b and 0x1F) shl shift); shift += 5 } while (b >= 0x20)
            val dlat = if (result and 1 != 0) (result shr 1).inv() else result shr 1
            lat += dlat
            result = 0; shift = 0
            do { b = s[index++].code - 63; result = result or ((b and 0x1F) shl shift); shift += 5 } while (b >= 0x20)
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

    /** Géométrie du trajet à pied via OSRM (overview=full) + durée en minutes. */
    fun piedGeo(
        flat: Double, flon: Double, tlat: Double, tlon: Double,
        cb: (List<DoubleArray>, Int) -> Unit
    ) {
        Thread {
            val hosts = listOf(
                "https://routing.openstreetmap.de/routed-foot/route/v1/foot",
                "https://router.project-osrm.org/route/v1/foot"
            )
            for (h in hosts) {
                try {
                    val r = JSONObject(getJson("$h/$flon,$flat;$tlon,$tlat?overview=full&geometries=geojson"))
                    val route = r.getJSONArray("routes").getJSONObject(0)
                    val min = (route.getDouble("duration") / 60).toInt()
                    val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
                    val geo = ArrayList<DoubleArray>()
                    for (i in 0 until coords.length()) {
                        val c = coords.getJSONArray(i)
                        geo.add(doubleArrayOf(c.getDouble(1), c.getDouble(0)))
                    }
                    if (geo.isNotEmpty()) { cb(geo, min); return@Thread }
                } catch (e: Exception) {
                    DebugLog.e("TRAJETS", "piedGeo via $h échoué", e)
                }
            }
            cb(emptyList(), 0)
        }.start()
    }

    /**
     * Construit un JSON au format MOTIS pour un trajet à pied, afin qu'il passe
     * par la même fenêtre de sélection (« Choisir ce trajet ») que bus/train.
     */
    fun jsonPied(
        dateIso: String, debut: String, min: Int,
        fromLabel: String, toLabel: String,
        geo: List<DoubleArray> = emptyList()
    ): String {
        val off = offsetDz()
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
     * Retourne le JSON brut MOTIS s'il y a des itinéraires, sinon un message
     * de repli (avec estimation à pied). La fenêtre de sélection les affiche.
     *
     * @param departSouhaitee heure "HH:mm" à laquelle le trajet peut débuter
     *        (fin de l'étape précédente), sinon 09:00 par défaut.
     * @param arriveeSouhaitee heure "HH:mm" visée pour l'arrivée (heure de
     *        l'étape d'arrivée) : la requête est décalée pour y parvenir.
     */
    fun planTransports(
        flat: Double, flon: Double, tlat: Double, tlon: Double,
        dateIso: String,
        departSouhaitee: String?,
        arriveeSouhaitee: String?,
        cb: (raw: String?, fallback: String?) -> Unit
    ) {
        Thread {
            try {
                val offset = offsetDz()
                DebugLog.i("TRAJETS", "plan transports $flat,$flon → $tlat,$tlon · date=$dateIso · " +
                    "depart=$departSouhaitee arrivee=$arriveeSouhaitee")

                fun urlMotis(date: String, time: String): String {
                    val t = URLEncoder.encode("${date}T${time}:00$offset", "UTF-8")
                    return "https://api.transitous.org/api/v6/plan?" +
                        "fromPlace=$flat,$flon&toPlace=$tlat,$tlon&time=$t"
                }

                var windowErr: String? = null
                fun safeQuery(date: String, time: String): String? = try {
                    getJson(urlMotis(date, time))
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
                    cb(null, msg + "\n\n" + piedSync(flat, flon, tlat, tlon))
                    return@Thread
                }
                cb(raw, null)
            } catch (e: Exception) {
                cb(null, "Bus/train/tram indisponibles " +
                    "( ${(e.message ?: e.javaClass.simpleName).take(120)} ).\n\n" +
                    piedSync(flat, flon, tlat, tlon))
            }
        }.start()
    }
}